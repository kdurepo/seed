package app.s.wear;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.*;

public class VcgPriorTest {
    static VcgPrior load() throws Exception {
        Path p = Paths.get("src/main/res/raw/vcg_model.json");
        if (!Files.exists(p)) p = Paths.get("app/src/main/res/raw/vcg_model.json");
        return VcgPrior.parse(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
    }

    /** The shipped model parses, carries held-out validation, and predicts a normal axis for the population-mean beat. */
    @Test public void modelLoadsAndPredictsPlausibleAxis() throws Exception {
        VcgPrior m = load();
        assertNotNull(m.validation);
        assertTrue(m.validation.getJSONObject("blend").getDouble("qrs_axis_err_deg") < 30);
        VcgPrior.Loop l = m.predict(m.muLead.clone());
        assertEquals(1, l.scale, 1e-9);
        for (int t = 0; t < VcgPrior.T; t++) assertEquals(m.muV[t], l.mean[0][t], 1e-9);
        assertTrue("axis " + l.axisDeg, l.axisDeg > -30 && l.axisDeg < 100);
        assertTrue("explained " + l.explained, l.explained > 0 && l.explained < 1);
        double[][] s = VcgPrior.shape(l);
        assertEquals(1, s[0][0] + s[1][1] + s[2][2], 1e-9);
    }

    /** Amplitude is normalised: a scaled beat gives the same loop shape. */
    @Test public void predictionIsAmplitudeInvariant() throws Exception {
        VcgPrior m = load();
        double[] b = m.muLead.clone(); for (int i = 0; i < b.length; i++) b[i] *= 37;
        VcgPrior.Loop a = m.predict(m.muLead.clone()), c = m.predict(b);
        assertEquals(a.axisDeg, c.axisDeg, 1e-6);
        assertEquals(37, c.scale, 1e-6);
    }

    @Test public void resampleAlignsRPeak() {
        int n = 1000; double[] t = new double[n], v = new double[n];
        for (int i = 0; i < n; i++) { t[i] = i * 2; v[i] = Math.exp(-Math.pow((t[i] - 800) / 12, 2)); }
        double[] b = VcgPrior.resample(t, v, 800);
        int arg = 0; for (int i = 1; i < b.length; i++) if (b[i] > b[arg]) arg = i;
        assertEquals(VcgPrior.R_INDEX, arg);
        assertNull(VcgPrior.resample(t, v, 100));
    }

    /** The learned shape is used by the KCL inverse and the full pipeline reports it. */
    @Test public void pipelineUsesDatasetPrior() throws Exception {
        Reconstruction.vcg = load();
        try {
            KirchhoffNetwork net = new KirchhoffNetwork();
            VcgPrior.Loop l = Reconstruction.vcg.predict(Reconstruction.vcg.muLead.clone());
            KirchhoffNetwork.Estimate e = net.invert(new double[][]{KirchhoffNetwork.watchLead()}, 1, .05, VcgPrior.shape(l));
            assertTrue(e.observedFraction > 0 && e.observedFraction < 1);
            Reconstruction r = new Reconstruction();
            int n = 2500;
            double[][] ecg = new double[2][n];
            for (int i = 0; i < n; i++) { ecg[0][i] = i * 2; double ph = (i * 2 / 1000.0 * 1.2) % 1; ecg[1][i] = 1.2 * Math.exp(-Math.pow((ph - .3) / .012, 2)) + .25 * Math.exp(-Math.pow((ph - .55) / .05, 2)); }
            r.update(ecg, "ECG/ECG_MV", null, "", 72, null, false);
            Reconstruction.Snapshot s = r.snapshot();
            if (s.vcgLoop == null) { r.update(ecg, "ECG/ECG_MV", null, "", 72, null, false); s = r.snapshot(); }
            assertNotNull(s.vcgLoop);
            assertTrue(s.kcl < 1e-9);
            assertTrue(r.describe().getJSONObject("electrical").getJSONObject("datasetPrior").getBoolean("active"));
        } finally { Reconstruction.vcg = null; }
    }
}
