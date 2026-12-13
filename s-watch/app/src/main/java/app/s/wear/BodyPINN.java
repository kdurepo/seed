package app.s.wear;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Random;

/**
 * Physics-informed neural network for the whole-body potential field, trained continually on the device.
 *
 *   u_θ : R³ -> R,  MLP 3-24-24-1 (tanh)
 *   L(θ) = Σ_d w_d (u_θ(x_d) − v_d)²                     data: KCL virtual sensors, weighted by 1/posterior variance
 *        + λ_pde  ⟨ (L²(∇²u_θ − κ² u_θ))² ⟩_interior    volume conductor: Laplace/Helmholtz in source-free tissue
 *        + λ_bc   ⟨ (L ∂u_θ/∂n)² ⟩_skin                 the skin is insulated: no current leaves into the air
 *
 * The insulated-skin (Neumann) condition is a physical constraint the equivalent-source fit does not impose, so the
 * PINN adds information from physics, not from guessing. The heart region is excluded from the PDE (it holds the
 * sources). Derivatives use central differences of the network; gradients are back-propagated through them exactly.
 * A PINN cannot create information the data and the physics do not contain: its confidence is reported from its own
 * data misfit and physics residual, and it is fused with the Kirchhoff–Helmholtz solution, not presented as ground truth.
 */
final class BodyPINN {
    static final int H = 24;
    static final double LS = .9, CY = .9, STEP = .02;

    final double[][] w1 = new double[H][3], w2 = new double[H][H];
    final double[] b1 = new double[H], b2 = new double[H], w3 = new double[H];
    double b3;
    // Adam state
    private final int nParams = H * 3 + H + H * H + H + H + 1;
    private final double[] m = new double[nParams], v = new double[nParams];
    private long t;
    long steps;
    double dataRms = 1, pdeRms = 1, bcRms = 1;
    final double kappa;
    private final Random rng = new Random(7);
    private final double[][] interior, boundary, boundaryN;

    BodyPINN(double kappa, BodyMesh mesh) {
        this.kappa = kappa;
        for (int i = 0; i < H; i++) { for (int j = 0; j < 3; j++) w1[i][j] = rng.nextGaussian() * Math.sqrt(1.0 / 3); for (int j = 0; j < H; j++) w2[i][j] = rng.nextGaussian() * Math.sqrt(1.0 / H); w3[i] = rng.nextGaussian() * Math.sqrt(1.0 / H) * .1; }
        // collocation pools
        ArrayList<double[]> in = new ArrayList<>();
        double[] heart = BodyModel.REST[BodyModel.HEART];
        while (in.size() < 1500) {
            double[] p = {(rng.nextDouble() - .5) * .7, rng.nextDouble() * 1.8, (rng.nextDouble() - .5) * .4};
            boolean inside = false;
            for (BodyModel.Primitive pr : BodyModel.PRIMITIVES) if (pr.inside(p, .015)) { inside = true; break; }
            if (inside && BodyModel.dist(p, heart) > .08) in.add(p);
        }
        interior = in.toArray(new double[0][]);
        int nb = Math.min(1500, mesh.quadPoint.length);
        boundary = new double[nb][]; boundaryN = new double[nb][];
        for (int i = 0; i < nb; i++) { int k = (int) ((long) i * mesh.quadPoint.length / nb); boundary[i] = mesh.quadPoint[k]; boundaryN[i] = mesh.quadNormal[k]; }
    }

    // ---------------- network ----------------
    private final double[] h1 = new double[H], h2 = new double[H], xin = new double[3];

    double forward(double[] p) {
        xin[0] = p[0] / LS; xin[1] = (p[1] - CY) / LS; xin[2] = p[2] / LS;
        for (int i = 0; i < H; i++) { double s = b1[i]; for (int j = 0; j < 3; j++) s += w1[i][j] * xin[j]; h1[i] = Math.tanh(s); }
        double out = b3;
        for (int i = 0; i < H; i++) { double s = b2[i]; for (int j = 0; j < H; j++) s += w2[i][j] * h1[j]; h2[i] = Math.tanh(s); out += w3[i] * h2[i]; }
        return out;
    }

    /** Accumulate g * ∂u(p)/∂θ into grad (layout: w1, b1, w2, b2, w3, b3). */
    private void backward(double[] p, double g, double[] grad) {
        forward(p);
        int o1 = 0, ob1 = H * 3, o2 = ob1 + H, ob2 = o2 + H * H, o3 = ob2 + H, ob3 = o3 + H;
        grad[ob3] += g;
        double[] dz2 = new double[H];
        for (int i = 0; i < H; i++) { grad[o3 + i] += g * h2[i]; dz2[i] = g * w3[i] * (1 - h2[i] * h2[i]); }
        double[] dh1 = new double[H];
        for (int i = 0; i < H; i++) { grad[ob2 + i] += dz2[i]; for (int j = 0; j < H; j++) { grad[o2 + i * H + j] += dz2[i] * h1[j]; dh1[j] += w2[i][j] * dz2[i]; } }
        for (int j = 0; j < H; j++) { double dz1 = dh1[j] * (1 - h1[j] * h1[j]); grad[ob1 + j] += dz1; for (int k = 0; k < 3; k++) grad[o1 + j * 3 + k] += dz1 * xin[k]; }
    }

    private static double[] shift(double[] p, int axis, double d) { double[] q = p.clone(); q[axis] += d; return q; }
    private static double[] along(double[] p, double[] n, double d) { return new double[]{p[0] + d * n[0], p[1] + d * n[1], p[2] + d * n[2]}; }

    /** Scaled PDE residual L²(∇²u − κ²u) at p. */
    double pde(double[] p) {
        double c = forward(p), lap = 0;
        for (int a = 0; a < 3; a++) lap += forward(shift(p, a, STEP)) + forward(shift(p, a, -STEP)) - 2 * c;
        lap /= STEP * STEP;
        return .09 * (lap - kappa * kappa * c);
    }

    double neumann(double[] p, double[] n) { return .3 * (forward(along(p, n, STEP)) - forward(along(p, n, -STEP))) / (2 * STEP); }

    /** Continual training: a few Adam steps on fresh collocation batches. */
    void train(double[][] dataX, double[] dataY, double[] dataW, int iterations, double lambdaPde, double lambdaBc) {
        double[] grad = new double[nParams];
        int bi = 32, bb = 32;
        double wsum = 0; for (double w : dataW) wsum += w;
        for (int it = 0; it < iterations; it++) {
            java.util.Arrays.fill(grad, 0);
            double dl = 0, pl = 0, bl = 0;
            for (int d = 0; d < dataX.length; d++) {
                double r = forward(dataX[d]) - dataY[d], w = dataW[d] / wsum;
                dl += w * r * r;
                backward(dataX[d], 2 * w * r, grad);
            }
            for (int k = 0; k < bi; k++) {
                double[] p = interior[rng.nextInt(interior.length)];
                double r = pde(p), g = 2 * lambdaPde * r / bi, s = .09 / (STEP * STEP);
                pl += r * r / bi;
                backward(p, g * (-6 * s - .09 * kappa * kappa), grad);
                for (int a = 0; a < 3; a++) { backward(shift(p, a, STEP), g * s, grad); backward(shift(p, a, -STEP), g * s, grad); }
            }
            for (int k = 0; k < bb; k++) {
                int idx = rng.nextInt(boundary.length);
                double[] p = boundary[idx], n = boundaryN[idx];
                double r = neumann(p, n), g = 2 * lambdaBc * r / bb, s = .3 / (2 * STEP);
                bl += r * r / bb;
                backward(along(p, n, STEP), g * s, grad); backward(along(p, n, -STEP), -g * s, grad);
            }
            adam(grad, 3e-3);
            dataRms = .9 * dataRms + .1 * Math.sqrt(dl); pdeRms = .9 * pdeRms + .1 * Math.sqrt(pl); bcRms = .9 * bcRms + .1 * Math.sqrt(bl);
            steps++;
        }
    }

    private void adam(double[] g, double lr) {
        t++;
        double b1c = 1 - Math.pow(.9, t), b2c = 1 - Math.pow(.999, t);
        int k = 0;
        for (int i = 0; i < H; i++) for (int j = 0; j < 3; j++) w1[i][j] -= upd(k++, g, lr, b1c, b2c);
        for (int i = 0; i < H; i++) b1[i] -= upd(k++, g, lr, b1c, b2c);
        for (int i = 0; i < H; i++) for (int j = 0; j < H; j++) w2[i][j] -= upd(k++, g, lr, b1c, b2c);
        for (int i = 0; i < H; i++) b2[i] -= upd(k++, g, lr, b1c, b2c);
        for (int i = 0; i < H; i++) w3[i] -= upd(k++, g, lr, b1c, b2c);
        b3 -= upd(k, g, lr, b1c, b2c);
    }

    private double upd(int k, double[] g, double lr, double b1c, double b2c) {
        double gk = Math.max(-10, Math.min(10, g[k]));
        m[k] = .9 * m[k] + .1 * gk; v[k] = .999 * v[k] + .001 * gk * gk;
        return lr * (m[k] / b1c) / (Math.sqrt(v[k] / b2c) + 1e-8);
    }

    /** Quality in [0,1] from the model's own misfit and physics residuals (no ground truth is claimed). */
    double quality() {
        if (steps < 200) return 0;
        return Math.max(0, 1 - 2 * dataRms) * Math.exp(-pdeRms / .5) * Math.exp(-bcRms / .5);
    }

    JSONObject save() throws JSONException {
        JSONArray a = new JSONArray();
        for (double[] r : w1) for (double x : r) a.put(x);
        for (double x : b1) a.put(x);
        for (double[] r : w2) for (double x : r) a.put(x);
        for (double x : b2) a.put(x);
        for (double x : w3) a.put(x);
        a.put(b3);
        return new JSONObject().put("version", 1).put("theta", a).put("steps", steps).put("data", dataRms).put("pde", pdeRms).put("bc", bcRms);
    }

    void load(JSONObject o) throws JSONException {
        if (o.optInt("version") != 1) return;
        JSONArray a = o.getJSONArray("theta");
        if (a.length() != nParams) return;
        int k = 0;
        for (double[] r : w1) for (int j = 0; j < r.length; j++) r[j] = a.getDouble(k++);
        for (int i = 0; i < H; i++) b1[i] = a.getDouble(k++);
        for (double[] r : w2) for (int j = 0; j < r.length; j++) r[j] = a.getDouble(k++);
        for (int i = 0; i < H; i++) b2[i] = a.getDouble(k++);
        for (int i = 0; i < H; i++) w3[i] = a.getDouble(k++);
        b3 = a.getDouble(k);
        steps = o.getLong("steps"); dataRms = o.getDouble("data"); pdeRms = o.getDouble("pde"); bcRms = o.getDouble("bc");
    }
}
