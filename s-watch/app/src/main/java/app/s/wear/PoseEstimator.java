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
 *  Research-based refinements (see README "자세 추정 근거"):
 *   - wear orientation is learned instead of assumed (ArmPoser 2026: the 180° wear flips are the largest single error
 *     source for watch-only arm pose); the forearm axis sign comes from periods where the arm is known to hang.
 *   - one-euro filtering of the IK angles (adaptive cutoff: steady when still, responsive when fast) instead of a fixed
 *     low-pass; MobilePoser/PIP reduce jitter with an explicit smoothness term for the same reason.
 *   - gait phase is a phase-locked loop: it advances at the step cadence and is corrected by the measured arm swing
 *     (left arm forward = right leg forward), so legs move in step with the real arm instead of an accel peak guess.
 *   - barometer: climb rate separates stairs and lifts from flat walking/standing (one floor ≈ 3 m ≈ 0.36 hPa).
 *   - heart rate (exertion) only disambiguates walking vs running; it never moves a joint by itself.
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
    String activity = Txt.s(R.string.t_posees_1d441e);
    final double[] confidence = {0, 0, .1, .1};
    boolean leftWrist = true;
    /** +1 when the device +x axis points to the hand (default wear), -1 when the watch is worn flipped. Learned. */
    double wearSign = 1;
    private double wearEvidence;                 // running mean of the forearm-axis gravity component while the arm hangs
    private double heartBpm, restBpm = 0;        // exertion context
    private double pressureHpa = Double.NaN, altitude, climbRate; private long lastPressure;
    String climb = "";                            // "계단 오름", "계단 내림", "엘리베이터" or ""
    private double gaitPhase, flexMean, flexPrev, armPhaseLock; private boolean gaitPhaseInit;
    private final OneEuro[] euro = {new OneEuro(), new OneEuro(), new OneEuro(), new OneEuro()};

    // ---- whole-body kinematics from the wrist (vertical motion, turning, jumps) ----
    private final double[] gSlow = {0, 0, 9.81};
    private boolean gSlowInit;
    private long lastAccelTime;
    double vz, zWrist;                 // leaky double integral of vertical acceleration (m/s, m)
    private final double[] zHist = new double[160]; private final long[] zTime = new long[160]; private int zHead, zCount;
    double bodyYaw;                    // whole-body heading change (rad), from gyro projected on the vertical
    double airborne, landing;          // jump state: time in free fall (s) and landing impulse (decays)
    double crouch;                     // smoothed vertical body drop while still (0..1)
    String event = "";                 // last detected whole-body event
    long eventTime;
    private double armRate;            // gyro rate perpendicular to the vertical (arm motion), smoothed
    private double stillTime, movingTime, gRef = 9.81;
    private long lastArmUp = -1_000_000;   // last time the forearm was not hanging (arm moves also change wrist height)

    synchronized void accel(double x, double y, double z, long timeMs) {
        if (startTime == 0) startTime = timeMs;
        double dt = lastAccelTime == 0 ? 0 : clamp((timeMs - lastAccelTime) / 1000.0, 0, .1); lastAccelTime = timeMs;
        if (!gSlowInit) { gSlow[0] = x; gSlow[1] = y; gSlow[2] = z; gSlowInit = true; }
        double gm = Math.max(1e-6, Math.sqrt(gSlow[0] * gSlow[0] + gSlow[1] * gSlow[1] + gSlow[2] * gSlow[2]));
        double am = Math.sqrt(x * x + y * y + z * z);
        if (gSlowInit && dt > 0) { // follow orientation changes, but barely move while the body accelerates
            double k = 1 - Math.exp(-dt / (Math.abs(am - gRef) < .8 ? .5 : 8.0));
            if (Math.abs(am - gRef) < .15) gRef += .002 * (am - gRef); // calibrate |g| for this sensor while at rest
            gSlow[0] += k * (x - gSlow[0]); gSlow[1] += k * (y - gSlow[1]); gSlow[2] += k * (z - gSlow[2]);
        }
        if (dt > 0) {
            // vertical specific force along the slow "up" direction: a_up = a·ĝ − |g|  (works with or without a rotation vector)
            double aUp;
            if (hasRotation && timeMs - rotationTime < 500) {
                // exact: rotate the specific force into the gravity-aligned world frame, a_up = (R(q) a)_z − |g|
                double qx = quat[0], qy = quat[1], qz = quat[2], qw = quat[3];
                aUp = 2 * (qx * qz - qw * qy) * x + 2 * (qy * qz + qw * qx) * y + (1 - 2 * (qx * qx + qy * qy)) * z - gRef;
            } else aUp = (x * gSlow[0] + y * gSlow[1] + z * gSlow[2]) / gm - gRef; // fallback: slow gravity direction
            // zero-velocity update: when the wrist is at rest (|a| ≈ g, no rotation) the velocity is exactly 0
            if (Math.abs(am - gRef) < .3 && armRate < .4) stillTime += dt; else stillTime = 0;
            if (Math.abs(am - gRef) < .3 && armRate < .4) movingTime = 0; else movingTime += dt;
            vz = stillTime > .2 ? 0 : vz * Math.exp(-dt / 3.0) + aUp * dt;
            // the arm itself changes wrist height: re-zero the body height reference while the arm is up,
            // and forget it during long continuous motion (walking, fidgeting) where no posture change can be isolated
            boolean armUp = timeMs - lastArmUp < 1200;
            double tauZ = armUp ? .05 : movingTime > 2.5 ? .5 : 20.0;
            boolean ballistic = am < 3.5 || airborne > 0 || landing > .3 || am > 20; // jump: shown by its own model, not integrated
            if (ballistic) vz = 0;
            zWrist = zWrist * Math.exp(-dt / tauZ) + (armUp || ballistic ? 0 : vz * dt);
            zHist[zHead] = zWrist; zTime[zHead] = timeMs; zHead = (zHead + 1) % zHist.length; zCount = Math.min(zHist.length, zCount + 1);
            // free fall (|a| ≪ g) = feet off the ground
            if (am < 3.5) airborne += dt; else { if (airborne > .08) { landing = 1; event = Txt.s(R.string.t_posees_217f7f); eventTime = timeMs; } airborne = 0; }
            landing *= Math.exp(-dt / .35);
            verticalEvents(timeMs);
        }
        double a = .12;
        if (!hasGravity) { gravity[0] = x; gravity[1] = y; gravity[2] = z; hasGravity = true; }
        else { gravity[0] += a * (x - gravity[0]); gravity[1] += a * (y - gravity[1]); gravity[2] += a * (z - gravity[2]); }
        mag[magHead] = Math.sqrt(x * x + y * y + z * z); magTime[magHead] = timeMs;
        magHead = (magHead + 1) % mag.length; magCount = Math.min(mag.length, magCount + 1);
    }

    private long lastGyroTime;

    synchronized void gyro(double x, double y, double z, long timeMs) {
        double dt = lastGyroTime == 0 ? 0 : clamp((timeMs - lastGyroTime) / 1000.0, 0, .1); lastGyroTime = timeMs;
        double gm = Math.sqrt(gSlow[0] * gSlow[0] + gSlow[1] * gSlow[1] + gSlow[2] * gSlow[2]);
        if (dt > 0 && gm > 1) {
            // ω·ĝ is rotation about the world vertical. With the arm hanging still, the whole body is turning.
            double wUp = (x * gSlow[0] + y * gSlow[1] + z * gSlow[2]) / gm;
            double wAll = Math.sqrt(x * x + y * y + z * z), wPerp = Math.sqrt(Math.max(0, wAll * wAll - wUp * wUp));
            armRate += (1 - Math.exp(-dt / .3)) * (wPerp - armRate);
            double hanging = clamp((-forearmElevation - .8) / .5, 0, 1);       // 1 when the forearm points down
            double still = clamp(1.5 - armRate / 1.2, 0, 1);
            if (Math.abs(wUp) > .15) bodyYaw += wUp * dt * hanging * Math.max(still, cadence > 0 ? 1 : 0);
            bodyYaw *= Math.exp(-dt / 25.0);                                   // slowly turn back to face the viewer
            bodyYaw = Math.atan2(Math.sin(bodyYaw), Math.cos(bodyYaw));
        }
        gyroMag[gyroHead] = Math.sqrt(x * x + y * y + z * z);
        gyroHead = (gyroHead + 1) % gyroMag.length; gyroCount = Math.min(gyroMag.length, gyroCount + 1);
    }

    /** Game rotation vector (x, y, z[, w]) — orientation without magnetometer; heading is relative but consistent. */
    synchronized void rotation(double x, double y, double z, double w, long timeMs) {
        if (Double.isNaN(w)) w = Math.sqrt(Math.max(0, 1 - x * x - y * y - z * z));
        quat[0] = x; quat[1] = y; quat[2] = z; quat[3] = w; hasRotation = true; rotationTime = timeMs;
    }

    /** Heart rate (bpm). Resting level is the slow lower envelope. */
    synchronized void heart(double bpm) {
        if (!(bpm > 25 && bpm < 230)) return;
        heartBpm = bpm;
        restBpm = restBpm == 0 ? bpm : bpm < restBpm ? restBpm + .2 * (bpm - restBpm) : restBpm + .002 * (bpm - restBpm);
    }

    /** Exertion above rest (bpm), 0 when unknown. */
    synchronized double exertion() { return heartBpm > 0 && restBpm > 0 ? Math.max(0, heartBpm - restBpm) : 0; }

    /**
     * Barometric pressure (hPa). Altitude h = 44330 (1 − (p/1013.25)^0.1903); the climb rate is a smoothed derivative.
     * Stairs: walking cadence + |climb| > 0.12 m/s. Lift: no steps + |climb| > 0.5 m/s.
     */
    synchronized void pressure(double hPa, long timeMs) {
        if (!(hPa > 300 && hPa < 1100)) return;
        double h = 44330 * (1 - Math.pow(hPa / 1013.25, .1903));
        if (Double.isNaN(pressureHpa)) { pressureHpa = hPa; altitude = h; lastPressure = timeMs; return; }
        double dt = clamp((timeMs - lastPressure) / 1000.0, 0, 5); lastPressure = timeMs; pressureHpa = hPa;
        if (dt <= 0) return;
        double prev = altitude;
        altitude += (1 - Math.exp(-dt / 1.5)) * (h - altitude);          // barometer noise is ~0.1 m, smooth it first
        climbRate += (1 - Math.exp(-dt / 3.0)) * ((altitude - prev) / dt - climbRate);
        climb = cadence > 0 && Math.abs(climbRate) > .12 ? (climbRate > 0 ? Txt.s(R.string.t_posees_14f7df) : Txt.s(R.string.t_posees_2865c0))
                : cadence <= 0 && Math.abs(climbRate) > .5 ? Txt.s(R.string.t_posees_b123f6) : "";
    }

    synchronized double climbRate() { return climbRate; }

    synchronized boolean observed() { return hasGravity; }

    /**
     * Sit-down / stand-up / crouch from the wrist height change over ≤2 s while the forearm hangs:
     * Δz = z(t) − z(t−τ). Δz < −0.22 m → body lowered, Δz > +0.22 m → body raised. Detected events also
     * self-label the posture model, so the learned classifier improves from physics.
     */
    private void verticalEvents(long now) {
        if (zCount < 20 || now - eventTime < 1500 || cadence > 0 || now - lastArmUp < 1800 || stillTime < .3) return; // decide only once at rest again
        double hanging = clamp((-forearmElevation - .7) / .5, 0, 1);
        if (hanging < .5 || armRate > 2.5) return;
        double zMax = -1e9, zMin = 1e9;
        for (int i = 0; i < zCount; i++) {
            int k = (zHead - 1 - i + zHist.length) % zHist.length;
            if (now - zTime[k] > 2000 || zTime[k] < lastArmUp + 1200) break; // only samples taken with the arm already hanging
            zMax = Math.max(zMax, zHist[k]); zMin = Math.min(zMin, zHist[k]);
        }
        if (zMax < -1e8) return;
        double dz = zWrist - zMax, du = zWrist - zMin;
        double minutesStill = (now - startTime) / 60000.0;
        if (dz < -.22) {
            event = Txt.s(R.string.t_posees_bb48f0); eventTime = now; sitting = Math.max(sitting, .9);
            personal.postureLabel(PersonalModel.postureFeatures(forearmElevation, activitySd, minutesStill), 1); lastLabel = now;
        } else if (du > .22) {
            event = Txt.s(R.string.t_posees_8be0ca); eventTime = now; sitting = Math.min(sitting, .1);
            personal.postureLabel(PersonalModel.postureFeatures(forearmElevation, activitySd, minutesStill), 0); lastLabel = now;
        }
    }

    /** Forearm (elbow->hand) direction in the world frame (x, y horizontal, z up) from the rotation vector. */
    private double[] forearmWorld() {
        double x = quat[0], y = quat[1], z = quat[2], w = quat[3];
        double s = (leftWrist ? 1 : -1) * wearSign; // device +x points to the hand on the left wrist (unless worn flipped)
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
            forearmElevation = Math.asin(Math.max(-1, Math.min(1, (leftWrist ? upX : -upX) * wearSign)));
        }
        learnWear(upX, now);
        if (forearmElevation > -.9) lastArmUp = now;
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
        confidence[CONF_LEGS] = cadence > 0 ? .3 + .3 * gaitConf + .15 * armPhaseLock : .1 + .3 * Math.abs(sitting - .5) * 2 * Math.min(1, personal.postureLabels / 200.0);
        confidence[CONF_TORSO] = .2 + .2 * Math.min(1, personal.respUpdates / 30.0);
    }

    /**
     * Wear orientation: while walking the arm hangs, so the forearm axis must point down (elevation ≈ −90°).
     * The sign of the accelerometer's forearm-axis gravity component therefore tells how the watch is worn.
     * Evidence accumulates only during gait and flips the sign with hysteresis (|mean| > 0.55).
     */
    private void learnWear(double upX, long now) {
        if (cadence <= 0) return;
        double axis = (leftWrist ? upX : -upX) * wearSign;      // ≈ −1 when the current wear guess is right
        wearEvidence += .01 * (axis - wearEvidence);
        if (wearEvidence > .55) { wearSign = -wearSign; wearEvidence = -wearEvidence; } // consistently "arm up" while walking ⇒ flipped
    }

    /** One-euro filter (Casiez et al. 2012): cutoff rises with speed, so slow drift is smoothed and fast moves stay sharp. */
    static final class OneEuro {
        double minCut = 1.2, beta = .6, dCut = 1.0; double x, dx; boolean init;
        double filter(double v, double dt) {
            if (!init || dt <= 0) { x = v; dx = 0; init = true; return v; }
            double ad = alpha(dCut, dt); dx += ad * ((v - x) / dt - dx);
            double a = alpha(minCut + beta * Math.abs(dx), dt); x += a * (v - x); return x;
        }
        static double alpha(double cut, double dt) { double tau = 1 / (2 * Math.PI * cut); return 1 / (1 + tau / dt); }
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
        // only the last 3.5 s: walking is recognised within a few steps instead of after the whole buffer
        long newest = magTime[(magHead - 1 + mag.length) % mag.length];
        while (n > 64 && newest - magTime[(magHead - n + mag.length) % mag.length] > 3500) n--;
        if (n < 64) { cadence = 0; activity = Txt.s(R.string.t_posees_1d441e); return; }
        double[] x = new double[n]; long t0 = magTime[(magHead - n + mag.length) % mag.length], t1 = magTime[(magHead - 1 + mag.length) % mag.length];
        for (int i = 0; i < n; i++) x[i] = mag[(magHead - n + i + mag.length) % mag.length];
        double fs = (n - 1) * 1000.0 / Math.max(1, t1 - t0);
        double mean = 0; for (double v : x) mean += v; mean /= n;
        double var = 0; for (double v : x) var += (v - mean) * (v - mean); var /= n;
        double sd = Math.sqrt(var);
        activitySd = sd;
        if (sd < .6 || fs < 8) { cadence = 0; activity = sd < .2 ? Txt.s(R.string.t_posees_1d441e) : Txt.s(R.string.t_posees_8e32bb); return; }
        int lo = (int) Math.max(2, fs / 3.4), hi = (int) Math.min(n / 2, fs / 1.1);
        double best = 0; int lag = 0;
        for (int l = lo; l <= hi; l++) {
            double s = 0; for (int i = l; i < n; i++) s += (x[i] - mean) * (x[i - l] - mean);
            s /= (n - l) * var;
            if (s > best) { best = s; lag = l; }
        }
        if (best < .3 || lag == 0) { cadence = 0; activity = Txt.s(R.string.t_posees_49a33a); return; }
        cadence = fs / lag;
        double ex = exertion();
        activity = cadence > 2.5 && (sd > 3.5 || (sd > 2.2 && ex > 40)) ? Txt.s(R.string.t_posees_e19c03) : Txt.s(R.string.t_posees_365c8d);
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
        if (now - eventTime < 20000 && (event.equals(Txt.s(R.string.t_posees_bb48f0)) || event.equals(Txt.s(R.string.t_posees_8be0ca)))) p = event.equals(Txt.s(R.string.t_posees_bb48f0)) ? .95 : .05; // physics event wins for a while
        sitting += .1 * (p - sitting);
    }

    // ---- whole-body motion state (smoothed IK, secondary dynamics) ----
    private long lastRot, lastPoseUpdate;
    private final double[] sm = {.05, .12, 0, .25};
    private double smHeadingX, smTwist, smLook, attention, seat, smCrouch, rootBob;
    private double smBend, smUp, energy, ecgEmg, ecgWander; private long ecgCueTime;

    /**
     * Whole-body cues read back out of the single wrist ECG lead: surface EMG (high-frequency power relative to the QRS)
     * and electrode-motion baseline wander. Both rise with muscle effort and body movement anywhere on the conductor.
     */
    synchronized void ecgCue(double emgRel, double wanderRel, long now) { ecgEmg = emgRel; ecgWander = wanderRel; ecgCueTime = now; }
    private double rArmX, rArmXv, rArmZ = .12, rArmZv; // right-arm pendulum (sagittal, lateral) driven by the torso

    /** Recent wrist angular speed (rad/s), used as "attention" on the arm. */
    private double gyroRecent() {
        int k = Math.min(gyroCount, 12); if (k == 0) return 0;
        double s = 0; for (int i = 0; i < k; i++) s += gyroMag[(gyroHead - 1 - i + gyroMag.length) % gyroMag.length];
        return s / k;
    }

    /**
     * Local joint rotations (3x3 row-major) for every joint at time t (call every frame).
     *  measured : left arm (IMU inverse kinematics, refreshed here at up to 20 Hz and smoothed)
     *  coupled  : torso twist and lean that follow the measured arm (reach synergy + COM moment balance), head attention
     *             towards the hand, right arm as a damped pendulum driven by the torso, legs shifting weight under the COM
     *  prior    : breathing at the learned rate, postural sway, idle weight shifts and glances (clearly not measured)
     */
    synchronized double[][] rotations(long now) {
        if (hasGravity && now - lastPoseUpdate > 50) { lastPoseUpdate = now; update(now); }
        boolean first = lastRot == 0;
        double dt = first ? 0 : clamp((now - lastRot) / 1000.0, 0, .1);
        if (now > lastRot) lastRot = now;
        double a = 1 - Math.exp(-dt / .12);
        double[] tgt = {shoulderFlex, shoulderAbd, humeralRot, elbowFlex};
        for (int k = 0; k < 4; k++) sm[k] = euro[k].filter(tgt[k], first ? 0 : dt);
        double tsec = now / 1000.0;
        // shown posture: hysteresis so an undecided classifier (P≈0.5) never renders a half squat
        boolean sitNow = cadence <= 0 && (sitting > .7 || (seat > .5 && sitting > .45));
        seat = first ? (sitNow ? 1 : 0) : seat + (1 - Math.exp(-dt / .6)) * ((sitNow ? 1 : 0) - seat);
        double hang = clamp((-forearmElevation - .7) / .5, 0, 1);
        rootBob = cadence > 0 ? (activity.equals(Txt.s(R.string.t_posees_e19c03)) ? .05 : .025) * Math.abs(Math.sin(Math.PI * cadence * (now - phaseTime) / 1000.0)) : 0;
        double crouchT = cadence > 0 || seat > .5 || now - lastArmUp < 2500 || movingTime > 1.6 ? 0 : clamp(-zWrist / .45, 0, 1) * hang;
        smCrouch = first ? crouchT : smCrouch + (1 - Math.exp(-dt / .15)) * (crouchT - smCrouch);
        double[][] r = new double[BodyModel.JOINTS][];
        for (int j = 0; j < r.length; j++) r[j] = identity();
        double stride = 0, gaitAmp = 0;
        if (cadence > 0) {
            double accelPhase = 2 * Math.PI * ((now - phaseTime) / 1000.0) * cadence / 2;
            double w = Math.PI * cadence;                                   // stride angular frequency (rad/s)
            if (!gaitPhaseInit) { gaitPhase = accelPhase; gaitPhaseInit = true; flexMean = sm[0]; flexPrev = sm[0]; }
            gaitPhase += w * dt;
            // measured arm-swing phase: f = A sin θ, ḟ = Aω cos θ  ⇒ θ = atan2(f·ω, ḟ). Left arm forward ⇔ right leg forward.
            flexMean += (1 - Math.exp(-dt / 2.0)) * (sm[0] - flexMean);
            double f = sm[0] - flexMean, df = dt > 0 ? (sm[0] - flexPrev) / dt : 0;
            boolean swinging = Math.abs(f) + Math.abs(df) / Math.max(1, w) > .06 && hasRotation && now - rotationTime < 500;
            double target = swinging ? Math.atan2(f * w, df) - Math.PI : accelPhase;
            double err = Math.atan2(Math.sin(target - gaitPhase), Math.cos(target - gaitPhase));
            gaitPhase += (1 - Math.exp(-dt / (swinging ? .35 : 1.5))) * err;
            armPhaseLock += (1 - Math.exp(-dt / 2.0)) * ((swinging && Math.abs(err) < .6 ? 1 : 0) - armPhaseLock);
            stride = gaitPhase;
            gaitAmp = personal.legAmplitude() * (activity.equals(Txt.s(R.string.t_posees_e19c03)) ? 1.6 : 1);
        } else { gaitPhaseInit = false; armPhaseLock *= .98; }
        flexPrev = sm[0];
        double stairs = climb.startsWith(Txt.s(R.string.t_posees_5fe512)) ? 1 : 0;
        double breath = Math.sin(2 * Math.PI * (now / 60000.0) * personal.respRate);
        // ---------- measured: left arm ----------
        r[BodyModel.L_SH] = mul(mul(rotXm(-sm[0]), rotZm(sm[1] + .02 * breath)), rotYm(sm[2]));
        r[BodyModel.L_EL] = rotXm(-sm[3]);
        double[] hand = direction(sm); // forearm direction in the body frame (x left, y up, z forward)
        // ---------- coupled: torso follows the arm ----------
        double reach = clamp(Math.hypot(hand[0], hand[2]), 0, 1) * clamp(sm[0] / 1.2 + sm[1] / 1.4, 0, 1);
        double twistTarget = clamp((cadence > 0 ? -.12 * Math.sin(stride) : 0) + .9 * hand[0] * reach, -.8, .8); // rotate towards a sideways reach
        double headingTarget = hand[0] * reach;
        double ka = first ? 1 : 1 - Math.exp(-dt / .25);
        double prevTwist = smTwist;
        smTwist += ka * (twistTarget - smTwist); smHeadingX += ka * (headingTarget - smHeadingX);
        double twistAcc = dt > 0 ? (smTwist - prevTwist) / dt : 0;
        attention += (first ? 1 : 1 - Math.exp(-dt / .6)) * (clamp(gyroRecent() / 1.5, 0, 1) - attention);
        smLook += ka * (watchCheck - smLook);
        // idle priors: weight shift every ~10 s, postural sway ~0.2 Hz
        double shift = Math.sin(2 * Math.PI * tsec / 9.7) + .35 * Math.sin(2 * Math.PI * tsec / 4.3 + 1.3);
        double stand = (1 - seat) * (cadence > 0 ? 0 : 1);
        double sway = .022 * Math.sin(2 * Math.PI * .21 * tsec) * stand;
        // reach synergies (trunk carries ~30 % of a reach): hip hinge when the arm reaches forward-down, extension when it reaches up
        double kb = first ? 1 : 1 - Math.exp(-dt / .3);
        smBend += kb * (stand * clamp((sm[0] - .35) / .7, 0, 1) * clamp((1.9 - sm[0]) / .6, 0, 1) * (.6 + .4 * clamp(.5 - hand[1], 0, 1)) - smBend); // forward / forward-down reach
        smUp += kb * (stand * clamp((sm[0] - 1.7) / .9, 0, 1) - smUp);
        // movement energy: wrist angular speed plus ECG-derived EMG / motion artefact (fresh within 3 s)
        double ecgE = now - ecgCueTime < 3000 ? clamp(.6 * ecgEmg + .8 * ecgWander, 0, 1) : 0;
        energy += (first ? 1 : 1 - Math.exp(-dt / .4)) * (Math.max(clamp(gyroRecent() / 3.0, 0, 1), ecgE) - energy);
        double bounce = stand * energy * (.5 + .5 * Math.sin(2 * Math.PI * 1.6 * tsec));
        // ---------- legs ----------
        double hipL, hipR, kneeL, kneeR, hipAbL = 0, hipAbR = 0;
        if (cadence > 0) {
            hipL = gaitAmp * Math.sin(stride); hipR = gaitAmp * Math.sin(stride + Math.PI);
            kneeL = gaitAmp * 1.3 * Math.max(0, Math.sin(stride - 1.2)) + .05;
            kneeR = gaitAmp * 1.3 * Math.max(0, Math.sin(stride + Math.PI - 1.2)) + .05;
            if (stairs > 0) { // stair gait: the swing leg lifts ~0.17 m, hip and knee flex more; trunk leans forward when climbing
                hipL += .45 * Math.max(0, Math.sin(stride)); hipR += .45 * Math.max(0, Math.sin(stride + Math.PI));
                kneeL += .7 * Math.max(0, Math.sin(stride - .4)); kneeR += .7 * Math.max(0, Math.sin(stride + Math.PI - .4));
            }
        } else {
            hipL = hipR = 1.5 * seat; kneeL = kneeR = .03 + 1.5 * seat;
            double w = .5 + .5 * clamp(shift / 1.2, -1, 1);           // 1 = weight on the left leg
            kneeL += stand * .26 * (1 - w); kneeR += stand * .26 * w;    // unloaded leg relaxes
            hipL += stand * .12 * (1 - w); hipR += stand * .12 * w;
            hipAbL = stand * .08 * (w - .5); hipAbR = stand * .08 * (w - .5);
            // squat / bend: wrist height (double-integrated vertical acceleration) drops while the arm hangs
            double sq = smCrouch;
            hipL += 1.25 * sq; hipR += 1.25 * sq; kneeL += 2.1 * sq; kneeR += 2.1 * sq;
            kneeL += .3 * smBend + .22 * bounce; kneeR += .3 * smBend + .22 * bounce; hipL += .12 * bounce; hipR += .12 * bounce;
            // jump: tuck in the air, absorb on landing
            double tuck = clamp(airborne / .15, 0, 1);
            hipL += .5 * tuck + .45 * landing; hipR += .5 * tuck + .45 * landing; kneeL += .9 * tuck + .8 * landing; kneeR += .9 * tuck + .8 * landing;
        }
        double roll = cadence > 0 ? .06 * Math.sin(stride) : stand * .07 * clamp(shift / 1.2, -1, 1);
        double hinge = .5 * smBend - .1 * smUp;
        r[BodyModel.PELVIS] = mul(rotYm(bodyYaw + (cadence > 0 ? .08 * Math.sin(stride) : .35 * smTwist)), mul(rotZm(roll), rotXm(sway + .25 * smCrouch + hinge)));
        r[BodyModel.L_HIP] = mul(rotZm(-r_z(r[BodyModel.PELVIS]) + hipAbL), rotXm(-hipL - sway - hinge));
        r[BodyModel.R_HIP] = mul(rotZm(-r_z(r[BodyModel.PELVIS]) + hipAbR), rotXm(-hipR - sway - hinge));
        r[BodyModel.L_KN] = rotXm(kneeL); r[BodyModel.R_KN] = rotXm(kneeR);
        r[BodyModel.L_AN] = rotXm(-(kneeL - hipL) * .3 - .5 * smUp); r[BodyModel.R_AN] = rotXm(-(kneeR - hipR) * .3 - .5 * smUp); // up-reach: heels rise
        // ---------- right arm: damped pendulum hanging from the moving torso ----------
        double swingTarget = cadence > 0 ? personal.armSwing * Math.sin(stride) : -.25 * smTwist;
        double abdTarget = .12 + .25 * Math.max(0, -smHeadingX) + .04 * breath;
        if (dt > 0) {
            double w0 = 2 * Math.PI * .9, z = .22;
            double ax = -w0 * w0 * (rArmX - swingTarget) - 2 * z * w0 * rArmXv - .35 * twistAcc;
            rArmXv += ax * dt; rArmX += rArmXv * dt;
            double az = -w0 * w0 * (rArmZ - abdTarget) - 2 * z * w0 * rArmZv;
            rArmZv += az * dt; rArmZ += rArmZv * dt;
            rArmX = clamp(rArmX, -1.2, 1.2); rArmZ = clamp(rArmZ, 0, 1.2);
        } else if (first) { rArmX = swingTarget; rArmZ = abdTarget; }
        r[BodyModel.R_SH] = mul(rotXm(-rArmX), rotZm(-rArmZ - .02 * breath));
        r[BodyModel.R_EL] = rotXm(-(.25 + (cadence > 0 ? .3 + .2 * Math.max(0, Math.sin(stride)) : .5 * seat + .1 * Math.max(0, rArmX))));
        // ---------- torso: COM moment balance + reach lean + breathing ----------
        double[] com = centreOfMass(r, rootOffset());
        double h = .45;
        double leanSide = .7 * com[0] / h + .15 * Math.max(0, sm[1] - 1.2); // rotZ(+) bends towards -x (right), away from the raised left arm
        double leanFwd = (climbRate > .12 && cadence > 0 ? .12 : 0) - .7 * (com[2] - .01) / h * (seat > .5 ? .2 : 1) + .12 * reach * Math.max(0, hand[2]) - .05 * Math.max(0, hand[1]) * reach;
        r[BodyModel.SPINE] = mul(mul(rotZm(leanSide - .6 * r_z(r[BodyModel.PELVIS])), rotXm(leanFwd + .3 * smBend - .14 * smUp - .018 * breath - sway)), rotYm(smTwist * .45));
        r[BodyModel.CHEST] = mul(rotXm(-.05 * breath + .15 * smBend - .1 * smUp - .06 * energy * Math.sin(2 * Math.PI * 1.6 * tsec)), rotYm(smTwist * .35));
        // the IMU measures the forearm in the world: undo the coupled trunk motion so the shown hand keeps pointing where the watch is
        double[] trunk = mul(mul(r[BodyModel.PELVIS], r[BodyModel.SPINE]), r[BodyModel.CHEST]);
        r[BodyModel.L_SH] = mul(mul(transpose(trunk), rotYm(bodyYaw)), r[BodyModel.L_SH]);
        // ---------- head: look at the watch / the moving hand, otherwise idle glances ----------
        double idleYaw = .12 * Math.sin(2 * Math.PI * tsec / 7.3) * Math.max(0, Math.sin(2 * Math.PI * tsec / 17.0));
        double idlePitch = .04 * Math.sin(2 * Math.PI * tsec / 5.1);
        double look = smLook, att = attention * (1 - look);
        double yaw = .32 * look + att * .55 * smHeadingX + (1 - look) * (1 - att) * idleYaw - smTwist * .2;
        double pitch = .38 * look + att * .3 * Math.max(0, -hand[1]) * reach + (1 - look) * idlePitch;
        r[BodyModel.NECK] = mul(rotXm(pitch), rotYm(yaw));
        return r;
    }

    static double[] transpose(double[] m) { return new double[]{m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]}; }

    private static double r_z(double[] m) { return Math.atan2(m[3], m[0]); }

    synchronized double rootOffset() {
        double bob = rootBob;
        double jump = airborne > 0 ? Math.min(.25, 4.9 * airborne * Math.max(0, .45 - airborne) + .02) : 0;
        return -.44 * seat - .42 * smCrouch - .08 * landing - .07 * smBend + .05 * smUp + bob + jump;
    }

    /** Posture as shown (with hysteresis). */
    synchronized boolean seated() { return seat > .5; }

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
