package com.ysmstudio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Impor gerakan MMD (.vmd). Gerakan dihitung lewat rangka MMD standar (FK + IK kaki), lalu sendi akhirnya
 * diberikan ke Studio.applyPose3D sehingga berlaku untuk model YSM mana pun (beda proporsi/pose awal tidak masalah).
 */
public final class VmdImport implements MotionSource {
    static final class Key { int frame; double[] pos = new double[3]; double[] q = new double[4]; byte[] ip = new byte[64]; }

    public final Map<String, List<Key>> tracks = new HashMap<>();
    public int maxFrame;
    public String modelName = "";
    /** Orientasi dunia (ruang tampilan) dari frame() terakhir: [0] pinggul, [1] UpBody, [2] kepala, [3] dada atas. */
    public final double[][] ori = new double[4][9];

    public static VmdImport parse(byte[] d) throws Exception {
        ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
        Charset sj = Charset.forName("Shift_JIS");
        String magic = new String(d, 0, Math.min(30, d.length), "US-ASCII");
        if (!magic.startsWith("Vocaloid Motion Data")) throw new Exception("Bukan file VMD");
        boolean v2 = magic.contains("0002");
        int p = 30;
        VmdImport v = new VmdImport();
        v.modelName = cstr(d, p, v2 ? 20 : 10, sj);
        p += v2 ? 20 : 10;
        long n = b.getInt(p) & 0xFFFFFFFFL;
        p += 4;
        if (n * 111 > d.length - p) throw new Exception("VMD rusak");
        for (long i = 0; i < n; i++) {
            String name = norm(cstr(d, p, 15, sj));
            Key k = new Key();
            k.frame = b.getInt(p + 15);
            for (int j = 0; j < 3; j++) k.pos[j] = b.getFloat(p + 19 + j * 4);
            for (int j = 0; j < 4; j++) k.q[j] = b.getFloat(p + 31 + j * 4);
            System.arraycopy(d, p + 47, k.ip, 0, 64);
            double ql = Math.sqrt(k.q[0] * k.q[0] + k.q[1] * k.q[1] + k.q[2] * k.q[2] + k.q[3] * k.q[3]);
            if (ql > 1e-9) for (int j = 0; j < 4; j++) k.q[j] /= ql; else k.q[3] = 1;
            List<Key> l = v.tracks.get(name);
            if (l == null) { l = new ArrayList<>(); v.tracks.put(name, l); }
            l.add(k);
            if (k.frame > v.maxFrame) v.maxFrame = k.frame;
            p += 111;
        }
        for (List<Key> l : v.tracks.values()) Collections.sort(l, new Comparator<Key>() { public int compare(Key a, Key c) { return Integer.compare(a.frame, c.frame); } });
        return v;
    }

    private static String cstr(byte[] d, int off, int len, Charset cs) {
        int e = off;
        while (e < off + len && d[e] != 0) e++;
        return new String(d, off, e - off, cs);
    }

    static String norm(String s) { return Normalizer.normalize(s, Normalizer.Form.NFKC).trim(); }

    public double duration() { return maxFrame / 30.0; }
    public double[][] sample(double sec, double[] root) { return frame(sec * 30.0, root); }
    public double[][] ori() { return ori; }
    public String label() { return "gerakan MMD"; }

    public boolean usable() {
        return tracks.containsKey("上半身") || tracks.containsKey("左腕") || tracks.containsKey("頭") || tracks.containsKey("左足") || tracks.containsKey("左足IK");
    }

    // ---------- evaluasi kunci ----------
    private static double bez(double p1, double p2, double s) {
        double u = 1 - s;
        return 3 * u * u * s * p1 + 3 * u * s * s * p2 + s * s * s;
    }

    private static double curve(Key b, int c, double t) {
        double x1 = (b.ip[c] & 255) / 127.0, y1 = (b.ip[c + 4] & 255) / 127.0, x2 = (b.ip[c + 8] & 255) / 127.0, y2 = (b.ip[c + 12] & 255) / 127.0;
        if (x1 == y1 && x2 == y2) return t;
        double lo = 0, hi = 1, s = t;
        for (int i = 0; i < 18; i++) {
            s = (lo + hi) / 2;
            if (bez(x1, x2, s) < t) lo = s; else hi = s;
        }
        return bez(y1, y2, s);
    }

    private Key find(List<Key> l, double f, int[] idx) {
        int lo = 0, hi = l.size() - 1;
        if (f <= l.get(0).frame) { idx[0] = 0; return null; }
        if (f >= l.get(hi).frame) { idx[0] = hi; return null; }
        while (hi - lo > 1) { int m = (lo + hi) >> 1; if (l.get(m).frame <= f) lo = m; else hi = m; }
        idx[0] = lo;
        return l.get(lo + 1);
    }

    /** Putaran (matriks 3x3 baris-utama, 9 angka) + posisi (meter) bone pada frame f. */
    private void eval(String name, double f, double[] R, double[] posM) {
        double[] q = {0, 0, 0, 1};
        posM[0] = posM[1] = posM[2] = 0;
        List<Key> l = tracks.get(name);
        if (l != null && !l.isEmpty()) {
            int[] ix = new int[1];
            Key nx = find(l, f, ix);
            Key a = l.get(ix[0]);
            if (nx == null) { q = a.q.clone(); for (int k = 0; k < 3; k++) posM[k] = a.pos[k] * 0.08; }
            else {
                double t = (f - a.frame) / (double) (nx.frame - a.frame);
                double tr = curve(nx, 3, t), tx = curve(nx, 0, t), ty = curve(nx, 1, t), tz = curve(nx, 2, t);
                q = slerp(a.q, nx.q, tr);
                posM[0] = (a.pos[0] + (nx.pos[0] - a.pos[0]) * tx) * 0.08;
                posM[1] = (a.pos[1] + (nx.pos[1] - a.pos[1]) * ty) * 0.08;
                posM[2] = (a.pos[2] + (nx.pos[2] - a.pos[2]) * tz) * 0.08;
            }
        }
        quatToMat(q, R);
    }

    private static double[] slerp(double[] a, double[] b, double t) {
        double dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
        double[] bb = b.clone();
        if (dot < 0) { dot = -dot; for (int i = 0; i < 4; i++) bb[i] = -bb[i]; }
        double[] r = new double[4];
        if (dot > 0.9995) { for (int i = 0; i < 4; i++) r[i] = a[i] + (bb[i] - a[i]) * t; }
        else {
            double th = Math.acos(dot), s = Math.sin(th), w1 = Math.sin((1 - t) * th) / s, w2 = Math.sin(t * th) / s;
            for (int i = 0; i < 4; i++) r[i] = a[i] * w1 + bb[i] * w2;
        }
        double l = Math.sqrt(r[0] * r[0] + r[1] * r[1] + r[2] * r[2] + r[3] * r[3]);
        for (int i = 0; i < 4; i++) r[i] /= l;
        return r;
    }

    static void quatToMat(double[] q, double[] R) {
        double x = q[0], y = q[1], z = q[2], w = q[3];
        R[0] = 1 - 2 * (y * y + z * z); R[1] = 2 * (x * y - z * w); R[2] = 2 * (x * z + y * w);
        R[3] = 2 * (x * y + z * w); R[4] = 1 - 2 * (x * x + z * z); R[5] = 2 * (y * z - x * w);
        R[6] = 2 * (x * z - y * w); R[7] = 2 * (y * z + x * w); R[8] = 1 - 2 * (x * x + y * y);
    }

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
    private static double[] mulv(double[] a, double s) { return new double[]{a[0] * s, a[1] * s, a[2] * s}; }
    private static double len(double[] a) { return Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]); }

    private void dispOri(int k, double[] m) {
        double[] r = m.clone();
        r[1] = -r[1]; r[2] = -r[2]; r[3] = -r[3]; r[6] = -r[6];
        System.arraycopy(r, 0, ori[k], 0, 9);
    }

    // ---------- rangka MMD standar (meter; x+ = kiri karakter, y atas, z+ = belakang) ----------
    static final double[] HIP = {0, 0.80, 0}, SP1 = {0, 0.95, 0}, SP2 = {0, 1.10, 0}, NECK = {0, 1.32, 0}, HEAD = {0, 1.42, 0};
    static final double ARM_ANG = Math.toRadians(35), UL = 0.26, FL = 0.24;

    private static double[] side(double[] v, int s) { return new double[]{v[0] * s, v[1], v[2]}; } // s=+1 kiri, -1 kanan

    private static double[] shoulderRest(int s) { return side(new double[]{0.03, 1.27, 0}, s); }
    private static double[] armRest(int s) { return side(new double[]{0.17, 1.27, 0}, s); }
    private static double[] elbowRest(int s) { double[] a = armRest(s); return new double[]{a[0] + s * UL * Math.cos(ARM_ANG), a[1] - UL * Math.sin(ARM_ANG), 0}; }
    private static double[] wristRest(int s) { double[] e = elbowRest(s); return new double[]{e[0] + s * FL * Math.cos(ARM_ANG), e[1] - FL * Math.sin(ARM_ANG), 0}; }
    private static double[] legRest(int s) { return side(new double[]{0.09, 0.80, 0}, s); }
    private static double[] kneeRest(int s) { return side(new double[]{0.09, 0.43, 0}, s); }
    private static double[] ankleRest(int s) { return side(new double[]{0.09, 0.08, 0}, s); }

    /**
     * Hitung 17 sendi COCO di ruang tampilan editor (x terbalik dari MMD). root[3] = gerak pusat badan (meter, sumbu MMD).
     */
    public double[][] frame(double f, double[] root) {
        double[] R = new double[9], tp = new double[3], tmp = new double[3];
        eval("センター", f, R, tp);
        double[] cen = tp.clone();
        eval("グルーブ", f, R, tp);
        cen = add(cen, tp);
        eval("腰", f, R, tp);
        if (tracks.containsKey("腰")) cen = add(cen, tp);
        double[] I = {1, 0, 0, 0, 1, 0, 0, 0, 1};
        double[] Rc = I;
        if (tracks.containsKey("センター")) { eval("センター", f, R, tmp); Rc = R.clone(); }
        root[0] = cen[0]; root[1] = cen[1]; root[2] = cen[2];

        double[] rLow = new double[9], rUp = new double[9], rUp2 = new double[9], rNeck = new double[9], rHead = new double[9];
        eval("下半身", f, rLow, tmp); rLow = mul(Rc, rLow);
        eval("上半身", f, rUp, tmp); rUp = mul(Rc, rUp);
        eval("上半身2", f, rUp2, tmp); rUp2 = mul(rUp, rUp2);
        double[] rChest = tracks.containsKey("上半身2") ? rUp2 : rUp;
        eval("首", f, rNeck, tmp); rNeck = mul(rChest, rNeck);
        eval("頭", f, rHead, tmp); rHead = mul(rNeck, rHead);

        double[] sp2P = add(add(SP1, cen), app(rUp, sub(SP2, SP1)));
        double[] chestP = tracks.containsKey("上半身2") ? sp2P : add(SP1, cen);
        double[] chestRest = tracks.containsKey("上半身2") ? SP2 : SP1;
        double[] neckP = add(chestP, app(rChest, sub(NECK, chestRest)));
        double[] headP = add(neckP, app(rNeck, sub(HEAD, NECK)));

        dispOri(0, rLow); dispOri(1, rUp); dispOri(2, rHead); dispOri(3, rChest);
        double[][] P = new double[17][];
        double[][] out = new double[17][];
        // kepala
        out[0] = add(headP, app(rHead, new double[]{0, 0.05, -0.10}));
        out[1] = add(headP, app(rHead, new double[]{0.03, 0.08, -0.09}));
        out[2] = add(headP, app(rHead, new double[]{-0.03, 0.08, -0.09}));
        out[3] = add(headP, app(rHead, new double[]{0.08, 0.05, 0}));
        out[4] = add(headP, app(rHead, new double[]{-0.08, 0.05, 0}));
        for (int s = 1; s >= -1; s -= 2) {
            String pre = s == 1 ? "左" : "右";
            int off = s == 1 ? 0 : 1;
            double[] rSh = new double[9], rArm = new double[9], rElb = new double[9];
            eval(pre + "肩", f, rSh, tmp); rSh = mul(rChest, rSh);
            eval(pre + "腕", f, rArm, tmp); rArm = mul(rSh, rArm);
            eval(pre + "ひじ", f, rElb, tmp);
            if (!tracks.containsKey(pre + "ひじ")) eval(pre + "肘", f, rElb, tmp);
            rElb = mul(rArm, rElb);
            double[] shP = add(chestP, app(rChest, sub(shoulderRest(s), chestRest)));
            double[] armP = add(shP, app(rSh, sub(armRest(s), shoulderRest(s))));
            double[] elP = add(armP, app(rArm, sub(elbowRest(s), armRest(s))));
            double[] wrP = add(elP, app(rElb, sub(wristRest(s), elbowRest(s))));
            out[5 + off] = armP; out[7 + off] = elP; out[9 + off] = wrP;
            // kaki
            double[] hipP = add(add(cen, app(rLow, sub(legRest(s), HIP))), HIP);
            double[] kP, aP;
            String ik = pre + "足IK";
            List<Key> ikl = tracks.get(ik);
            double l1 = len(sub(legRest(s), kneeRest(s))), l2 = len(sub(kneeRest(s), ankleRest(s)));
            if (ikl != null && !ikl.isEmpty()) {
                double[] ikRot = new double[9], ikPos = new double[3];
                eval(ik, f, ikRot, ikPos);
                double[] T = add(ankleRest(s), ikPos);
                double[] dv = sub(T, hipP);
                double d = len(dv);
                double dmax = l1 + l2 - 1e-4, dmin = Math.abs(l1 - l2) + 1e-3;
                double dc = Math.max(dmin, Math.min(dmax, d));
                double[] u = d < 1e-9 ? new double[]{0, -1, 0} : mulv(dv, 1 / d);
                double a = (l1 * l1 - l2 * l2 + dc * dc) / (2 * dc), h = Math.sqrt(Math.max(0, l1 * l1 - a * a));
                double[] front = {0, 0, -1};
                double fu = front[0] * u[0] + front[1] * u[1] + front[2] * u[2];
                double[] nrm = sub(front, mulv(u, fu));
                double nl = len(nrm);
                nrm = nl < 1e-6 ? new double[]{0, 0, -1} : mulv(nrm, 1 / nl);
                kP = add(add(hipP, mulv(u, a)), mulv(nrm, h));
                aP = add(hipP, mulv(u, dc));
            } else {
                double[] rLeg = new double[9], rKnee = new double[9];
                eval(pre + "足", f, rLeg, tmp); rLeg = mul(rLow, rLeg);
                eval(pre + "ひざ", f, rKnee, tmp);
                if (!tracks.containsKey(pre + "ひざ")) eval(pre + "膝", f, rKnee, tmp);
                rKnee = mul(rLeg, rKnee);
                kP = add(hipP, app(rLeg, sub(kneeRest(s), legRest(s))));
                aP = add(kP, app(rKnee, sub(ankleRest(s), kneeRest(s))));
            }
            out[11 + off] = hipP; out[13 + off] = kP; out[15 + off] = aP;
        }
        // MMD -> ruang tampilan: x dibalik
        for (int i = 0; i < 17; i++) P[i] = new double[]{-out[i][0], out[i][1], out[i][2]};
        return P;
    }
}
