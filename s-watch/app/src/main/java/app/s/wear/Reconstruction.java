package app.s.wear;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Whole-body reconstruction pipeline.
 *
 *  1. KCL network inverse: watch ECG lead  ->  cardiac dipole posterior  ->  virtual potential sensors at 21 body nodes.
 *     KCL flow network + pulse-wave delays: wrist PPG  ->  virtual pulse sensors at every arterial node.
 *  2. Kirchhoff–Helmholtz equivalent-source inverse (Tikhonov / Gaussian posterior): virtual sensors -> continuous
 *     field + confidence on the whole skin surface (every mesh vertex).
 *  3. Kirchhoff–Helmholtz integral: reconstructed skin u, ∂u/∂n -> interior probes (head, liver, abdomen) with a
 *     consistency check against the direct equivalent-source value.
 *  4. Pose: wrist IMU inverse kinematics + gait prior.
 */
final class Reconstruction {
    static final int LAYER_ALL = 0, LAYER_BLOOD = 1, LAYER_ELECTRIC = 2, LAYER_CONFIDENCE = 3, LAYER_PINN = 4;
    static final int MODE_NONE = 0, MODE_SIGNED = 1, MODE_PULSE = 2, MODE_CONFIDENCE = 3;
    static final double PWV = 7.0; // m/s, pulse-wave velocity prior
    static int NSRC = 200; static double OFFSET = .10, FLOOR = .01;
    static final int[] PINN_NODES = {BodyModel.R_HA, BodyModel.R_EL, BodyModel.R_SH, BodyModel.CHEST, BodyModel.HEAD, BodyModel.SPINE, BodyModel.PELVIS, BodyModel.R_AN, BodyModel.L_AN, BodyModel.L_HA};
    static final String[] PROBE_NAME = {Txt.s(R.string.t_recons_132e41), Txt.s(R.string.t_recons_962b85), Txt.s(R.string.t_recons_62830c)};
    static final double[][] PROBES = {{0, 1.665, .01}, {-.08, 1.17, .04}, {0, 1.05, .02}};

    final BodyMesh mesh = new BodyMesh();
    final KirchhoffNetwork net = new KirchhoffNetwork();
    final PoseEstimator pose = new PoseEstimator();
    final PersonalModel personal = pose.personal;
    final BodyPINN pinn;
    static int PINN_ITERATIONS = 8;
    private double lastBeat;
    /** Dataset-learned dipole prior (PTB + PTB-XL); null until loaded. */
    static volatile VcgPrior vcg;
    private final double[] beatTemplate = new double[VcgPrior.T];
    private int beatCount;
    final int[] nodes;            // virtual-sensor nodes
    final KirchhoffHelmholtz electric, blood;
    final KirchhoffHelmholtz.Operator electricOp, bloodOp, pinnOp;
    final double[] pulseAmp, path;
    final int nv;

    static final class Snapshot {
        long wall;
        // ECG
        String ecgSource = ""; double[] ecgT = new double[0], ecgV = new double[0]; double ecgMean, ecgRms;
        KirchhoffNetwork.Estimate estimate; float[] electricGain, electricConf; double electricPeak = 1, kcl, khError = Double.NaN;
        double[] probe = new double[PROBES.length], probeDirect = new double[PROBES.length];
        double pwv = PWV;
        float[] pinnElectric, pinnElectricConf, fusedGain, fusedConf; double pinnQuality;
        // PPG
        String ppgSource = ""; boolean ppgTemplate; double[] ppgT = new double[0], ppgV = new double[0]; double ppgMean, ppgSd = 1, bpm;
        float[] bloodConf; double[] bloodNoise;
        // PINN
        double[] pinn; float[] pinnField, pinnConf;
        // means for the HUD
        double electricMeanConf, bloodMeanConf, pinnMeanConf;
        VcgPrior.Loop vcgLoop; // dataset-conditioned heart-vector loop for the averaged beat
        boolean demo;
    }

    private volatile Snapshot snapshot = new Snapshot();
    private long lastProbe;
    private final double[] bloodValues;
    private final float[] scratch;

    Reconstruction() {
        nv = mesh.vertices;
        int count = 0;
        for (int j = 0; j < BodyModel.JOINTS; j++) if (j != BodyModel.HEART) count++;
        nodes = new int[count];
        int k = 0;
        for (int j = 0; j < BodyModel.JOINTS; j++) if (j != BodyModel.HEART) nodes[k++] = j;
        double[][] sensorPos = new double[nodes.length][];
        for (int i = 0; i < nodes.length; i++) sensorPos[i] = BodyModel.REST[nodes[i]];
        double[][] targets = new double[nv][];
        for (int v = 0; v < nv; v++) targets[v] = mesh.vertex(v);
        double[][] outer = mesh.outerLayer(Math.max(1, countExterior() / NSRC), OFFSET);
        double[][] withHeart = new double[outer.length + 8][];
        System.arraycopy(outer, 0, withHeart, 0, outer.length);
        double[] h = BodyModel.REST[BodyModel.HEART];
        for (int i = 0; i < 8; i++) withHeart[outer.length + i] = new double[]{h[0] + .03 * ((i & 1) * 2 - 1), h[1] + .03 * ((i >> 1 & 1) * 2 - 1), h[2] + .03 * ((i >> 2 & 1) * 2 - 1)};
        electric = new KirchhoffHelmholtz(0, withHeart);
        blood = new KirchhoffHelmholtz(2.0, outer);
        electricOp = new KirchhoffHelmholtz.Operator(electric, sensorPos, targets);
        bloodOp = new KirchhoffHelmholtz.Operator(blood, sensorPos, targets);
        double[][] pinnPos = new double[PINN_NODES.length][];
        for (int i = 0; i < PINN_NODES.length; i++) pinnPos[i] = BodyModel.REST[PINN_NODES[i]];
        pinnOp = new KirchhoffHelmholtz.Operator(blood, pinnPos, targets);
        double[] noise = new double[PINN_NODES.length];
        java.util.Arrays.fill(noise, .5);
        pinnOp.update(noise);
        double[] amp = net.pulseAmplitude();
        double ref = Math.max(1e-9, amp[BodyModel.L_WR]);
        pulseAmp = new double[BodyModel.JOINTS];
        for (int j = 0; j < amp.length; j++) pulseAmp[j] = amp[j] / ref;
        path = KirchhoffNetwork.pathFromHeart();
        bloodValues = new double[nodes.length];
        pinn = new BodyPINN(0, mesh);
        scratch = new float[nv];
    }

    private int countExterior() { int c = 0; for (boolean e : mesh.exterior) if (e) c++; return c; }

    Snapshot snapshot() { return snapshot; }

    /**
     * Rebuild the inverse solution from the latest buffers (call ~2-3 times per second off the UI thread).
     * @param ecg {times(ms), values} or null; @param ppg likewise; @param bpm heart rate or 0; @param pinnNodes 10 PINN nodes or null
     */
    void update(double[][] ecg, String ecgSource, double[][] ppg, String ppgSource, double bpm, double[] pinnNodes, boolean demo) {
        Snapshot s = new Snapshot();
        s.wall = System.currentTimeMillis();
        s.demo = demo;
        // ---------- electrical: KCL inverse + KH surface field ----------
        if (ecg != null && ecg[1].length >= 32) {
            s.ecgSource = ecgSource; s.ecgT = ecg[0]; s.ecgV = ecg[1];
            double mean = 0; for (double v : s.ecgV) mean += v; mean /= s.ecgV.length;
            double ss = 0; for (double v : s.ecgV) ss += (v - mean) * (v - mean);
            s.ecgMean = mean; s.ecgRms = Math.sqrt(ss / s.ecgV.length);
            if (s.ecgRms > 1e-9) {
                learnBeats(s, ppg);
                double[][] shape = null;
                VcgPrior model = vcg;
                if (model != null && beatCount >= 2) {
                    synchronized (beatTemplate) { s.vcgLoop = model.predict(beatTemplate.clone()); }
                    shape = VcgPrior.shape(s.vcgLoop);
                }
                KirchhoffNetwork.Estimate est = net.invert(new double[][]{KirchhoffNetwork.watchLead()}, s.ecgRms, personal.ecgNoiseRel, shape);
                s.estimate = est;
                double unit = 0; for (int i = 0; i < nodes.length; i++) unit += est.priorSd[nodes[i]]; unit /= nodes.length;
                double[] noise = new double[nodes.length], perUnit = new double[nodes.length];
                for (int i = 0; i < nodes.length; i++) {
                    noise[i] = Math.pow(est.sd[nodes[i]] / unit, 2) + FLOOR;
                    perUnit[i] = est.gain[nodes[i]];
                }
                KirchhoffHelmholtz.Operator op = electricOp;
                synchronized (op) {
                    op.update(noise);
                    s.electricGain = new float[nv];
                    op.apply(perUnit, s.electricGain);
                    s.electricConf = toFloat(op.confidence);
                }
                trainPinn(s, est, noise);
                double peak = 0, ymax = 0;
                for (float g : s.electricGain) peak = Math.max(peak, Math.abs(g));
                if (s.fusedGain != null) for (float g : s.fusedGain) peak = Math.max(peak, Math.abs(g));
                for (double v : s.ecgV) ymax = Math.max(ymax, Math.abs(v - mean));
                s.electricPeak = Math.max(1e-12, peak * ymax);
                // KCL check on the actual estimate at the newest sample
                double y = s.ecgV[s.ecgV.length - 1] - mean;
                double[] p = {est.dipoleGain[0] * y, est.dipoleGain[1] * y, est.dipoleGain[2] * y};
                s.kcl = Lin.norm(p) < 1e-15 ? 0 : net.kclResidual(net.potentials(p), p);
                // Kirchhoff–Helmholtz interior probes from the reconstructed skin data at the R-peak sample
                int peakIndex = 0; for (int i = 1; i < s.ecgV.length; i++) if (Math.abs(s.ecgV[i] - mean) > Math.abs(s.ecgV[peakIndex] - mean)) peakIndex = i;
                double yp = s.ecgV[peakIndex] - mean;
                double[] values = new double[nodes.length];
                for (int i = 0; i < nodes.length; i++) values[i] = est.gain[nodes[i]] * yp;
                Snapshot prev = snapshot;
                if (s.wall - lastProbe > 5000 || Double.isNaN(prev.khError)) { interiorProbes(electric, electricOp, values, noise, s); lastProbe = s.wall; }
                else { s.probe = prev.probe; s.probeDirect = prev.probeDirect; s.khError = prev.khError; }
                s.electricMeanConf = meanExterior(s.electricConf);
            }
        }
        // ---------- circulation: KCL flow network + pulse delays + KH surface field ----------
        double rate = bpm;
        if (ppg != null && ppg[1].length >= 24) {
            s.ppgSource = ppgSource; s.ppgT = ppg[0]; s.ppgV = ppg[1];
            double mean = 0; for (double v : s.ppgV) mean += v; mean /= s.ppgV.length;
            double ss = 0; for (double v : s.ppgV) ss += (v - mean) * (v - mean);
            s.ppgMean = mean; s.ppgSd = Math.max(1e-9, Math.sqrt(ss / s.ppgV.length));
        } else if (rate > 20) {
            s.ppgTemplate = true; s.ppgSource = "heart-rate template";
        }
        s.bpm = rate;
        if (!s.ppgSource.isEmpty()) {
            double[] noise = new double[nodes.length];
            s.pwv = personal.pwv();
            double sSd = Math.sqrt(personal.sVar), f = (rate > 20 ? rate : 70) / 60.0;
            for (int i = 0; i < nodes.length; i++) {
                double d = Math.abs(path[nodes[i]] - path[BodyModel.L_WR]);
                double phase = 2 * Math.PI * f * d * sSd;           // timing error from the (learned) pulse-wave velocity
                noise[i] = (nodes[i] == BodyModel.L_WR ? .02 : .05) + Math.pow(.3 * d, 2) + phase * phase + (s.ppgTemplate ? .35 : 0);
            }
            s.bloodNoise = noise;
            synchronized (bloodOp) { bloodOp.update(noise); s.bloodConf = toFloat(bloodOp.confidence); }
            s.bloodMeanConf = meanExterior(s.bloodConf);
        }
        // ---------- PINN nodes projected onto the surface ----------
        if (pinnNodes != null && pinnNodes.length == PINN_NODES.length) {
            double m = 1e-9; for (double v : pinnNodes) m = Math.max(m, Math.abs(v));
            double[] values = new double[pinnNodes.length];
            for (int i = 0; i < values.length; i++) values[i] = pinnNodes[i] / m;
            s.pinn = pinnNodes.clone(); s.pinnField = new float[nv];
            pinnOp.apply(values, s.pinnField);
            s.pinnConf = toFloat(pinnOp.confidence);
            s.pinnMeanConf = meanExterior(s.pinnConf);
        }
        pose.update(s.wall);
        snapshot = s;
    }

    /**
     * PINN step: fit u_θ to the KCL virtual sensors (weighted by posterior precision) under Laplace + insulated skin,
     * then fuse with the Kirchhoff–Helmholtz field by precision weighting.
     */
    private void trainPinn(Snapshot s, KirchhoffNetwork.Estimate est, double[] noise) {
        double scale = 1e-30;
        for (int node : nodes) scale = Math.max(scale, Math.abs(est.gain[node]));
        double[][] x = new double[nodes.length][]; double[] y = new double[nodes.length], w = new double[nodes.length];
        for (int i = 0; i < nodes.length; i++) { x[i] = BodyModel.REST[nodes[i]]; y[i] = est.gain[nodes[i]] / scale; w[i] = 1 / Math.max(.02, noise[i]); }
        synchronized (pinn) {
            pinn.train(x, y, w, pinn.steps < 400 ? 5 * PINN_ITERATIONS : PINN_ITERATIONS, .3, .3);
            s.pinnQuality = pinn.quality();
            s.pinnElectric = new float[nv];
            for (int v = 0; v < nv; v++) s.pinnElectric[v] = (float) (pinn.forward(mesh.vertex(v)) * scale);
        }
        s.pinnElectricConf = new float[nv]; s.fusedGain = new float[nv]; s.fusedConf = new float[nv];
        for (int v = 0; v < nv; v++) {
            double c = s.electricConf[v];
            double sk = Math.max(.05, 1 - c), sp = Math.max(.05, 1 - s.pinnQuality * c);
            double pk = 1 / (sk * sk), pp = Math.max(0, 1 / (sp * sp) - 1); // information form: an untrained PINN adds nothing
            s.pinnElectricConf[v] = (float) (s.pinnQuality * c);
            s.fusedGain[v] = (float) ((s.electricGain[v] * pk + s.pinnElectric[v] * pp) / (pk + pp));
            s.fusedConf[v] = (float) Math.min(1, 1 - 1 / Math.sqrt(pk + pp));
        }
    }

    JSONObject saveState() throws JSONException {
        JSONObject o = new JSONObject().put("personal", personal.save());
        synchronized (pinn) { o.put("pinn", pinn.save()); }
        return o;
    }

    void loadState(JSONObject o) throws JSONException {
        if (o.has("personal")) personal.load(o.getJSONObject("personal")); else personal.load(o);
        if (o.has("pinn")) synchronized (pinn) { pinn.load(o.getJSONObject("pinn")); }
    }

    /** Detect new R-peaks, learn ECG noise/amplitude and pulse arrival times (R-peak -> PPG upstroke). */
    private void learnBeats(Snapshot s, double[][] ppg) {
        double[] t = s.ecgT, v = s.ecgV; int n = v.length;
        double max = -1e300; for (double x : v) max = Math.max(max, x - s.ecgMean);
        double thr = .6 * max;
        double hf = 0; for (int i = 2; i < n - 2; i++) { double sm = (v[i - 2] + v[i - 1] + v[i] + v[i + 1] + v[i + 2]) / 5; hf += (v[i] - sm) * (v[i] - sm); }
        double noiseRel = Math.sqrt(hf / Math.max(1, n - 4)) / Math.max(1e-12, s.ecgRms);
        double last = -1e18;
        for (int i = 1; i < n - 1; i++) {
            double x = v[i] - s.ecgMean;
            if (x < thr || x < v[i - 1] - s.ecgMean || x < v[i + 1] - s.ecgMean || t[i] - last < 300) continue;
            last = t[i];
            if (t[i] <= lastBeat || t[i] > t[n - 1] - 450) continue;
            lastBeat = t[i];
            personal.ecgBeat(x / Math.max(1e-12, s.ecgRms), noiseRel);
            double[] beat = VcgPrior.resample(t, v, t[i]);
            if (beat != null) synchronized (beatTemplate) {
                double w = Math.max(.1, 1.0 / (beatCount + 1));
                for (int k = 0; k < VcgPrior.T; k++) beatTemplate[k] = beatTemplate[k] * (1 - w) + beat[k] * w;
                beatCount++;
            }
            if (ppg != null && ppg[1].length > 8) {
                double[] pt = ppg[0], pv = ppg[1]; double best = 0; double foot = Double.NaN;
                for (int k = 1; k < pt.length; k++) {
                    if (pt[k] < t[i] + 80 || pt[k] > t[i] + 450) continue;
                    double slope = -(pv[k] - pv[k - 1]) / Math.max(1, pt[k] - pt[k - 1]); // inverted optical signal rises with volume
                    if (slope > best) { best = slope; foot = .5 * (pt[k] + pt[k - 1]); }
                }
                if (!Double.isNaN(foot)) personal.pulseArrival((foot - t[i]) / 1000.0);
            }
        }
    }

    /** Respiration rate from ~30 s of PPG (baseline/amplitude modulation, 6–30 breaths/min). */
    void respiration(double[][] ppg) {
        if (ppg == null || ppg[1].length < 200) return;
        double[] t = ppg[0], v = ppg[1]; int n = v.length;
        double span = (t[n - 1] - t[0]) / 1000.0; if (span < 20) return;
        int m = 120; double[] x = new double[m]; // resample to 4 Hz-ish over the window with 1 s moving average
        for (int i = 0; i < m; i++) {
            double tc = t[0] + (t[n - 1] - t[0]) * i / (m - 1), sum = 0; int c = 0;
            for (int k = 0; k < n; k++) if (Math.abs(t[k] - tc) < 500) { sum += v[k]; c++; }
            x[i] = c == 0 ? 0 : sum / c;
        }
        double mean = 0; for (double a : x) mean += a; mean /= m;
        double var = 0; for (double a : x) var += (a - mean) * (a - mean); if (var < 1e-12) return;
        double dt = span / (m - 1), best = 0; int lag = 0;
        int l0 = (int) Math.ceil(2 / dt), l1 = Math.min(m / 2, (int) (10 / dt));
        double[] ac = new double[l1 + 2]; double top = 0;
        for (int l = l0; l <= l1 + 1 && l < m; l++) {
            double c = 0; for (int i = l; i < m; i++) c += (x[i] - mean) * (x[i - l] - mean);
            ac[l] = c / (var * (m - l) / m); if (l <= l1) top = Math.max(top, ac[l]);
        }
        // first local maximum near the global one: longer lags repeat the same peak at multiples of the period
        for (int l = l0 + 1; l <= l1; l++) if (ac[l] >= ac[l - 1] && ac[l] >= ac[l + 1] && ac[l] > .85 * top) { best = ac[l]; lag = l; break; }
        if (lag > 0 && best > .3) personal.respiration(60 / (lag * dt), best);
    }

    private void interiorProbes(KirchhoffHelmholtz kh, KirchhoffHelmholtz.Operator op, double[] values, double[] noise, Snapshot s) {
        double[] q;
        synchronized (op) { q = op.sources(values, noise); }
        double[][] pts = mesh.quadPoint, nor = mesh.quadNormal; double[] area = mesh.quadArea;
        double[] u = new double[pts.length], dn = new double[pts.length];
        for (int i = 0; i < pts.length; i++) { u[i] = kh.field(pts[i], q); dn[i] = kh.normalDerivative(pts[i], nor[i], q); }
        double err = 0, ref = 1e-12;
        for (int p = 0; p < PROBES.length; p++) {
            // u(x) = ∮_skin [G ∂u/∂n − u ∂G/∂n] dS / Ω(x)  +  Σ_interior-sources G q   (heart sources are inside the skin)
            double interior = 0;
            for (int j = interiorFrom(kh); j < kh.sources.length; j++) interior += KirchhoffHelmholtz.green(kh.kappa, PROBES[p], kh.sources[j]) * q[j];
            s.probe[p] = KirchhoffHelmholtz.integral(kh.kappa, PROBES[p], pts, nor, area, u, dn) / KirchhoffHelmholtz.solidAngle(PROBES[p], pts, nor, area) + interior;
            s.probeDirect[p] = kh.field(PROBES[p], q);
            err += Math.abs(s.probe[p] - s.probeDirect[p]); ref += Math.abs(s.probeDirect[p]);
        }
        s.khError = err / ref;
    }

    private int interiorFrom(KirchhoffHelmholtz kh) { return kh == electric ? kh.sources.length - 8 : kh.sources.length; }

    private float meanExterior(float[] c) { double s = 0; int n = 0; for (int v = 0; v < nv; v++) if (mesh.exterior[v]) { s += c[v]; n++; } return n == 0 ? 0 : (float) (s / n); }
    private static float[] toFloat(double[] d) { float[] f = new float[d.length]; for (int i = 0; i < d.length; i++) f[i] = (float) d[i]; return f; }

    static double sample(double[] t, double[] v, double time) {
        int n = t.length; if (n == 0) return 0;
        if (time <= t[0]) return v[0]; if (time >= t[n - 1]) return v[n - 1];
        int lo = 0, hi = n - 1;
        while (hi - lo > 1) { int mid = (lo + hi) >>> 1; if (t[mid] <= time) lo = mid; else hi = mid; }
        double f = (time - t[lo]) / Math.max(1e-9, t[hi] - t[lo]);
        return v[lo] + f * (v[hi] - v[lo]);
    }

    /** Synthetic arterial pulse (systolic peak + dicrotic wave), phase in [0,1). Used only when PPG is absent. */
    static double template(double phase) {
        double a = Math.exp(-Math.pow((phase - .15) / .07, 2)), b = .38 * Math.exp(-Math.pow((phase - .42) / .09, 2));
        return 2.2 * (a + b) - .8;
    }

    /** Which data layer the "all" view resolves to. */
    int resolve(int layer, Snapshot s) {
        if (layer == LAYER_ALL || layer == LAYER_CONFIDENCE) return s.electricGain != null ? LAYER_ELECTRIC : s.bloodConf != null ? LAYER_BLOOD : -1;
        return layer;
    }

    /** Fill per-vertex field (normalised) and confidence for the render frame. Returns the shader mode. */
    int frame(long now, int layer, float[] field, float[] conf) {
        Snapshot s = snapshot;
        int data = resolve(layer, s);
        boolean confidenceView = layer == LAYER_CONFIDENCE;
        boolean pinnElectric = data == LAYER_PINN && s.pinnElectric != null;
        if ((data == LAYER_ELECTRIC && s.electricGain != null) || pinnElectric) {
            double t = s.ecgT[s.ecgT.length - 1] - 900 + Math.min(900, now - s.wall);
            // display: hold the strongest deflection over ±40 ms so the brief QRS is visible at 60 fps, then compress
            double best = 0;
            for (int k = -4; k <= 4; k++) { double v = sample(s.ecgT, s.ecgV, t + 10 * k) - s.ecgMean; if (Math.abs(v) > Math.abs(best)) best = v * (1 - .08 * Math.abs(k)); }
            double yn = best / s.electricPeak;
            boolean fused = layer != LAYER_ELECTRIC && !pinnElectric && s.fusedGain != null;
            float[] g = pinnElectric ? s.pinnElectric : fused ? s.fusedGain : s.electricGain;
            for (int v = 0; v < nv; v++) { double u = g[v] * yn; field[v] = (float) (Math.signum(u) * Math.sqrt(Math.min(1, Math.abs(u)))); } // perceptual compression
            System.arraycopy(pinnElectric ? s.pinnElectricConf : fused ? s.fusedConf : s.electricConf, 0, conf, 0, nv);
        } else if (data == LAYER_BLOOD && s.bloodConf != null) {
            long base = s.ppgTemplate ? now : (long) (s.ppgT[s.ppgT.length - 1] - 1200 + Math.min(900, now - s.wall));
            for (int i = 0; i < nodes.length; i++) {
                double delay = (path[nodes[i]] - path[BodyModel.L_WR]) / s.pwv * 1000;
                double x;
                if (s.ppgTemplate) { double ph = ((base - delay) / 1000.0) * s.bpm / 60.0; x = template(ph - Math.floor(ph)); }
                else x = -(sample(s.ppgT, s.ppgV, base - delay) - s.ppgMean) / s.ppgSd; // optical absorption rises with blood volume
                bloodValues[i] = pulseAmp[nodes[i]] * x;
            }
            synchronized (bloodOp) { bloodOp.apply(bloodValues, scratch); }
            for (int v = 0; v < nv; v++) field[v] = Math.max(-1, Math.min(1, scratch[v] / 2f));
            System.arraycopy(s.bloodConf, 0, conf, 0, nv);
        } else if (data == LAYER_PINN && s.pinnField != null) {
            System.arraycopy(s.pinnField, 0, field, 0, nv);
            System.arraycopy(s.pinnConf, 0, conf, 0, nv);
        } else {
            java.util.Arrays.fill(field, 0); java.util.Arrays.fill(conf, 0);
            return MODE_NONE;
        }
        if (confidenceView) { System.arraycopy(conf, 0, field, 0, nv); java.util.Arrays.fill(conf, 1); return MODE_CONFIDENCE; }
        return data == LAYER_BLOOD ? MODE_PULSE : MODE_SIGNED;
    }

    double meanConfidence(int layer) {
        Snapshot s = snapshot; int d = resolve(layer, s);
        if (d == LAYER_PINN && s.pinnElectricConf != null) return meanExterior(s.pinnElectricConf);
        if (d == LAYER_ELECTRIC && layer != LAYER_ELECTRIC && s.fusedConf != null) return meanExterior(s.fusedConf);
        return d == LAYER_ELECTRIC ? s.electricMeanConf : d == LAYER_BLOOD ? s.bloodMeanConf : d == LAYER_PINN ? s.pinnMeanConf : 0;
    }

    JSONObject describe() throws JSONException {
        Snapshot s = snapshot;
        JSONObject o = new JSONObject();
        o.put("method", "KCL volume-conductor inverse (Bayesian Tikhonov) -> virtual node sensors -> Kirchhoff-Helmholtz equivalent-source surface field with posterior confidence");
        o.put("syntheticDemoInput", s.demo);
        JSONObject e = new JSONObject().put("input", s.ecgSource.isEmpty() ? JSONObject.NULL : s.ecgSource);
        if (s.estimate != null) {
            JSONArray virt = new JSONArray();
            double y = s.ecgV.length == 0 ? 0 : s.ecgV[s.ecgV.length - 1] - s.ecgMean;
            for (int j = 0; j < BodyModel.JOINTS; j++)
                virt.put(new JSONObject().put("node", BodyModel.NAME[j]).put("value", s.estimate.gain[j] * y).put("sd", s.estimate.sd[j] * Math.abs(y) / Math.max(1e-12, s.ecgRms)).put("confidence", round(s.estimate.confidence(j))));
            e.put("virtualSensors", virt).put("dipoleObservedFraction", round(s.estimate.observedFraction)).put("kclResidual", s.kcl)
                    .put("surfaceMeanConfidence", round(s.electricMeanConf)).put("khInteriorConsistencyError", Double.isNaN(s.khError) ? JSONObject.NULL : round(s.khError));
            JSONArray probes = new JSONArray();
            for (int p = 0; p < PROBES.length; p++) probes.put(new JSONObject().put("point", PROBE_NAME[p]).put("khIntegral", s.probe[p]).put("equivalentSource", s.probeDirect[p]));
            e.put("interiorProbesAtRPeak", probes);
            VcgPrior model = vcg;
            if (model != null) {
                JSONObject d = new JSONObject().put("source", model.source).put("beatsAveraged", beatCount).put("active", s.vcgLoop != null);
                if (model.validation != null) d.put("heldOutPatientValidation", model.validation);
                if (s.vcgLoop != null) d.put("frontalQrsAxisDeg", round(s.vcgLoop.axisDeg)).put("varianceExplainedAtQrsPeak", round(s.vcgLoop.explained));
                e.put("datasetPrior", d);
            }
            e.put("limits", "single-lead ECG observes one projection of the cardiac dipole; other components come from the prior and are shown as low confidence");
        }
        o.put("electrical", e);
        JSONObject b = new JSONObject().put("input", s.ppgSource.isEmpty() ? JSONObject.NULL : s.ppgSource).put("templateOnly", s.ppgTemplate).put("heartRateBpm", s.bpm);
        if (s.bloodConf != null) b.put("surfaceMeanConfidence", round(s.bloodMeanConf)).put("pulseWaveVelocity", round(s.pwv)).put("pwvLearnedSdRatio", round(personal.pwvSdRatio())).put("limits", "relative pulse amplitude/timing map, not absolute pressure or flow");
        o.put("circulation", b);
        o.put("personalLearning", personal.describe());
        synchronized (pinn) {
            o.put("pinn", new JSONObject().put("model", "MLP 3-24-24-1, loss = KCL virtual-sensor data + Laplace residual + insulated-skin Neumann residual, continual Adam")
                    .put("steps", pinn.steps).put("dataRms", round(pinn.dataRms)).put("pdeRms", round(pinn.pdeRms)).put("neumannRms", round(pinn.bcRms)).put("quality", round(pinn.quality()))
                    .put("fusedSurfaceConfidence", s.fusedConf == null ? JSONObject.NULL : round(meanExterior(s.fusedConf))));
        }
        o.put("pose", new JSONObject().put("activity", pose.activity).put("cadenceStepsPerSecond", round(pose.cadence))
                .put("leftForearmElevationDeg", Math.round(Math.toDegrees(pose.forearmElevation)))
                .put("confidence", new JSONObject().put("leftArm", round(pose.confidence[0])).put("rightArm", round(pose.confidence[1])).put("legs", round(pose.confidence[2])).put("torso", round(pose.confidence[3])))
                .put("seatedProbability", round(pose.sitting)).put("forearmHeadingRelDeg", Math.round(Math.toDegrees(pose.forearmHeadingRel)))
                .put("limits", "one wrist IMU: arm measured directly; torso and legs from gait phase, balance and pressure models"));
        return o;
    }

    private static double round(double v) { return Math.round(v * 1000) / 1000.0; }

    String headline(int layer) {
        Snapshot s = snapshot;
        int d = resolve(layer, s);
        String src = d == LAYER_ELECTRIC ? (layer == LAYER_ALL && s.fusedGain != null ? Txt.s(R.string.t_recons_8ce2e3) : "") + (s.vcgLoop != null ? Txt.s(R.string.t_recons_57fe18) : "") + "ECG " + shortName(s.ecgSource) : d == LAYER_BLOOD ? (s.ppgTemplate ? Txt.s(R.string.t_recons_f99b7e) : "PPG " + shortName(s.ppgSource)) : d == LAYER_PINN ? (s.pinnElectric != null ? Txt.s(R.string.t_recons_7c95ba) : "PINN") : Txt.s(R.string.t_native_19b6fc);
        return (s.demo ? Txt.s(R.string.t_recons_f59816) : "") + src;
    }

    private static String shortName(String s) { int i = s.lastIndexOf('/'); return (i >= 0 ? s.substring(i + 1) : s).toLowerCase(Locale.ROOT); }
}
