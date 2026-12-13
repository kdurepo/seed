package app.s.wear;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Data-driven cardiac dipole prior learned from public datasets (PhysioNet PTB Diagnostic ECG DB with measured
 * Frank VCG, plus PTB-XL 12-lead converted with the Kors matrix). It is a conditional Gaussian: given one lead-I beat
 * (60 samples, 10 ms apart, R peak near index 20) it predicts the full 3-D heart vector loop and its posterior SD.
 * Validated on patients never seen in training (see {@link #validation}).
 *
 * The prediction is used as the prior shape of the KCL dipole inverse, so the two directions the watch lead
 * cannot see are filled in from what thousands of real hearts did with a similar lead-I beat, rather than from a
 * fixed textbook axis.
 */
final class VcgPrior {
    static final int T = 60, R_INDEX = 20;
    final double[] muLead, muV, postSd, priorSd;
    final double[][] k; // 180 x 60
    final double noise;
    final String source;
    final JSONObject validation;
    private final double leadPeak;

    private VcgPrior(JSONObject o) throws JSONException {
        muLead = arr(o.getJSONArray("mu_lead"));
        muV = arr(o.getJSONArray("mu_v"));
        postSd = arr(o.getJSONArray("post_sd"));
        priorSd = arr(o.getJSONArray("prior_sd"));
        JSONArray kk = o.getJSONArray("K");
        k = new double[kk.length()][];
        for (int i = 0; i < k.length; i++) k[i] = arr(kk.getJSONArray(i));
        noise = o.optDouble("noise", .03);
        source = o.optString("source", "");
        validation = o.optJSONObject("validation");
        if (muLead.length != T || muV.length != 3 * T || k.length != 3 * T || k[0].length != T) throw new JSONException("vcg model shape");
        double p = 0; for (double v : muLead) p = Math.max(p, Math.abs(v));
        leadPeak = Math.max(1e-9, p);
    }

    static VcgPrior parse(String json) throws JSONException { return new VcgPrior(new JSONObject(json)); }

    private static double[] arr(JSONArray a) throws JSONException {
        double[] r = new double[a.length()];
        for (int i = 0; i < r.length; i++) r[i] = a.getDouble(i);
        return r;
    }

    /** Prediction in body coordinates (+x left, +y up, +z anterior). mean/sd are [3][T]. scale converts back to input units. */
    static final class Loop {
        final double[][] mean = new double[3][T], sd = new double[3][T], priorSd = new double[3][T];
        double scale;
        int peak;
        /** 1 - posterior/prior variance at the QRS peak, averaged over axes. */
        double explained;
        double axisDeg; // frontal-plane QRS axis (deg, standard ECG convention)
    }

    /** @param beat lead-I beat in any units, baseline-removed, 60 samples from -200 to +390 ms around the R peak */
    Loop predict(double[] beat) {
        if (beat.length != T) throw new IllegalArgumentException("beat length");
        double p = 0; for (double v : beat) p = Math.max(p, Math.abs(v));
        double c = p < 1e-12 ? 0 : leadPeak / p; // amplitude-normalise to the training population
        double[] d = new double[T];
        for (int t = 0; t < T; t++) d[t] = beat[t] * c - muLead[t];
        Loop out = new Loop();
        out.scale = c == 0 ? 0 : 1 / c;
        double[] sign = {1, -1, -1}; // Frank (x left, y feet, z back) -> body (x left, y up, z anterior)
        for (int a = 0; a < 3; a++) for (int t = 0; t < T; t++) {
            int r = a * T + t; double v = muV[r];
            for (int j = 0; j < T; j++) v += k[r][j] * d[j];
            out.mean[a][t] = sign[a] * v;
            out.sd[a][t] = postSd[r];
            out.priorSd[a][t] = priorSd[r];
        }
        int best = R_INDEX; double bm = -1;
        for (int t = 12; t <= 32; t++) {
            double m = 0; for (int a = 0; a < 3; a++) m += out.mean[a][t] * out.mean[a][t];
            if (m > bm) { bm = m; best = t; }
        }
        out.peak = best;
        double e = 0; for (int a = 0; a < 3; a++) e += 1 - Math.pow(out.sd[a][best] / Math.max(1e-12, out.priorSd[a][best]), 2);
        out.explained = e / 3;
        // frontal axis: angle of (x, -y_feet) = atan2(feet, left) with feet = -body y
        out.axisDeg = Math.toDegrees(Math.atan2(-out.mean[1][best], out.mean[0][best]));
        return out;
    }

    /**
     * 3x3 dipole prior covariance shape (trace 1) at the QRS peak: mean outer product plus posterior variance.
     * This replaces the fixed textbook axis prior in {@link KirchhoffNetwork#invert}.
     */
    static double[][] shape(Loop l) {
        int t = l.peak;
        double[] m = {l.mean[0][t], l.mean[1][t], l.mean[2][t]};
        double[][] s = new double[3][3];
        double tr = 0;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) s[i][j] = m[i] * m[j] + (i == j ? l.sd[i][t] * l.sd[i][t] : 0);
            tr += s[i][i];
        }
        if (tr < 1e-18) return null;
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) s[i][j] /= tr;
        return s;
    }

    /** Resample a beat around an R peak at time tr (ms) onto the model grid, baseline = mean of the first 5 samples. */
    static double[] resample(double[] t, double[] v, double tr) {
        int n = t.length;
        if (n < 2 || tr - 200 < t[0] || tr + 390 > t[n - 1]) return null;
        double[] out = new double[T];
        int k = 0;
        for (int i = 0; i < T; i++) {
            double ti = tr - 200 + 10 * i;
            while (k < n - 2 && t[k + 1] < ti) k++;
            double dt = t[k + 1] - t[k];
            double w = dt <= 0 ? 0 : Math.max(0, Math.min(1, (ti - t[k]) / dt));
            out[i] = v[k] * (1 - w) + v[k + 1] * w;
        }
        double b = 0; for (int i = 0; i < 5; i++) b += out[i]; b /= 5;
        for (int i = 0; i < T; i++) out[i] -= b;
        return out;
    }
}
