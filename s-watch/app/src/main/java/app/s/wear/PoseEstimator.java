package app.s.wear;

/**
 * Whole-body pose from the wrist IMU: regularised inverse kinematics + mechanics + learned personal priors.
 *
 *  Left arm   : full forearm direction from gravity (+ game rotation vector when available) -> Gauss–Newton Tikhonov IK
 *               over shoulder flexion, abduction, humeral rotation and elbow flexion.
 *               θ^ = argmin ‖f(θ) − f_obs‖²/σ² + Σ (θ_k − θ0_k)²/σ_k²
 *  Torso      : static moment balance. The arm pose moves the centre of mass; the spine leans so the COM stays over the
 *               feet (Dempster segment masses). Breathing (learned rate) moves chest and shoulders.
 *  Head/neck  : gaze coupling. When the watch face is turned up towards the user the head flexes and turns to it.
 *  Legs/R-arm : gait from cadence/phase (acceleration autocorrelation), stride amplitude learned from gyroscope swing;
 *               standing/sitting from a self-supervised posture model.
 * Observed vs. prior is reported per body part in {@link #confidence}.
 */
final class PoseEstimator {
    static final int CONF_LEFT_ARM = 0, CONF_RIGHT_ARM = 1, CONF_LEGS = 2, CONF_TORSO = 3;
    // Dempster mass fractions per joint-owned segment (approx.)
    static final double[] MASS = new double[BodyModel.JOINTS];
    static {
        MASS[BodyModel.PELVIS] = .142; MASS[BodyModel.SPINE] = .139; MASS[BodyModel.CHEST] = .216; MASS[BodyModel.NECK] = .081;
        MASS[BodyModel.L_SH] = .028; MASS[BodyModel.R_SH] = .028; MASS[BodyModel.L_EL] = .016; MASS[BodyModel.R_EL] = .016;
        MASS[BodyModel.L_WR] = .006; MASS[BodyModel.R_WR] = .006; MASS[BodyModel.L_HIP] = .1; MASS[BodyModel.R_HIP] = .1;
        MASS[BodyModel.L_KN] = .0465; MASS[BodyModel.R_KN] = .0465; MASS[BodyModel.L_AN] = .0145; MASS[BodyModel.R_AN] = .0145;
    }

    PersonalModel personal = new PersonalModel();

    private final double[] gravity = {0, 0, 9.81};
    private boolean hasGravity, hasRotation;
    private final double[] quat = {0, 0, 0, 1};
    private long rotationTime;
    private final double[] mag = new double[384];
    private final long[] magTime = new long[384];
    private int magCount, magHead;
    private final double[] gyroMag = new double[384];
    private int gyroCount, gyroHead;
    private long lastStepTime, startTime, lastLabel;

    // results
    double shoulderFlex, shoulderAbd = .12, humeralRot, elbowFlex = .25, forearmElevation = -Math.PI / 2, forearmHeadingRel;
    double cadence, activitySd;
    long phaseTime;
    double sitting; // P(seated), smoothed
    double watchCheck;
    String activity = "정지";
    final double[] confidence = {0, 0, .1, .1};
    boolean leftWrist = true;

    synchronized void accel(double x, double y, double z, long timeMs) {
        if (startTime == 0) startTime = timeMs;
        double a = .12;
        if (!hasGravity) { gravity[0] = x; gravity[1] = y; gravity[2] = z; hasGravity = true; }
        else { gravity[0] += a * (x - gravity[0]); gravity[1] += a * (y - gravity[1]); gravity[2] += a * (z - gravity[2]); }
        mag[magHead] = Math.sqrt(x * x + y * y + z * z); magTime[magHead] = timeMs;
        magHead = (magHead + 1) % mag.length; magCount = Math.min(mag.length, magCount + 1);
    }

    synchronized void gyro(double x, double y, double z, long timeMs) {
        gyroMag[gyroHead] = Math.sqrt(x * x + y * y + z * z);
        gyroHead = (gyroHead + 1) % gyroMag.length; gyroCount = Math.min(gyroMag.length, gyroCount + 1);
    }

    /** Game rotation vector (x, y, z[, w]) — orientation without magnetometer; heading is relative but consistent. */
    synchronized void rotation(double x, double y, double z, double w, long timeMs) {
        if (Double.isNaN(w)) w = Math.sqrt(Math.max(0, 1 - x * x - y * y - z * z));
        quat[0] = x; quat[1] = y; quat[2] = z; quat[3] = w; hasRotation = true; rotationTime = timeMs;
    }

    synchronized boolean observed() { return hasGravity; }

    /** Forearm (elbow->hand) direction in the world frame (x, y horizontal, z up) from the rotation vector. */
    private double[] forearmWorld() {
        double x = quat[0], y = quat[1], z = quat[2], w = quat[3];
        double s = leftWrist ? 1 : -1; // device +x points to the hand on the left wrist
        return new double[]{s * (1 - 2 * (y * y + z * z)), s * (2 * (x * y + z * w)), s * (2 * (x * z - y * w))};
    }

    synchronized void update(long now) {
        if (!hasGravity) { confidence[0] = 0; confidence[1] = 0; confidence[2] = .1; confidence[3] = .1; return; }
        double g = Math.max(1e-6, Math.sqrt(gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2]));
        double upX = gravity[0] / g, upZ = gravity[2] / g;
        boolean rot = hasRotation && now - rotationTime < 2000;
        double[] target = null;
        if (rot) {
            double[] f = forearmWorld();
            forearmElevation = Math.asin(Math.max(-1, Math.min(1, f[2])));
            double heading = Math.atan2(f[1], f[0]);
            if (Math.abs(forearmElevation) < .6) personal.heading(heading, Math.cos(forearmElevation));
            double rel = heading - personal.torsoHeading();
            forearmHeadingRel = Math.atan2(Math.sin(rel), Math.cos(rel));
            double ce = Math.cos(forearmElevation);
            // body frame: x = subject left, y = up, z = forward; heading measured counter-clockwise from forward
            target = new double[]{ce * Math.sin(forearmHeadingRel), Math.sin(forearmElevation), ce * Math.cos(forearmHeadingRel)};
        } else {
            forearmElevation = Math.asin(Math.max(-1, Math.min(1, leftWrist ? upX : -upX)));
        }
        double check = upZ > .6 && Math.abs(forearmElevation) < .7 ? 1 : 0;
        watchCheck += .25 * (check - watchCheck);
        double[] prior = check > 0 ? new double[]{.55, .25, .9, 1.55} : new double[]{.05, .12, 0, .25};
        double[] sigma = {.6, .35, .8, .8};
        double headingWeight = rot ? personal.headingConfidence() : 0;
        double[] t = prior.clone();
        for (int it = 0; it < 15; it++) {
            double[] r = residual(t, target, headingWeight);
            int m = r.length;
            double[][] jac = new double[m][4];
            for (int k = 0; k < 4; k++) { double[] q = t.clone(); q[k] += 1e-4; double[] rq = residual(q, target, headingWeight); for (int i = 0; i < m; i++) jac[i][k] = (rq[i] - r[i]) / 1e-4; }
            double se2 = .08 * .08;
            double[][] h = new double[4][4]; double[] grad = new double[4];
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) { double s = 0; for (int k = 0; k < m; k++) s += jac[k][i] * jac[k][j]; h[i][j] = s / se2 + (i == j ? 1 / (sigma[i] * sigma[i]) : 0); }
                double s = 0; for (int k = 0; k < m; k++) s += jac[k][i] * r[k];
                grad[i] = s / se2 + (t[i] - prior[i]) / (sigma[i] * sigma[i]);
            }
            double[] step = Lin.solve(h, grad);
            for (int i = 0; i < 4; i++) t[i] -= step[i];
            t[0] = clamp(t[0], -1.0, 2.9); t[1] = clamp(t[1], 0, 1.7); t[2] = clamp(t[2], -1.2, 1.4); t[3] = clamp(t[3], 0, 2.6);
        }
        shoulderFlex = t[0]; shoulderAbd = t[1]; humeralRot = t[2]; elbowFlex = t[3];
        double fit = Math.abs(Math.asin(clamp(direction(t)[1], -1, 1)) - forearmElevation);
        confidence[CONF_LEFT_ARM] = Math.max(0, (rot ? .55 + .3 * headingWeight : .55) - fit);
        detectGait(now);
        posture(now);
        double gaitConf = personal.gaitConfidence();
        confidence[CONF_RIGHT_ARM] = cadence > 0 ? .25 + .35 * gaitConf : .12;
        confidence[CONF_LEGS] = cadence > 0 ? .3 + .4 * gaitConf : .1 + .3 * Math.abs(sitting - .5) * 2 * Math.min(1, personal.postureLabels / 200.0);
        confidence[CONF_TORSO] = .2 + .2 * Math.min(1, personal.respUpdates / 30.0);
    }

    private double[] residual(double[] t, double[] target, double headingWeight) {
        double[] f = direction(t);
        if (target == null) return new double[]{Math.asin(clamp(f[1], -1, 1)) - forearmElevation};
        double w = Math.max(.15, headingWeight);
        return new double[]{(f[0] - target[0]) * w, f[1] - target[1], (f[2] - target[2]) * w};
    }

    /** Forearm direction in the body frame for (flexion, abduction, humeral rotation, elbow flexion). */
    static double[] direction(double[] t) {
        double[] f = {0, -1, 0};
        f = apply(rotXm(-t[3]), f);
        f = apply(rotYm(t[2]), f);
        f = apply(rotZm(t[1]), f);
        f = apply(rotXm(-t[0]), f);
        return f;
    }

    static double elevation(double[] t) {
        double[] full = t.length == 4 ? t : new double[]{t[0], t[1], 0, t[2]};
        return Math.asin(clamp(direction(full)[1], -1, 1));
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
        activitySd = sd;
        if (sd < .6 || fs < 8) { cadence = 0; activity = sd < .2 ? "정지" : "가벼운 움직임"; return; }
        int lo = (int) Math.max(2, fs / 3.4), hi = (int) Math.min(n / 2, fs / 1.1);
        double best = 0; int lag = 0;
        for (int l = lo; l <= hi; l++) {
            double s = 0; for (int i = l; i < n; i++) s += (x[i] - mean) * (x[i - l] - mean);
            s /= (n - l) * var;
            if (s > best) { best = s; lag = l; }
        }
        if (best < .3 || lag == 0) { cadence = 0; activity = "불규칙 움직임"; return; }
        cadence = fs / lag;
        activity = cadence > 2.5 && sd > 3.5 ? "달리기" : "걷기";
        lastStepTime = now;
        int peak = n - 1; double pv = -1e9;
        for (int i = Math.max(0, n - lag); i < n; i++) if (x[i] > pv) { pv = x[i]; peak = i; }
        phaseTime = magTime[(magHead - n + peak + mag.length) % mag.length];
        // arm swing amplitude from gyro: A ≈ ω_peak / (2π f_stride)
        if (gyroCount > 32) {
            double wmax = 0; int k = Math.min(gyroCount, lag * 2 + 2);
            for (int i = 0; i < k; i++) wmax = Math.max(wmax, gyroMag[(gyroHead - 1 - i + gyroMag.length) % gyroMag.length]);
            personal.stride(wmax / (2 * Math.PI * cadence / 2));
        }
    }

    private void posture(long now) {
        double minutesStill = lastStepTime == 0 ? (now - startTime) / 60000.0 : (now - lastStepTime) / 60000.0;
        double[] f = PersonalModel.postureFeatures(forearmElevation, activitySd, minutesStill);
        if (now - lastLabel > 5000) {
            if (cadence > 0 || (lastStepTime > 0 && now - lastStepTime < 8000)) { personal.postureLabel(f, 0); lastLabel = now; }
            else if (minutesStill > 6 && activitySd < .3) { personal.postureLabel(f, 1); lastLabel = now; }
        }
        double p = cadence > 0 ? 0 : personal.sittingProbability(f);
        sitting += .1 * (p - sitting);
    }

    /** Local joint rotations (3x3 row-major) for every joint at time t. */
    synchronized double[][] rotations(long now) {
        double[][] r = new double[BodyModel.JOINTS][];
        for (int j = 0; j < r.length; j++) r[j] = identity();
        double stride = 0, gaitAmp = 0;
        if (cadence > 0) {
            stride = 2 * Math.PI * ((now - phaseTime) / 1000.0) * cadence / 2;
            gaitAmp = personal.legAmplitude() * (activity.equals("달리기") ? 1.6 : 1);
        }
        double breath = Math.sin(2 * Math.PI * (now / 60000.0) * personal.respRate);
        // left arm (IMU inverse kinematics)
        r[BodyModel.L_SH] = mul(mul(rotXm(-shoulderFlex), rotZm(shoulderAbd + .015 * breath)), rotYm(humeralRot));
        r[BodyModel.L_EL] = rotXm(-elbowFlex);
        // right arm: gait swing (learned amplitude), relaxed otherwise
        double swing = cadence > 0 ? personal.armSwing * Math.sin(stride) : .03 * Math.sin(now / 2300.0);
        r[BodyModel.R_SH] = mul(rotXm(-swing), rotZm(-.12 - .015 * breath));
        r[BodyModel.R_EL] = rotXm(-(.25 + (cadence > 0 ? .3 + .2 * Math.max(0, Math.sin(stride)) : .5 * sitting)));
        // legs: gait or posture
        double hipL, hipR, kneeL, kneeR;
        if (cadence > 0) {
            hipL = gaitAmp * Math.sin(stride); hipR = gaitAmp * Math.sin(stride + Math.PI);
            kneeL = gaitAmp * 1.3 * Math.max(0, Math.sin(stride - 1.2)) + .05;
            kneeR = gaitAmp * 1.3 * Math.max(0, Math.sin(stride + Math.PI - 1.2)) + .05;
        } else {
            hipL = hipR = 1.5 * sitting; kneeL = kneeR = .03 + 1.5 * sitting;
        }
        r[BodyModel.L_HIP] = rotXm(-hipL); r[BodyModel.R_HIP] = rotXm(-hipR);
        r[BodyModel.L_KN] = rotXm(kneeL); r[BodyModel.R_KN] = rotXm(kneeR);
        // ankles keep the feet flat-ish
        r[BodyModel.L_AN] = rotXm(-(kneeL - hipL) * .3); r[BodyModel.R_AN] = rotXm(-(kneeR - hipR) * .3);
        // torso: moment balance of the centre of mass over the feet + breathing + gait counter-rotation
        double[] com = centreOfMass(r, rootOffset());
        double h = .45;
        double leanSide = .7 * com[0] / h, leanFwd = -.7 * (com[2] - .01) / h * (sitting > .5 ? .2 : 1); // counter-moment: lean away from the shifted mass
        double twist = cadence > 0 ? -.12 * Math.sin(stride) : 0;
        r[BodyModel.SPINE] = mul(mul(rotZm(leanSide + .01 * Math.sin(now / 1900.0)), rotXm(leanFwd - .01 * breath)), rotYm(twist));
        r[BodyModel.CHEST] = rotXm(-.012 * breath);
        // head: look at the watch when it is turned up
        double look = watchCheck;
        r[BodyModel.NECK] = mul(rotXm(.38 * look), rotYm(.32 * look - twist * .6));
        return r;
    }

    synchronized double rootOffset() { return -.44 * sitting; }

    /** Centre of mass (world) for the given local rotations. */
    static double[] centreOfMass(double[][] local, double rootY) {
        double[][] pos = positions(local, rootY);
        double[] c = new double[3]; double m = 0;
        for (int j = 0; j < BodyModel.JOINTS; j++) {
            if (MASS[j] == 0) continue;
            int child = -1;
            for (int k = 0; k < BodyModel.JOINTS; k++) if (BodyModel.PARENT[k] == j && k != BodyModel.HEART) { child = k; break; }
            double[] a = pos[j], b = child < 0 ? pos[j] : pos[child];
            for (int d = 0; d < 3; d++) c[d] += MASS[j] * .5 * (a[d] + b[d]);
            m += MASS[j];
        }
        for (int d = 0; d < 3; d++) c[d] /= m;
        return c;
    }

    static double[][] positions(double[][] local, double rootY) {
        int n = BodyModel.JOINTS;
        double[][] g = new double[n][], p = new double[n][];
        for (int j = 0; j < n; j++) {
            int par = BodyModel.PARENT[j];
            if (par < 0) { g[j] = local[j]; p[j] = new double[]{BodyModel.REST[j][0], BodyModel.REST[j][1] + rootY, BodyModel.REST[j][2]}; }
            else {
                g[j] = mul(g[par], local[j]);
                double[] ro = apply(g[par], BodyModel.sub3(BodyModel.REST[j], BodyModel.REST[par]));
                p[j] = new double[]{p[par][0] + ro[0], p[par][1] + ro[1], p[par][2] + ro[2]};
            }
        }
        return p;
    }

    static void skin(double[][] local, float[] out) { skin(local, 0, out); }

    /** Global skinning matrices (column-major 4x4 for OpenGL) for each joint from local rotations. */
    static void skin(double[][] local, double rootY, float[] out) {
        int n = BodyModel.JOINTS;
        double[][] g = new double[n][]; double[][] p = new double[n][];
        for (int j = 0; j < n; j++) {
            int par = BodyModel.PARENT[j];
            if (par < 0) { g[j] = local[j]; p[j] = new double[]{BodyModel.REST[j][0], BodyModel.REST[j][1] + rootY, BodyModel.REST[j][2]}; }
            else {
                g[j] = mul(g[par], local[j]);
                double[] ro = apply(g[par], BodyModel.sub3(BodyModel.REST[j], BodyModel.REST[par]));
                p[j] = new double[]{p[par][0] + ro[0], p[par][1] + ro[1], p[par][2] + ro[2]};
            }
            double[] rr = apply(g[j], BodyModel.REST[j]);
            double tx = p[j][0] - rr[0], ty = p[j][1] - rr[1], tz = p[j][2] - rr[2];
            int o = j * 16; double[] m = g[j];
            out[o] = (float) m[0]; out[o + 1] = (float) m[3]; out[o + 2] = (float) m[6]; out[o + 3] = 0;
            out[o + 4] = (float) m[1]; out[o + 5] = (float) m[4]; out[o + 6] = (float) m[7]; out[o + 7] = 0;
            out[o + 8] = (float) m[2]; out[o + 9] = (float) m[5]; out[o + 10] = (float) m[8]; out[o + 11] = 0;
            out[o + 12] = (float) tx; out[o + 13] = (float) ty; out[o + 14] = (float) tz; out[o + 15] = 1;
        }
    }

    static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
    static double[] identity() { return new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1}; }
    static double[] mat(double[] m) { return m; }
    static double[] rotXm(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{1, 0, 0, 0, c, -s, 0, s, c}; }
    static double[] rotYm(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{c, 0, s, 0, 1, 0, -s, 0, c}; }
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
