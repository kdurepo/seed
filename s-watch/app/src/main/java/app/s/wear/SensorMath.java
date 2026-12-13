package app.s.wear;

import java.util.ArrayList;
import java.util.List;

/**
 * Math for the core watch sensors (PPG, heart rate/IBI, accelerometer, ECG) and the body-network channels derived from them.
 *
 *  HEART_RATE_CONTINUOUS  IBI list  → HRV: mean RR, SDNN, RMSSD, pNN50, Poincaré SD1/SD2 (Task Force 1996 definitions)
 *  PPG red + IR           ratio of ratios R = (AC/DC)red / (AC/DC)ir → SpO2 ≈ 110 − 25 R (empirical line)
 *  ECG + Kirchhoff net    node potential v = gain(node) · ECG → head (EEG channel) and chest potentials in µV
 *  accelerometer          mechanomyography: high-passed |a| RMS → muscle vibration in milli-g
 */
final class SensorMath {
    private SensorMath() {}

    // ---------- HRV ----------
    static final class Hrv { double meanRr, hr, sdnn, rmssd, pnn50, sd1, sd2; int n; }

    /** RR intervals in ms. Artefacts (outside 300–2000 ms or > 20 % jump from the previous beat) are dropped first. */
    static Hrv hrv(List<Double> rrIn) {
        List<Double> rr = new ArrayList<>();
        for (double x : rrIn) {
            if (x < 300 || x > 2000) continue;
            if (!rr.isEmpty() && Math.abs(x - rr.get(rr.size() - 1)) > .2 * rr.get(rr.size() - 1)) continue;
            rr.add(x);
        }
        Hrv h = new Hrv(); h.n = rr.size();
        if (rr.size() < 3) return h;
        double mean = 0; for (double x : rr) mean += x; mean /= rr.size();
        double var = 0; for (double x : rr) var += (x - mean) * (x - mean); var /= rr.size() - 1;
        double sq = 0; int big = 0;
        for (int i = 1; i < rr.size(); i++) { double d = rr.get(i) - rr.get(i - 1); sq += d * d; if (Math.abs(d) > 50) big++; }
        h.meanRr = mean; h.hr = 60000 / mean; h.sdnn = Math.sqrt(var); h.rmssd = Math.sqrt(sq / (rr.size() - 1)); h.pnn50 = 100.0 * big / (rr.size() - 1);
        h.sd1 = h.rmssd / Math.sqrt(2);
        h.sd2 = Math.sqrt(Math.max(0, 2 * h.sdnn * h.sdnn - h.sd1 * h.sd1));
        return h;
    }

    // ---------- SpO2 ratio of ratios ----------
    static double ratioOfRatios(double[] red, double[] ir) {
        double rr = acdc(red), ri = acdc(ir);
        return ri > 0 ? rr / ri : Double.NaN;
    }
    static double acdc(double[] x) {
        if (x.length < 4) return 0;
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE, mean = 0;
        for (double v : x) { lo = Math.min(lo, v); hi = Math.max(hi, v); mean += v; }
        mean /= x.length;
        return mean == 0 ? 0 : (hi - lo) / Math.abs(mean);
    }
    static double spo2FromRatio(double r) { return Math.max(70, Math.min(100, 110 - 25 * r)); }

    // ---------- body-network channels (no extra hardware) ----------
    /** Potential at a body node: Kirchhoff network transfer gain × measured ECG (mV), mean removed, in µV. */
    static double[] nodePotential(double[] ecgMv, double gain) {
        double[] out = new double[ecgMv.length];
        if (ecgMv.length == 0) return out;
        double m = 0; for (double v : ecgMv) m += v; m /= ecgMv.length;
        for (int i = 0; i < out.length; i++) out[i] = (ecgMv[i] - m) * gain * 1000.0;
        return out;
    }

    static double peakToPeak(double[] x) {
        if (x.length == 0) return 0;
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE; for (double v : x) { lo = Math.min(lo, v); hi = Math.max(hi, v); }
        return hi - lo;
    }

    /** Mechanomyography: muscle vibration from |a| (m/s²); 5-sample moving-average high-pass, RMS in milli-g. */
    static double mmg(double[] a) {
        if (a.length < 8) return 0;
        double sum = 0; int n = 0;
        for (int i = 2; i < a.length - 2; i++) {
            double avg = (a[i - 2] + a[i - 1] + a[i] + a[i + 1] + a[i + 2]) / 5.0, d = a[i] - avg;
            sum += d * d; n++;
        }
        return Math.sqrt(sum / n) / 9.80665 * 1000.0;
    }

    /**
     * Movement cues from one ECG lead: {emg, wander} in 0..1. EMG = RMS of the second difference (high-frequency muscle
     * power) relative to the QRS swing; wander = range of the ~0.13 s moving baseline relative to the QRS swing.
     */
    static double[] ecgMotion(double[] e) {
        if (e.length < 128) return new double[]{0, 0};
        double pp = Math.max(1e-6, peakToPeak(e)), s2 = 0;
        for (int i = 1; i < e.length - 1; i++) { double d = e[i + 1] - 2 * e[i] + e[i - 1]; s2 += d * d; }
        double emg = Math.sqrt(s2 / (e.length - 2)) / pp;
        int w = 64; double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE, acc = 0;
        for (int i = 0; i < e.length; i++) { acc += e[i]; if (i >= w) acc -= e[i - w]; if (i >= w - 1) { double m = acc / w; lo = Math.min(lo, m); hi = Math.max(hi, m); } }
        return new double[]{Math.max(0, Math.min(1, (emg - .03) / .1)), Math.max(0, Math.min(1, ((hi - lo) / pp - .15) / .6))};
    }
}
