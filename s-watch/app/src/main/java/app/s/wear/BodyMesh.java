package app.s.wear;

import java.util.ArrayList;

/** Closed solid surface mesh of the body built from smooth tapered capsules and ellipsoids (rest pose). */
final class BodyMesh {
    static final int SLICES = 20, HALF_RINGS = 6, BODY_RINGS = 6;

    final float[] position, normal, bone; // xyz, xyz, bone index per vertex
    final short[] index;
    final boolean[] exterior;              // vertex is not buried inside another primitive
    final double[] area;                   // vertex share of surface area
    final double[][] quadPoint, quadNormal; // boundary quadrature: centroids/normals of exterior triangles
    final double[] quadArea;
    final int vertices;

    BodyMesh() {
        ArrayList<double[]> pos = new ArrayList<>(), nor = new ArrayList<>();
        ArrayList<Integer> bones = new ArrayList<>(), prim = new ArrayList<>(), idx = new ArrayList<>();
        for (int k = 0; k < BodyModel.PRIMITIVES.length; k++) {
            BodyModel.Primitive p = BodyModel.PRIMITIVES[k];
            int base = pos.size();
            int rings = 2 * HALF_RINGS + 1 + BODY_RINGS;
            for (int i = 0; i < rings; i++) {
                // lower cap rings 0..H (centre a), cylinder rings, upper cap rings (centre b)
                double lat, along = 0; boolean upper = i >= HALF_RINGS + BODY_RINGS;
                if (i <= HALF_RINGS) lat = -Math.PI / 2 + i * (Math.PI / 2) / HALF_RINGS;
                else if (!upper) { lat = 0; along = (double) (i - HALF_RINGS) / BODY_RINGS; }
                else lat = (i - HALF_RINGS - BODY_RINGS) * (Math.PI / 2) / HALF_RINGS;
                if (upper) along = 1;
                for (int j = 0; j <= SLICES; j++) {
                    double lon = 2 * Math.PI * j / SLICES;
                    double[] v = new double[3], n = new double[3];
                    if (p.type == 1) {
                        double t = -Math.PI / 2 + Math.PI * i / (rings - 1);
                        double cx = Math.cos(t) * Math.cos(lon), cy = Math.sin(t), cz = Math.cos(t) * Math.sin(lon);
                        v[0] = p.a[0] + p.radii[0] * cx; v[1] = p.a[1] + p.radii[1] * cy; v[2] = p.a[2] + p.radii[2] * cz;
                        n[0] = cx / p.radii[0]; n[1] = cy / p.radii[1]; n[2] = cz / p.radii[2];
                    } else {
                        double[] d = {p.b[0] - p.a[0], p.b[1] - p.a[1], p.b[2] - p.a[2]};
                        double len = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
                        for (int c = 0; c < 3; c++) d[c] /= len;
                        double[] u = perpendicular(d), w = cross(d, u);
                        double[] center = {p.a[0] + along * (p.b[0] - p.a[0]), p.a[1] + along * (p.b[1] - p.a[1]), p.a[2] + along * (p.b[2] - p.a[2])};
                        double r = p.r0 + along * (p.r1 - p.r0);
                        double cl = Math.cos(lat), sl = Math.sin(lat);
                        for (int c = 0; c < 3; c++) n[c] = cl * (Math.cos(lon) * u[c] + Math.sin(lon) * w[c]) + sl * d[c];
                        for (int c = 0; c < 3; c++) v[c] = center[c] + r * n[c] * (c == 2 ? p.depth : 1);
                        n[2] /= p.depth;
                    }
                    double l = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
                    for (int c = 0; c < 3; c++) n[c] /= l;
                    pos.add(v); nor.add(n); bones.add(p.bone); prim.add(k);
                }
            }
            for (int i = 0; i < rings - 1; i++) for (int j = 0; j < SLICES; j++) {
                int a = base + i * (SLICES + 1) + j, b = a + SLICES + 1;
                idx.add(a); idx.add(b); idx.add(a + 1);
                idx.add(a + 1); idx.add(b); idx.add(b + 1);
            }
        }
        vertices = pos.size();
        if (vertices > 65535) throw new IllegalStateException("mesh too large");
        position = new float[vertices * 3]; normal = new float[vertices * 3]; bone = new float[vertices];
        exterior = new boolean[vertices]; area = new double[vertices];
        for (int v = 0; v < vertices; v++) {
            double[] p = pos.get(v), n = nor.get(v);
            for (int c = 0; c < 3; c++) { position[v * 3 + c] = (float) p[c]; normal[v * 3 + c] = (float) n[c]; }
            bone[v] = bones.get(v);
            boolean ext = true;
            for (int k = 0; k < BodyModel.PRIMITIVES.length && ext; k++) if (k != prim.get(v) && BodyModel.PRIMITIVES[k].inside(p, .002)) ext = false;
            exterior[v] = ext;
        }
        index = new short[idx.size()];
        for (int i = 0; i < index.length; i++) index[i] = (short) (int) idx.get(i);
        ArrayList<double[]> qp = new ArrayList<>(), qn = new ArrayList<>(); ArrayList<Double> qa = new ArrayList<>();
        for (int i = 0; i < index.length; i += 3) {
            int a = index[i] & 0xffff, b = index[i + 1] & 0xffff, c = index[i + 2] & 0xffff;
            double[] pa = pos.get(a), pb = pos.get(b), pc = pos.get(c);
            double[] cr = cross(sub(pb, pa), sub(pc, pa));
            double ar = .5 * Math.sqrt(cr[0] * cr[0] + cr[1] * cr[1] + cr[2] * cr[2]) / 3;
            area[a] += ar; area[b] += ar; area[c] += ar;
            int owner = prim.get(a);
            if (3 * ar < 1e-12) continue;
            double[] na = nor.get(a), nb = nor.get(b), nc = nor.get(c);
            boolean mixed = !(exterior[a] && exterior[b] && exterior[c]);
            int sub = mixed ? 4 : 1;
            for (int i1 = 0; i1 < sub; i1++) for (int j1 = 0; j1 < sub - i1; j1++) for (int up = 0; up < 2; up++) {
                if (up == 1 && i1 + j1 >= sub - 1) continue;
                // barycentric centroid of the sub-triangle
                double wa, wb;
                if (up == 0) { wa = (i1 + 1.0 / 3) / sub; wb = (j1 + 1.0 / 3) / sub; }
                else { wa = (i1 + 2.0 / 3) / sub; wb = (j1 + 2.0 / 3) / sub; }
                double wc = 1 - wa - wb;
                double[] q = new double[3], nn = new double[3];
                for (int d = 0; d < 3; d++) { q[d] = wa * pa[d] + wb * pb[d] + wc * pc[d]; nn[d] = wa * na[d] + wb * nb[d] + wc * nc[d]; }
                boolean ext = true;
                for (int k = 0; k < BodyModel.PRIMITIVES.length && ext; k++) if (k != owner && BodyModel.PRIMITIVES[k].inside(q, 0)) ext = false;
                if (!ext) continue;
                double l = Math.sqrt(nn[0] * nn[0] + nn[1] * nn[1] + nn[2] * nn[2]);
                qp.add(q); qn.add(new double[]{nn[0] / l, nn[1] / l, nn[2] / l}); qa.add(3 * ar / (sub * sub));
            }
        }
        quadPoint = qp.toArray(new double[0][]); quadNormal = qn.toArray(new double[0][]);
        quadArea = new double[qa.size()];
        for (int i = 0; i < quadArea.length; i++) quadArea[i] = qa.get(i);
    }

    double[] vertex(int v) { return new double[]{position[v * 3], position[v * 3 + 1], position[v * 3 + 2]}; }
    double[] normalAt(int v) { return new double[]{normal[v * 3], normal[v * 3 + 1], normal[v * 3 + 2]}; }

    /** Every k-th exterior vertex pushed outward by offset: equivalent-source layer just outside the skin. */
    double[][] outerLayer(int stride, double offset) {
        ArrayList<double[]> out = new ArrayList<>();
        int count = 0;
        for (int v = 0; v < vertices; v++) {
            if (!exterior[v]) continue;
            if (count++ % stride != 0) continue;
            double[] p = vertex(v), n = normalAt(v);
            double[] q = {p[0] + offset * n[0], p[1] + offset * n[1], p[2] + offset * n[2]};
            boolean clear = true; // a source pushed into a neighbouring limb/torso would put a singularity inside the tissue
            for (BodyModel.Primitive pr : BodyModel.PRIMITIVES) if (pr.inside(q, -.025)) { clear = false; break; }
            if (clear) out.add(q);
        }
        return out.toArray(new double[0][]);
    }

    static double[] sub(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    static double[] cross(double[] a, double[] b) { return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
    static double[] perpendicular(double[] d) {
        double[] h = Math.abs(d[2]) < .9 ? new double[]{0, 0, 1} : new double[]{1, 0, 0};
        double[] u = cross(h, d); double l = Math.sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]);
        return new double[]{u[0] / l, u[1] / l, u[2] / l};
    }
}
