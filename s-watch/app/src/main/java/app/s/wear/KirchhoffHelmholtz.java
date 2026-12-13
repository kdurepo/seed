package app.s.wear;

/**
 * Kirchhoff–Helmholtz boundary-integral reconstruction for fields u with (∇² − κ²) u = 0 in the source-free tissue.
 * κ = 0 gives the quasi-static (Laplace) volume-conductor case used for ECG potentials; κ > 0 gives a damped
 * Helmholtz field used for the arterial pulse map.
 *
 *   Interior representation (Kirchhoff–Helmholtz integral):
 *       u(x) = ∮_S [ G(x,y) ∂u/∂n(y) − u(y) ∂G/∂n_y(x,y) ] dS(y),   G = e^{−κr} / (4π r),  n = outward normal
 *
 *   Inverse (equivalent sources / discretised single layer, Tikhonov):
 *       u(x) = Σ_j G(x, y_j) q_j  with y_j outside the tissue (and around the heart, the only interior source region).
 *       Given sparse (real or virtual) sensor values u_m with variances c_m, the Gaussian prior q ~ N(0, s² I) gives
 *       the Tikhonov / kriging solution  u^(x) = k_xᵀ (K + C)^{-1} u_m   with  K_ab = s² Σ_j G(a,y_j) G(b,y_j),
 *       and the posterior variance  var(x) = K(x,x) − k_xᵀ (K + C)^{-1} k_x  that drives the confidence shown in the app.
 *
 * The reconstructed boundary data (u and ∂u/∂n on the skin) can then be pushed back through the Kirchhoff–Helmholtz
 * integral to any interior point; comparing it with the direct equivalent-source value is a self-consistency check.
 */
final class KirchhoffHelmholtz {
    final double kappa;
    final double[][] sources; // equivalent source positions

    KirchhoffHelmholtz(double kappa, double[][] sources) { this.kappa = kappa; this.sources = sources; }

    static double green(double kappa, double[] x, double[] y) {
        double r = Math.max(1e-4, BodyModel.dist(x, y));
        return Math.exp(-kappa * r) / (4 * Math.PI * r);
    }

    /** ∂G/∂n_y for unit normal n at y (derivative with respect to the source/boundary point y). */
    static double greenNormal(double kappa, double[] x, double[] y, double[] n) {
        double dx = y[0] - x[0], dy = y[1] - x[1], dz = y[2] - x[2];
        double r = Math.max(1e-4, Math.sqrt(dx * dx + dy * dy + dz * dz));
        double dGdr = -Math.exp(-kappa * r) * (1 + kappa * r) / (4 * Math.PI * r * r);
        return dGdr * (dx * n[0] + dy * n[1] + dz * n[2]) / r;
    }

    /** Kirchhoff–Helmholtz integral at interior point x from boundary samples (points, outward normals, areas). */
    static double integral(double kappa, double[] x, double[][] pts, double[][] normals, double[] areas, double[] u, double[] dudn) {
        double s = 0;
        for (int i = 0; i < pts.length; i++)
            s += (green(kappa, x, pts[i]) * dudn[i] - u[i] * greenNormal(kappa, x, pts[i], normals[i])) * areas[i];
        return s;
    }

    /**
     * Fraction of the full solid angle the discretised boundary subtends at x (exactly 1 for a perfectly closed surface).
     * Dividing the integral by it removes the leading closure/quadrature error of the union-of-primitives skin.
     */
    static double solidAngle(double[] x, double[][] pts, double[][] normals, double[] areas) {
        double s = 0;
        for (int i = 0; i < pts.length; i++) s -= greenNormal(0, x, pts[i], normals[i]) * areas[i];
        return s;
    }

    double[] row(double[] x) { double[] g = new double[sources.length]; for (int j = 0; j < g.length; j++) g[j] = green(kappa, x, sources[j]); return g; }

    /** ∂/∂n at x of each equivalent-source kernel G(x, y_j) (gradient with respect to the field point). */
    double[] normalRow(double[] x, double[] n) {
        double[] g = new double[sources.length];
        for (int j = 0; j < g.length; j++) g[j] = greenNormal(kappa, sources[j], x, n);
        return g;
    }

    /** Pre-computed operator from a fixed sensor layout to a fixed set of target points. */
    static final class Operator {
        final KirchhoffHelmholtz kh; final double[][] sensors; final int m, t;
        final double[][] kTm;  // target x sensor kernel  (s² = 1 units)
        final double[] kTT;    // target prior variance
        final double[][] kMM;  // sensor x sensor kernel
        double[][] gain;       // target x sensor, after update()
        double[] confidence;   // per target in [0,1]
        double scale = 1;      // prior s² so that sensor prior variance ~ 1 unit

        Operator(KirchhoffHelmholtz kh, double[][] sensors, double[][] targets) {
            this.kh = kh; this.sensors = sensors; m = sensors.length; t = targets.length;
            double[][] gs = new double[m][];
            for (int i = 0; i < m; i++) gs[i] = kh.row(sensors[i]);
            kMM = new double[m][m];
            for (int i = 0; i < m; i++) for (int j = 0; j < m; j++) kMM[i][j] = Lin.dot(gs[i], gs[j]);
            double mean = 0; for (int i = 0; i < m; i++) mean += kMM[i][i]; mean /= m;
            scale = 1 / mean;
            for (int i = 0; i < m; i++) for (int j = 0; j < m; j++) kMM[i][j] *= scale;
            kTm = new double[t][m]; kTT = new double[t];
            for (int a = 0; a < t; a++) {
                double[] g = kh.row(targets[a]);
                kTT[a] = Lin.dot(g, g) * scale;
                for (int i = 0; i < m; i++) kTm[a][i] = Lin.dot(g, gs[i]) * scale;
            }
        }

        /** Re-solve the Tikhonov system for the given per-sensor relative noise variances (prior variance = 1). */
        void update(double[] noiseVar) {
            double[][] a = new double[m][m];
            for (int i = 0; i < m; i++) { a[i] = kMM[i].clone(); a[i][i] += Math.max(1e-6, noiseVar[i]); }
            double[][] inv = Lin.inverse(a);
            double[][] g = new double[t][m]; double[] c = new double[t];
            for (int x = 0; x < t; x++) {
                double[] k = kTm[x], row = g[x];
                for (int j = 0; j < m; j++) { double s = 0; for (int i = 0; i < m; i++) s += k[i] * inv[i][j]; row[j] = s; }
                double var = kTT[x] - Lin.dot(row, k);
                c[x] = (float) Math.max(0, Math.min(1, 1 - Math.sqrt(Math.max(0, var) / Math.max(1e-12, kTT[x]))));
            }
            gain = g; confidence = c;
        }

        void apply(double[] values, float[] out) {
            for (int x = 0; x < t; x++) { double s = 0; double[] g = gain[x]; for (int i = 0; i < m; i++) s += g[i] * values[i]; out[x] = (float) s; }
        }

        /** Equivalent source strengths for given sensor values (dual Tikhonov form): q = s² Gᵀ (K + C)^{-1} u. */
        double[] sources(double[] values, double[] noiseVar) {
            double[][] a = new double[m][m];
            for (int i = 0; i < m; i++) { a[i] = kMM[i].clone(); a[i][i] += Math.max(1e-6, noiseVar[i]); }
            double[] w = Lin.solve(a, values);
            double[] q = new double[kh.sources.length];
            for (int i = 0; i < m; i++) { double[] g = kh.row(sensors[i]); for (int j = 0; j < q.length; j++) q[j] += scale * g[j] * w[i]; }
            return q;
        }
    }

    double field(double[] x, double[] q) { return Lin.dot(row(x), q); }
    double normalDerivative(double[] x, double[] n, double[] q) { return Lin.dot(normalRow(x, n), q); }
}
