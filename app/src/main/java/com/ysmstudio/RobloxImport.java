package com.ysmstudio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Impor emot/animasi Roblox (.rbxm biner berisi CurveAnimation, rig R15).
 * Hanya membaca bagian yang dibutuhkan: INST, PROP (Name, ValuesAndTimes, RotationOrder), PRNT.
 */
public final class RobloxImport implements MotionSource {
    static final double TICKS = 2400.0; // 1 detik = 2400 tick (30 fps = 80 tick)
    static final double STUD = 0.28;

    static final class Curve { int n; double[] t, v, lt, rt; byte[] mode; }

    static final class Joint { Curve[] rot = new Curve[3]; Curve[] pos = new Curve[3]; int order; }

    public final Map<String, Joint> joints = new HashMap<>();
    public boolean loop;
    private double dur;
    private final double[][] ori = new double[4][9];
    private final Map<String, double[]> wr = new HashMap<>();
    /** Jumlah key per mode interpolasi (0 konstan, 1 linear, 2 kubik) — untuk laporan. */
    public final int[] modeCount = new int[3];

    public double duration() { return dur; }
    public double[][] ori() { return ori; }
    @Override public Map<String, double[]> bones() { return wr; }
    public String label() { return "emot Roblox"; }
    public boolean usable() { return joints.containsKey("UpperTorso") || joints.containsKey("LeftUpperArm") || joints.containsKey("Head"); }

    // ---------- parser rbxm ----------
    private static byte[] lz4(byte[] src, int off, int len, int outLen) {
        byte[] dst = new byte[outLen];
        int s = off, end = off + len, d = 0;
        while (s < end) {
            int tok = src[s++] & 255, lit = tok >> 4;
            if (lit == 15) { int b; do { b = src[s++] & 255; lit += b; } while (b == 255); }
            System.arraycopy(src, s, dst, d, lit); s += lit; d += lit;
            if (s >= end) break;
            int mo = (src[s] & 255) | ((src[s + 1] & 255) << 8); s += 2;
            int ml = tok & 15;
            if (ml == 15) { int b; do { b = src[s++] & 255; ml += b; } while (b == 255); }
            ml += 4;
            int m = d - mo;
            for (int i = 0; i < ml; i++) dst[d++] = dst[m++];
        }
        return dst;
    }

    private static int[] untransform(byte[] b, int off, int cnt) {
        int[] r = new int[cnt];
        for (int i = 0; i < cnt; i++) {
            int v = ((b[off + i] & 255) << 24) | ((b[off + cnt + i] & 255) << 16) | ((b[off + 2 * cnt + i] & 255) << 8) | (b[off + 3 * cnt + i] & 255);
            r[i] = (v >>> 1) ^ -(v & 1);
        }
        return r;
    }

    public static RobloxImport parse(byte[] d) throws Exception {
        if (d.length < 32 || !new String(d, 0, 8, StandardCharsets.ISO_8859_1).equals("<roblox!")) throw new Exception("Bukan file .rbxm biner Roblox");
        int p = 32;
        Map<Integer, String> clsName = new HashMap<>();
        Map<Integer, int[]> clsRefs = new HashMap<>();
        Map<Integer, String[]> names = new HashMap<>();
        Map<Integer, byte[][]> vat = new HashMap<>();
        Map<Integer, int[]> orders = new HashMap<>();
        Map<Integer, Integer> parent = new HashMap<>();
        boolean loop = false;
        while (p + 16 <= d.length) {
            String nm = new String(d, p, 4, StandardCharsets.ISO_8859_1).replace("\0", "");
            ByteBuffer hb = ByteBuffer.wrap(d, p + 4, 8).order(ByteOrder.LITTLE_ENDIAN);
            int cl = hb.getInt(), ul = hb.getInt();
            p += 16;
            byte[] pl;
            if (cl > 0) { pl = lz4(d, p, cl, ul); p += cl; } else { pl = java.util.Arrays.copyOfRange(d, p, p + ul); p += ul; }
            ByteBuffer b = ByteBuffer.wrap(pl).order(ByteOrder.LITTLE_ENDIAN);
            if (nm.equals("INST")) {
                int cid = b.getInt();
                int sl = b.getInt();
                String cn = new String(pl, 8, sl, StandardCharsets.UTF_8);
                int o = 8 + sl + 1;
                int cnt = b.getInt(o);
                o += 4;
                int[] dl = untransform(pl, o, cnt);
                int acc = 0;
                int[] refs = new int[cnt];
                for (int i = 0; i < cnt; i++) { acc += dl[i]; refs[i] = acc; }
                clsName.put(cid, cn);
                clsRefs.put(cid, refs);
            } else if (nm.equals("PROP")) {
                int cid = b.getInt();
                int sl = b.getInt();
                String pn = new String(pl, 8, sl, StandardCharsets.UTF_8);
                int o = 8 + sl;
                int type = pl[o] & 255;
                o++;
                int[] refs = clsRefs.get(cid);
                if (refs == null) continue;
                String cn = clsName.get(cid);
                if (pn.equals("Name") && type == 1) {
                    String[] arr = new String[refs.length];
                    for (int i = 0; i < refs.length; i++) { int l = b.getInt(o); arr[i] = new String(pl, o + 4, l, StandardCharsets.UTF_8); o += 4 + l; }
                    names.put(cid, arr);
                } else if (pn.equals("ValuesAndTimes") && type == 1) {
                    byte[][] arr = new byte[refs.length][];
                    for (int i = 0; i < refs.length; i++) { int l = b.getInt(o); arr[i] = java.util.Arrays.copyOfRange(pl, o + 4, o + 4 + l); o += 4 + l; }
                    vat.put(cid, arr);
                } else if (pn.equals("RotationOrder") && type == 0x12) {
                    int[] raw = untransformPlain(pl, o, refs.length);
                    orders.put(cid, raw);
                } else if (pn.equals("Loop") && type == 2 && "CurveAnimation".equals(cn)) {
                    loop = pl[o] != 0;
                }
            } else if (nm.equals("PRNT")) {
                int cnt = b.getInt(1);
                int[] ch = untransform(pl, 5, cnt), pa = untransform(pl, 5 + cnt * 4, cnt);
                int a = 0, c = 0;
                for (int i = 0; i < cnt; i++) { a += ch[i]; c += pa[i]; parent.put(a, c); }
            } else if (nm.equals("END")) break;
        }
        // referensi -> (kelas, nama, indeks)
        Map<Integer, String> rName = new HashMap<>(), rCls = new HashMap<>();
        Map<Integer, byte[]> rVat = new HashMap<>();
        Map<Integer, Integer> rOrder = new HashMap<>();
        for (Map.Entry<Integer, int[]> e : clsRefs.entrySet()) {
            String[] nms = names.get(e.getKey());
            byte[][] vv = vat.get(e.getKey());
            int[] oo = orders.get(e.getKey());
            for (int i = 0; i < e.getValue().length; i++) {
                int ref = e.getValue()[i];
                rCls.put(ref, clsName.get(e.getKey()));
                if (nms != null) rName.put(ref, nms[i]);
                if (vv != null) rVat.put(ref, vv[i]);
                if (oo != null) rOrder.put(ref, oo[i]);
            }
        }
        RobloxImport r = new RobloxImport();
        r.loop = loop;
        double maxT = 0;
        for (Map.Entry<Integer, byte[]> e : rVat.entrySet()) {
            int ref = e.getKey();
            if (!"FloatCurve".equals(rCls.get(ref))) continue;
            Integer par = parent.get(ref);
            if (par == null) continue;
            String kind = rName.get(par), axis = rName.get(ref);
            Integer gp = parent.get(par);
            if (gp == null || kind == null || axis == null) continue;
            String jn = rName.get(gp);
            if (jn == null) continue;
            int ax = axis.equals("X") ? 0 : axis.equals("Y") ? 1 : axis.equals("Z") ? 2 : -1;
            if (ax < 0) continue;
            Curve c = decodeCurve(e.getValue());
            if (c == null || c.n == 0) continue;
            maxT = Math.max(maxT, c.t[c.n - 1]);
            for (int q = 0; q < c.n; q++) { int mq = c.mode[q]; if (mq >= 0 && mq < 3) r.modeCount[mq]++; }
            Joint j = r.joints.get(jn);
            if (j == null) { j = new Joint(); r.joints.put(jn, j); }
            if (kind.equals("Rotation")) { j.rot[ax] = c; Integer od = rOrder.get(par); if (od != null) j.order = od; }
            else if (kind.equals("Position")) j.pos[ax] = c;
        }
        r.dur = maxT;
        return r;
    }

    private static int[] untransformPlain(byte[] pl, int o, int cnt) {
        int[] r = new int[cnt];
        for (int i = 0; i < cnt; i++) r[i] = ((pl[o + i] & 255) << 24) | ((pl[o + cnt + i] & 255) << 16) | ((pl[o + 2 * cnt + i] & 255) << 8) | (pl[o + 3 * cnt + i] & 255);
        return r;
    }

    private static Curve decodeCurve(byte[] x) {
        if (x.length < 16) return null;
        ByteBuffer b = ByteBuffer.wrap(x).order(ByteOrder.LITTLE_ENDIAN);
        int ver = b.getInt(0), n = b.getInt(4);
        if (ver != 2 || n < 0 || 8 + n * 14 + 8 + n * 4 > x.length) return null;
        Curve c = new Curve();
        c.n = n; c.t = new double[n]; c.v = new double[n]; c.lt = new double[n]; c.rt = new double[n]; c.mode = new byte[n];
        for (int i = 0; i < n; i++) {
            int o = 8 + i * 14;
            c.mode[i] = x[o];
            c.v[i] = b.getFloat(o + 2);
            c.lt[i] = b.getFloat(o + 6);   // kemiringan (nilai per detik)
            c.rt[i] = b.getFloat(o + 10);
        }
        int o = 8 + n * 14 + 8;
        for (int i = 0; i < n; i++) c.t[i] = (b.getInt(o + i * 4) & 0xFFFFFFFFL) / TICKS;
        return c;
    }

    // ---------- evaluasi ----------
    private static double ev(Curve c, double t) {
        if (c == null || c.n == 0) return 0;
        if (t <= c.t[0]) return c.v[0];
        if (t >= c.t[c.n - 1]) return c.v[c.n - 1];
        int lo = 0, hi = c.n - 1;
        while (hi - lo > 1) { int m = (lo + hi) >> 1; if (c.t[m] <= t) lo = m; else hi = m; }
        double dt = c.t[hi] - c.t[lo];
        if (dt <= 1e-9) return c.v[hi];
        double u = (t - c.t[lo]) / dt;
        int md = c.mode[lo];
        if (md == 0) return c.v[lo];                       // konstan (step)
        if (md == 2) {                                      // kubik Hermite dengan tangen Roblox
            double u2 = u * u, u3 = u2 * u;
            return (2 * u3 - 3 * u2 + 1) * c.v[lo] + (u3 - 2 * u2 + u) * dt * c.rt[lo]
                 + (-2 * u3 + 3 * u2) * c.v[hi] + (u3 - u2) * dt * c.lt[hi];
        }
        return c.v[lo] + (c.v[hi] - c.v[lo]) * u;
    }

    private static double[] rx(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{1, 0, 0, 0, c, -s, 0, s, c}; }
    private static double[] ry(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{c, 0, s, 0, 1, 0, -s, 0, c}; }
    private static double[] rz(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{c, -s, 0, s, c, 0, 0, 0, 1}; }

    private static double[] mul(double[] a, double[] b) {
        double[] r = new double[9];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) r[i * 3 + j] = a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j];
        return r;
    }

    private static double[] app(double[] R, double[] v) {
        return new double[]{R[0] * v[0] + R[1] * v[1] + R[2] * v[2], R[3] * v[0] + R[4] * v[1] + R[5] * v[2], R[6] * v[0] + R[7] * v[1] + R[8] * v[2]};
    }

    private static double[] add(double[] a, double[] b) { return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]}; }
    private static double[] sub(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }

    private double[] rot(String jn, double t) {
        Joint j = joints.get(jn);
        double[] I = {1, 0, 0, 0, 1, 0, 0, 0, 1};
        if (j == null) return I;
        double[] X = rx(ev(j.rot[0], t)), Y = ry(ev(j.rot[1], t)), Z = rz(ev(j.rot[2], t));
        switch (j.order) {
            case 1: return mul(mul(X, Z), Y);
            case 2: return mul(mul(Y, Z), X);
            case 3: return mul(mul(Y, X), Z);
            case 4: return mul(mul(Z, X), Y);
            case 5: return mul(mul(Z, Y), X);
            default: return mul(mul(X, Y), Z);
        }
    }

    // pose istirahat R15 (meter): lengan & kaki lurus ke bawah; kanan karakter = +X, depan = -Z
    static final double[] HIPS = {0, 0.95, 0}, WAIST = {0, 1.08, 0}, NECK = {0, 1.50, 0};
    static final double UA = 0.30, LA = 0.28, UL = 0.45, LL = 0.42;

    public double[][] sample(double sec, double[] root) {
        double t = dur > 0 ? Math.min(sec, dur) : 0;
        double[] lt = new double[3];
        Joint ltj = joints.get("LowerTorso");
        if (ltj != null) for (int k = 0; k < 3; k++) lt[k] = ev(ltj.pos[k], t) * STUD;
        root[0] = -lt[0]; root[1] = lt[1]; root[2] = lt[2];
        double[] Rl = rot("LowerTorso", t), Ru = mul(Rl, rot("UpperTorso", t)), Rh = mul(Ru, rot("Head", t));
        System.arraycopy(Rl, 0, ori[0], 0, 9);
        System.arraycopy(Ru, 0, ori[1], 0, 9);
        System.arraycopy(Rh, 0, ori[2], 0, 9);
        System.arraycopy(Ru, 0, ori[3], 0, 9);
        wr.put("LowerTorso", Rl); wr.put("UpperTorso", Ru); wr.put("Head", Rh);
        double[] hipsP = add(HIPS, lt);
        double[] waistP = add(hipsP, app(Rl, sub(WAIST, HIPS)));
        double[] neckP = add(waistP, app(Ru, sub(NECK, WAIST)));
        double[][] P = new double[17][];
        P[0] = add(neckP, app(Rh, new double[]{0, 0.17, -0.10}));
        P[1] = add(neckP, app(Rh, new double[]{-0.03, 0.20, -0.09}));
        P[2] = add(neckP, app(Rh, new double[]{0.03, 0.20, -0.09}));
        P[3] = add(neckP, app(Rh, new double[]{-0.08, 0.17, 0}));
        P[4] = add(neckP, app(Rh, new double[]{0.08, 0.17, 0}));
        for (int s = -1; s <= 1; s += 2) { // s=-1 kiri karakter (-X), +1 kanan
            String pre = s < 0 ? "Left" : "Right";
            int off = s < 0 ? 0 : 1;
            double[] Rua = mul(Ru, rot(pre + "UpperArm", t));
            double[] Rla = mul(Rua, rot(pre + "LowerArm", t));
            wr.put(pre + "UpperArm", Rua); wr.put(pre + "LowerArm", Rla);
            wr.put(pre + "Hand", mul(Rla, rot(pre + "Hand", t)));
            double[] shP = add(waistP, app(Ru, new double[]{s * 0.30, 0.30, 0}));
            double[] elP = add(shP, app(Rua, new double[]{0, -UA, 0}));
            double[] wrP = add(elP, app(Rla, new double[]{0, -LA, 0}));
            P[5 + off] = shP; P[7 + off] = elP; P[9 + off] = wrP;
            double[] Rul = mul(Rl, rot(pre + "UpperLeg", t));
            double[] Rll = mul(Rul, rot(pre + "LowerLeg", t));
            wr.put(pre + "UpperLeg", Rul); wr.put(pre + "LowerLeg", Rll);
            wr.put(pre + "Foot", mul(Rll, rot(pre + "Foot", t)));
            double[] hp = add(hipsP, app(Rl, new double[]{s * 0.10, 0, 0}));
            double[] kn = add(hp, app(Rul, new double[]{0, -UL, 0}));
            double[] an = add(kn, app(Rll, new double[]{0, -LL, 0}));
            P[11 + off] = hp; P[13 + off] = kn; P[15 + off] = an;
        }
        return P;
    }
}
