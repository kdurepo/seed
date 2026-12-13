package app.s.wear;

import static org.junit.Assert.*;

import org.junit.Test;

/** Research-based pose refinements: learned wear orientation, barometric stairs, exertion, one-euro smoothing. */
public class PoseRefineTest {
    /** Simulated walk at 1.8 steps/s, forearm hanging. sign = +1 normal wear, −1 watch worn flipped. */
    static long walk(PoseEstimator pe, double sign, double seconds, long t0, double hPaStart, double hPaPerSec) {
        long t = t0;
        for (int i = 0; i < seconds * 50; i++, t += 20) {
            double s = i / 50.0, bounce = 2.6 * Math.sin(2 * Math.PI * 1.8 * s);
            pe.accel(sign * -(9.81 + bounce), .4, .9, t);
            pe.gyro(.3 * Math.sin(2 * Math.PI * .9 * s), 0, 0, t);
            if (i % 25 == 0) pe.pressure(hPaStart + hPaPerSec * s, t);
            if (i % 5 == 0) pe.rotations(t);
        }
        return t;
    }

    @Test public void learnsFlippedWear() {
        PoseEstimator normal = new PoseEstimator();
        walk(normal, 1, 25, 1_000_000, 1013, 0);
        assertTrue(normal.cadence > 0);
        assertEquals(1, normal.wearSign, 0);
        assertTrue("hanging arm", normal.forearmElevation < -1.2);

        PoseEstimator flipped = new PoseEstimator();
        walk(flipped, -1, 25, 1_000_000, 1013, 0);
        assertEquals("flip learned", -1, flipped.wearSign, 0);
        assertTrue("after learning the arm hangs again", flipped.forearmElevation < -1.2);
    }

    @Test public void barometerFindsStairs() {
        PoseEstimator pe = new PoseEstimator();
        // climbing ~0.3 m/s: dp/dh ≈ −0.12 hPa/m ⇒ −0.036 hPa/s
        walk(pe, 1, 20, 1_000_000, 1013, -.036);
        assertEquals("계단 오름", pe.climb);
        assertTrue(pe.climbRate() > .12);
        PoseEstimator flat = new PoseEstimator();
        walk(flat, 1, 20, 1_000_000, 1013, 0);
        assertEquals("", flat.climb);
    }

    @Test public void exertionTracksRest() {
        PoseEstimator pe = new PoseEstimator();
        for (int i = 0; i < 200; i++) pe.heart(62);
        for (int i = 0; i < 10; i++) pe.heart(130);
        assertTrue(pe.exertion() > 55);
        pe.heart(10); // ignored
        assertTrue(pe.exertion() > 55);
    }

    @Test public void oneEuroIsSteadyAndFollowsFastMoves() {
        PoseEstimator.OneEuro f = new PoseEstimator.OneEuro();
        java.util.Random r = new java.util.Random(3);
        double maxDev = 0;
        for (int i = 0; i < 200; i++) { double v = f.filter(1 + .02 * r.nextGaussian(), .02); if (i > 50) maxDev = Math.max(maxDev, Math.abs(v - 1)); }
        assertTrue("noise reduced " + maxDev, maxDev < .02);
        double v = 0; for (int i = 0; i < 15; i++) v = f.filter(2, .02); // step: should be most of the way within 0.3 s
        assertTrue("follows " + v, v > 1.8);
    }
}
