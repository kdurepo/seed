package app.s.wear;

import java.util.ArrayList;

/**
 * Volume-conductor network of the body solved with Kirchhoff's current law (KCL).
 *
 * Forward:  L v = D p      (L = weighted graph Laplacian from tissue conductances, D p = current injected by the cardiac dipole p)
 * Measure:  y = M v + n    (M = electrode lead, e.g. left wrist minus right finger for the watch ECG)
 * Inverse:  Bayesian Tikhonov  p^ = (A^T A / s_n^2 + P^-1)^-1 A^T y / s_n^2,  A = M Z D,  Z = (L + 11^T/n)^-1
 *
 * Every node potential v_j = (Z D p^)_j is a virtual sensor; its posterior standard deviation follows from the
 * posterior covariance of p. With one lead only one projection of p is observed: the other two directions
 * remain at the prior and that shows up as low confidence, which is reported rather than hidden.
 */
final class KirchhoffNetwork {
    static final double SIGMA_TORSO = .25, SIGMA_LIMB = .35; // S/m, average soft tissue

    final int n = BodyModel.JOINTS;
    final int[][] edges;
    final double[] conductance;
    final double[][] laplacian, z, dipole, zd; // zd = Z D (n x 3)
    final double[] axis; // prior mean electrical axis (unit)

    KirchhoffNetwork() {
        ArrayList<int[]> e = new ArrayList<>();
        for (int j = 1; j < n; j++) e.add(new int[]{BodyModel.PARENT[j], j});
        e.add(new int[]{BodyModel.HEART, BodyModel.SPINE});
        e.add(new int[]{BodyModel.L_SH, BodyModel.R_SH});
        e.add(new int[]{BodyModel.L_HIP, BodyModel.R_HIP});
        edges = e.toArray(new int[0][]);
        conductance = new double[edges.length];
        laplacian = new double[n][n];
        for (int k = 0; k < edges.length; k++) {
            int a = edges[k][0], b = edges[k][1];
            double len = BodyModel.dist(BodyModel.REST[a], BodyModel.REST[b]);
            boolean torso = b <= BodyModel.HEAD || b == BodyModel.HEART || k >= n - 1 || b == BodyModel.L_HIP || b == BodyModel.R_HIP;
            double area = k < n - 1 ? BodyModel.segmentArea(b) : Math.PI * .08 * .08;
            double g = (torso ? SIGMA_TORSO : SIGMA_LIMB) * area / len;
            conductance[k] = g;
            laplacian[a][a] += g; laplacian[b][b] += g; laplacian[a][b] -= g; laplacian[b][a] -= g;
        }
        double[][] reg = new double[n][n];
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) reg[i][j] = laplacian[i][j] + 1.0 / n;
        z = Lin.inverse(reg);
        dipole = buildDipole();
        zd = Lin.mul(z, dipole);
        double[] ax = {.45, -.85, .22};
        double l = Lin.norm(ax);
        axis = new double[]{ax[0] / l, ax[1] / l, ax[2] / l};
    }

    /** Discrete current dipole at the heart: columns give unit dipole moment along x, y, z with zero net current. */
    private double[][] buildDipole() {
        double[] h = BodyModel.REST[BodyModel.HEART];
        double[][] d = new double[n][3];
        for (int j = 0; j < n; j++) {
            if (j == BodyModel.HEART) continue;
            double[] r = BodyModel.REST[j];
            double dist = BodyModel.dist(r, h);
            if (dist > .4) continue;
            double w = Math.exp(-dist * dist / (.18 * .18));
            for (int a = 0; a < 3; a++) d[j][a] = (r[a] - h[a]) * w;
        }
        for (int a = 0; a < 3; a++) { double s = 0; for (int j = 0; j < n; j++) s += d[j][a]; d[BodyModel.HEART][a] = -s; }
        double[][] moment = new double[3][3];
        for (int a = 0; a < 3; a++) for (int b = 0; b < 3; b++) { double s = 0; for (int j = 0; j < n; j++) s += d[j][b] * BodyModel.REST[j][a]; moment[a][b] = s; }
        return Lin.mul(d, Lin.inverse(moment));
    }

    /** Lead vector: row of M for a bipolar lead (positive electrode node minus negative electrode node). */
    static double[] lead(int positive, int negative) {
        double[] m = new double[BodyModel.JOINTS];
        m[positive] = 1; m[negative] = -1;
        return m;
    }

    /** Watch ECG: rear electrode on the left wrist, right index finger on the key. */
    static double[] watchLead() { return lead(BodyModel.L_WR, BodyModel.R_HA); }

    static final class Estimate {
        final double[] gain;        // node potential per unit measured lead value (v^ = gain * y)
        final double[] sd, priorSd; // posterior and prior standard deviation of node potentials (measurement units)
        final double[][] posterior; // 3x3 dipole posterior covariance
        final double[] dipoleGain;  // p^ per unit y
        final double observedFraction;
        Estimate(double[] gain, double[] sd, double[] priorSd, double[][] posterior, double[] dipoleGain, double observedFraction) {
            this.gain = gain; this.sd = sd; this.priorSd = priorSd; this.posterior = posterior; this.dipoleGain = dipoleGain; this.observedFraction = observedFraction;
        }
        double confidence(int node) { return priorSd[node] < 1e-12 ? 0 : Math.max(0, 1 - sd[node] / priorSd[node]); }
    }

    /**
     * Bayesian Tikhonov inverse for one or more leads.
     * @param leads rows of M
     * @param rms   RMS of the measured lead signals (empirical-Bayes prior scale)
     * @param noise relative measurement noise
     */
    Estimate invert(double[][] leads, double rms, double noise) { return invert(leads, rms, noise, null); }

    /** @param shape optional 3x3 prior covariance shape (e.g. learned from datasets by {@link VcgPrior}); null = textbook axis prior */
    Estimate invert(double[][] leads, double rms, double noise, double[][] shape) {
        int m = leads.length;
        double[][] a = Lin.mul(leads, zd); // m x 3
        double[][] prior = new double[3][3];
        if (shape == null) {
            double[] aAxis = Lin.mul(a, axis);
            double proj = Math.max(1e-9, Lin.norm(aAxis) / Math.sqrt(m));
            double s = Math.max(1e-9, rms) / proj; // prior dipole magnitude matching the measured amplitude
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) prior[i][j] = s * s * ((i == j ? .35 : 0) + .65 * axis[i] * axis[j]);
        } else {
            double v = 0; // mean lead variance under the unit shape
            for (int c = 0; c < m; c++) v += quad(a[c], shape);
            v = Math.max(1e-18, v / m);
            double s2 = Math.max(1e-18, rms * rms) / v;
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) prior[i][j] = s2 * (shape[i][j] + (i == j ? 1e-3 : 0));
        }
        double sn2 = Math.pow(Math.max(1e-9, noise * Math.max(rms, 1e-9)), 2);
        double[][] info = Lin.inverse(prior);
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) for (int k = 0; k < m; k++) info[i][j] += a[k][i] * a[k][j] / sn2;
        double[][] post = Lin.inverse(info);
        double[][] k = new double[3][m];
        for (int i = 0; i < 3; i++) for (int c = 0; c < m; c++) { double v = 0; for (int j = 0; j < 3; j++) v += post[i][j] * a[c][j]; k[i][c] = v / sn2; }
        // gain for the first lead (the watch has one); additional leads are folded into posterior only
        double[] dipGain = {k[0][0], k[1][0], k[2][0]};
        double[] gain = Lin.mul(zd, dipGain);
        double[] sd = new double[n], priorSd = new double[n];
        for (int j = 0; j < n; j++) { sd[j] = Math.sqrt(Math.max(0, quad(zd[j], post))); priorSd[j] = Math.sqrt(Math.max(0, quad(zd[j], prior))); }
        double tp = prior[0][0] + prior[1][1] + prior[2][2], tq = post[0][0] + post[1][1] + post[2][2];
        return new Estimate(gain, sd, priorSd, post, dipGain, 1 - tq / tp);
    }

    private static double quad(double[] x, double[][] c) { double s = 0; for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) s += x[i] * c[i][j] * x[j]; return s; }

    /** Forward solve: node potentials for a dipole p. */
    double[] potentials(double[] p) { return Lin.mul(zd, p); }

    /** Branch currents i_e = G_e (v_a - v_b). */
    double[] currents(double[] v) {
        double[] i = new double[edges.length];
        for (int k = 0; k < edges.length; k++) i[k] = conductance[k] * (v[edges[k][0]] - v[edges[k][1]]);
        return i;
    }

    /** Max |sum of currents leaving node - injected current| over all nodes: KCL check. */
    double kclResidual(double[] v, double[] p) {
        double[] inj = Lin.mul(dipole, p);
        double[] i = currents(v), out = new double[n];
        for (int k = 0; k < edges.length; k++) { out[edges[k][0]] += i[k]; out[edges[k][1]] -= i[k]; }
        double r = 0, scale = 1e-30;
        for (int j = 0; j < n; j++) { r = Math.max(r, Math.abs(out[j] - inj[j])); scale = Math.max(scale, Math.abs(inj[j])); }
        return r / scale;
    }

    /**
     * Hemodynamic KCL network (flow conservation): Poiseuille conductance ~ r^4 / length, source at the heart,
     * terminal beds (hands, feet, head) drain to the venous ground. Returns relative pulse-pressure amplitude per node.
     */
    double[] pulseAmplitude() {
        double[][] g = new double[n + 1][n + 1]; // last index = venous ground
        for (int k = 0; k < edges.length; k++) {
            int a = edges[k][0], b = edges[k][1];
            if (k >= n - 1 && b != BodyModel.SPINE) continue; // shoulder/hip bridges are not arteries
            double r = Math.sqrt(BodyModel.segmentArea(b) / Math.PI) * .12;
            double c = Math.pow(r, 4) / BodyModel.dist(BodyModel.REST[a], BodyModel.REST[b]);
            g[a][b] += c; g[b][a] += c;
        }
        for (int leaf : new int[]{BodyModel.HEAD, BodyModel.L_HA, BodyModel.R_HA, BodyModel.L_FT, BodyModel.R_FT}) { double c = .04 * g[leaf][BodyModel.PARENT[leaf]]; g[leaf][n] += c; g[n][leaf] += c; } // capillary beds: high resistance
        // Solve for pressures with heart fixed at 1 and ground at 0.
        int[] unknown = new int[n - 1]; int u = 0;
        for (int j = 0; j < n; j++) if (j != BodyModel.HEART) unknown[u++] = j;
        double[][] a = new double[u][u]; double[] rhs = new double[u];
        for (int i = 0; i < u; i++) {
            int ni = unknown[i]; double diag = 0;
            for (int j = 0; j <= n; j++) diag += g[ni][j];
            a[i][i] = diag;
            for (int k = 0; k < u; k++) if (k != i) a[i][k] = -g[ni][unknown[k]];
            rhs[i] = g[ni][BodyModel.HEART];
        }
        double[] x = Lin.solve(a, rhs);
        double[] p = new double[n];
        p[BodyModel.HEART] = 1;
        for (int i = 0; i < u; i++) p[unknown[i]] = x[i];
        return p;
    }

    /** Arterial path length from the heart along the tree (metres). */
    static double[] pathFromHeart() {
        double[] d = new double[BodyModel.JOINTS];
        int[] order = {BodyModel.CHEST, BodyModel.SPINE, BodyModel.PELVIS, BodyModel.NECK, BodyModel.HEAD, BodyModel.L_SH, BodyModel.L_EL, BodyModel.L_WR, BodyModel.L_HA,
                BodyModel.R_SH, BodyModel.R_EL, BodyModel.R_WR, BodyModel.R_HA, BodyModel.L_HIP, BodyModel.L_KN, BodyModel.L_AN, BodyModel.L_FT, BodyModel.R_HIP, BodyModel.R_KN, BodyModel.R_AN, BodyModel.R_FT};
        d[BodyModel.CHEST] = BodyModel.dist(BodyModel.REST[BodyModel.HEART], BodyModel.REST[BodyModel.CHEST]);
        for (int j : order) {
            if (j == BodyModel.CHEST) continue;
            int p = j == BodyModel.SPINE ? BodyModel.CHEST : j == BodyModel.PELVIS ? BodyModel.SPINE : BodyModel.PARENT[j];
            d[j] = d[p] + BodyModel.dist(BodyModel.REST[p], BodyModel.REST[j]);
        }
        return d;
    }
}
