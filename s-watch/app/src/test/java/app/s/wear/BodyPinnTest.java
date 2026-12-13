package app.s.wear;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class BodyPinnTest {
    /** Continual training lowers the data misfit and the physics residuals, and the fused field gains confidence. */
    @Test public void pinnLearnsAndFuses() throws Exception {
        Reconstruction r = new Reconstruction();
        int n = 1000; double[][] ecg = new double[2][n];
        for (int i = 0; i < n; i++) { ecg[0][i] = i * 2; double ph = (i * 2 / 1000.0 * 1.2) % 1; ecg[1][i] = 1.2 * Math.exp(-Math.pow((ph - .3) / .012, 2)) + .25 * Math.exp(-Math.pow((ph - .55) / .05, 2)); }
        r.update(ecg, "ECG", null, "", 0, null, false);
        double data0 = r.pinn.dataRms;
        for (int k = 0; k < 20; k++) r.update(ecg, "ECG", null, "", 0, null, false);
        assertTrue(r.pinn.dataRms < data0);
        assertTrue(r.pinn.pdeRms < .3 && r.pinn.bcRms < .4);
        Reconstruction.Snapshot s = r.snapshot();
        assertNotNull(s.fusedGain);
        assertTrue(r.meanConfidence(Reconstruction.LAYER_ALL) >= s.electricMeanConf);
        float[] f = new float[r.nv], c = new float[r.nv];
        assertEquals(Reconstruction.MODE_SIGNED, r.frame(System.currentTimeMillis(), Reconstruction.LAYER_PINN, f, c));
        for (float x : f) assertTrue(Float.isFinite(x));
        // weights persist
        Reconstruction r2 = new Reconstruction();
        r2.loadState(new JSONObject(r.saveState().toString()));
        double[] p = BodyModel.REST[BodyModel.CHEST];
        assertEquals(r.pinn.forward(p), r2.pinn.forward(p), 1e-12);
        assertEquals(r.pinn.steps, r2.pinn.steps);
    }

    /** An untrained PINN adds no confidence (information form of the fusion). */
    @Test public void untrainedPinnAddsNothing() {
        Reconstruction r = new Reconstruction();
        assertEquals(0, r.pinn.quality(), 0);
    }
}
