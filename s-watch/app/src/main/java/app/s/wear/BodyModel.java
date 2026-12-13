package app.s.wear;

/**
 * Anatomical rest-pose model in metres. +y up, +z anterior (towards the viewer), +x = subject's LEFT.
 * Joints double as nodes of the Kirchhoff volume-conductor network; primitives build the solid mesh.
 */
final class BodyModel {
    private BodyModel() {}

    static final int PELVIS = 0, SPINE = 1, CHEST = 2, NECK = 3, HEAD = 4,
            L_SH = 5, L_EL = 6, L_WR = 7, L_HA = 8, R_SH = 9, R_EL = 10, R_WR = 11, R_HA = 12,
            L_HIP = 13, L_KN = 14, L_AN = 15, L_FT = 16, R_HIP = 17, R_KN = 18, R_AN = 19, R_FT = 20, HEART = 21;
    static final int JOINTS = 22;

    static final String[] NAME = {Txt.s(R.string.t_bodymo_339bf7), Txt.s(R.string.t_bodymo_11ea1e), Txt.s(R.string.t_bodymo_d84bfc), Txt.s(R.string.t_bodymo_5664a6), Txt.s(R.string.t_bodymo_75b9f2), Txt.s(R.string.t_bodymo_72a5a9), Txt.s(R.string.t_bodymo_9bf07b), Txt.s(R.string.t_bodymo_cd79b9), Txt.s(R.string.t_bodymo_d210c1), Txt.s(R.string.t_bodymo_540e9b), Txt.s(R.string.t_bodymo_2aca99), Txt.s(R.string.t_bodymo_bc173d), Txt.s(R.string.t_bodymo_87b72a),
            Txt.s(R.string.t_bodymo_bdac2e), Txt.s(R.string.t_bodymo_38040f), Txt.s(R.string.t_bodymo_5efe9e), Txt.s(R.string.t_bodymo_925ca8), Txt.s(R.string.t_bodymo_ac9eb9), Txt.s(R.string.t_bodymo_e28c6f), Txt.s(R.string.t_bodymo_4f5a77), Txt.s(R.string.t_bodymo_d40feb), Txt.s(R.string.t_bodymo_342af6)};

    static final int[] PARENT = {-1, 0, 1, 2, 3, 2, 5, 6, 7, 2, 9, 10, 11, 0, 13, 14, 15, 0, 17, 18, 19, 2};

    static final double[][] REST = {
            {0, .95, 0}, {0, 1.12, 0}, {0, 1.33, 0}, {0, 1.50, 0}, {0, 1.64, .01},
            {.20, 1.44, 0}, {.24, 1.16, -.01}, {.265, .90, .02}, {.27, .79, .03},
            {-.20, 1.44, 0}, {-.24, 1.16, -.01}, {-.265, .90, .02}, {-.27, .79, .03},
            {.095, .92, 0}, {.10, .50, .01}, {.095, .085, -.01}, {.10, .02, .15},
            {-.095, .92, 0}, {-.10, .50, .01}, {-.095, .085, -.01}, {-.10, .02, .15},
            {.035, 1.30, .05}};

    /** Mesh primitive. type 0 = tapered capsule from a to b; type 1 = ellipsoid at a with radii r. Bound rigidly to bone. */
    static final class Primitive {
        final int type, bone; final double[] a, b; final double r0, r1, depth; final double[] radii;
        Primitive(int type, int bone, double[] a, double[] b, double r0, double r1, double depth, double[] radii) {
            this.type = type; this.bone = bone; this.a = a; this.b = b; this.r0 = r0; this.r1 = r1; this.depth = depth; this.radii = radii;
        }
        boolean inside(double[] p, double margin) {
            if (type == 1) {
                double x = (p[0] - a[0]) / (radii[0] - margin), y = (p[1] - a[1]) / (radii[1] - margin), z = (p[2] - a[2]) / (radii[2] - margin);
                return x * x + y * y + z * z < 1;
            }
            double[] d = {b[0] - a[0], b[1] - a[1], b[2] - a[2]};
            double l2 = d[0] * d[0] + d[1] * d[1] + d[2] * d[2];
            double t = Math.max(0, Math.min(1, ((p[0] - a[0]) * d[0] + (p[1] - a[1]) * d[1] + (p[2] - a[2]) * d[2]) / l2));
            double ex = p[0] - a[0] - t * d[0], ey = p[1] - a[1] - t * d[1], ez = (p[2] - a[2] - t * d[2]) / depth;
            double r = r0 + (r1 - r0) * t - margin;
            return ex * ex + ey * ey + ez * ez < r * r;
        }
    }

    static Primitive capsule(int bone, int from, int to, double r0, double r1, double depth) {
        return new Primitive(0, bone, REST[from], REST[to], r0, r1, depth, null);
    }

    static Primitive ellipsoid(int bone, double[] c, double rx, double ry, double rz) {
        return new Primitive(1, bone, c, null, 0, 0, 1, new double[]{rx, ry, rz});
    }

    static final Primitive[] PRIMITIVES = {
            ellipsoid(PELVIS, new double[]{0, .95, -.005}, .175, .12, .115),
            capsule(PELVIS, PELVIS, SPINE, .158, .142, .74),
            capsule(SPINE, SPINE, CHEST, .142, .168, .72),
            ellipsoid(CHEST, new double[]{0, 1.35, .005}, .195, .145, .125),
            capsule(CHEST, CHEST, NECK, .066, .056, 1),
            capsule(NECK, NECK, HEAD, .055, .05, 1),
            ellipsoid(NECK, new double[]{0, 1.665, .012}, .088, .112, .1),
            capsule(CHEST, CHEST, L_SH, .08, .068, .85),
            capsule(L_SH, L_SH, L_EL, .062, .046, 1),
            capsule(L_EL, L_EL, L_WR, .047, .032, .85),
            capsule(L_WR, L_WR, L_HA, .036, .03, .5),
            capsule(CHEST, CHEST, R_SH, .08, .068, .85),
            capsule(R_SH, R_SH, R_EL, .062, .046, 1),
            capsule(R_EL, R_EL, R_WR, .047, .032, .85),
            capsule(R_WR, R_WR, R_HA, .036, .03, .5),
            capsule(L_HIP, L_HIP, L_KN, .096, .064, 1),
            capsule(L_KN, L_KN, L_AN, .062, .04, 1),
            capsule(L_AN, L_AN, L_FT, .042, .034, .7),
            capsule(R_HIP, R_HIP, R_KN, .096, .064, 1),
            capsule(R_KN, R_KN, R_AN, .062, .04, 1),
            capsule(R_AN, R_AN, R_FT, .042, .034, .7),
    };

    static double[] sub3(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }

    static double dist(double[] a, double[] b) { double x = a[0] - b[0], y = a[1] - b[1], z = a[2] - b[2]; return Math.sqrt(x * x + y * y + z * z); }

    /** Mean cross-section radius of the tissue between joint and its parent, used for conductances. */
    static double segmentArea(int child) {
        int parent = PARENT[child];
        double best = 0;
        for (Primitive p : PRIMITIVES) {
            if (p.type != 0) continue;
            if ((p.a == REST[parent] && p.b == REST[child]) || (p.a == REST[child] && p.b == REST[parent])) {
                double r = .5 * (p.r0 + p.r1); best = Math.PI * r * r * p.depth;
            }
        }
        if (best > 0) return best;
        if (child == HEART) return Math.PI * .07 * .07;
        if (child == L_HIP || child == R_HIP) return Math.PI * .10 * .08;
        if (child == HEAD) return Math.PI * .05 * .05;
        return Math.PI * .05 * .05;
    }
}
