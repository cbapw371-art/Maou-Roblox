package com.ysmstudio;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Mengubah blockstate + model JSON Minecraft (dari JAR mod, mis. Yuushya) menjadi quad siap render. */
public final class McBake {
    public static final class Quad {
        public float[] v = new float[20]; // 4 x (x,y,z,u,v); x,y,z dalam blok 0..1, uv lokal tekstur 0..1 (v ke bawah)
        public int tex, cull = -1;
        public boolean tint;
        public float shade = 1;
    }

    public static final class State {
        public String key, name;
        public Quad[] quads = new Quad[0];
        public int faceMask;      // bit d: ada quad penuh di sisi d (calon penutup)
        public int solidFaces;    // faceMask yang teksturnya opak
        public boolean solid, fluid, air, cutout;
        public float[] box = {0, 0, 0, 1, 1, 1};
    }

    public final ZipFile jar;
    public final ArrayList<String> texKeys = new ArrayList<>();
    final HashMap<String, Integer> texIdx = new HashMap<>();
    public final ArrayList<State> states = new ArrayList<>();
    final HashMap<String, Integer> stateIdx = new HashMap<>();
    final HashMap<String, Object> jsonCache = new HashMap<>();
    public int missing;

    public McBake(ZipFile jar) {
        this.jar = jar;
        State air = new State(); air.key = "minecraft:air"; air.name = "minecraft:air"; air.air = true;
        states.add(air); stateIdx.put(air.key, 0);
    }

    static final int[][] DIR = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
    static final String[] DN = {"down", "up", "north", "south", "west", "east"};

    int tex(String k) {
        Integer i = texIdx.get(k);
        if (i == null) { i = texKeys.size(); texKeys.add(k); texIdx.put(k, i); }
        return i;
    }

    byte[] read(String path) {
        if (jar == null) return null;
        try {
            ZipEntry e = jar.getEntry(path);
            if (e == null) return null;
            InputStream in = jar.getInputStream(e);
            byte[] r = Project.readAll(in);
            in.close();
            return r;
        } catch (IOException ex) { return null; }
    }

    Object json(String path) {
        if (jsonCache.containsKey(path)) return jsonCache.get(path);
        byte[] d = read(path);
        Object o = null;
        if (d != null) { try { o = Json.parse(new String(d, "UTF-8")); } catch (Throwable ignored) { } }
        jsonCache.put(path, o);
        return o;
    }

    static String[] split(String id) {
        int i = id.indexOf(':');
        return i < 0 ? new String[]{"minecraft", id} : new String[]{id.substring(0, i), id.substring(i + 1)};
    }

    public int stateId(String name, Map<String, String> props) {
        StringBuilder sb = new StringBuilder(name);
        if (props != null && !props.isEmpty()) {
            sb.append('[');
            boolean f = true;
            for (Map.Entry<String, String> e : new TreeMap<>(props).entrySet()) { if (!f) sb.append(','); f = false; sb.append(e.getKey()).append('=').append(e.getValue()); }
            sb.append(']');
        }
        String key = sb.toString();
        Integer id = stateIdx.get(key);
        if (id != null) return id;
        State s = bake(name, props == null ? new HashMap<String, String>() : props);
        s.key = key; s.name = name;
        id = states.size();
        states.add(s);
        stateIdx.put(key, id);
        return id;
    }

    // ---- baking ----
    State bake(String name, Map<String, String> props) {
        State st = new State();
        if (name.equals("minecraft:air") || name.equals("minecraft:cave_air") || name.equals("minecraft:void_air") || name.equals("minecraft:light") || name.equals("minecraft:barrier") || name.equals("minecraft:structure_void")) { st.air = true; return st; }
        if (name.equals("minecraft:water")) { return fluid(st, 0x3F76E4); }
        if (name.equals("minecraft:lava")) { return fluid(st, 0xE8590C); }
        String[] ns = split(name);
        Object bs = json("assets/" + ns[0] + "/blockstates/" + ns[1] + ".json");
        ArrayList<Quad> out = new ArrayList<>();
        if (bs instanceof Map) {
            Map<String, Object> m = Json.map(bs);
            List<Object[]> chosen = new ArrayList<>(); // {modelId, x, y}
            if (m.get("variants") instanceof Map) {
                Map<String, Object> vs = Json.map(m.get("variants"));
                for (Map.Entry<String, Object> e : vs.entrySet()) {
                    if (matchKey(e.getKey(), props)) { addVariant(chosen, e.getValue()); break; }
                }
            }
            if (m.get("multipart") instanceof List) {
                for (Object o : Json.list(m.get("multipart"))) {
                    Map<String, Object> part = Json.map(o);
                    if (part == null) continue;
                    if (part.get("when") == null || matchWhen(Json.map(part.get("when")), props)) addVariant(chosen, part.get("apply"));
                }
            }
            for (Object[] c : chosen) {
                try { bakeModel((String) c[0], (int) Math.round((Double) c[1]), (int) Math.round((Double) c[2]), out); } catch (Throwable t) { missing++; }
            }
        }
        if (out.isEmpty() && !(bs instanceof Map)) {
            // blok vanilla tanpa data: kubus berwarna
            addColorCube(out, name);
        }
        st.quads = out.toArray(new Quad[0]);
        analyze(st);
        return st;
    }

    State fluid(State st, int rgb) {
        Quad q = new Quad();
        q.tex = tex(String.format("#%06X", rgb)); q.cull = 1; q.shade = 1f;
        float y = 0.875f;
        float[] p = {0, y, 0, 0, 0, 0, y, 1, 0, 1, 1, y, 1, 1, 1, 1, y, 0, 1, 0};
        q.v = p;
        st.quads = new Quad[]{q}; st.fluid = true; st.box = new float[]{0, 0, 0, 1, 0.875f, 1};
        return st;
    }

    void addColorCube(ArrayList<Quad> out, String name) {
        int rgb = McColors.of(name);
        int t = tex(String.format("#%06X", rgb));
        if (name.endsWith("grass_block")) {
            int top = tex("#5FA040"), side = tex("#8B5E3C");
            for (int d = 0; d < 6; d++) out.add(faceQuad(d, d == 1 ? top : side));
            return;
        }
        for (int d = 0; d < 6; d++) out.add(faceQuad(d, t));
    }

    Quad faceQuad(int d, int tex) {
        Quad q = new Quad();
        q.tex = tex; q.cull = d;
        float[][] P = faceCorners(d, 0, 0, 0, 1, 1, 1);
        float[] uv = {0, 0, 0, 1, 1, 1, 1, 0};
        for (int i = 0; i < 4; i++) { q.v[i * 5] = P[i][0]; q.v[i * 5 + 1] = P[i][1]; q.v[i * 5 + 2] = P[i][2]; q.v[i * 5 + 3] = uv[i * 2]; q.v[i * 5 + 4] = uv[i * 2 + 1]; }
        q.shade = shadeOf(DIR[d][0], DIR[d][1], DIR[d][2]);
        return q;
    }

    static void addVariant(List<Object[]> out, Object v) {
        if (v instanceof List) { List<Object> l = Json.list(v); if (l.isEmpty()) return; v = l.get(0); }
        Map<String, Object> m = Json.map(v);
        if (m == null || !(m.get("model") instanceof String)) return;
        out.add(new Object[]{m.get("model"), Json.num(m.get("x"), 0), Json.num(m.get("y"), 0)});
    }

    static boolean matchKey(String key, Map<String, String> props) {
        if (key.isEmpty() || key.equals("normal")) return true;
        for (String kv : key.split(",")) {
            int i = kv.indexOf('=');
            if (i < 0) continue;
            String pv = props.get(kv.substring(0, i));
            if (pv == null || !pv.equals(kv.substring(i + 1))) return false;
        }
        return true;
    }

    static boolean matchWhen(Map<String, Object> w, Map<String, String> props) {
        if (w == null) return true;
        if (w.containsKey("OR")) { for (Object o : Json.list(w.get("OR"))) if (matchWhen(Json.map(o), props)) return true; return false; }
        if (w.containsKey("AND")) { for (Object o : Json.list(w.get("AND"))) if (!matchWhen(Json.map(o), props)) return false; return true; }
        for (Map.Entry<String, Object> e : w.entrySet()) {
            String pv = props.get(e.getKey());
            String want = String.valueOf(e.getValue());
            if (pv == null) return false;
            boolean ok = false;
            for (String a : want.split("\\|")) if (a.equals(pv)) ok = true;
            if (!ok) return false;
        }
        return true;
    }

    /** Gabungkan rantai parent: texture map + elements. */
    void resolveModel(String id, Map<String, String> tex, List<Map<String, Object>>[] elems, int depth) {
        if (depth > 12) return;
        String[] ns = split(id);
        Object o = json("assets/" + ns[0] + "/models/" + ns[1] + ".json");
        Map<String, Object> m = Json.map(o);
        if (m == null) return;
        if (m.get("parent") instanceof String) resolveModel((String) m.get("parent"), tex, elems, depth + 1);
        Map<String, Object> t = Json.map(m.get("textures"));
        if (t != null) for (Map.Entry<String, Object> e : t.entrySet()) if (e.getValue() instanceof String) tex.put(e.getKey(), (String) e.getValue());
        if (m.get("elements") instanceof List) {
            ArrayList<Map<String, Object>> l = new ArrayList<>();
            for (Object eo : Json.list(m.get("elements"))) { Map<String, Object> em = Json.map(eo); if (em != null) l.add(em); }
            elems[0] = l;
        }
    }

    String resolveTex(Map<String, String> tex, String ref) {
        int guard = 0;
        while (ref != null && ref.startsWith("#") && guard++ < 10) ref = tex.get(ref.substring(1));
        return ref;
    }

    @SuppressWarnings("unchecked")
    void bakeModel(String id, int rx, int ry, ArrayList<Quad> out) {
        HashMap<String, String> tex = new HashMap<>();
        List<Map<String, Object>>[] el = new List[1];
        resolveModel(id, tex, el, 0);
        if (el[0] == null) return;
        for (Map<String, Object> e : el[0]) {
            double[] from = Json.vec(e.get("from"), 3, 0), to = Json.vec(e.get("to"), 3, 16);
            Map<String, Object> faces = Json.map(e.get("faces"));
            if (faces == null) continue;
            Map<String, Object> rot = Json.map(e.get("rotation"));
            for (int d = 0; d < 6; d++) {
                Map<String, Object> f = Json.map(faces.get(DN[d]));
                if (f == null) continue;
                String tr = resolveTex(tex, f.get("texture") instanceof String ? (String) f.get("texture") : null);
                if (tr == null || tr.startsWith("#")) continue;
                float[][] P = faceCorners(d, (float) from[0], (float) from[1], (float) from[2], (float) to[0], (float) to[1], (float) to[2]);
                double[] uv = f.get("uv") != null ? Json.vec(f.get("uv"), 4, 0) : defaultUv(d, from, to);
                int fr = (int) Json.num(f.get("rotation"), 0) / 90 & 3;
                float[][] U = {{(float) uv[0], (float) uv[1]}, {(float) uv[0], (float) uv[3]}, {(float) uv[2], (float) uv[3]}, {(float) uv[2], (float) uv[1]}};
                Quad q = new Quad();
                q.tex = tex(tr.contains(":") ? tr : "minecraft:" + tr);
                for (int i = 0; i < 4; i++) {
                    float[] p = P[i].clone();
                    if (rot != null) rotate(p, Json.vec(rot.get("origin"), 3, 8), String.valueOf(rot.get("axis")), Json.num(rot.get("angle"), 0));
                    for (int k = 0; k < 3; k++) p[k] /= 16f;
                    if (rx != 0) rotX(p, rx);
                    if (ry != 0) rotY(p, ry);
                    float[] uu = U[(i + fr) & 3];
                    q.v[i * 5] = p[0]; q.v[i * 5 + 1] = p[1]; q.v[i * 5 + 2] = p[2];
                    q.v[i * 5 + 3] = uu[0] / 16f; q.v[i * 5 + 4] = uu[1] / 16f;
                }
                String cf = f.get("cullface") instanceof String ? (String) f.get("cullface") : null;
                if (cf != null) {
                    for (int k = 0; k < 6; k++) if (DN[k].equals(cf)) {
                        int[] dv = DIR[k];
                        float[] v = {dv[0], dv[1], dv[2]};
                        rotX0(v, rx); rotY0(v, ry);
                        q.cull = dirOf(v);
                    }
                }
                q.tint = f.get("tintindex") != null;
                // normal -> shade
                float ax = q.v[5] - q.v[0], ay = q.v[6] - q.v[1], az = q.v[7] - q.v[2], bx = q.v[10] - q.v[0], by = q.v[11] - q.v[1], bz = q.v[12] - q.v[2];
                float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
                float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (l < 1e-9f) continue;
                q.shade = shadeOf(nx / l, ny / l, nz / l);
                out.add(q);
            }
        }
    }

    static float shadeOf(float nx, float ny, float nz) {
        // ke arah sinar: (0.4, 0.85, -0.3) normalisasi
        float l = (float) Math.sqrt(0.16 + 0.7225 + 0.09);
        float d = (nx * 0.4f + ny * 0.85f - nz * 0.3f) / l;
        return 0.52f + 0.48f * Math.max(0, d) + (ny < -0.5f ? -0.06f : 0);
    }

    static double[] defaultUv(int d, double[] f, double[] t) {
        double x1 = f[0], y1 = f[1], z1 = f[2], x2 = t[0], y2 = t[1], z2 = t[2];
        switch (d) {
            case 0: return new double[]{x1, 16 - z2, x2, 16 - z1};
            case 1: return new double[]{x1, z1, x2, z2};
            case 2: return new double[]{16 - x2, 16 - y2, 16 - x1, 16 - y1};
            case 3: return new double[]{x1, 16 - y2, x2, 16 - y1};
            case 4: return new double[]{z1, 16 - y2, z2, 16 - y1};
            default: return new double[]{16 - z2, 16 - y2, 16 - z1, 16 - y1};
        }
    }

    static float[][] faceCorners(int d, float fx, float fy, float fz, float tx, float ty, float tz) {
        switch (d) {
            case 0: return new float[][]{{fx, fy, tz}, {fx, fy, fz}, {tx, fy, fz}, {tx, fy, tz}};
            case 1: return new float[][]{{fx, ty, fz}, {fx, ty, tz}, {tx, ty, tz}, {tx, ty, fz}};
            case 2: return new float[][]{{tx, ty, fz}, {tx, fy, fz}, {fx, fy, fz}, {fx, ty, fz}};
            case 3: return new float[][]{{fx, ty, tz}, {fx, fy, tz}, {tx, fy, tz}, {tx, ty, tz}};
            case 4: return new float[][]{{fx, ty, fz}, {fx, fy, fz}, {fx, fy, tz}, {fx, ty, tz}};
            default: return new float[][]{{tx, ty, tz}, {tx, fy, tz}, {tx, fy, fz}, {tx, ty, fz}};
        }
    }

    static void rotate(float[] p, double[] o, String axis, double ang) {
        double a = Math.toRadians(ang), c = Math.cos(a), s = Math.sin(a);
        double x = p[0] - o[0], y = p[1] - o[1], z = p[2] - o[2], nx = x, ny = y, nz = z;
        if (axis.equals("x")) { ny = y * c - z * s; nz = y * s + z * c; }
        else if (axis.equals("y")) { nx = x * c + z * s; nz = -x * s + z * c; }
        else { nx = x * c - y * s; ny = x * s + y * c; }
        p[0] = (float) (nx + o[0]); p[1] = (float) (ny + o[1]); p[2] = (float) (nz + o[2]);
    }

    static void rotY(float[] p, int deg) { float[] q = {p[0] - .5f, p[1], p[2] - .5f}; rotY0(q, deg); p[0] = q[0] + .5f; p[2] = q[2] + .5f; p[1] = q[1]; }
    static void rotX(float[] p, int deg) { float[] q = {p[0], p[1] - .5f, p[2] - .5f}; rotX0(q, deg); p[1] = q[1] + .5f; p[2] = q[2] + .5f; }

    /** Putar searah jarum jam dilihat dari atas (konvensi blockstate y). */
    static void rotY0(float[] v, int deg) {
        double a = Math.toRadians(deg), c = Math.cos(a), s = Math.sin(a);
        float x = v[0], z = v[2];
        v[0] = (float) (x * c - z * s); v[2] = (float) (x * s + z * c);
    }

    static void rotX0(float[] v, int deg) {
        double a = Math.toRadians(deg), c = Math.cos(a), s = Math.sin(a);
        float y = v[1], z = v[2];
        v[1] = (float) (y * c - z * s); v[2] = (float) (y * s + z * c);
    }

    static int dirOf(float[] v) {
        int best = 0; float bd = -9;
        for (int d = 0; d < 6; d++) { float dot = v[0] * DIR[d][0] + v[1] * DIR[d][1] + v[2] * DIR[d][2]; if (dot > bd) { bd = dot; best = d; } }
        return best;
    }

    void analyze(State st) {
        if (st.quads.length == 0) { st.air = true; return; }
        float[] bb = {9, 9, 9, -9, -9, -9};
        for (Quad q : st.quads) {
            float mnx = 9, mny = 9, mnz = 9, mxx = -9, mxy = -9, mxz = -9;
            for (int i = 0; i < 4; i++) {
                float x = q.v[i * 5], y = q.v[i * 5 + 1], z = q.v[i * 5 + 2];
                mnx = Math.min(mnx, x); mxx = Math.max(mxx, x); mny = Math.min(mny, y); mxy = Math.max(mxy, y); mnz = Math.min(mnz, z); mxz = Math.max(mxz, z);
            }
            bb[0] = Math.min(bb[0], mnx); bb[1] = Math.min(bb[1], mny); bb[2] = Math.min(bb[2], mnz);
            bb[3] = Math.max(bb[3], mxx); bb[4] = Math.max(bb[4], mxy); bb[5] = Math.max(bb[5], mxz);
            float e = 0.001f;
            // sisi penuh?
            if (mxx - mnx < e && mxy - mny > 1 - e && mxz - mnz > 1 - e) { if (mnx < e) st.faceMask |= 1 << 4; else if (mnx > 1 - e) st.faceMask |= 1 << 5; }
            if (mxy - mny < e && mxx - mnx > 1 - e && mxz - mnz > 1 - e) { if (mny < e) st.faceMask |= 1 << 0; else if (mny > 1 - e) st.faceMask |= 1 << 1; }
            if (mxz - mnz < e && mxx - mnx > 1 - e && mxy - mny > 1 - e) { if (mnz < e) st.faceMask |= 1 << 2; else if (mnz > 1 - e) st.faceMask |= 1 << 3; }
        }
        st.box = bb;
        float vol = (bb[3] - bb[0]) * (bb[4] - bb[1]) * (bb[5] - bb[2]);
        String n = st.name == null ? "" : st.name;
        boolean deco = n.contains("leaves") || n.contains("branch") || n.contains("wire") || n.contains("vine") || n.contains("flower") || n.contains("grass") || n.contains("carpet") || n.contains("sign") || n.contains("lamp_") || n.contains("plant") || n.contains("bush");
        st.solid = !deco && vol >= 0.18f && (bb[4] - bb[1]) > 0.2f;
    }

    /** Dipanggil setelah atlas dibangun: tandai tekstur berlapis alpha dan hitung penutup opak. */
    public void finish(boolean[] texAlpha) {
        for (State st : states) {
            if (st.air) continue;
            int sf = st.faceMask;
            for (Quad q : st.quads) {
                if (q.tex < texAlpha.length && texAlpha[q.tex]) { st.cutout = true; }
            }
            if (st.cutout) {
                // sisi opak hanya jika SEMUA quad penuh di sisi itu opak
                sf = 0;
                for (int d = 0; d < 6; d++) {
                    if ((st.faceMask & (1 << d)) == 0) continue;
                    boolean ok = true;
                    for (Quad q : st.quads) if (q.cull == d && q.tex < texAlpha.length && texAlpha[q.tex]) ok = false;
                    if (ok) sf |= 1 << d;
                }
            }
            st.solidFaces = st.fluid ? 0 : sf;
        }
    }
}
