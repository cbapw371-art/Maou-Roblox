package com.ysmstudio;

import java.util.*;

/** Animasi Bedrock/YSM: keyframe rotation/position/scale per bone. */
public final class Anim {
    public static final class Key {
        public double t;
        public Object[] pre = new Object[]{0.0, 0.0, 0.0};
        public Object[] post = new Object[]{0.0, 0.0, 0.0};
        public String lerp = "linear";
        public boolean isConst() {
            for (int i = 0; i < 3; i++) if (!(post[i] instanceof Double)) return false;
            return true;
        }
    }

    public static final class Chan {
        public final ArrayList<Key> keys = new ArrayList<>();

        static Object[] vec3(Object v) {
            Object[] r = new Object[3];
            if (v instanceof Number) { Double d = ((Number) v).doubleValue(); r[0] = r[1] = r[2] = d; }
            else if (v instanceof String) { r[0] = r[1] = r[2] = v; }
            else if (v instanceof double[]) {
                double[] a = (double[]) v;
                for (int i = 0; i < 3; i++) r[i] = a.length == 0 ? 0.0 : a[Math.min(i, a.length - 1)];
                if (a.length == 1) r[1] = r[2] = a[0];
            } else if (v instanceof List) {
                List<?> l = (List<?>) v;
                for (int i = 0; i < 3; i++) {
                    Object e = i < l.size() ? l.get(i) : (l.isEmpty() ? 0.0 : l.get(l.size() - 1));
                    r[i] = e instanceof Number ? (Object) ((Number) e).doubleValue() : (e instanceof String ? e : (Object) 0.0);
                }
            } else r = new Object[]{0.0, 0.0, 0.0};
            return r;
        }

        static Key parseKey(double t, Object kv) {
            Key k = new Key();
            k.t = t;
            if (kv instanceof Map) {
                Map<String, Object> m = Json.map(kv);
                Object post = m.containsKey("post") ? m.get("post") : m.get("pre");
                Object pre = m.containsKey("pre") ? m.get("pre") : post;
                k.post = vec3(post);
                k.pre = vec3(pre);
                if (m.get("lerp_mode") instanceof String) k.lerp = (String) m.get("lerp_mode");
            } else {
                k.post = vec3(kv);
                k.pre = k.post.clone();
            }
            return k;
        }

        public static Chan parse(Object v) {
            Chan c = new Chan();
            if (v == null) return c;
            if (v instanceof Map) {
                Map<String, Object> m = Json.map(v);
                boolean timed = true;
                for (String key : m.keySet()) {
                    if (key.equals("pre") || key.equals("post") || key.equals("lerp_mode") || key.equals("easing")) { timed = false; break; }
                }
                if (timed) {
                    for (Map.Entry<String, Object> e : m.entrySet()) {
                        double t;
                        try { t = Double.parseDouble(e.getKey()); } catch (NumberFormatException ex) { continue; }
                        c.keys.add(parseKey(t, e.getValue()));
                    }
                    Collections.sort(c.keys, (a, b) -> Double.compare(a.t, b.t));
                } else c.keys.add(parseKey(0, v));
            } else c.keys.add(parseKey(0, v));
            return c;
        }

        static double ev(Object o, Molang.Ctx ctx) {
            if (o instanceof Double) return (Double) o;
            if (o instanceof String) return Molang.eval((String) o, ctx);
            return 0;
        }

        static void evv(Object[] a, Molang.Ctx ctx, double[] out) {
            for (int i = 0; i < 3; i++) out[i] = ev(a[i], ctx);
        }

        /** Sampel pada waktu t. false jika tidak ada keyframe. */
        public boolean sample(double t, Molang.Ctx ctx, double[] out) {
            int n = keys.size();
            if (n == 0) return false;
            Key first = keys.get(0), last = keys.get(n - 1);
            if (n == 1 || t <= first.t) { evv(first.post, ctx, out); return true; }
            if (t >= last.t) { evv(last.post, ctx, out); return true; }
            int lo = 0, hi = n - 1;
            while (hi - lo > 1) {
                int mid = (lo + hi) >>> 1;
                if (keys.get(mid).t <= t) lo = mid; else hi = mid;
            }
            Key a = keys.get(lo), b = keys.get(lo + 1);
            double f = (t - a.t) / (b.t - a.t);
            if ("step".equals(a.lerp)) { evv(a.post, ctx, out); return true; }
            double[] va = new double[3], vb = new double[3];
            evv(a.post, ctx, va);
            evv(b.pre, ctx, vb);
            if ("catmullrom".equals(a.lerp) || "catmullrom".equals(b.lerp)) {
                double[] p0 = va, p3 = vb;
                if (lo > 0) { p0 = new double[3]; evv(keys.get(lo - 1).post, ctx, p0); }
                if (lo + 2 < n) { p3 = new double[3]; evv(keys.get(lo + 2).pre, ctx, p3); }
                double f2 = f * f, f3 = f2 * f;
                for (int i = 0; i < 3; i++) {
                    out[i] = 0.5 * ((2 * va[i]) + (-p0[i] + vb[i]) * f + (2 * p0[i] - 5 * va[i] + 4 * vb[i] - p3[i]) * f2 + (-p0[i] + 3 * va[i] - 3 * vb[i] + p3[i]) * f3);
                }
            } else {
                for (int i = 0; i < 3; i++) out[i] = va[i] + (vb[i] - va[i]) * f;
            }
            return true;
        }

        public Key at(double t, double eps) {
            for (Key k : keys) if (Math.abs(k.t - t) <= eps) return k;
            return null;
        }

        public Key setConst(double t, double[] v, double eps) {
            Key k = at(t, eps);
            if (k == null) {
                k = new Key();
                k.t = t;
                int i = 0;
                while (i < keys.size() && keys.get(i).t < t) i++;
                keys.add(i, k);
            }
            k.post = new Object[]{v[0], v[1], v[2]};
            k.pre = k.post.clone();
            return k;
        }

        public boolean remove(double t, double eps) {
            Key k = at(t, eps);
            if (k == null) return false;
            keys.remove(k);
            return true;
        }
    }

    public static final class Track {
        public Chan rot = new Chan(), pos = new Chan(), scl = new Chan();
        public Chan ch(int i) { return i == 0 ? rot : i == 1 ? pos : scl; }
        public boolean empty() { return rot.keys.isEmpty() && pos.keys.isEmpty() && scl.keys.isEmpty(); }
    }

    public String name = "anim";
    public double length = 1.0;
    public Object loop = Boolean.FALSE; // Boolean atau "hold_on_last_frame"
    public final LinkedHashMap<String, Track> bones = new LinkedHashMap<>();
    public final LinkedHashMap<String, Object> extra = new LinkedHashMap<>();

    public Track track(String bone) {
        Track t = bones.get(bone);
        if (t == null) { t = new Track(); bones.put(bone, t); }
        return t;
    }

    public static Anim fromMap(String name, Map<String, Object> m) {
        Anim a = new Anim();
        a.name = name;
        double maxT = 0;
        Map<String, Object> bm = Json.map(m.get("bones"));
        if (bm != null) {
            for (Map.Entry<String, Object> e : bm.entrySet()) {
                Map<String, Object> tm = Json.map(e.getValue());
                if (tm == null) continue;
                Track tr = new Track();
                tr.rot = Chan.parse(tm.get("rotation"));
                tr.pos = Chan.parse(tm.get("position"));
                tr.scl = Chan.parse(tm.get("scale"));
                for (int i = 0; i < 3; i++) {
                    Chan c = tr.ch(i);
                    if (!c.keys.isEmpty()) maxT = Math.max(maxT, c.keys.get(c.keys.size() - 1).t);
                }
                a.bones.put(e.getKey(), tr);
            }
        }
        a.length = m.get("animation_length") instanceof Number ? ((Number) m.get("animation_length")).doubleValue() : maxT;
        Object lp = m.get("loop");
        a.loop = lp == null ? Boolean.FALSE : lp;
        for (Map.Entry<String, Object> e : m.entrySet()) {
            String k = e.getKey();
            if (k.equals("bones") || k.equals("animation_length") || k.equals("loop")) continue;
            a.extra.put(k, e.getValue());
        }
        return a;
    }

    private static String tstr(double t) {
        double r = Math.rint(t * 10000) / 10000.0;
        return r == Math.rint(r) ? Long.toString((long) r) + ".0" : Double.toString(r);
    }

    private static Object keyValue(Object[] a) {
        double[] d = new double[3];
        boolean allNum = true;
        for (int i = 0; i < 3; i++) { if (a[i] instanceof Double) d[i] = (Double) a[i]; else allNum = false; }
        if (allNum) return d;
        ArrayList<Object> l = new ArrayList<>(3);
        for (int i = 0; i < 3; i++) l.add(a[i]);
        return l;
    }

    private static Object chanToJson(Chan c) {
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        for (Key k : c.keys) {
            boolean same = Arrays.equals(k.pre, k.post);
            if (same && "linear".equals(k.lerp)) m.put(tstr(k.t), keyValue(k.post));
            else {
                LinkedHashMap<String, Object> km = new LinkedHashMap<>();
                if (!same) km.put("pre", keyValue(k.pre));
                km.put("post", keyValue(k.post));
                if (!"linear".equals(k.lerp)) km.put("lerp_mode", k.lerp);
                m.put(tstr(k.t), km);
            }
        }
        return m;
    }

    public Map<String, Object> toMap() {
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("animation_length", length);
        m.put("loop", loop);
        for (Map.Entry<String, Object> e : extra.entrySet()) m.put(e.getKey(), e.getValue());
        LinkedHashMap<String, Object> bm = new LinkedHashMap<>();
        for (Map.Entry<String, Track> e : bones.entrySet()) {
            Track t = e.getValue();
            if (t.empty()) continue;
            LinkedHashMap<String, Object> tm = new LinkedHashMap<>();
            if (!t.rot.keys.isEmpty()) tm.put("rotation", chanToJson(t.rot));
            if (!t.pos.keys.isEmpty()) tm.put("position", chanToJson(t.pos));
            if (!t.scl.keys.isEmpty()) tm.put("scale", chanToJson(t.scl));
            bm.put(e.getKey(), tm);
        }
        m.put("bones", bm);
        return m;
    }

    public Anim copy(String newName) {
        Anim a = fromMap(newName, toMap());
        a.name = newName;
        return a;
    }

    /** Waktu efektif pada waktu jam t (dengan loop). */
    public double effectiveTime(double t) {
        if (length <= 1e-6) return 0;
        if (Boolean.TRUE.equals(loop)) { double r = t % length; return r < 0 ? r + length : r; }
        return Math.max(0, Math.min(length, t));
    }

    public void sampleInto(double t, Molang.Ctx ctx, Model m, double[] rot, double[] pos, double[] scl) {
        ctx.animTime = t;
        ctx.lifeTime = t;
        double[] v = new double[3];
        for (Map.Entry<String, Track> e : bones.entrySet()) {
            Integer bi = m.index.get(e.getKey());
            if (bi == null) continue;
            int i = bi;
            Track tr = e.getValue();
            if (tr.rot.sample(t, ctx, v)) { Model.Bone b = m.bones.get(i); rot[i * 3] = b.rot[0] + v[0]; rot[i * 3 + 1] = b.rot[1] + v[1]; rot[i * 3 + 2] = b.rot[2] + v[2]; }
            if (tr.pos.sample(t, ctx, v)) { pos[i * 3] = v[0]; pos[i * 3 + 1] = v[1]; pos[i * 3 + 2] = v[2]; }
            if (tr.scl.sample(t, ctx, v)) { scl[i * 3] = v[0]; scl[i * 3 + 1] = v[1]; scl[i * 3 + 2] = v[2]; }
        }
    }

    /** Kurangi keyframe yang bisa ditebak dari tetangganya (toleransi rotasi derajat, posisi px). */
    public int simplify(double tolRot, double tolPos) {
        int removed = 0;
        for (Track t : bones.values()) {
            for (int ch = 0; ch < 3; ch++) {
                Chan c = t.ch(ch);
                if (c.keys.size() < 3) continue;
                double tol = ch == 0 ? tolRot : ch == 1 ? tolPos : 0.02;
                boolean allConst = true;
                for (Key k : c.keys) if (!k.isConst()) { allConst = false; break; }
                if (!allConst) continue;
                ArrayList<Key> out = new ArrayList<>();
                out.add(c.keys.get(0));
                Key last = c.keys.get(0);
                for (int i = 1; i < c.keys.size() - 1; i++) {
                    Key k = c.keys.get(i), nx = c.keys.get(i + 1);
                    double f = (k.t - last.t) / (nx.t - last.t);
                    boolean drop = true;
                    for (int a2 = 0; a2 < 3; a2++) {
                        double lv = (Double) last.post[a2], nv = (Double) nx.post[a2], kv = (Double) k.post[a2];
                        if (Math.abs(lv + (nv - lv) * f - kv) > tol) { drop = false; break; }
                    }
                    if (drop) removed++; else { out.add(k); last = k; }
                }
                out.add(c.keys.get(c.keys.size() - 1));
                c.keys.clear();
                c.keys.addAll(out);
            }
        }
        return removed;
    }

    public int keyCount() {
        int[] n = {0};
        forAllKeys(k -> n[0]++);
        return n[0];
    }

    // ---------- operasi cepat ----------
    public void forAllKeys(java.util.function.Consumer<Key> f) {
        for (Track t : bones.values()) for (int i = 0; i < 3; i++) for (Key k : t.ch(i).keys) f.accept(k);
    }

    public double maxKeyTime() {
        double[] m = {0};
        forAllKeys(k -> m[0] = Math.max(m[0], k.t));
        return m[0];
    }

    public void reverse() {
        final double L = length;
        for (Track t : bones.values()) for (int i = 0; i < 3; i++) {
            Chan c = t.ch(i);
            for (Key k : c.keys) { k.t = L - k.t; Object[] tmp = k.pre; k.pre = k.post; k.post = tmp; }
            Collections.sort(c.keys, (a, b) -> Double.compare(a.t, b.t));
        }
    }

    /** Salin keyframe di t=0 ke akhir sehingga loop mulus. */
    public void makeLoopClosed() {
        for (Track t : bones.values()) for (int i = 0; i < 3; i++) {
            Chan c = t.ch(i);
            if (c.keys.size() < 2) continue;
            Key f = c.keys.get(0);
            Key l = c.keys.get(c.keys.size() - 1);
            if (Math.abs(l.t - length) > 1e-4) {
                Key k = new Key();
                k.t = length; k.post = f.post.clone(); k.pre = f.post.clone(); k.lerp = f.lerp;
                c.keys.add(k);
            } else {
                l.post = f.post.clone(); l.pre = f.post.clone();
            }
        }
        loop = Boolean.TRUE;
    }

    /** Maju lalu mundur: durasi jadi 2x. */
    public void pingPong() {
        final double L = length;
        for (Track t : bones.values()) for (int i = 0; i < 3; i++) {
            Chan c = t.ch(i);
            ArrayList<Key> add = new ArrayList<>();
            for (Key k : c.keys) {
                if (Math.abs(k.t - L) < 1e-6) continue;
                Key n = new Key();
                n.t = 2 * L - k.t; n.post = k.post.clone(); n.pre = k.pre.clone(); n.lerp = k.lerp;
                add.add(n);
            }
            c.keys.addAll(add);
            Collections.sort(c.keys, (a, b) -> Double.compare(a.t, b.t));
        }
        length = 2 * L;
        loop = Boolean.TRUE;
    }

    public void retime(double newLen) {
        if (length <= 1e-6) { length = newLen; return; }
        double f = newLen / length;
        forAllKeys(k -> k.t *= f);
        length = newLen;
    }

    /** Gerakan sinus periodik pada satu sumbu: bake ke keyframe. ch: 0 rot,1 pos. axis 0..2 */
    public void bakeSine(String bone, int ch, int axis, double amp, double cycles, double phaseDeg, double base) {
        Track tr = track(bone);
        Chan c = tr.ch(ch);
        int steps = (int) Math.max(4, Math.round(cycles * 8));
        for (int s = 0; s <= steps; s++) {
            double t = length * s / steps;
            double[] cur = new double[3];
            if (!c.sample(t, new Molang.Ctx(), cur)) cur = new double[]{0, 0, 0};
            cur[axis] = base + amp * Math.sin(Math.toRadians(360.0 * cycles * s / steps + phaseDeg));
            Key k = c.setConst(t, cur, 1e-4);
            k.lerp = "catmullrom";
        }
    }

    // ---------- alat tambahan ----------
    static String swapLR(String n) {
        if (n.contains("Left")) return n.replace("Left", "Right");
        if (n.contains("Right")) return n.replace("Right", "Left");
        if (n.contains("left")) return n.replace("left", "right");
        if (n.contains("right")) return n.replace("right", "left");
        return n;
    }

    /** Cermin kiri<->kanan: tulang Left/Right ditukar; rotasi Y,Z dibalik; posisi X dibalik. */
    public void mirror() {
        LinkedHashMap<String, Track> nb = new LinkedHashMap<>();
        for (Map.Entry<String, Track> e : bones.entrySet()) {
            Track t = e.getValue();
            for (Key k : t.rot.keys) { flip(k.pre, 1); flip(k.pre, 2); flip(k.post, 1); flip(k.post, 2); }
            for (Key k : t.pos.keys) { flip(k.pre, 0); flip(k.post, 0); }
            nb.put(swapLR(e.getKey()), t);
        }
        bones.clear();
        bones.putAll(nb);
    }

    static void flip(Object[] a, int i) { if (a[i] instanceof Double) a[i] = -(Double) a[i]; }

    /** Kuatkan/lemahkan rotasi (faktor 1 = tetap). */
    public void amplify(double f) {
        for (Track t : bones.values()) for (Key k : t.rot.keys) for (int i = 0; i < 3; i++) {
            if (k.pre[i] instanceof Double) k.pre[i] = (Double) k.pre[i] * f;
            if (k.post[i] instanceof Double) k.post[i] = (Double) k.post[i] * f;
        }
    }

    /** Haluskan gerakan (rata-rata tetangga) sebanyak passes kali. */
    public void smooth(int passes) {
        for (int p = 0; p < passes; p++) for (Track t : bones.values()) for (int ch = 0; ch < 2; ch++) {
            Chan c = t.ch(ch);
            int n = c.keys.size();
            if (n < 3) continue;
            boolean ok = true;
            for (Key k : c.keys) if (!k.isConst()) { ok = false; break; }
            if (!ok) continue;
            double[][] src = new double[n][3];
            for (int i = 0; i < n; i++) for (int a = 0; a < 3; a++) src[i][a] = (Double) c.keys.get(i).post[a];
            for (int i = 1; i < n - 1; i++) for (int a = 0; a < 3; a++) {
                double v = 0.25 * src[i - 1][a] + 0.5 * src[i][a] + 0.25 * src[i + 1][a];
                c.keys.get(i).post[a] = v; c.keys.get(i).pre[a] = v;
            }
        }
    }

    /** Susun ulang keyframe per 1/fps detik; map = waktu sumber untuk waktu t (null = identitas). */
    public void rebake(int fps, java.util.function.DoubleUnaryOperator map) {
        int steps = Math.max(1, (int) Math.round(length * fps));
        Molang.Ctx ctx = new Molang.Ctx();
        for (Track tr : bones.values()) for (int ch = 0; ch < 3; ch++) {
            Chan c = tr.ch(ch);
            if (c.keys.isEmpty()) continue;
            ArrayList<Key> out = new ArrayList<>();
            double[] v = new double[3];
            for (int s = 0; s <= steps; s++) {
                double t = length * s / steps;
                double ts = map == null ? t : map.applyAsDouble(t);
                if (!c.sample(ts, ctx, v)) continue;
                Key k = new Key();
                k.t = t; k.post = new Object[]{v[0], v[1], v[2]}; k.pre = k.post.clone(); k.lerp = "linear";
                out.add(k);
            }
            c.keys.clear(); c.keys.addAll(out);
        }
    }

    /** Geser awal animasi (loop berputar) sebesar dt detik. */
    public void shiftLoop(int fps, double dt) {
        final double L = length;
        rebake(fps, t -> { double x = (t + dt) % L; return x < 0 ? x + L : x; });
    }

    /** Potong ke rentang [a,b] detik. */
    public void trim(double a, double b) {
        a = Math.max(0, a); b = Math.min(length, b);
        if (b - a < 0.05) return;
        Molang.Ctx ctx = new Molang.Ctx();
        for (Track tr : bones.values()) for (int ch = 0; ch < 3; ch++) {
            Chan c = tr.ch(ch);
            if (c.keys.isEmpty()) continue;
            double[] va = new double[3], vb = new double[3];
            boolean ha = c.sample(a, ctx, va), hb = c.sample(b, ctx, vb);
            ArrayList<Key> out = new ArrayList<>();
            if (ha) { Key k = new Key(); k.t = 0; k.post = new Object[]{va[0], va[1], va[2]}; k.pre = k.post.clone(); out.add(k); }
            for (Key k : c.keys) if (k.t > a + 1e-4 && k.t < b - 1e-4) { k.t -= a; out.add(k); }
            if (hb) { Key k = new Key(); k.t = b - a; k.post = new Object[]{vb[0], vb[1], vb[2]}; k.pre = k.post.clone(); out.add(k); }
            c.keys.clear(); c.keys.addAll(out);
        }
        length = b - a;
    }

    /** Campur ujung animasi ke awal dalam jendela sec detik supaya loop tanpa loncatan, lalu aktifkan loop. */
    public void crossfadeLoop(double sec) {
        sec = Math.max(0.05, Math.min(sec, length * 0.5));
        Molang.Ctx ctx = new Molang.Ctx();
        for (Track tr : bones.values()) for (int ch = 0; ch < 3; ch++) {
            Chan c = tr.ch(ch);
            if (c.keys.size() < 2) continue;
            double[] f0 = new double[3];
            if (!c.sample(0, ctx, f0)) continue;
            double ws = length - sec;
            ArrayList<Key> keep = new ArrayList<>();
            for (Key k : c.keys) {
                if (k.t < ws - 1e-6) { keep.add(k); continue; }
                if (!k.isConst()) continue;
                double w = Math.min(1, (k.t - ws) / sec);
                w = w * w * (3 - 2 * w);
                for (int a = 0; a < 3; a++) { double v = (Double) k.post[a] * (1 - w) + f0[a] * w; k.post[a] = v; k.pre[a] = v; }
                keep.add(k);
            }
            c.keys.clear(); c.keys.addAll(keep);
            Key l = c.keys.get(c.keys.size() - 1);
            if (Math.abs(l.t - length) > 1e-4) { Key k = new Key(); k.t = length; k.post = new Object[]{f0[0], f0[1], f0[2]}; k.pre = k.post.clone(); c.keys.add(k); }
            else { l.post = new Object[]{f0[0], f0[1], f0[2]}; l.pre = l.post.clone(); }
        }
        loop = Boolean.TRUE;
    }

    /** Hapus gerakan satu tulang (kembali ke pose diam). */
    public boolean removeBone(String b) { return bones.remove(b) != null; }
}
