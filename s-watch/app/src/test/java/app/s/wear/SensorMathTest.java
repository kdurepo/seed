package app.s.wear;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class SensorMathTest {
    @Test public void hrvMatchesHandComputation() {
        List<Double> rr = Arrays.asList(800.0, 810.0, 790.0, 805.0, 795.0, 2500.0, 800.0);
        SensorMath.Hrv h = SensorMath.hrv(rr); // 2500 dropped as artefact
        assertEquals(6, h.n);
        // successive differences 10, -20, 15, -10, 5 → RMSSD = sqrt((100+400+225+100+25)/5) = sqrt(170)
        assertEquals(Math.sqrt(170), h.rmssd, 1e-9);
        assertEquals(60000 / 800.0, h.hr, .5);
        assertEquals(h.rmssd / Math.sqrt(2), h.sd1, 1e-9);
    }

    @Test public void ratioOfRatios() {
        double[] red = new double[100], ir = new double[100];
        for (int i = 0; i < 100; i++) { red[i] = 1000 + 10 * Math.sin(i / 5.0); ir[i] = 1000 + 20 * Math.sin(i / 5.0); }
        double r = SensorMath.ratioOfRatios(red, ir);
        assertEquals(.5, r, .01);
        assertEquals(97.5, SensorMath.spo2FromRatio(r), .3);
    }

    @Test public void planRunsContinuousTogetherAndOnDemandAlone() {
        List<String> log = new ArrayList<>();
        SensorPlan p = new SensorPlan(new SensorPlan.Io() {
            public void start(String t) { log.add("+" + t); }
            public void stop(String t) { log.add("-" + t); }
            public void prompt(String t, String s, int sec) { log.add("?" + t); }
            public void done() { log.add("done"); }
        });
        p.begin(Arrays.asList("PPG_CONTINUOUS", "ACCELEROMETER_CONTINUOUS", "ECG_ON_DEMAND", "BIA_ON_DEMAND", "EDA_CONTINUOUS"), true);
        assertEquals(Arrays.asList("+PPG_CONTINUOUS", "+ACCELEROMETER_CONTINUOUS"), log);
        assertEquals(Arrays.asList("ECG_ON_DEMAND"), p.queue); // only core trackers
        log.clear();
        assertTrue(p.next());
        assertEquals(Arrays.asList("-PPG_CONTINUOUS", "-ACCELEROMETER_CONTINUOUS", "?ECG_ON_DEMAND", "+ECG_ON_DEMAND"), log);
        log.clear();
        p.finishCurrent();
        assertEquals(Arrays.asList("-ECG_ON_DEMAND", "+PPG_CONTINUOUS", "+ACCELEROMETER_CONTINUOUS", "done"), log);
        assertFalse(p.next());
    }

    @Test public void nodePotentialAndMmg() {
        double[] e = {1, 2, 3};
        double[] v = SensorMath.nodePotential(e, .01);
        assertEquals(-10, v[0], 1e-9); assertEquals(10, v[2], 1e-9);
        assertEquals(20, SensorMath.peakToPeak(v), 1e-9);
        double[] still = new double[50]; java.util.Arrays.fill(still, 9.8);
        assertEquals(0, SensorMath.mmg(still), 1e-9);
        double[] buzz = new double[50]; for (int i = 0; i < 50; i++) buzz[i] = 9.8 + (i % 2 == 0 ? .1 : -.1);
        assertTrue(SensorMath.mmg(buzz) > 5);
    }

    @Test public void ecgMotionSeesNoiseAndWander() {
        double[] clean = new double[1000], noisy = new double[1000], moving = new double[1000];
        java.util.Random rnd = new java.util.Random(1);
        for (int i = 0; i < 1000; i++) { double q = (i % 400 < 6) ? 1 : 0; clean[i] = q; noisy[i] = q + .08 * rnd.nextGaussian(); moving[i] = q + .5 * Math.sin(i / 80.0); }
        double[] c = SensorMath.ecgMotion(clean), n = SensorMath.ecgMotion(noisy), m = SensorMath.ecgMotion(moving);
        assertTrue(n[0] > c[0]);
        assertTrue(m[1] > c[1] + .3);
    }
}
