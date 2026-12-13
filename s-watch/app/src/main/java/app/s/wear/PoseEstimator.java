package app.s.wear;

/**
 * Whole-body pose from a single wrist IMU: regularised inverse kinematics with an anatomical/gait prior.
 *
 * Observed: gravity direction in the watch frame (forearm elevation + screen roll), step cadence and gait phase from
 * the acceleration magnitude. Not observed: heading (yaw) of the arm, torso lean, leg angles at rest. Those come from
 * the prior and get a low confidence value instead of being presented as measured.
 *
 *   θ^ = argmin_θ  (h(θ) − e)² / σ_e²  +  Σ_k (θ_k − θ0_k)² / σ_k²      (Gauss–Newton, 3 left-arm angles)
 */
final class PoseEstimator {
    static final int CONF_LEFT_ARM = 0, CONF_RIGHT_ARM = 1, CONF_LEGS = 2, CONF_TORSO = 3;

    private final double[] gravity = {0, 0, 9.81};
    private boolean hasGravity;
    private final double[] mag = new double[256];
    private final long[] magTime = new long[256];
    private int magCount, magHead;

    // results
    double shoulderFlex, shoulderAbd = .12, elbowFlex = .25, forearmElevation = -Math.PI / 2;
    double cadence; // steps per second (0 when not walking)
    double phaseOrigin; long phaseTime;
    String activity = "정지";
    final double[] confidence = {0, 0, .1, .1};
    boolean leftWrist = true;

    synchronized void accel(double x, double y, double z, long timeMs) {
        double a = .12;
        if (!hasGravity) { gravity[0] = x; gravity[1] = y; gravity[2] = z; hasGravity = true; }
        else { gravity[0] += a * (x - gravity[0]); gravity[1] += a * (y - gravity[1]); gravity[2] += a * (z - gravity[2]); }
        mag[magHead] = Math.sqrt(x * x + y * y + z * z); magTime[magHead] = timeMs;
        magHead = (magHead + 1) % mag.length; magCount = Math.min(mag.length, magCount + 1);
    }

    synchronized boolean observed() { return hasGravity; }

    /** Re-estimate pose (call a few times per second). */
    synchronized void update(long now) {
        if (!hasGravity) { confidence[0] = 0; confidence[1] = 0; confidence[2] = .1; confidence[3] = .1; return; }
        double g = Math.max(1e-6, Math.sqrt(gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2]));
        double upX = gravity[0] / g, upZ = gravity[2] / g;
        // Android: +x = towards 3 o'clock (the hand when worn on the left wrist). Elevation of elbow->hand axis:
        forearmElevation = Math.asin(Math.max(-1, Math.min(1, leftWrist ? upX : -upX)));
        boolean watchCheck = upZ > .6 && Math.abs(forearmElevation) < .6;
        double[] prior = watchCheck ? new double[]{.55, .25, 1.55} : new double[]{.05, .12, .25};
        double[] sigma = {.55, .35, .8};
        double se = .08;
        double[] t = prior.clone();
        for (int it = 0; it < 12; it++) {
            double r = elevation(t) - forearmElevation;
            double[] jac = new double[3];
            for (int k = 0; k < 3; k++) { double[] q = t.clone(); q[k] += 1e-4; jac[k] = (elevation(q) - elevation(t)) / 1e-4; }
            double[][] h = new double[3][3]; double[] grad = new double[3];
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) h[i][j] = jac[i] * jac[j] / (se * se) + (i == j ? 1 / (sigma[i] * sigma[i]) : 0);
                grad[i] = jac[i] * r / (se * se) + (t[i] - prior[i]) / (sigma[i] * sigma[i]);
            }
            double[] step = Lin.solve(h, grad);
            for (int i = 0; i < 3; i++) t[i] -= step[i];
            t[2] = Math.max(0, Math.min(2.6, t[2]));
            t[0] = Math.max(-1.0, Math.min(2.8, t[0]));
            t[1] = Math.max(0, Math.min(1.6, t[1]));
        }
        shoulderFlex = t[0]; shoulderAbd = t[1]; elbowFlex = t[2];
        double fit = Math.abs(elevation(t) - forearmElevation);
        confidence[CONF_LEFT_ARM] = Math.max(0, .75 - fit); // elevation observed; heading is prior
        detectGait(now);
        confidence[CONF_RIGHT_ARM] = cadence > 0 ? .3 : .12;
        confidence[CONF_LEGS] = cadence > 0 ? .35 : .12;
        confidence[CONF_TORSO] = .15;
    }

    /** Forearm elevation (radians above horizontal) for shoulder flexion, abduction, elbow flexion. */
    static double elevation(double[] t) {
        double[] f = {0, -1, 0};
        f = rotX(-t[2], f);             // elbow flexion in upper-arm frame
        f = rotZ(t[1], f);              // abduction
        f = rotX(-t[0], f);             // shoulder flexion (forward)
        return Math.asin(Math.max(-1, Math.min(1, f[1])));
    }

    private void detectGait(long now) {
        int n = magCount;
        if (n < 96) { cadence = 0; activity = "정지"; return; }
        double[] x = new double[n]; long t0 = magTime[(magHead - n + mag.length) % mag.length], t1 = magTime[(magHead - 1 + mag.length) % mag.length];
        for (int i = 0; i < n; i++) x[i] = mag[(magHead - n + i + mag.length) % mag.length];
        double fs = (n - 1) * 1000.0 / Math.max(1, t1 - t0);
        double mean = 0; for (double v : x) mean += v; mean /= n;
        double var = 0; for (double v : x) var += (v - mean) * (v - mean); var /= n;
        double sd = Math.sqrt(var);
        if (sd < .9 || fs < 8) { cadence = 0; activity = sd < .25 ? "정지" : "가벼운 움직임"; return; }
        int lo = (int) Math.max(2, fs / 3.4), hi = (int) Math.min(n / 2, fs / 1.2);
        double best = 0; int lag = 0;
        for (int l = lo; l <= hi; l++) {
            double s = 0; for (int i = l; i < n; i++) s += (x[i] - mean) * (x[i - l] - mean);
            s /= (n - l) * var;
            if (s > best) { best = s; lag = l; }
        }
        if (best < .35 || lag == 0) { cadence = 0; activity = "불규칙 움직임"; return; }
        cadence = fs / lag;
        activity = cadence > 2.5 && sd > 3.5 ? "달리기" : "걷기";
        // phase: last local maximum of the magnitude is a heel strike (step phase 0)
        int peak = n - 1; double pv = -1e9;
        for (int i = Math.max(0, n - lag); i < n; i++) if (x[i] > pv) { pv = x[i]; peak = i; }
        phaseTime = magTime[(magHead - n + peak + mag.length) % mag.length];
        phaseOrigin = 0;
    }

    /** Local joint rotations (3x3 row-major in 9 doubles) for every joint at time t. */
    synchronized double[][] rotations(long now) {
        double[][] r = new double[BodyModel.JOINTS][];
        for (int j = 0; j < r.length; j++) r[j] = identity();
        double stride = 0, gaitAmp = 0;
        if (cadence > 0) {
            stride = 2 * Math.PI * ((now - phaseTime) / 1000.0) * cadence / 2; // stride = two steps
            gaitAmp = activity.equals("달리기") ? .75 : .42;
        }
        double sway = Math.sin(now / 1900.0) * .015;
        r[BodyModel.SPINE] = mat(rotZm(sway));
        // left arm from IMU inverse kinematics
        r[BodyModel.L_SH] = mul(mat(rotXm(-shoulderFlex)), mat(rotZm(shoulderAbd)));
        r[BodyModel.L_EL] = mat(rotXm(-elbowFlex));
        // right arm: prior, swinging opposite to the right leg while walking
        double swing = cadence > 0 ? gaitAmp * .7 * Math.sin(stride) : 0;
        r[BodyModel.R_SH] = mul(mat(rotXm(-swing)), mat(rotZm(-.12)));
        r[BodyModel.R_EL] = mat(rotXm(-(.25 + (cadence > 0 ? .35 + .2 * Math.max(0, Math.sin(stride)) : 0))));
        // legs: gait prior
        double hipL = cadence > 0 ? gaitAmp * Math.sin(stride) : 0, hipR = cadence > 0 ? gaitAmp * Math.sin(stride + Math.PI) : 0;
        double kneeL = cadence > 0 ? gaitAmp * 1.3 * Math.max(0, Math.sin(stride - 1.2)) + .05 : .03;
        double kneeR = cadence > 0 ? gaitAmp * 1.3 * Math.max(0, Math.sin(stride + Math.PI - 1.2)) + .05 : .03;
        r[BodyModel.L_HIP] = mat(rotXm(-hipL)); r[BodyModel.R_HIP] = mat(rotXm(-hipR));
        r[BodyModel.L_KN] = mat(rotXm(kneeL)); r[BodyModel.R_KN] = mat(rotXm(kneeR));
        return r;
    }

    /** Global skinning matrices (column-major 4x4 for OpenGL) for each joint from local rotations. */
    static void skin(double[][] local, float[] out) {
        int n = BodyModel.JOINTS;
        double[][] g = new double[n][]; double[][] p = new double[n][];
        for (int j = 0; j < n; j++) {
            int par = BodyModel.PARENT[j];
            if (par < 0) { g[j] = local[j]; p[j] = BodyModel.REST[j].clone(); }
            else {
                g[j] = mul(g[par], local[j]);
                double[] off = BodyModel.sub3(BodyModel.REST[j], BodyModel.REST[par]);
                double[] ro = apply(g[par], off);
                p[j] = new double[]{p[par][0] + ro[0], p[par][1] + ro[1], p[par][2] + ro[2]};
            }
            // M = T(p) * R * T(-rest)
            double[] rr = apply(g[j], BodyModel.REST[j]);
            double tx = p[j][0] - rr[0], ty = p[j][1] - rr[1], tz = p[j][2] - rr[2];
            int o = j * 16;
            double[] m = g[j];
            out[o] = (float) m[0]; out[o + 1] = (float) m[3]; out[o + 2] = (float) m[6]; out[o + 3] = 0;
            out[o + 4] = (float) m[1]; out[o + 5] = (float) m[4]; out[o + 6] = (float) m[7]; out[o + 7] = 0;
            out[o + 8] = (float) m[2]; out[o + 9] = (float) m[5]; out[o + 10] = (float) m[8]; out[o + 11] = 0;
            out[o + 12] = (float) tx; out[o + 13] = (float) ty; out[o + 14] = (float) tz; out[o + 15] = 1;
        }
    }

    static double[] identity() { return new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1}; }
    static double[] mat(double[] m) { return m; }
    static double[] rotXm(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{1, 0, 0, 0, c, -s, 0, s, c}; }
    static double[] rotZm(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{c, -s, 0, s, c, 0, 0, 0, 1}; }
    static double[] rotX(double a, double[] v) { return apply(rotXm(a), v); }
    static double[] rotZ(double a, double[] v) { return apply(rotZm(a), v); }
    static double[] apply(double[] m, double[] v) { return new double[]{m[0] * v[0] + m[1] * v[1] + m[2] * v[2], m[3] * v[0] + m[4] * v[1] + m[5] * v[2], m[6] * v[0] + m[7] * v[1] + m[8] * v[2]}; }
    static double[] mul(double[] a, double[] b) {
        double[] c = new double[9];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) { double s = 0; for (int k = 0; k < 3; k++) s += a[i * 3 + k] * b[k * 3 + j]; c[i * 3 + j] = s; }
        return c;
    }
}
