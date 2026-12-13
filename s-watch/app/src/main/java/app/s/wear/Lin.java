package app.s.wear;

/** Small dense linear algebra used by the reconstruction (no Android dependency). */
final class Lin {
    private Lin() {}

    /** Solves A x = B for every column of B with partial pivoting. A and B are not modified. */
    static double[][] solve(double[][] a, double[][] b) {
        int n = a.length, m = b[0].length;
        double[][] x = new double[n][];
        double[][] w = new double[n][];
        for (int i = 0; i < n; i++) { w[i] = a[i].clone(); x[i] = b[i].clone(); }
        for (int c = 0; c < n; c++) {
            int p = c;
            for (int r = c + 1; r < n; r++) if (Math.abs(w[r][c]) > Math.abs(w[p][c])) p = r;
            if (Math.abs(w[p][c]) < 1e-300) throw new ArithmeticException("singular matrix");
            double[] t = w[c]; w[c] = w[p]; w[p] = t; t = x[c]; x[c] = x[p]; x[p] = t;
            double d = w[c][c];
            for (int r = 0; r < n; r++) {
                if (r == c) continue;
                double f = w[r][c] / d;
                if (f == 0) continue;
                for (int k = c; k < n; k++) w[r][k] -= f * w[c][k];
                for (int k = 0; k < m; k++) x[r][k] -= f * x[c][k];
            }
        }
        for (int r = 0; r < n; r++) { double d = w[r][r]; for (int k = 0; k < m; k++) x[r][k] /= d; }
        return x;
    }

    static double[] solve(double[][] a, double[] b) {
        double[][] bb = new double[b.length][1];
        for (int i = 0; i < b.length; i++) bb[i][0] = b[i];
        double[][] x = solve(a, bb);
        double[] out = new double[b.length];
        for (int i = 0; i < b.length; i++) out[i] = x[i][0];
        return out;
    }

    static double[][] inverse(double[][] a) { return solve(a, identity(a.length)); }

    static double[][] identity(int n) { double[][] i = new double[n][n]; for (int k = 0; k < n; k++) i[k][k] = 1; return i; }

    static double[][] mul(double[][] a, double[][] b) {
        int n = a.length, k = b.length, m = b[0].length;
        double[][] c = new double[n][m];
        for (int i = 0; i < n; i++) for (int t = 0; t < k; t++) { double v = a[i][t]; if (v == 0) continue; for (int j = 0; j < m; j++) c[i][j] += v * b[t][j]; }
        return c;
    }

    static double[] mul(double[][] a, double[] x) {
        double[] y = new double[a.length];
        for (int i = 0; i < a.length; i++) { double s = 0; for (int j = 0; j < x.length; j++) s += a[i][j] * x[j]; y[i] = s; }
        return y;
    }

    static double[][] transpose(double[][] a) {
        double[][] t = new double[a[0].length][a.length];
        for (int i = 0; i < a.length; i++) for (int j = 0; j < a[0].length; j++) t[j][i] = a[i][j];
        return t;
    }

    static double dot(double[] a, double[] b) { double s = 0; for (int i = 0; i < a.length; i++) s += a[i] * b[i]; return s; }

    static double norm(double[] a) { return Math.sqrt(dot(a, a)); }
}
