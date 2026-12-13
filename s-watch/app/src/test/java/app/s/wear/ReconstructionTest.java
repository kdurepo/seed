package app.s.wear;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReconstructionTest {
    /** KCL: the forward solve of the inverse estimate conserves current at every node. */
    @Test public void kirchhoffCurrentLawHolds() {
        KirchhoffNetwork net = new KirchhoffNetwork();
        double[] p = {.3, -.8, .2};
        double[] v = net.potentials(p);
        assertTrue(net.kclResidual(v, p) < 1e-9);
        double sum = 0; for (double x : v) sum += x;
        assertEquals(0, sum, 1e-9); // average reference
    }

    /** Inverse reproduces the measured lead and reports that one lead cannot determine all three dipole components. */
    @Test public void inverseMatchesLeadAndReportsObservability() {
        KirchhoffNetwork net = new KirchhoffNetwork();
        double[] lead = KirchhoffNetwork.watchLead();
        double[] truth = {.4, -.9, .1};
        double y = Lin.dot(lead, net.potentials(truth));
        KirchhoffNetwork.Estimate e = net.invert(new double[][]{lead}, Math.abs(y), .01);
        double[] v = new double[e.gain.length];
        for (int j = 0; j < v.length; j++) v[j] = e.gain[j] * y;
        assertEquals(y, Lin.dot(lead, v), Math.abs(y) * .02);
        assertTrue(e.observedFraction > .05 && e.observedFraction < .9);
        // electrodes are better determined than the far leg
        assertTrue(e.confidence(BodyModel.L_WR) > e.confidence(BodyModel.R_AN));
    }

    /** Kirchhoff–Helmholtz integral reproduces a harmonic / damped-Helmholtz field inside a sphere from boundary data. */
    @Test public void kirchhoffHelmholtzIntegralOnSphere() {
        int nt = 60, np = 120; double rad = .3;
        double[][] pts = new double[nt * np][], nor = new double[nt * np][]; double[] area = new double[nt * np];
        int k = 0;
        for (int i = 0; i < nt; i++) for (int j = 0; j < np; j++) {
            double t = Math.PI * (i + .5) / nt, f = 2 * Math.PI * (j + .5) / np;
            double[] n = {Math.sin(t) * Math.cos(f), Math.sin(t) * Math.sin(f), Math.cos(t)};
            nor[k] = n; pts[k] = new double[]{rad * n[0], rad * n[1], rad * n[2]};
            area[k] = rad * rad * Math.sin(t) * (Math.PI / nt) * (2 * Math.PI / np); k++;
        }
        double[] src = {.7, .2, -.1};
        for (double kappa : new double[]{0, 2.5}) {
            double[] u = new double[k], dn = new double[k];
            for (int i = 0; i < k; i++) { u[i] = KirchhoffHelmholtz.green(kappa, pts[i], src); dn[i] = KirchhoffHelmholtz.greenNormal(kappa, src, pts[i], nor[i]); }
            for (double[] x : new double[][]{{0, 0, 0}, {.1, -.05, .08}, {-.12, .1, 0}}) {
                double got = KirchhoffHelmholtz.integral(kappa, x, pts, nor, area, u, dn), want = KirchhoffHelmholtz.green(kappa, x, src);
                assertEquals(want, got, Math.abs(want) * .01);
            }
        }
    }

    /** Full pipeline: surface field, confidence, interior KH consistency, pose and frame rendering data. */
    @Test public void pipelineProducesFieldConfidenceAndPose() throws Exception {
        Reconstruction r = new Reconstruction();
        int n = 1000;
        double[][] ecg = new double[2][n];
        for (int i = 0; i < n; i++) { ecg[0][i] = i * 2; double ph = (i * 2 / 1000.0 * 1.2) % 1; ecg[1][i] = 1.2 * Math.exp(-Math.pow((ph - .3) / .012, 2)) + .25 * Math.exp(-Math.pow((ph - .55) / .05, 2)); }
        double[][] ppg = new double[2][250];
        for (int i = 0; i < 250; i++) { ppg[0][i] = i * 8; ppg[1][i] = 1000 - 50 * Reconstruction.template((i * 8 / 1000.0 * 1.2) % 1); }
        long t = System.currentTimeMillis();
        for (int i = 0; i < 200; i++) r.pose.accel(-9.6, .5, 1.0, t + i * 20);
        r.update(ecg, "ECG/ECG_MV", ppg, "PPG/PPG_GREEN", 72, null, false);
        Reconstruction.Snapshot s = r.snapshot();
        assertNotNull(s.electricGain);
        assertTrue(s.kcl < 1e-9);
        assertTrue("KH consistency " + s.khError, s.khError < .1);
        assertTrue(s.electricMeanConf > 0 && s.electricMeanConf < 1);
        float[] f = new float[r.nv], c = new float[r.nv];
        assertEquals(Reconstruction.MODE_SIGNED, r.frame(t, Reconstruction.LAYER_ELECTRIC, f, c));
        assertEquals(Reconstruction.MODE_PULSE, r.frame(t, Reconstruction.LAYER_BLOOD, f, c));
        assertEquals(Reconstruction.MODE_CONFIDENCE, r.frame(t, Reconstruction.LAYER_CONFIDENCE, f, c));
        for (int v = 0; v < r.nv; v++) { assertTrue(Float.isFinite(f[v])); assertTrue(f[v] >= 0 && f[v] <= 1); }
        // hanging arm: forearm elevation near -90 degrees, pose confidence reported, unobserved parts stay low
        assertTrue(Math.toDegrees(r.pose.forearmElevation) < -60);
        assertTrue(r.pose.confidence[PoseEstimator.CONF_LEFT_ARM] > r.pose.confidence[PoseEstimator.CONF_LEGS]);
        float[] bones = new float[BodyModel.JOINTS * 16];
        PoseEstimator.skin(r.pose.rotations(t), bones);
        for (float b : bones) assertTrue(Float.isFinite(b));
        assertFalse(r.describe().getBoolean("syntheticDemoInput"));
    }

    /** No inputs: nothing is invented, the layer is empty. */
    @Test public void noInputMeansNoField() {
        Reconstruction r = new Reconstruction();
        r.update(null, "", null, "", 0, null, false);
        float[] f = new float[r.nv], c = new float[r.nv];
        assertEquals(Reconstruction.MODE_NONE, r.frame(System.currentTimeMillis(), Reconstruction.LAYER_ALL, f, c));
        assertEquals(0, r.meanConfidence(Reconstruction.LAYER_ALL), 0);
    }

    /** Forward kinematics keeps bone lengths. */
    @Test public void skinningIsRigid() {
        PoseEstimator pe = new PoseEstimator();
        pe.shoulderFlex = 1.0; pe.elbowFlex = 1.2;
        float[] m = new float[BodyModel.JOINTS * 16];
        PoseEstimator.skin(pe.rotations(0), m);
        double[] el = apply(m, BodyModel.L_SH, BodyModel.REST[BodyModel.L_EL]), wr = apply(m, BodyModel.L_EL, BodyModel.REST[BodyModel.L_WR]);
        assertEquals(BodyModel.dist(BodyModel.REST[BodyModel.L_EL], BodyModel.REST[BodyModel.L_WR]), BodyModel.dist(el, wr), 1e-5);
        assertTrue(wr[2] > BodyModel.REST[BodyModel.L_WR][2] + .05); // forearm raised forward
    }

    private static double[] apply(float[] m, int j, double[] p) {
        int o = j * 16;
        return new double[]{m[o] * p[0] + m[o + 4] * p[1] + m[o + 8] * p[2] + m[o + 12], m[o + 1] * p[0] + m[o + 5] * p[1] + m[o + 9] * p[2] + m[o + 13], m[o + 2] * p[0] + m[o + 6] * p[1] + m[o + 10] * p[2] + m[o + 14]};
    }

    /** Respiration picks the fundamental period, not a multiple of it. */
    @Test public void respirationFindsFundamental() {
        Reconstruction r = new Reconstruction();
        int m = 3750; double[][] p = new double[2][m];
        for (int i = 0; i < m; i++) { double t = i * .008; p[0][i] = i * 8; p[1][i] = 1000 - 50 * Reconstruction.template((t * 1.2) % 1) + 10 * Math.sin(2 * Math.PI * .4 * t); }
        for (int k = 0; k < 6; k++) r.respiration(p);
        assertEquals(24, r.personal.respRate, 1.5);
    }
}
