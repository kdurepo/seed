package app.s.wear;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * Display mesh: the MakeHuman hm08 base body (CC0), decimated and retargeted onto BodyModel.REST with
 * two-bone skin weights by tools/mh_body.py. Physics stays on BodyMesh; each display vertex reads the
 * field of its nearest exterior physics vertex.
 */
final class RenderMesh {
    static final int STRIDE = 9; // x y z, nx ny nz, bone1 bone2 weight1
    final float[] vertex;
    final short[] tri, edge;
    final int vertices;

    RenderMesh(InputStream in) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] buf = new byte[1 << 16]; int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        ByteBuffer b = ByteBuffer.wrap(o.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
        if (b.get() != 'M' || b.get() != 'H' || b.get() != 'B' || b.get() != '1') throw new IllegalArgumentException("body mesh");
        int nv = b.getInt(), nt = b.getInt(), ne = b.getInt();
        vertices = nv; vertex = new float[nv * STRIDE];
        for (int v = 0; v < nv; v++) {
            int k = v * STRIDE;
            for (int c = 0; c < 6; c++) vertex[k + c] = b.getFloat();
            vertex[k + 6] = b.get() & 0xff; vertex[k + 7] = b.get() & 0xff; b.get(); b.get();
            vertex[k + 8] = b.getFloat();
        }
        tri = new short[nt * 3]; for (int i = 0; i < tri.length; i++) tri[i] = b.getShort();
        edge = new short[ne * 2]; for (int i = 0; i < edge.length; i++) edge[i] = b.getShort();
    }

    /** For every display vertex, the nearest exterior vertex of the physics mesh (uniform grid search). */
    int[] mapTo(BodyMesh mesh) {
        final double cell = .05;
        HashMap<Long, ArrayList<Integer>> grid = new HashMap<>();
        for (int v = 0; v < mesh.vertices; v++) {
            if (!mesh.exterior[v]) continue;
            grid.computeIfAbsent(key(mesh.position[v * 3], mesh.position[v * 3 + 1], mesh.position[v * 3 + 2], cell), k -> new ArrayList<>()).add(v);
        }
        int[] map = new int[vertices];
        for (int v = 0; v < vertices; v++) {
            float x = vertex[v * STRIDE], y = vertex[v * STRIDE + 1], z = vertex[v * STRIDE + 2];
            int bone = (int) vertex[v * STRIDE + 6];
            int best = 0; double bd = Double.MAX_VALUE;
            for (int r = 1; r <= 6 && bd == Double.MAX_VALUE; r++) {
                long cx = Math.round(Math.floor(x / cell)), cy = Math.round(Math.floor(y / cell)), cz = Math.round(Math.floor(z / cell));
                for (long i = cx - r; i <= cx + r; i++) for (long j = cy - r; j <= cy + r; j++) for (long k = cz - r; k <= cz + r; k++) {
                    ArrayList<Integer> list = grid.get(pack(i, j, k));
                    if (list == null) continue;
                    for (int p : list) {
                        double dx = mesh.position[p * 3] - x, dy = mesh.position[p * 3 + 1] - y, dz = mesh.position[p * 3 + 2] - z;
                        double d = dx * dx + dy * dy + dz * dz + ((int) mesh.bone[p] == bone ? 0 : .0025); // prefer the same bone
                        if (d < bd) { bd = d; best = p; }
                    }
                }
            }
            map[v] = best;
        }
        return map;
    }

    private static long key(double x, double y, double z, double cell) { return pack(Math.round(Math.floor(x / cell)), Math.round(Math.floor(y / cell)), Math.round(Math.floor(z / cell))); }
    private static long pack(long i, long j, long k) { return ((i + 1000) << 40) | ((j + 1000) << 20) | (k + 1000); }
}
