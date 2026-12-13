package app.s.wear;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.Locale;
import java.util.TreeMap;

/**
 * On-device continual learning from every raw sensor sample. Nothing here is sent anywhere; the state is a small JSON
 * blob kept in app storage (and in the encrypted vault when unlocked).
 *
 * What is learned, and why confidence can rise:
 *  - Every raw channel: running statistics (Welford) and a recursive-least-squares AR(4) predictor. The predictor's
 *    out-of-sample skill (1 − prediction MSE / variance) is tracked as the channel's learned-model quality.
 *  - Pulse-wave velocity: each ECG R-peak followed by a PPG foot gives a pulse arrival time PAT = PEP + L/PWV.
 *    A Kalman update on s = 1/PWV shrinks its variance; the blood map's timing uncertainty shrinks with it.
 *    The pre-ejection period (PEP) is not measured, so the variance has a floor: confidence rises and then plateaus.
 *  - ECG: beat-to-beat noise level and the observed projection of the personal cardiac axis (Kalman on the lead value
 *    at R-peaks). Only the observed projection can sharpen; the two unobserved directions stay at the prior.
 *  - Gait: arm-swing amplitude per stride (from the gyroscope) and its coupling to leg amplitude.
 *  - Posture: online logistic regression standing vs. sitting, trained with weak self-labels (around walking bouts =
 *    upright; long still periods = seated). It is a learned prior, reported as a probability.
 *  - Torso heading: slow circular mean of the forearm heading in typical use, so the arm's 3D direction can be
 *    expressed relative to the body.
 */
final class PersonalModel {
    static final int AR = 4;

    /** Per-channel continual model. */
    static final class Channel {
        long n; double mean, m2;              // Welford
        final double[] w = new double[AR + 1]; // AR weights + bias (on standardised values)
        double[][] p;                          // RLS inverse covariance
        final double[] hist = new double[AR]; int filled;
        double errEma = 1, varEma = 1; long scored;
        Channel() { p = new double[AR + 1][AR + 1]; for (int i = 0; i <= AR; i++) p[i][i] = 100; }
        double sd() { return n > 1 ? Math.sqrt(m2 / (n - 1)) : 0; }
        double skill() { return scored < 50 ? 0 : Math.max(0, Math.min(1, 1 - errEma / Math.max(1e-12, varEma))); }

        void observe(double x) {
            n++; double d = x - mean; mean += d / n; m2 += d * (x - mean);
            double sd = sd(); if (sd < 1e-12) { push(0); return; }
            double z = (x - mean) / sd;
            if (filled >= AR) {
                double[] phi = new double[AR + 1];
                for (int i = 0; i < AR; i++) phi[i] = hist[i];
                phi[AR] = 1;
                double pred = Lin.dot(w, phi), e = z - pred;
                errEma += .01 * (e * e - errEma); varEma += .01 * (z * z - varEma); scored++;
                // RLS with forgetting factor 0.999: keeps adapting to the wearer
                double lambda = .999;
                double[] pphi = Lin.mul(p, phi);
                double denom = lambda + Lin.dot(phi, pphi);
                for (int i = 0; i <= AR; i++) w[i] += pphi[i] * e / denom;
                for (int i = 0; i <= AR; i++) for (int j = 0; j <= AR; j++) p[i][j] = (p[i][j] - pphi[i] * pphi[j] / denom) / lambda;
                for (int i = 0; i <= AR; i++) for (int j = 0; j <= AR; j++) if (!Double.isFinite(p[i][j])) { resetP(); break; }
            }
            push(z);
        }
        private void resetP() { p = new double[AR + 1][AR + 1]; for (int i = 0; i <= AR; i++) p[i][i] = 100; }
        private void push(double z) { System.arraycopy(hist, 1, hist, 0, AR - 1); hist[AR - 1] = z; filled = Math.min(AR, filled + 1); }

        JSONObject save() throws JSONException {
            JSONArray pa = new JSONArray(); for (double[] r : p) pa.put(new JSONArray(r));
            return new JSONObject().put("n", n).put("mean", mean).put("m2", m2).put("w", new JSONArray(w)).put("p", pa).put("err", errEma).put("var", varEma).put("scored", scored);
        }
        static Channel load(JSONObject o) throws JSONException {
            Channel c = new Channel();
            c.n = o.getLong("n"); c.mean = o.getDouble("mean"); c.m2 = o.getDouble("m2");
            JSONArray w = o.getJSONArray("w"); for (int i = 0; i <= AR; i++) c.w[i] = w.getDouble(i);
            JSONArray p = o.getJSONArray("p"); for (int i = 0; i <= AR; i++) for (int j = 0; j <= AR; j++) c.p[i][j] = p.getJSONArray(i).getDouble(j);
            c.errEma = o.getDouble("err"); c.varEma = o.getDouble("var"); c.scored = o.getLong("scored");
            return c;
        }
    }

    final TreeMap<String, Channel> channels = new TreeMap<>();
    long samples;

    // pulse-wave velocity: s = 1/PWV (s/m)
    static final double PWV_PRIOR = 7.0, S_PRIOR_SD = .05, PEP_MEAN = .085, PEP_SD = .025, ARM_PATH = .83;
    double sMean = 1 / PWV_PRIOR, sVar = S_PRIOR_SD * S_PRIOR_SD; long patBeats;
    // ECG: observed-projection amplitude at R-peaks and noise
    double leadPeakMean, leadPeakVar = 1; long beats; double ecgNoiseRel = .08;
    // gait
    double armSwing = .35, armSwingVar = .04; long strides; double legCoupling = 1.2;
    // posture logistic regression (features: bias, |elevation|, log activity, minutes since steps)
    final double[] postureW = {0, 0, 0, 0}; long postureLabels;
    // torso heading (radians, world) and its concentration
    double headingC = 0, headingS = 0; long headingSamples;
    // respiration (breaths per minute)
    double respRate = 14, respVar = 25; long respUpdates;

    synchronized void observe(String channel, double value) {
        if (!Double.isFinite(value)) return;
        String key = channel.toLowerCase(Locale.ROOT);
        if (key.contains("status") || key.contains("flag") || key.contains("sequence") || key.contains("threshold") || key.contains("timestamp")) return;
        Channel c = channels.get(channel);
        if (c == null) { if (channels.size() >= 48) return; c = new Channel(); channels.put(channel, c); }
        c.observe(value);
        samples++;
    }

    /** Pulse arrival time (seconds) of one beat: Kalman update on 1/PWV. */
    synchronized void pulseArrival(double pat) {
        if (!(pat > .1 && pat < .45)) return;
        double obs = (pat - PEP_MEAN) / ARM_PATH;
        double r = Math.pow(PEP_SD / ARM_PATH, 2) + Math.pow(.01 / ARM_PATH, 2);
        // PEP varies beat to beat but its personal mean is fixed: model as correlated error -> floor on variance
        double k = sVar / (sVar + r);
        sMean += k * (obs - sMean);
        sVar = Math.max((1 - k) * sVar, floorS());
        sMean = Math.max(1 / 20.0, Math.min(1 / 3.0, sMean));
        patBeats++;
    }
    static double floorS() { return Math.pow(.25 * PEP_SD / ARM_PATH, 2); }
    synchronized double pwv() { return 1 / sMean; }
    synchronized double pwvSdRatio() { return Math.sqrt(sVar) / S_PRIOR_SD; } // 1 = prior, smaller = learned

    /** ECG R-peak lead value and the residual noise (both relative to the signal RMS). */
    synchronized void ecgBeat(double leadAtPeak, double noiseRel) {
        if (!Double.isFinite(leadAtPeak)) return;
        beats++;
        double q = 1e-4; leadPeakVar += q;
        double r = Math.max(1e-4, noiseRel * noiseRel);
        double k = leadPeakVar / (leadPeakVar + r);
        leadPeakMean += k * (leadAtPeak - leadPeakMean); leadPeakVar *= (1 - k);
        if (Double.isFinite(noiseRel)) ecgNoiseRel += .05 * (Math.max(.01, Math.min(.5, noiseRel)) - ecgNoiseRel);
    }

    synchronized void stride(double swingAmplitude) {
        if (!(swingAmplitude > .02 && swingAmplitude < 1.5)) return;
        double r = .02;
        double k = armSwingVar / (armSwingVar + r);
        armSwing += k * (swingAmplitude - armSwing); armSwingVar = Math.max(.0004, (1 - k) * armSwingVar + 1e-5);
        strides++;
    }

    synchronized double legAmplitude() { return Math.max(.15, Math.min(.9, armSwing * legCoupling)); }
    synchronized double gaitConfidence() { return Math.max(0, 1 - Math.sqrt(armSwingVar) / .2); }

    static double[] postureFeatures(double elevation, double activitySd, double minutesStill) {
        return new double[]{1, Math.abs(elevation), Math.log(1e-3 + activitySd), Math.min(30, minutesStill) / 10};
    }
    /** P(seated). */
    synchronized double sittingProbability(double[] f) {
        double z = Lin.dot(postureW, f) - 0.0;
        if (postureLabels < 20) z = 0.6 * (f[3] - 1.0); // before any self-labels: weak prior "still for long -> seated"
        return 1 / (1 + Math.exp(-z));
    }
    /** Weak self-label: 1 = seated, 0 = upright. */
    synchronized void postureLabel(double[] f, int y) {
        double p = 1 / (1 + Math.exp(-Lin.dot(postureW, f)));
        double lr = .05;
        for (int i = 0; i < postureW.length; i++) postureW[i] += lr * (y - p) * f[i] - 1e-4 * postureW[i];
        postureLabels++;
    }

    synchronized void heading(double radians, double weight) {
        headingC = .995 * headingC + .005 * weight * Math.cos(radians);
        headingS = .995 * headingS + .005 * weight * Math.sin(radians);
        headingSamples++;
    }
    synchronized double torsoHeading() { return Math.atan2(headingS, headingC); }
    synchronized double headingConfidence() { return Math.min(1, Math.hypot(headingC, headingS) / .6) * Math.min(1, headingSamples / 3000.0); }

    synchronized void respiration(double bpm, double quality) {
        if (!(bpm > 5 && bpm < 40) || quality <= 0) return;
        double r = 16 / quality;
        double k = respVar / (respVar + r);
        respRate += k * (bpm - respRate); respVar = Math.max(.5, (1 - k) * respVar + .2);
        respUpdates++;
    }

    synchronized double meanSkill() {
        double s = 0; int n = 0;
        for (Channel c : channels.values()) if (c.scored >= 50) { s += c.skill(); n++; }
        return n == 0 ? 0 : s / n;
    }

    /** Overall learning progress shown in the HUD, from observable quantities only. */
    synchronized double progress() {
        double pwv = 1 - Math.min(1, pwvSdRatio());
        double gait = gaitConfidence();
        double data = Math.min(1, samples / 200000.0);
        return Math.max(0, Math.min(1, .35 * meanSkill() + .25 * pwv + .2 * gait + .2 * data));
    }

    synchronized JSONObject save() throws JSONException {
        JSONObject ch = new JSONObject();
        for (java.util.Map.Entry<String, Channel> e : channels.entrySet()) ch.put(e.getKey(), e.getValue().save());
        return new JSONObject().put("version", 1).put("channels", ch).put("samples", samples)
                .put("sMean", sMean).put("sVar", sVar).put("patBeats", patBeats)
                .put("leadPeakMean", leadPeakMean).put("leadPeakVar", leadPeakVar).put("beats", beats).put("ecgNoiseRel", ecgNoiseRel)
                .put("armSwing", armSwing).put("armSwingVar", armSwingVar).put("strides", strides)
                .put("postureW", new JSONArray(postureW)).put("postureLabels", postureLabels)
                .put("headingC", headingC).put("headingS", headingS).put("headingSamples", headingSamples)
                .put("respRate", respRate).put("respVar", respVar).put("respUpdates", respUpdates);
    }

    synchronized void load(JSONObject o) throws JSONException {
        if (o.optInt("version") != 1) return;
        channels.clear();
        JSONObject ch = o.getJSONObject("channels");
        Iterator<String> keys = ch.keys();
        while (keys.hasNext()) { String k = keys.next(); channels.put(k, Channel.load(ch.getJSONObject(k))); }
        samples = o.getLong("samples");
        sMean = o.getDouble("sMean"); sVar = o.getDouble("sVar"); patBeats = o.getLong("patBeats");
        leadPeakMean = o.getDouble("leadPeakMean"); leadPeakVar = o.getDouble("leadPeakVar"); beats = o.getLong("beats"); ecgNoiseRel = o.getDouble("ecgNoiseRel");
        armSwing = o.getDouble("armSwing"); armSwingVar = o.getDouble("armSwingVar"); strides = o.getLong("strides");
        JSONArray w = o.getJSONArray("postureW"); for (int i = 0; i < postureW.length; i++) postureW[i] = w.getDouble(i);
        postureLabels = o.getLong("postureLabels");
        headingC = o.getDouble("headingC"); headingS = o.getDouble("headingS"); headingSamples = o.getLong("headingSamples");
        respRate = o.getDouble("respRate"); respVar = o.getDouble("respVar"); respUpdates = o.getLong("respUpdates");
    }

    synchronized JSONObject describe() throws JSONException {
        JSONObject ch = new JSONObject();
        for (java.util.Map.Entry<String, Channel> e : channels.entrySet())
            ch.put(e.getKey(), new JSONObject().put("samples", e.getValue().n).put("predictiveSkill", Math.round(e.getValue().skill() * 1000) / 1000.0));
        return new JSONObject().put("rawSamplesLearned", samples).put("channels", ch)
                .put("pulseWaveVelocity", new JSONObject().put("mps", Math.round(pwv() * 100) / 100.0).put("sdRelativeToPrior", Math.round(pwvSdRatio() * 1000) / 1000.0).put("beats", patBeats)
                        .put("limit", "pre-ejection period not measured: uncertainty has a floor"))
                .put("ecg", new JSONObject().put("beats", beats).put("noiseRelative", Math.round(ecgNoiseRel * 1000) / 1000.0)
                        .put("limit", "single lead: only the observed projection of the cardiac axis can be personalised"))
                .put("gait", new JSONObject().put("strides", strides).put("armSwingRad", Math.round(armSwing * 1000) / 1000.0).put("confidence", Math.round(gaitConfidence() * 1000) / 1000.0))
                .put("posture", new JSONObject().put("selfLabels", postureLabels))
                .put("respirationPerMin", Math.round(respRate * 10) / 10.0)
                .put("learningProgress", Math.round(progress() * 1000) / 1000.0);
    }
}
