package com.ysmstudio;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Render + logika game (satu thread GL) untuk dunia .rbxl: terrain/parts streaming, bayangan, langit, karakter YSM. Satuan stud. */
public final class GameRenderer implements GLSurfaceView.Renderer {
    public final RbxlWorld world;
    public final Avatar avatar;
    public final Camera cam = new Camera();
    public final boolean lowEnd;

    // input dari thread UI
    public volatile float jx, jy;
    public volatile boolean jumpReq;
    public volatile float camDYaw, camDPitch, camZoom;
    public volatile boolean resetReq;
    public volatile int emoteReq = -2;
    public volatile double fps;
    public volatile int quality = 1;      // 0 rendah, 1 sedang, 2 tinggi
    public volatile int shadowMode = 1;   // 0 mati, 1 sedang(512), 2 tajam(1024)
    public volatile int viewCells = 4;
    public volatile float tagX, tagY; public volatile boolean tagOn;
    public volatile String posText = "";

    // Roblox: WalkSpeed 16, JumpPower 50, Gravity 196.2 stud/s^2
    static final double WALK = 16, JUMP = 50, GRAV = 196.2, STEP = 2.2, RAD = 1.0, AVATAR_H = 5.4;
    final double[] pos = new double[3];
    double vy, heading, vxs, vzs, speedNow;
    boolean onGround = true;
    double camDist = 13;
    final double[] camT = new double[3];

    // ---- GL ----
    private int pScene, pDepth, pSky, pModel;
    private int texAtlas, texModel, vboModel, ibo;
    private int fbo, fboTex, fboRb, shadowSize;
    private Model uploadedModel; private int uploadedVer = -1;
    public volatile int vw = 1, vh = 1;
    private long last;
    private final float[] fm = new float[16], fl = new float[16], fn = new float[9];
    private final double[] tmp = new double[16], tmp2 = new double[16], G = new double[16], lightVP = new double[16], lview = new double[16], lproj = new double[16];
    private double fpsAcc; private int fpsN;
    private int frame;
    final double[] sun = new double[3];
    float dayF = 1f;
    final float[] fogCol = new float[3], skyTop = new float[3], ambC = new float[3], sunC = new float[3];
    double viewDist = 600;

    static final class Cell {
        int[] vbo = new int[0], cnt = new int[0], vboT = new int[0], cntT = new int[0];
        double ox, oz, y0 = 1e9, y1 = -1e9, ex = RbxlWorld.CELL;
        int lod = -1;
        boolean pending;
    }
    static final class Built { long key; int type, lod; RbxlWorld.Out out; RbxlWorld.Mesh mesh; Cell proto; double ox, oz; }
    final HashMap<Long, Cell> cells = new HashMap<>(), tiles = new HashMap<>();
    Cell bigCell;
    final ConcurrentLinkedQueue<Built> done = new ConcurrentLinkedQueue<>();
    final LinkedBlockingQueue<long[]> reqs = new LinkedBlockingQueue<>();
    volatile boolean stop;
    Thread builder;
    int lastCX = Integer.MIN_VALUE, lastCZ = Integer.MIN_VALUE;
    final int TP = 32;

    public GameRenderer(Avatar a, RbxlWorld w, boolean lowEnd) {
        avatar = a; world = w; this.lowEnd = lowEnd;
        respawn();
        cam.fov = 70;
        cam.yaw = 180; cam.pitch = 16;
        setupLight();
    }

    void setupLight() {
        float clock = world.f.clockTime;
        double ang = (clock - 6) / 12.0 * Math.PI;
        double x = Math.cos(ang) * 0.9, y = Math.sin(ang) * 0.95 + (Math.sin(ang) > 0 ? 0.05 : 0), z = 0.38;
        double l = Math.sqrt(x * x + y * y + z * z);
        if (y < 0.15 && y > -0.3) y = Math.max(y, 0.15 - 0.0); // senja: matahari rendah
        sun[0] = x / l; sun[1] = Math.max(0.12, y) / l; sun[2] = z / l;
        double raw = Math.sin(ang);
        dayF = (float) Math.max(0.0, Math.min(1.0, (raw + 0.1) / 0.35));
        boolean night = raw < -0.1;
        if (night) { sun[0] = -0.4; sun[1] = 0.8; sun[2] = 0.3; double ll = Math.sqrt(0.16 + 0.64 + 0.09); sun[0] /= ll; sun[1] /= ll; sun[2] /= ll; }
        float warm = (float) Math.max(0, 1 - sun[1] * 1.6);
        float b = Math.min(1.4f, 0.6f + world.f.brightness * 0.16f);
        sunC[0] = (1.0f) * b * dayF * 0.82f + (night ? 0.12f : 0); sunC[1] = (0.93f - warm * 0.18f) * b * dayF * 0.82f + (night ? 0.14f : 0); sunC[2] = (0.82f - warm * 0.35f) * b * dayF * 0.82f + (night ? 0.26f : 0);
        float am = 0.34f + 0.2f * dayF;
        ambC[0] = am * (0.94f); ambC[1] = am * 0.99f; ambC[2] = am * 1.08f + (night ? 0.08f : 0);
        int fc = world.f.hasAtmosphere ? world.f.atmoColor : 0xC7D1E6;
        float fr = ((fc >> 16) & 255) / 255f, fg = ((fc >> 8) & 255) / 255f, fb = (fc & 255) / 255f;
        float nd = 0.06f + 0.94f * dayF;
        fogCol[0] = fr * nd; fogCol[1] = fg * nd; fogCol[2] = fb * nd;
        skyTop[0] = 0.20f * nd; skyTop[1] = 0.42f * nd; skyTop[2] = 0.82f * nd;
        viewDist = Math.max(viewCells * RbxlWorld.CELL + 60, world.ter != null ? 1900 : 0);
    }

    void respawn() {
        pos[0] = world.spawn[0]; pos[1] = world.spawn[1]; pos[2] = world.spawn[2];
        vy = 0; vxs = vzs = 0; heading = 0;
        camT[0] = pos[0]; camT[1] = pos[1] + 3; camT[2] = pos[2];
    }

    // ================= shader =================
    private static final String HP = "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n";
    private static final String VS_S =
        "uniform highp mat4 uMVP; uniform highp mat4 uLMVP;\n" +
        "attribute highp vec3 aPos; attribute vec4 aNM; attribute vec4 aCol; attribute vec2 aUV;\n" +
        "varying highp vec2 vPl; varying vec2 vUV; varying vec3 vN; varying vec4 vC; varying float vTile; varying float vMode; varying highp vec3 vSh; varying float vDist;\n" +
        "void main(){\n" +
        " vec3 n = (aNM.xyz * 255.0 - 128.0) / 127.0; float m = floor(aNM.w * 255.0 + 0.5);\n" +
        " vMode = m >= 128.0 ? 1.0 : 0.0; vTile = m >= 128.0 ? m - 128.0 : m;\n" +
        " vec3 an = abs(n); vec2 uv;\n" +
        " if (an.y >= an.x && an.y >= an.z) uv = aPos.xz; else if (an.x >= an.z) uv = vec2(aPos.z, -aPos.y); else uv = vec2(aPos.x, -aPos.y);\n" +
        " vPl = uv / 8.0; vUV = aUV * 4.0; vN = n; vC = aCol;\n" +
        " vec4 p = uMVP * vec4(aPos, 1.0); gl_Position = p; vDist = p.w;\n" +
        " vSh = (uLMVP * vec4(aPos, 1.0)).xyz * 0.5 + 0.5;\n" +
        "}";
    private static final String FS_S = HP +
        "uniform sampler2D uTex; uniform sampler2D uShadow; uniform vec3 uSun; uniform vec3 uSunCol; uniform vec3 uAmb; uniform vec3 uFog; uniform vec3 uSkyTop;\n" +
        "uniform float uFogDen; uniform float uShadowOn; uniform float uTexel; uniform float uAlphaCut;\n" +
        "varying highp vec2 vPl; varying vec2 vUV; varying vec3 vN; varying vec4 vC; varying float vTile; varying float vMode; varying highp vec3 vSh; varying float vDist;\n" +
        "float unpack(vec4 c){ return dot(c, vec4(1.0, 1.0/255.0, 1.0/65025.0, 1.0/16581375.0)); }\n" +
        "float shadowAt(vec2 o){ return unpack(texture2D(uShadow, vSh.xy + o)); }\n" +
        "void main(){\n" +
        " vec3 n = normalize(vN);\n" +
        " vec2 uv = fract(vMode > 0.5 ? vUV : vPl);\n" +
        " float t = floor(vTile + 0.5); vec2 org = vec2(mod(t, 8.0), floor(t / 8.0)) * 0.125;\n" +
        " vec4 tx = texture2D(uTex, org + (vec2(0.6) + uv * 62.8) / 512.0);\n" +
        " if (tx.a < uAlphaCut) discard;\n" +
        " float ndl = max(dot(n, uSun), 0.0);\n" +
        " float sh = 1.0;\n" +
        " if (uShadowOn > 0.5 && ndl > 0.0 && vSh.x > 0.02 && vSh.x < 0.98 && vSh.y > 0.02 && vSh.y < 0.98 && vSh.z < 1.0) {\n" +
        "   float z = vSh.z - 0.0035 - 0.004 * (1.0 - ndl);\n" +
        "   float s = 0.0; s += step(z, shadowAt(vec2(-uTexel, -uTexel))); s += step(z, shadowAt(vec2(uTexel, -uTexel))); s += step(z, shadowAt(vec2(-uTexel, uTexel))); s += step(z, shadowAt(vec2(uTexel, uTexel)));\n" +
        "   sh = 0.45 + 0.55 * (s * 0.25);\n" +
        "   float fade = smoothstep(0.35, 0.5, max(abs(vSh.x - 0.5), abs(vSh.y - 0.5))); sh = mix(sh, 1.0, fade);\n" +
        " }\n" +
        " vec3 lit = uAmb * (0.72 + 0.28 * n.y) + uSunCol * ndl * sh;\n" +
        " vec3 c = tx.rgb * vC.rgb * lit * 1.35;\n" +
        " float lum = dot(c, vec3(0.299, 0.587, 0.114)); c = mix(vec3(lum), c, 1.22);\n" +
        " c = c / (1.0 + max(c - 1.0, 0.0) * 0.6);\n" +
        " float fd = vDist * uFogDen; float f = 1.0 - exp(-fd * fd);\n" +
        " c = mix(c, uFog, clamp(f, 0.0, 1.0));\n" +
        " gl_FragColor = vec4(c, vC.a);\n" +
        "}";
    private static final String VS_D =
        "uniform highp mat4 uMVP; attribute highp vec3 aPos; attribute vec4 aNM; varying highp float vZ; varying float vM;\n" +
        "void main(){ vec4 p = uMVP * vec4(aPos, 1.0); gl_Position = p; vZ = p.z * 0.5 + 0.5; vM = aNM.w * 255.0; }";
    private static final String FS_D = HP +
        "varying highp float vZ; varying float vM;\n" +
        "void main(){ if (vM > 127.5) discard; highp float z = clamp(vZ, 0.0, 0.999999);\n" +
        " vec4 e = vec4(1.0, 255.0, 65025.0, 16581375.0) * z; e = fract(e); e -= e.yzww * vec4(1.0/255.0, 1.0/255.0, 1.0/255.0, 0.0); gl_FragColor = e; }";
    private static final String VS_D2 =
        "uniform highp mat4 uMVP; attribute highp vec3 aPos; varying highp float vZ;\n" +
        "void main(){ vec4 p = uMVP * vec4(aPos, 1.0); gl_Position = p; vZ = p.z * 0.5 + 0.5; }";
    private static final String FS_D2 = HP +
        "varying highp float vZ;\n" +
        "void main(){ highp float z = clamp(vZ, 0.0, 0.999999);\n" +
        " vec4 e = vec4(1.0, 255.0, 65025.0, 16581375.0) * z; e = fract(e); e -= e.yzww * vec4(1.0/255.0, 1.0/255.0, 1.0/255.0, 0.0); gl_FragColor = e; }";
    private static final String VS_K =
        "attribute vec2 aP; varying vec2 vP; void main(){ vP = aP; gl_Position = vec4(aP, 0.9999, 1.0); }";
    private static final String FS_K = HP +
        "uniform vec3 uR; uniform vec3 uU; uniform vec3 uF; uniform vec2 uT; uniform vec3 uSun; uniform vec3 uHor; uniform vec3 uTop; uniform float uDay; varying vec2 vP;\n" +
        "void main(){ vec3 d = normalize(uF + uR * vP.x * uT.x + uU * vP.y * uT.y);\n" +
        " float h = clamp(d.y, 0.0, 1.0); vec3 c = mix(uHor, uTop, pow(h, 0.55));\n" +
        " if (d.y < 0.0) c = mix(uHor, uHor * 0.85, clamp(-d.y * 4.0, 0.0, 1.0));\n" +
        " float s = max(dot(d, uSun), 0.0); c += vec3(1.0, 0.85, 0.6) * (pow(s, 24.0) * 0.28 + pow(s, 400.0) * 1.4) * uDay;\n" +
        " gl_FragColor = vec4(c, 1.0); }";
    private static final String VS_M =
        "uniform mat4 uMVP; uniform mat3 uNM; attribute vec3 aPos; attribute vec3 aNrm; attribute vec2 aUV; varying vec2 vUV; varying vec3 vN;\n" +
        "void main(){ vN = normalize(uNM * aNrm); vUV = aUV; gl_Position = uMVP * vec4(aPos, 1.0); }";
    private static final String FS_M = HP +
        "uniform sampler2D uTex; uniform vec3 uSun; uniform vec3 uSunCol; uniform vec3 uAmb; varying vec2 vUV; varying vec3 vN;\n" +
        "void main(){ vec4 c = texture2D(uTex, vUV); if (c.a < 0.1) discard;\n" +
        " vec3 n = normalize(vN); float ndl = max(dot(n, uSun), 0.0); float wr = 0.5 + 0.5 * n.y;\n" +
        " vec3 lit = uAmb * (0.7 + 0.3 * wr) * 1.1 + uSunCol * (ndl * 0.8 + 0.2 * max(dot(n, vec3(0.0, 1.0, 0.0)), 0.0));\n" +
        " vec3 o = c.rgb * lit * 1.25; float lum = dot(o, vec3(0.299, 0.587, 0.114)); o = mix(vec3(lum), o, 1.12);\n" +
        " gl_FragColor = vec4(o, 1.0); }";

    static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) android.util.Log.e("YSMWorld", "Shader gagal compile: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    static int program(String vs, String fs) {
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, vs));
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, fs));
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) android.util.Log.e("YSMWorld", "Program gagal link: " + GLES20.glGetProgramInfoLog(p));
        return p;
    }

    static int buf(float[] d) {
        int[] id = new int[1];
        GLES20.glGenBuffers(1, id, 0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, id[0]);
        FloatBuffer fb = ByteBuffer.allocateDirect(d.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(d).position(0);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, d.length * 4, fb, GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        return id[0];
    }

    static int bufI(int[] d) {
        int[] id = new int[1];
        GLES20.glGenBuffers(1, id, 0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, id[0]);
        IntBuffer ib = ByteBuffer.allocateDirect(d.length * 4).order(ByteOrder.nativeOrder()).asIntBuffer();
        ib.put(d).position(0);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, d.length * 4, ib, GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        return id[0];
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig c) {
        pScene = program(VS_S, FS_S);
        pDepth = program(VS_D, FS_D);
        pSky = program(VS_K, FS_K);
        pModel = program(VS_M, FS_M);
        pDepthM = program(VS_D2, FS_D2);
        // atlas
        int[] px = GameTex.atlas();
        Bitmap bm = Bitmap.createBitmap(GameTex.ATLAS, GameTex.ATLAS, Bitmap.Config.ARGB_8888);
        bm.setPixels(px, 0, GameTex.ATLAS, 0, 0, GameTex.ATLAS, GameTex.ATLAS);
        int[] id = new int[1];
        GLES20.glGenTextures(1, id, 0);
        texAtlas = id[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texAtlas);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bm, 0);
        bm.recycle();
        // index buffer quad
        short[] idx = new short[16383 * 6];
        for (int q = 0; q < 16383; q++) { int v = q * 4, o = q * 6; idx[o] = (short) v; idx[o + 1] = (short) (v + 1); idx[o + 2] = (short) (v + 2); idx[o + 3] = (short) v; idx[o + 4] = (short) (v + 2); idx[o + 5] = (short) (v + 3); }
        ShortBuffer sb = ByteBuffer.allocateDirect(idx.length * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
        sb.put(idx).position(0);
        GLES20.glGenBuffers(1, id, 0);
        ibo = id[0];
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo);
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, idx.length * 2, sb, GLES20.GL_STATIC_DRAW);
        // GL state lama tidak berlaku setelah context hilang
        cells.clear(); tiles.clear(); bigCell = null; done.clear(); reqs.clear();
        uploadedModel = null; uploadedVer = -1; texModel = 0; vboModel = 0; fbo = 0; shadowSize = 0;
        lastCX = lastCZ = Integer.MIN_VALUE;
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        last = System.nanoTime();
        startBuilder();
    }

    int pDepthM;

    void startBuilder() {
        stop = true;
        if (builder != null) builder.interrupt();
        stop = false;
        final RbxlWorld w = world;
        builder = new Thread(() -> {
            try {
                Built bb = new Built(); bb.type = 2; bb.out = w.buildBig(); done.add(bb);
                while (!stop) {
                    long[] r = reqs.take();
                    Built b = new Built(); b.key = r[0]; b.type = (int) r[1]; b.lod = (int) r[2];
                    int cx = (int) (r[0] >> 32), cz = (int) (long) (int) r[0];
                    if (b.type == 0) { b.out = w.buildCell(cx, cz, b.lod == 1); b.ox = (w.gx0 + cx) * (double) RbxlWorld.CELL; b.oz = (w.gz0 + cz) * (double) RbxlWorld.CELL; }
                    else { b.mesh = w.buildTerrain(cx, cz, b.lod == 0 ? 1 : b.lod == 1 ? 2 : 4); b.ox = (w.ter.x0 + cx * 32) * 4.0; b.oz = (w.ter.z0 + cz * 32) * 4.0; }
                    done.add(b);
                }
            } catch (InterruptedException ignored) {
            } catch (Throwable t) { android.util.Log.e("YSMWorld", "builder", t); }
        }, "rbxl-builder");
        builder.setPriority(Thread.NORM_PRIORITY - 1);
        builder.start();
    }

    public void release() { stop = true; if (builder != null) builder.interrupt(); }

    @Override
    public void onSurfaceChanged(GL10 gl, int w, int h) {
        vw = Math.max(1, w); vh = Math.max(1, h);
        GLES20.glViewport(0, 0, vw, vh);
    }

    // ================= streaming =================
    static long key(int a, int b) { return ((long) a << 32) | (b & 0xFFFFFFFFL); }

    void upload(Built b) {
        if (b.type == 2) { bigCell = fill(null, b.out, null, 0, 0); bigCell.lod = 0; return; }
        HashMap<Long, Cell> map = b.type == 0 ? cells : tiles;
        Cell old = map.get(b.key);
        Cell c;
        if (b.type == 0) c = fill(old, b.out, null, b.ox, b.oz); else c = fill(old, null, b.mesh, b.ox, b.oz);
        c.lod = b.lod; c.pending = false; c.ox = b.ox; c.oz = b.oz;
        map.put(b.key, c);
    }

    void free(Cell c) {
        if (c == null) return;
        int[] a = new int[1];
        for (int v : c.vbo) { a[0] = v; GLES20.glDeleteBuffers(1, a, 0); }
        for (int v : c.vboT) { a[0] = v; GLES20.glDeleteBuffers(1, a, 0); }
    }

    Cell fill(Cell old, RbxlWorld.Out out, RbxlWorld.Mesh mesh, double ox, double oz) {
        free(old);
        Cell c = new Cell();
        ArrayList<RbxlWorld.Mesh> op = new ArrayList<>(), tr = new ArrayList<>();
        if (out != null) { op.addAll(out.opaque); tr.addAll(out.trans); }
        if (mesh != null) op.add(mesh);
        c.vbo = new int[op.size()]; c.cnt = new int[op.size()]; c.vboT = new int[tr.size()]; c.cntT = new int[tr.size()];
        for (int i = 0; i < op.size(); i++) { c.vbo[i] = bufI(op.get(i).d); c.cnt[i] = op.get(i).verts; range(c, op.get(i)); }
        for (int i = 0; i < tr.size(); i++) { c.vboT[i] = bufI(tr.get(i).d); c.cntT[i] = tr.get(i).verts; range(c, tr.get(i)); }
        return c;
    }

    void range(Cell c, RbxlWorld.Mesh m) {
        for (int i = 1; i < m.d.length; i += 6) { float y = Float.intBitsToFloat(m.d[i]); if (y < c.y0) c.y0 = y; if (y > c.y1) c.y1 = y; }
    }

    void stream() {
        int pcx = (int) Math.floor(pos[0] / RbxlWorld.CELL) - world.gx0, pcz = (int) Math.floor(pos[2] / RbxlWorld.CELL) - world.gz0;
        Built b; int n = 0;
        while (n < 3 && (b = done.poll()) != null) { upload(b); n++; }
        if (pcx == lastCX && pcz == lastCZ && (frame & 15) != 0) return;
        lastCX = pcx; lastCZ = pcz;
        int R = viewCells;
        ArrayList<long[]> want = new ArrayList<>();
        for (int dz = -R; dz <= R; dz++) for (int dx = -R; dx <= R; dx++) {
            int ring = Math.max(Math.abs(dx), Math.abs(dz));
            int cx = pcx + dx, cz = pcz + dz;
            if (cx < 0 || cz < 0 || cx >= world.gw || cz >= world.gd) continue;
            int lod = ring <= 2 ? 0 : 1;
            long k = key(cx, cz);
            Cell c = cells.get(k);
            if (c != null && (c.lod == lod || c.pending)) continue;
            if (c == null) { c = new Cell(); c.pending = true; c.lod = -1; cells.put(k, c); }
            else c.pending = true;
            want.add(new long[]{k, 0, lod, ring});
        }
        if (world.ter != null) {
            int tcx = (int) Math.floor((pos[0] / 4.0 - world.ter.x0) / 32.0), tcz = (int) Math.floor((pos[2] / 4.0 - world.ter.z0) / 32.0);
            int RT = 15;
            int ntx = (world.ter.w + 31) / 32, ntz = (world.ter.d + 31) / 32;
            for (int dz = -RT; dz <= RT; dz++) for (int dx = -RT; dx <= RT; dx++) {
                int ring = Math.max(Math.abs(dx), Math.abs(dz));
                int tx = tcx + dx, tz = tcz + dz;
                if (tx < 0 || tz < 0 || tx >= ntx || tz >= ntz) continue;
                int lod = ring <= 2 ? 0 : ring <= 6 ? 1 : 2;
                long k = key(tx, tz);
                Cell c = tiles.get(k);
                if (c != null && (c.lod == lod || c.pending)) continue;
                if (c == null) { c = new Cell(); c.pending = true; c.lod = -1; tiles.put(k, c); } else c.pending = true;
                want.add(new long[]{k, 1, lod, ring - 1});
            }
        }
        Collections.sort(want, (a, bb) -> Long.compare(a[3], bb[3]));
        for (long[] w : want) reqs.add(new long[]{w[0], w[1], w[2]});
        // buang yang jauh
        for (Iterator<java.util.Map.Entry<Long, Cell>> it = cells.entrySet().iterator(); it.hasNext(); ) {
            java.util.Map.Entry<Long, Cell> e = it.next();
            int cx = (int) (e.getKey() >> 32), cz = (int) (long) (int) (long) e.getKey();
            if (Math.max(Math.abs(cx - pcx), Math.abs(cz - pcz)) > R + 2 && !e.getValue().pending) { free(e.getValue()); it.remove(); }
        }
    }

    // ================= logika =================
    void step(double dt) {
        if (resetReq) { resetReq = false; respawn(); }
        int er = emoteReq;
        if (er != -2) { emoteReq = -2; if (er == -1) avatar.stopEmote(); else avatar.playEmote(er); }
        cam.yaw += camDYaw; cam.pitch += camDPitch;
        camDYaw = 0; camDPitch = 0;
        cam.pitch = Math.max(-8, Math.min(80, cam.pitch));
        if (camZoom != 0) { camDist = Math.max(3.5, Math.min(60, camDist * (1 - camZoom))); camZoom = 0; }
        cam.nearV = 0.6; cam.farV = viewDist * 1.15;
        cam.update(vw, vh);
        double fx = -cam.view[2], fz = -cam.view[10], rx = cam.view[0], rz = cam.view[8];
        double fln = Math.hypot(fx, fz); if (fln < 1e-6) { fx = 0; fz = 1; fln = 1; }
        fx /= fln; fz /= fln;
        double rln = Math.hypot(rx, rz); if (rln < 1e-6) { rx = 1; rz = 0; rln = 1; }
        rx /= rln; rz /= rln;
        double ix = jx, iy = jy;
        double mag = Math.min(1, Math.hypot(ix, iy));
        boolean moving = mag > 0.12;
        double dx = 0, dz = 0;
        if (moving) { double l = Math.max(1e-6, Math.hypot(ix, iy)); dx = (fx * iy + rx * ix) / l; dz = (fz * iy + rz * ix) / l; }
        double sp = WALK * (moving ? (0.45 + 0.55 * mag) : 0);
        double acc = Math.min(1, dt * (onGround ? 16 : 4));
        vxs += (dx * sp - vxs) * acc; vzs += (dz * sp - vzs) * acc;
        speedNow = Math.hypot(vxs, vzs);
        // gerak horizontal dengan geser tiap sumbu
        double mv = speedNow * dt;
        double[] q = {pos[0] + vxs * dt, pos[1], pos[2] + vzs * dt};
        world.resolve(q, RAD, STEP);
        double tstep = Math.max(0.25, 1.9 * mv);
        double g = world.groundAt(q[0], q[2], pos[1], STEP, tstep);
        if (g > -1e8) { pos[0] = q[0]; pos[2] = q[2]; }
        else {
            double[] qx = {q[0], pos[1], pos[2]}; double gx = world.groundAt(qx[0], qx[2], pos[1], STEP, tstep);
            double[] qz = {pos[0], pos[1], q[2]}; double gz = world.groundAt(qz[0], qz[2], pos[1], STEP, tstep);
            if (gx > -1e8) pos[0] = qx[0]; else vxs = 0;
            if (gz > -1e8) pos[2] = qz[2]; else vzs = 0;
        }
        if (moving) {
            double target = Math.atan2(-dx, -dz);
            double d = target - heading;
            while (d > Math.PI) d -= 2 * Math.PI;
            while (d < -Math.PI) d += 2 * Math.PI;
            heading += d * Math.min(1, dt * 14);
        }
        double gnd = world.groundAt(pos[0], pos[2], pos[1], STEP, Math.max(STEP, 2.4));
        if (jumpReq) { jumpReq = false; if (onGround) { vy = JUMP; onGround = false; } }
        if (onGround && vy <= 0) {
            if (gnd > -1e8 && gnd >= pos[1] - 3.2) { pos[1] += (gnd - pos[1]) * Math.min(1, dt * 40); if (Math.abs(gnd - pos[1]) < 0.05) pos[1] = gnd; }
            else onGround = false;
        }
        if (!onGround) {
            double oldY = pos[1];
            vy -= GRAV * dt;
            if (vy < -300) vy = -300;
            pos[1] += vy * dt;
            double gg = world.groundAt(pos[0], pos[2], oldY, STEP, STEP);
            if (vy <= 0 && gg > -1e8 && pos[1] <= gg) { pos[1] = gg; vy = 0; onGround = true; }
        }
        if (pos[1] < world.spawn[1] - 1500 || Double.isNaN(pos[1])) respawn();
        avatar.update(dt, speedNow * 0.28, onGround, speedNow > 1.2, mag, vy * 0.28);
        double k = Math.min(1, dt * 12);
        camT[0] += (pos[0] - camT[0]) * k; camT[1] += (pos[1] + 3.0 - camT[1]) * Math.min(1, dt * 8); camT[2] += (pos[2] - camT[2]) * k;
        cam.tx = camT[0]; cam.ty = camT[1]; cam.tz = camT[2];
        cam.dist = camDist;
        cam.update(vw, vh);
        for (int i = 0; i < 14; i++) {
            double th = world.terrainH(cam.eye[0], cam.eye[2]);
            if (cam.eye[1] >= th + 1.2 || cam.pitch > 85) break;
            cam.pitch += 3;
            cam.update(vw, vh);
        }
        double[] sc = new double[3];
        if (cam.project(pos[0], pos[1] + AVATAR_H + 1.3, pos[2], sc)) { tagX = (float) sc[0]; tagY = (float) sc[1]; tagOn = true; } else tagOn = false;
        if ((frame & 7) == 0) posText = Math.round(pos[0]) + ", " + Math.round(pos[1]) + ", " + Math.round(pos[2]);
    }

    // ================= gambar =================
    @Override
    public void onDrawFrame(GL10 gl) {
        long now = System.nanoTime();
        double dt = Math.min(0.05, (now - last) / 1e9);
        last = now;
        frame++;
        fpsAcc += dt; fpsN++;
        if (fpsAcc >= 0.5) { fps = fpsN / fpsAcc; fpsAcc = 0; fpsN = 0; }
        step(dt);
        stream();
        boolean sh = shadowMode > 0 && !lowEnd || shadowMode > 0 && quality > 0;
        if (sh) renderShadow();
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glViewport(0, 0, vw, vh);
        GLES20.glClearColor(fogCol[0], fogCol[1], fogCol[2], 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        drawSky();
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        drawScene(sh, false);
        drawAvatar(false);
        drawScene(sh, true);
        if (lowEnd) {
            long el = (System.nanoTime() - now) / 1000000;
            if (el < 16) { try { Thread.sleep(16 - el); } catch (InterruptedException ignored) { } }
        }
    }

    private void drawSky() {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glUseProgram(pSky);
        double[] v = cam.view;
        GLES20.glUniform3f(GLES20.glGetUniformLocation(pSky, "uR"), (float) v[0], (float) v[4], (float) v[8]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(pSky, "uU"), (float) v[1], (float) v[5], (float) v[9]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(pSky, "uF"), (float) -v[2], (float) -v[6], (float) -v[10]);
        float t = (float) Math.tan(Math.toRadians(cam.fov) / 2);
        GLES20.glUniform2f(GLES20.glGetUniformLocation(pSky, "uT"), t * (float) vw / vh, t);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(pSky, "uSun"), (float) sun[0], (float) sun[1], (float) sun[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(pSky, "uHor"), fogCol[0], fogCol[1], fogCol[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(pSky, "uTop"), skyTop[0], skyTop[1], skyTop[2]);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(pSky, "uDay"), dayF);
        int a = GLES20.glGetAttribLocation(pSky, "aP");
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        FloatBuffer fb = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
        GLES20.glEnableVertexAttribArray(a);
        GLES20.glVertexAttribPointer(a, 2, GLES20.GL_FLOAT, false, 0, fb);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(a);
    }

    // ---- bayangan ----
    private void ensureShadow(int size) {
        if (fbo != 0 && shadowSize == size) return;
        int[] a = new int[1];
        if (fbo != 0) { a[0] = fbo; GLES20.glDeleteFramebuffers(1, a, 0); a[0] = fboTex; GLES20.glDeleteTextures(1, a, 0); a[0] = fboRb; GLES20.glDeleteRenderbuffers(1, a, 0); }
        GLES20.glGenTextures(1, a, 0); fboTex = a[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTex);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, size, size, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glGenRenderbuffers(1, a, 0); fboRb = a[0];
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, fboRb);
        GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16, size, size);
        GLES20.glGenFramebuffers(1, a, 0); fbo = a[0];
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, fboTex, 0);
        GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT, GLES20.GL_RENDERBUFFER, fboRb);
        shadowSize = size;
    }

    double shR;

    private void buildLight() {
        shR = shadowMode >= 2 ? 80 : 62;
        double cx = pos[0], cy = pos[1] + 2, cz = pos[2];
        double ex = cx + sun[0] * 300, ey = cy + sun[1] * 300, ez = cz + sun[2] * 300;
        double fx = cx - ex, fy = cy - ey, fz = cz - ez, fl = Math.sqrt(fx * fx + fy * fy + fz * fz);
        fx /= fl; fy /= fl; fz /= fl;
        double rx = -fz, ry = 0, rz = fx, rl = Math.sqrt(rx * rx + rz * rz);
        if (rl < 1e-6) { rx = 1; rz = 0; rl = 1; }
        rx /= rl; rz /= rl;
        double ux = ry * fz - rz * fy, uy = rz * fx - rx * fz, uz = rx * fy - ry * fx;
        double[] v = lview;
        v[0] = rx; v[4] = ry; v[8] = rz; v[12] = -(rx * ex + ry * ey + rz * ez);
        v[1] = ux; v[5] = uy; v[9] = uz; v[13] = -(ux * ex + uy * ey + uz * ez);
        v[2] = -fx; v[6] = -fy; v[10] = -fz; v[14] = (fx * ex + fy * ey + fz * ez);
        v[3] = 0; v[7] = 0; v[11] = 0; v[15] = 1;
        double n = 1, f = 700;
        for (int i = 0; i < 16; i++) lproj[i] = 0;
        lproj[0] = 1 / shR; lproj[5] = 1 / shR; lproj[10] = -2 / (f - n); lproj[14] = -(f + n) / (f - n); lproj[15] = 1;
        Mat.mul(lproj, 0, lview, 0, lightVP, 0);
    }

    private void renderShadow() {
        int size = shadowMode >= 2 ? 1024 : 512;
        ensureShadow(size);
        buildLight();
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
        GLES20.glViewport(0, 0, size, size);
        GLES20.glClearColor(1, 1, 1, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glUseProgram(pDepth);
        int aPos = GLES20.glGetAttribLocation(pDepth, "aPos"), aNM = GLES20.glGetAttribLocation(pDepth, "aNM"), uM = GLES20.glGetUniformLocation(pDepth, "uMVP");
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo);
        GLES20.glEnableVertexAttribArray(aPos); GLES20.glEnableVertexAttribArray(aNM);
        double lim = shR + 60;
        if (bigCell != null) drawCell(bigCell, uM, aPos, aNM, -1, -1, -1, lightVP, false);
        for (Cell c : cells.values()) {
            if (c.lod < 0 || c.vbo.length == 0) continue;
            if (c.ox + RbxlWorld.CELL < pos[0] - lim || c.ox > pos[0] + lim || c.oz + RbxlWorld.CELL < pos[2] - lim || c.oz > pos[2] + lim) continue;
            drawCell(c, uM, aPos, aNM, -1, -1, -1, lightVP, false);
        }
        for (Cell c : tiles.values()) {
            if (c.lod != 0 && c.lod != 1 || c.vbo.length == 0) continue;
            if (c.ox + 128 < pos[0] - lim || c.ox > pos[0] + lim || c.oz + 128 < pos[2] - lim || c.oz > pos[2] + lim) continue;
            drawCell(c, uM, aPos, aNM, -1, -1, -1, lightVP, false);
        }
        GLES20.glDisableVertexAttribArray(aPos); GLES20.glDisableVertexAttribArray(aNM);
        drawAvatar(true);
    }

    // ---- frustum ----
    private final double[][] fp = new double[6][4];

    private void frustum() {
        double[] m = cam.vp;
        for (int i = 0; i < 6; i++) {
            int r = i >> 1; double s = (i & 1) == 0 ? 1 : -1;
            for (int k = 0; k < 4; k++) fp[i][k] = m[k * 4 + 3] + s * m[k * 4 + r];
        }
    }

    private boolean visible(Cell c) {
        double x0 = c.ox, x1 = c.ox + c.ex, z0 = c.oz, z1 = c.oz + c.ex, y0 = c.y0, y1 = c.y1;
        if (y0 > y1) return false;
        for (int i = 0; i < 6; i++) {
            double[] p = fp[i];
            double px = p[0] >= 0 ? x1 : x0, py = p[1] >= 0 ? y1 : y0, pz = p[2] >= 0 ? z1 : z0;
            if (p[0] * px + p[1] * py + p[2] * pz + p[3] < 0) return false;
        }
        return true;
    }

    private void setMat(int loc, double[] m, double ox, double oz, float[] tmpf) {
        for (int i = 0; i < 16; i++) tmpf[i] = (float) m[i];
        for (int r = 0; r < 4; r++) tmpf[12 + r] = (float) (m[12 + r] + ox * m[r] + oz * m[8 + r]);
        GLES20.glUniformMatrix4fv(loc, 1, false, tmpf, 0);
    }

    private void drawCell(Cell c, int uMVP, int aPos, int aNM, int aCol, int aUV, int uLM, double[] vpm, boolean trans) {
        setMat(uMVP, vpm, c.ox, c.oz, fm);
        if (uLM >= 0) setMat(uLM, lightVP, c.ox, c.oz, fl);
        int[] ids = trans ? c.vboT : c.vbo, cn = trans ? c.cntT : c.cnt;
        for (int i = 0; i < ids.length; i++) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[i]);
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 24, 0);
            GLES20.glVertexAttribPointer(aNM, 4, GLES20.GL_UNSIGNED_BYTE, true, 24, 12);
            if (aCol >= 0) GLES20.glVertexAttribPointer(aCol, 4, GLES20.GL_UNSIGNED_BYTE, true, 24, 16);
            if (aUV >= 0) GLES20.glVertexAttribPointer(aUV, 2, GLES20.GL_UNSIGNED_SHORT, true, 24, 20);
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, cn[i] / 4 * 6, GLES20.GL_UNSIGNED_SHORT, 0);
        }
    }

    private void drawScene(boolean shadows, boolean trans) {
        GLES20.glUseProgram(pScene);
        frustum();
        int p = pScene;
        int aPos = GLES20.glGetAttribLocation(p, "aPos"), aNM = GLES20.glGetAttribLocation(p, "aNM"), aCol = GLES20.glGetAttribLocation(p, "aCol"), aUV = GLES20.glGetAttribLocation(p, "aUV");
        int uMVP = GLES20.glGetUniformLocation(p, "uMVP"), uLM = GLES20.glGetUniformLocation(p, "uLMVP");
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uSun"), (float) sun[0], (float) sun[1], (float) sun[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uSunCol"), sunC[0], sunC[1], sunC[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uAmb"), ambC[0], ambC[1], ambC[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uFog"), fogCol[0], fogCol[1], fogCol[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uSkyTop"), skyTop[0], skyTop[1], skyTop[2]);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(p, "uFogDen"), (float) (2.0 / viewDist));
        GLES20.glUniform1f(GLES20.glGetUniformLocation(p, "uShadowOn"), shadows ? 1f : 0f);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(p, "uTexel"), shadowSize > 0 ? 1.0f / shadowSize : 0.002f);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(p, "uAlphaCut"), trans ? 0.05f : 0.4f);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texAtlas);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(p, "uTex"), 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, shadows ? fboTex : texAtlas);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(p, "uShadow"), 1);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo);
        GLES20.glEnableVertexAttribArray(aPos); GLES20.glEnableVertexAttribArray(aNM); GLES20.glEnableVertexAttribArray(aCol); GLES20.glEnableVertexAttribArray(aUV);
        if (trans) { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false); }
        if (bigCell != null) drawCell(bigCell, uMVP, aPos, aNM, aCol, aUV, uLM, cam.vp, trans);
        if (!trans) for (Cell c : tiles.values()) { if (c.lod < 0 || c.vbo.length == 0 || !visibleT(c)) continue; drawCell(c, uMVP, aPos, aNM, aCol, aUV, uLM, cam.vp, false); }
        for (Cell c : cells.values()) {
            if (c.lod < 0) continue;
            if (trans ? c.vboT.length == 0 : c.vbo.length == 0) continue;
            if (!visible(c)) continue;
            drawCell(c, uMVP, aPos, aNM, aCol, aUV, uLM, cam.vp, trans);
        }
        if (trans) { GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND); }
        GLES20.glDisableVertexAttribArray(aPos); GLES20.glDisableVertexAttribArray(aNM); GLES20.glDisableVertexAttribArray(aCol); GLES20.glDisableVertexAttribArray(aUV);
    }

    private boolean visibleT(Cell c) { double e = c.ex; c.ex = 128; boolean v = visible(c); c.ex = e; return v; }

    // ---- avatar ----
    private void uploadAvatar(Model m) {
        if (m != uploadedModel || m.geomVersion != uploadedVer) {
            if (m.vertexData == null) m.buildGeometry();
            if (m.vertexData != null && m.vertexData.length > 0) {
                int[] id = new int[1];
                if (vboModel != 0) { id[0] = vboModel; GLES20.glDeleteBuffers(1, id, 0); }
                vboModel = buf(m.vertexData);
                m.vertexData = null;
            }
            uploadedModel = m; uploadedVer = m.geomVersion;
        }
        if (texModel == 0) {
            byte[] b = avatar.proj.files.get(avatar.proj.texPath);
            Bitmap bmp = null;
            if (b != null) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(b, 0, b.length, o);
                int s = 1;
                while (Math.max(o.outWidth, o.outHeight) / s > (lowEnd ? 1024 : 2048)) s *= 2;
                o = new BitmapFactory.Options(); o.inSampleSize = s;
                bmp = BitmapFactory.decodeByteArray(b, 0, b.length, o);
            }
            if (bmp == null) { bmp = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888); bmp.eraseColor(0xFFCCCCCC); }
            int[] id = new int[1];
            GLES20.glGenTextures(1, id, 0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
            bmp.recycle();
            texModel = id[0];
        }
    }

    private void drawAvatar(boolean depth) {
        Studio st = avatar.st;
        Model m = st.model;
        double[] w;
        synchronized (st) {
            if (m == null || m.building) return;
            w = st.world.clone();
        }
        uploadAvatar(m);
        if (vboModel == 0 || texModel == 0) return;
        int n = m.bones.size();
        if (w.length < n * 16) return;
        double s = AVATAR_H / Math.max(8.0, avatar.heightPx), c = Math.cos(heading), sn = Math.sin(heading);
        for (int i = 0; i < 16; i++) G[i] = 0;
        G[0] = c * s; G[2] = -sn * s;
        G[5] = s;
        G[8] = sn * s; G[10] = c * s;
        G[12] = pos[0]; G[13] = pos[1]; G[14] = pos[2]; G[15] = 1;
        int prog = depth ? pDepthM : pModel;
        GLES20.glUseProgram(prog);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboModel);
        int aPos = GLES20.glGetAttribLocation(prog, "aPos");
        int aNrm = depth ? -1 : GLES20.glGetAttribLocation(prog, "aNrm"), aUV = depth ? -1 : GLES20.glGetAttribLocation(prog, "aUV");
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 32, 0);
        int uMVP = GLES20.glGetUniformLocation(prog, "uMVP"), uNM = depth ? -1 : GLES20.glGetUniformLocation(prog, "uNM");
        if (!depth) {
            GLES20.glEnableVertexAttribArray(aNrm); GLES20.glEnableVertexAttribArray(aUV);
            GLES20.glVertexAttribPointer(aNrm, 3, GLES20.GL_FLOAT, false, 32, 12);
            GLES20.glVertexAttribPointer(aUV, 2, GLES20.GL_FLOAT, false, 32, 24);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texModel);
            GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uTex"), 0);
            GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "uSun"), (float) sun[0], (float) sun[1], (float) sun[2]);
            GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "uSunCol"), sunC[0], sunC[1], sunC[2]);
            GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "uAmb"), ambC[0], ambC[1], ambC[2]);
        }
        double[] vpm = depth ? lightVP : cam.vp;
        for (int i = 0; i < n; i++) {
            Model.Bone b = m.bones.get(i);
            if (!b.visible || b.vboCount == 0) continue;
            Mat.mul(G, 0, w, i * 16, tmp, 0);
            boolean bad = false;
            for (int k = 0; k < 12; k++) if (Double.isNaN(tmp[k])) bad = true;
            if (bad) continue;
            Mat.mul(vpm, 0, tmp, 0, tmp2, 0);
            for (int k = 0; k < 16; k++) fm[k] = (float) tmp2[k];
            GLES20.glUniformMatrix4fv(uMVP, 1, false, fm, 0);
            if (!depth) {
                for (int r = 0; r < 3; r++) for (int cc = 0; cc < 3; cc++) fn[cc * 3 + r] = (float) (tmp[cc * 4 + r] / s);
                GLES20.glUniformMatrix3fv(uNM, 1, false, fn, 0);
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, b.vboStart, b.vboCount);
        }
        GLES20.glDisableVertexAttribArray(aPos);
        if (!depth) { GLES20.glDisableVertexAttribArray(aNrm); GLES20.glDisableVertexAttribArray(aUV); }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
    }
}
