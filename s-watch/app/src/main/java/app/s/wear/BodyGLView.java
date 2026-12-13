package app.s.wear;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Solid, lit, skinned 3D body (OpenGL ES 2.0). Field and confidence are painted on the skin per vertex. */
final class BodyGLView extends GLSurfaceView implements GLSurfaceView.Renderer {
    private static final String BODY_VS =
            "uniform mat4 uVP; uniform mat4 uBones[22];\n" +
            "attribute vec3 aPos; attribute vec3 aNor; attribute vec3 aSkin; attribute vec2 aData;\n" +
            "varying vec3 vN; varying vec3 vW; varying vec2 vD; varying vec3 vR; varying float vB;\n" +
            // linear blend skinning with two bones per vertex (weights from tools/mh_body.py)
            "void main(){ mat4 m = uBones[int(aSkin.x + 0.5)] * aSkin.z + uBones[int(aSkin.y + 0.5)] * (1.0 - aSkin.z);\n" +
            " vec4 w = m * vec4(aPos, 1.0);\n" +
            " vW = w.xyz; vN = (m * vec4(aNor, 0.0)).xyz; vD = aData; vR = aPos; vB = aSkin.x; gl_Position = uVP * w; }\n";
    private static final String BODY_FS =
            "precision mediump float;\n" +
            "uniform vec3 uEye; uniform float uMode; uniform float uBlink; uniform float uSmile; uniform float uTalk; uniform float uTime; uniform float uHolo; uniform float uLine;\n" +
            "varying vec3 vN; varying vec3 vW; varying vec2 vD; varying vec3 vR; varying float vB;\n" +
            "vec3 diverging(float x){ vec3 mid = vec3(0.90,0.93,0.95); return x < 0.0 ? mix(mid, vec3(0.15,0.45,1.0), clamp(-x,0.0,1.0)) : mix(mid, vec3(1.0,0.40,0.22), clamp(x,0.0,1.0)); }\n" +
            "vec3 pulse(float x){ float t = clamp(x*0.5+0.5, 0.0, 1.0); return mix(vec3(0.35,0.08,0.16), vec3(1.0,0.33,0.33), t) + vec3(0.40,0.32,0.18)*pow(t,4.0); }\n" +
            "vec3 confmap(float c){ return mix(mix(vec3(0.33,0.34,0.42), vec3(0.98,0.78,0.30), clamp(c*2.0,0.0,1.0)), vec3(0.20,0.92,0.72), clamp(c*2.0-1.0,0.0,1.0)); }\n" +
            "void main(){\n" +
            " vec3 N = normalize(vN); vec3 V = normalize(uEye - vW); if (dot(N,V) < 0.0) N = -N;\n" +
            " bool holo = uHolo > 0.5; vec3 base = holo ? vec3(0.30,0.62,0.86) : vec3(0.86,0.85,0.90); vec3 fc = base; float amt = 0.0;\n" +
            " if (uMode > 0.5 && uMode < 1.5) { fc = diverging(vD.x * 1.4); amt = vD.y; }\n" +
            " else if (uMode > 1.5 && uMode < 2.5) { fc = pulse(vD.x); amt = vD.y; }\n" +
            " else if (uMode > 2.5) { fc = confmap(vD.x); amt = 1.0; }\n" +
            " if (uLine > 0.5) { vec3 lc = holo ? vec3(0.35,0.95,1.0) : mix(vec3(0.30,0.85,1.0), fc, clamp(amt,0.0,1.0));\n" +
            "  float fr = pow(1.0 - abs(dot(N,V)), 1.5); float fl = (uMode > 0.5 && uMode < 1.5) ? smoothstep(0.07, 0.0, abs(distance(vR, vec3(0.265, 0.90, 0.02)) - mod(uTime * 0.9, 2.2))) : 0.0;\n" +
            "  gl_FragColor = vec4(mix(lc, vec3(0.8,1.0,1.0), fl), (holo ? 0.30 : 0.10) + (holo ? 0.55 : 0.25) * fr + 0.6 * fl); return; }\n" +
            " vec3 albedo = mix(base, fc, clamp(amt,0.0,1.0) * (holo ? 0.35 : 0.95));\n" +
            " vec3 L1 = normalize(vec3(-0.45,0.80,0.60)); vec3 L2 = normalize(vec3(0.70,0.15,-0.45));\n" +
            " float wrap = max((dot(N,L1) + 0.30) / 1.30, 0.0); float back = max(dot(N,L2),0.0) * 0.30;\n" +
            " vec3 amb = mix(vec3(0.07,0.08,0.10), vec3(0.26,0.30,0.34), N.y*0.5+0.5);\n" +
            " vec3 H = normalize(L1 + V); float spec = pow(max(dot(N,H),0.0), 40.0) * 0.20;\n" +
            " float rim = pow(1.0 - max(dot(N,V),0.0), 3.0);\n" +
            " vec3 col = albedo * (amb + 0.78*wrap + back) + vec3(spec) + rim * vec3(0.30,0.80,0.90) * 0.40;\n" +
            // holographic body scan (layer "나"): dim translucent blue, bright fresnel edge, fine scan lines and a sweeping band
            " if (holo) { float fres = pow(1.0 - max(dot(N,V),0.0), 2.2);\n" +
            "  float lines = 0.5 + 0.5 * sin(vW.y * 260.0); float band = smoothstep(0.07, 0.0, abs(vW.y - (mod(uTime * 0.45, 2.4) - 0.2)));\n" +
            "  col = albedo * (0.22 + 0.62 * wrap) + vec3(0.30,0.92,1.0) * fres * 1.15 + vec3(0.20,0.80,1.0) * (0.06 * lines + 0.50 * band) + vec3(spec) * 0.6; }\n" +
            " else col += rim * vec3(0.25,0.85,1.0) * 0.25;\n" +
            // inverse reconstruction front: the single wrist lead is propagated back over the whole body (electric layer)
            " if (uMode > 0.5 && uMode < 1.5) { float d = distance(vR, vec3(0.265, 0.90, 0.02)); float front = mod(uTime * 0.9, 2.2);\n" +
            "  col += vec3(0.45,0.92,1.0) * smoothstep(0.07, 0.0, abs(d - front)) * 0.7 + vec3(0.2,0.6,1.0) * smoothstep(0.08, 0.0, d) * 0.6; }\n" +
            " gl_FragColor = vec4(col, 1.0); }\n";
    private static final String BG_VS = "attribute vec2 aPos; varying vec2 vP; void main(){ vP = aPos; gl_Position = vec4(aPos, 0.999, 1.0); }\n";
    /** HUD backdrop: deep navy, faint grid, cyan rings and a slowly turning magenta arc. Same formula in tools/Preview. */
    private static final String BG_FS = "precision mediump float; uniform vec2 uAspect; uniform float uTime; varying vec2 vP;\n" +
            "void main(){ vec2 p = vP * uAspect; vec2 q = p - vec2(0.0, 0.05); float r = length(q);\n" +
            " vec3 c = mix(vec3(0.035,0.075,0.17), vec3(0.006,0.012,0.035), smoothstep(0.0, 1.05, r));\n" +
            " vec2 g = abs(fract(p * 9.0) - 0.5); float grid = smoothstep(0.47, 0.5, max(g.x, g.y)) * 0.06 * (1.0 - smoothstep(0.25, 0.95, r));\n" +
            " float ring = smoothstep(0.005, 0.0, abs(r - 0.62)) * 0.16 + smoothstep(0.004, 0.0, abs(r - 0.82)) * 0.10;\n" +
            " float a = atan(q.y, q.x); float dash = step(0.55, fract(a * 9.549 + uTime * 0.05));\n" +
            " float mag = smoothstep(0.006, 0.0, abs(r - 0.72)) * step(0.2, sin(a * 2.0 + uTime * 0.25)) * 0.22;\n" +
            " gl_FragColor = vec4(c + vec3(0.20,0.80,1.0) * (grid + ring * (0.6 + 0.4 * dash)) + vec3(1.0,0.25,0.75) * mag, 1.0); }\n";
    private static final String SH_VS = "uniform mat4 uVP; attribute vec2 aPos; varying vec2 vP; void main(){ vP = aPos; gl_Position = uVP * vec4(aPos.x * 0.55, 0.002, aPos.y * 0.40, 1.0); }\n";
    private static final String SH_FS = "precision mediump float; varying vec2 vP; void main(){ float r = length(vP); float ringA = smoothstep(0.06, 0.0, abs(r - 0.82)) * 0.8 + smoothstep(0.05, 0.0, abs(r - 0.55)) * 0.45;\n" +
            " gl_FragColor = vec4(vec3(0.25,0.85,1.0), 0.18 * (1.0 - smoothstep(0.1, 1.0, r)) + ringA * 0.5); }\n";

    private final NativeScreen hud;
    private volatile Reconstruction recon;
    volatile int layer;
    private int body, bg, shadow, vbo, dataVbo, ibo, lineIbo, quad, indexCount, lineCount, uploaded = -1;
    private RenderMesh skin; private int[] fieldMap;
    private final float[] proj = new float[16], view = new float[16], vp = new float[16], bones = new float[BodyModel.JOINTS * 16];
    private float aspect = 1;
    private int viewW = 1, viewH = 1;
    /** Screen position (px) of every joint in the last frame, x0 y0 x1 y1 … ; NaN when behind the camera. */
    volatile float[] jointsPx = new float[0];

    /** Nearest joint to a tap within maxPx, or -1. */
    int pick(float x, float y, float maxPx) {
        float[] j = jointsPx; int best = -1; float bd = maxPx * maxPx;
        for (int i = 0; i + 1 < j.length; i += 2) { if (Float.isNaN(j[i])) continue; float dx = j[i] - x, dy = j[i + 1] - y, d = dx * dx + dy * dy; if (d < bd) { bd = d; best = i / 2; } }
        return best;
    }
    private float[] field, conf;
    private FloatBuffer data;
    private final Runnable tick = new Runnable() { public void run() { requestRender(); postDelayed(this, 33); } };

    BodyGLView(Context c, NativeScreen hud) {
        super(c);
        this.hud = hud;
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        setPreserveEGLContextOnPause(true);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    void setReconstruction(Reconstruction r) { recon = r; }

    void start() { removeCallbacks(tick); post(tick); }
    void stop() { removeCallbacks(tick); }

    @Override public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        body = program(BODY_VS, BODY_FS);
        bg = program(BG_VS, BG_FS);
        shadow = program(SH_VS, SH_FS);
        int[] b = new int[5];
        GLES20.glGenBuffers(5, b, 0);
        vbo = b[0]; dataVbo = b[1]; ibo = b[2]; quad = b[3]; lineIbo = b[4];
        if (skin == null) try (java.io.InputStream in = getContext().getAssets().open("body_mh.bin")) { skin = new RenderMesh(in); } catch (Exception e) { throw new RuntimeException(e); }
        FloatBuffer q = floats(new float[]{-1, -1, 1, -1, -1, 1, 1, 1});
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quad);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, 32, q, GLES20.GL_STATIC_DRAW);
        uploaded = -1;
    }

    private void upload(BodyMesh mesh) {
        RenderMesh m = skin;
        fieldMap = m.mapTo(mesh);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, m.vertex.length * 4, floats(m.vertex), GLES20.GL_STATIC_DRAW);
        field = new float[mesh.vertices]; conf = new float[mesh.vertices];
        data = ByteBuffer.allocateDirect(m.vertices * 8).order(ByteOrder.nativeOrder()).asFloatBuffer();
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, dataVbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, m.vertices * 8, data, GLES20.GL_DYNAMIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo);
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, m.tri.length * 2, shorts(m.tri), GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, lineIbo);
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, m.edge.length * 2, shorts(m.edge), GLES20.GL_STATIC_DRAW);
        indexCount = m.tri.length; lineCount = m.edge.length;
        uploaded = mesh.vertices;
    }

    private static ShortBuffer shorts(short[] s) {
        ShortBuffer b = ByteBuffer.allocateDirect(s.length * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
        b.put(s).position(0);
        return b;
    }

    @Override public void onSurfaceChanged(GL10 unused, int w, int h) {
        GLES20.glViewport(0, 0, w, h);
        viewW = w; viewH = h;
        aspect = w / (float) Math.max(1, h);
        Matrix.perspectiveM(proj, 0, 28, aspect, .5f, 30);
    }

    @Override public void onDrawFrame(GL10 unused) {
        GLES20.glClearColor(.006f, .012f, .035f, 1);
        float time = (android.os.SystemClock.uptimeMillis() % 3_600_000L) / 1000f;
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        // background
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glUseProgram(bg);
        GLES20.glUniform2f(GLES20.glGetUniformLocation(bg, "uAspect"), aspect >= 1 ? aspect : 1, aspect >= 1 ? 1 : 1 / aspect);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(bg, "uTime"), time);
        drawQuad(bg);
        Reconstruction r = recon;
        if (r == null) return;
        if (uploaded != r.mesh.vertices) upload(r.mesh);
        // camera
        float zoom = hud.zoom, angle = hud.angle;
        float tx = hud.focusX * .64f, ty = .64f + hud.focusY * .90f + .26f * Math.min(1, Math.max(0, hud.zoom - 1)); // frame the whole body above the card bar
        float dist = 7.7f / Math.max(.6f, zoom);
        float el = .10f;
        float ex = tx + dist * (float) (Math.sin(angle) * Math.cos(el)), ey = ty + dist * (float) Math.sin(el), ez = dist * (float) (Math.cos(angle) * Math.cos(el));
        Matrix.setLookAtM(view, 0, ex, ey, ez, tx, ty, 0, 0, 1, 0);
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0);
        long now = System.currentTimeMillis();
        double[][] rots = r.pose.rotations(now); double rootY = r.pose.rootOffset();
        PoseEstimator.skin(rots, rootY, bones);
        double[][] pos = PoseEstimator.positions(rots, rootY);
        float[] px = new float[pos.length * 2], v4 = new float[4];
        for (int j = 0; j < pos.length; j++) {
            Matrix.multiplyMV(v4, 0, vp, 0, new float[]{(float) pos[j][0], (float) pos[j][1], (float) pos[j][2], 1}, 0);
            if (v4[3] <= 0) { px[2 * j] = Float.NaN; px[2 * j + 1] = Float.NaN; continue; }
            px[2 * j] = (v4[0] / v4[3] * .5f + .5f) * viewW; px[2 * j + 1] = (1 - (v4[1] / v4[3] * .5f + .5f)) * viewH;
        }
        jointsPx = px;
        int mode = r.frame(now, layer, field, conf);
        data.position(0);
        for (int p : fieldMap) { data.put(field[p]); data.put(conf[p]); }
        data.position(0);
        // ground shadow
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(shadow);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(shadow, "uVP"), 1, false, vp, 0);
        drawQuad(shadow);
        GLES20.glDisable(GLES20.GL_BLEND);
        // body
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glUseProgram(body);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(body, "uVP"), 1, false, vp, 0);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(body, "uBones"), BodyModel.JOINTS, false, bones, 0);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(body, "uEye"), ex, ey, ez);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(body, "uMode"), mode);
        long up = android.os.SystemClock.uptimeMillis(); long ph = up % 4300;
        float blink = ph < 140 ? (float) Math.sin(Math.PI * ph / 140.0) : 0;
        float talk = hud.talking() ? (float) (.5 + .5 * Math.sin(up / 70.0)) * (float) (.6 + .4 * Math.sin(up / 173.0)) : 0;
        GLES20.glUniform1f(GLES20.glGetUniformLocation(body, "uBlink"), blink);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(body, "uSmile"), hud.mood());
        GLES20.glUniform1f(GLES20.glGetUniformLocation(body, "uTalk"), talk);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(body, "uTime"), time);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(body, "uHolo"), layer == 0 ? 1 : 0); // "나" layer = holographic body scan
        int aPos = GLES20.glGetAttribLocation(body, "aPos"), aNor = GLES20.glGetAttribLocation(body, "aNor"), aBone = GLES20.glGetAttribLocation(body, "aSkin"), aData = GLES20.glGetAttribLocation(body, "aData");
        int stride = RenderMesh.STRIDE * 4;
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo);
        GLES20.glEnableVertexAttribArray(aPos); GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, stride, 0);
        GLES20.glEnableVertexAttribArray(aNor); GLES20.glVertexAttribPointer(aNor, 3, GLES20.GL_FLOAT, false, stride, 12);
        GLES20.glEnableVertexAttribArray(aBone); GLES20.glVertexAttribPointer(aBone, 3, GLES20.GL_FLOAT, false, stride, 24);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, dataVbo);
        GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, 0, fieldMap.length * 8, data);
        GLES20.glEnableVertexAttribArray(aData); GLES20.glVertexAttribPointer(aData, 2, GLES20.GL_FLOAT, false, 8, 0);
        // solid skin pushed back slightly, then the scan wireframe on top
        GLES20.glUniform1f(GLES20.glGetUniformLocation(body, "uLine"), 0);
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL); GLES20.glPolygonOffset(1.5f, 2f);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo);
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, 0);
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(body, "uLine"), 1);
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE); GLES20.glDepthMask(false);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, lineIbo);
        GLES20.glDrawElements(GLES20.GL_LINES, lineCount, GLES20.GL_UNSIGNED_SHORT, 0);
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisableVertexAttribArray(aPos); GLES20.glDisableVertexAttribArray(aNor); GLES20.glDisableVertexAttribArray(aBone); GLES20.glDisableVertexAttribArray(aData);
    }

    private void drawQuad(int prog) {
        int a = GLES20.glGetAttribLocation(prog, "aPos");
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quad);
        GLES20.glEnableVertexAttribArray(a);
        GLES20.glVertexAttribPointer(a, 2, GLES20.GL_FLOAT, false, 8, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(a);
    }

    private static FloatBuffer floats(float[] f) {
        FloatBuffer b = ByteBuffer.allocateDirect(f.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(f).position(0);
        return b;
    }

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("shader: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    private static int program(String vs, String fs) {
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs));
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs));
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("link: " + GLES20.glGetProgramInfoLog(p));
        return p;
    }
}
