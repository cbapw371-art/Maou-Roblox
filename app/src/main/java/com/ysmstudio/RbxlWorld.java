package com.ysmstudio;

import java.util.ArrayList;
import java.util.Arrays;

/** Dunia dari file .rbxl: bucket spasial, mesh builder (props + terrain), fisika (tanah/dinding). Satuan stud. */
public final class RbxlWorld {
    public static final int CELL = 128;
    public final RbxlFile f;
    public final RbxlFile.Terrain ter;
    public int gx0, gz0, gw, gd;
    int[] rStart, rOrder, cStart, cOrder;
    int[] big;
    float[] rad;
    public float[] spawn = {0, 50, 0};
    public String title;
    // tile material
    public static final int M_PLASTIC = 21, M_CONCRETE = 22, M_ASPHALT = 23, M_GRASS = 24, M_METAL = 25, M_COBBLE = 26, M_GROUND = 27, M_WOODP = 28, M_FABRIC = 29, M_SNOW = 30, M_SAND = 20, M_ROCK = 7, M_BRICK = 9;

    public RbxlWorld(RbxlFile f) {
        this.f = f; this.ter = f.terrain;
        int n = f.n;
        rad = new float[n];
        int minx = Integer.MAX_VALUE, minz = Integer.MAX_VALUE, maxx = Integer.MIN_VALUE, maxz = Integer.MIN_VALUE;
        int[] cx = new int[n], cz = new int[n];
        int nb = 0;
        for (int i = 0; i < n; i++) {
            float sx = f.size[i * 3], sy = f.size[i * 3 + 1], sz = f.size[i * 3 + 2];
            rad[i] = 0.5f * (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
            cx[i] = (int) Math.floor(f.cf[i * 12 + 9] / CELL); cz[i] = (int) Math.floor(f.cf[i * 12 + 11] / CELL);
            if (rad[i] > CELL * 0.6f) nb++;
        }
        big = new int[nb]; nb = 0;
        for (int i = 0; i < n; i++) {
            if (rad[i] > CELL * 0.6f) { big[nb++] = i; continue; }
            minx = Math.min(minx, cx[i]); maxx = Math.max(maxx, cx[i]); minz = Math.min(minz, cz[i]); maxz = Math.max(maxz, cz[i]);
        }
        if (minx > maxx) { minx = minz = 0; maxx = maxz = 0; }
        gx0 = minx - 1; gz0 = minz - 1; gw = maxx - minx + 3; gd = maxz - minz + 3;
        int cells = gw * gd;
        rStart = new int[cells + 1]; cStart = new int[cells + 1];
        for (int i = 0; i < n; i++) {
            if (rad[i] > CELL * 0.6f) continue;
            int c = (cz[i] - gz0) * gw + (cx[i] - gx0);
            if ((f.flags[i] & RbxlFile.FL_VISIBLE) != 0) rStart[c + 1]++;
            if ((f.flags[i] & RbxlFile.FL_COLLIDE) != 0) cStart[c + 1]++;
        }
        for (int i = 0; i < cells; i++) { rStart[i + 1] += rStart[i]; cStart[i + 1] += cStart[i]; }
        rOrder = new int[rStart[cells]]; cOrder = new int[cStart[cells]];
        int[] rp = Arrays.copyOf(rStart, cells), cp = Arrays.copyOf(cStart, cells);
        for (int i = 0; i < n; i++) {
            if (rad[i] > CELL * 0.6f) continue;
            int c = (cz[i] - gz0) * gw + (cx[i] - gx0);
            if ((f.flags[i] & RbxlFile.FL_VISIBLE) != 0) rOrder[rp[c]++] = i;
            if ((f.flags[i] & RbxlFile.FL_COLLIDE) != 0) cOrder[cp[c]++] = i;
        }
        // spawn
        float sx = 0, sz = 0;
        if (f.spawn != null) { sx = f.spawn[0]; sz = f.spawn[2]; }
        else {
            // cari jalan (DashedLine / Road) terdekat dengan median; jika tidak ada, tengah prim
            ArrayList<Integer> cand = new ArrayList<>();
            for (int i = 0; i < n; i++) { String s = f.name[i]; if (s != null && (s.startsWith("DashedLine") || s.startsWith("Road") || s.startsWith("Marking"))) cand.add(i); }
            if (cand.isEmpty()) for (int i = 0; i < n; i++) cand.add(i);
            double[] xs = new double[cand.size()], zs = new double[cand.size()];
            for (int k = 0; k < xs.length; k++) { xs[k] = f.cf[cand.get(k) * 12 + 9]; zs[k] = f.cf[cand.get(k) * 12 + 11]; }
            double[] sx2 = xs.clone(), sz2 = zs.clone(); Arrays.sort(sx2); Arrays.sort(sz2);
            double mx = sx2[sx2.length / 2], mz = sz2[sz2.length / 2];
            double best = 1e30;
            for (int k = 0; k < xs.length; k++) { double d = (xs[k] - mx) * (xs[k] - mx) + (zs[k] - mz) * (zs[k] - mz); if (d < best) { best = d; sx = (float) xs[k]; sz = (float) zs[k]; } }
        }
        double gy = groundAt(sx, sz, 1e6, 1e9);
        spawn = new float[]{sx, (float) (gy < -1e8 ? (f.spawn != null ? f.spawn[1] : 50) : gy) + 3f, sz};
    }

    // ================== tinggi terrain ==================
    public double terrainH(double x, double z) {
        if (ter == null) return -1e9;
        double u = x / 4.0 - 0.5 - ter.x0, v = z / 4.0 - 0.5 - ter.z0;
        int i = (int) Math.floor(u), j = (int) Math.floor(v);
        if (i < 0 || j < 0 || i + 1 >= ter.w || j + 1 >= ter.d) return -1e9;
        double fu = u - i, fv = v - j;
        float a = ter.top[j * ter.w + i], b = ter.top[j * ter.w + i + 1], c = ter.top[(j + 1) * ter.w + i], d = ter.top[(j + 1) * ter.w + i + 1];
        if (Float.isNaN(a) || Float.isNaN(b) || Float.isNaN(c) || Float.isNaN(d)) return -1e9;
        return (a * (1 - fu) + b * fu) * (1 - fv) + (c * (1 - fu) + d * fu) * fv;
    }

    // ================== fisika prim ==================
    /** Interval y (dunia) dari garis vertikal di (x,z) yang menembus prim i; null jika tidak. */
    private boolean clip(int i, double x, double z, double[] out) {
        int o = i * 12;
        float[] c = f.cf;
        double dx = x - c[o + 9], dz = z - c[o + 11], dy0 = -c[o + 10];
        // l = R^T (w - cp), w=(x,y,z); R baris-mayor: l_i = sum_j R[j][i] * d_j
        double l0x = c[o] * dx + c[o + 3] * dy0 + c[o + 6] * dz, l0y = c[o + 1] * dx + c[o + 4] * dy0 + c[o + 7] * dz, l0z = c[o + 2] * dx + c[o + 5] * dy0 + c[o + 8] * dz;
        double ux = c[o + 3], uy = c[o + 4], uz = c[o + 5];
        double hx = f.size[i * 3] / 2.0, hy = f.size[i * 3 + 1] / 2.0, hz = f.size[i * 3 + 2] / 2.0;
        double lo = -1e18, hi = 1e18;
        // slab sumbu lokal
        double[] l0 = {l0x, l0y, l0z}, u3 = {ux, uy, uz}, h3 = {hx, hy, hz};
        for (int a = 0; a < 3; a++) {
            double ua = u3[a], lp = l0[a], h = h3[a];
            if (Math.abs(ua) < 1e-9) { if (lp < -h || lp > h) return false; }
            else { double t1 = (-h - lp) / ua, t2 = (h - lp) / ua; if (t1 > t2) { double t = t1; t1 = t2; t2 = t; } lo = Math.max(lo, t1); hi = Math.min(hi, t2); }
        }
        if (f.kind[i] == RbxlFile.WEDGE || f.kind[i] == RbxlFile.CWEDGE) {
            double nA = hz * 2, nB = -hy * 2; // n=(0, sz, -sy) -> sz*y - sy*z <= 0
            double a = nA * uy + nB * uz, b = -(nA * l0y + nB * l0z);
            if (Math.abs(a) < 1e-9) { if (b < 0) return false; }
            else if (a > 0) hi = Math.min(hi, b / a); else lo = Math.max(lo, b / a);
        }
        if (lo > hi) return false;
        out[0] = lo; out[1] = hi;
        return true;
    }

    public int lastSurface = -1;
    private final double[] iv = new double[2];

    /** Permukaan tertinggi di (x,z) yang tidak lebih tinggi dari footY + step. */
    public double groundAt(double x, double z, double footY, double step) { return groundAt(x, z, footY, step, step); }

    public double groundAt(double x, double z, double footY, double step, double tstep) {
        double best = -1e9; lastSurface = -1;
        double lim = footY + step;
        double th = terrainH(x, z);
        if (th <= footY + tstep && th > best) best = th;
        int cxx = (int) Math.floor(x / CELL) - gx0, czz = (int) Math.floor(z / CELL) - gz0;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            int ax = cxx + dx, az = czz + dz;
            if (ax < 0 || az < 0 || ax >= gw || az >= gd) continue;
            int c = az * gw + ax;
            for (int k = cStart[c]; k < cStart[c + 1]; k++) {
                int i = cOrder[k];
                if (Math.abs(f.cf[i * 12 + 9] - x) > rad[i] || Math.abs(f.cf[i * 12 + 11] - z) > rad[i]) continue;
                if (!clip(i, x, z, iv)) continue;
                if (iv[1] <= lim && iv[1] > best) { best = iv[1]; lastSurface = i; }
            }
        }
        for (int i : big) {
            if ((f.flags[i] & RbxlFile.FL_COLLIDE) == 0) continue;
            if (!clip(i, x, z, iv)) continue;
            if (iv[1] <= lim && iv[1] > best) { best = iv[1]; lastSurface = i; }
        }
        return best;
    }

    /** Dorong bola (x,y,z,r) keluar dari prim; hasil di push[0..1] (horizontal). Mengembalikan true jika bertabrakan. */
    private boolean sphere(int i, double x, double y, double z, double r, double[] push) {
        int o = i * 12;
        float[] c = f.cf;
        double dx = x - c[o + 9], dy = y - c[o + 10], dz = z - c[o + 11];
        double lx = c[o] * dx + c[o + 3] * dy + c[o + 6] * dz, ly = c[o + 1] * dx + c[o + 4] * dy + c[o + 7] * dz, lz = c[o + 2] * dx + c[o + 5] * dy + c[o + 8] * dz;
        double hx = f.size[i * 3] / 2.0, hy = f.size[i * 3 + 1] / 2.0, hz = f.size[i * 3 + 2] / 2.0;
        // jarak bertanda ke tiap bidang
        double bd = -1e18; int bi = -1; double[] bn = null;
        double[] d6 = {lx - hx, -lx - hx, ly - hy, -ly - hy, lz - hz, -lz - hz};
        for (int k = 0; k < 6; k++) if (d6[k] > bd) { bd = d6[k]; bi = k; }
        double nx = 0, ny = 0, nz = 0;
        switch (bi) { case 0: nx = 1; break; case 1: nx = -1; break; case 2: ny = 1; break; case 3: ny = -1; break; case 4: nz = 1; break; default: nz = -1; }
        if (f.kind[i] == RbxlFile.WEDGE || f.kind[i] == RbxlFile.CWEDGE) {
            double sl = hz * 2, sb = -hy * 2, ln = Math.hypot(sl, sb);
            double ds = (sl * ly + sb * lz) / ln;
            if (ds > bd) { bd = ds; nx = 0; ny = sl / ln; nz = sb / ln; }
        }
        if (bd >= r) return false;
        // normal lokal -> dunia
        double wx = c[o] * nx + c[o + 1] * ny + c[o + 2] * nz, wy = c[o + 3] * nx + c[o + 4] * ny + c[o + 5] * nz, wz = c[o + 6] * nx + c[o + 7] * ny + c[o + 8] * nz;
        double hl = Math.hypot(wx, wz);
        if (hl < 0.5) return false; // permukaan datar/langit-langit: ditangani tanah
        double pen = r - bd;
        push[0] = wx / hl * pen; push[1] = wz / hl * pen;
        return true;
    }

    private final double[] pu = new double[2];

    /** Selesaikan tabrakan horizontal untuk pemain (kaki di p[1]). */
    public void resolve(double[] p, double r, double step) {
        double[] hs = {p[1] + step + 0.6 + r * 0.2, p[1] + 2.6, p[1] + 4.2};
        for (int it = 0; it < 3; it++) {
            boolean any = false;
            int cxx = (int) Math.floor(p[0] / CELL) - gx0, czz = (int) Math.floor(p[2] / CELL) - gz0;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                int ax = cxx + dx, az = czz + dz;
                if (ax < 0 || az < 0 || ax >= gw || az >= gd) continue;
                int c = az * gw + ax;
                for (int k = cStart[c]; k < cStart[c + 1]; k++) {
                    int i = cOrder[k];
                    if (Math.abs(f.cf[i * 12 + 9] - p[0]) > rad[i] + r || Math.abs(f.cf[i * 12 + 11] - p[2]) > rad[i] + r || Math.abs(f.cf[i * 12 + 10] - p[1] - 2) > rad[i] + 4) continue;
                    for (double hy : hs) if (sphere(i, p[0], hy, p[2], r, pu)) { p[0] += pu[0]; p[2] += pu[1]; any = true; }
                }
            }
            for (int i : big) {
                if ((f.flags[i] & RbxlFile.FL_COLLIDE) == 0) continue;
                for (double hy : hs) if (sphere(i, p[0], hy, p[2], r, pu)) { p[0] += pu[0]; p[2] += pu[1]; any = true; }
            }
            if (!any) break;
        }
    }

    // ================== MESH ==================
    public static final class Mesh {
        public int[] d; public int verts;
        public Mesh(int[] d, int v) { this.d = d; verts = v; }
    }

    public static final class Out {
        public final ArrayList<Mesh> opaque = new ArrayList<>(), trans = new ArrayList<>();
        int[] cur = new int[6 * 4096]; int cn; boolean tr;
        final ArrayList<Mesh> target;
        Out(ArrayList<Mesh> t) { target = t; }
        void flush() { if (cn > 0) { target.add(new Mesh(Arrays.copyOf(cur, cn * 6), cn)); cn = 0; } }
    }

    /** Pembangun vertex 24 byte: x,y,z | n(3)+mat | rgba | uv. */
    final class MB {
        final Out o;
        double ox, oz;
        MB(Out o) { this.o = o; }
        void v(double x, double y, double z, double nx, double ny, double nz, int mat, int col, double u, double w) {
            Out q = o;
            x -= ox; z -= oz; u /= 4; w /= 4;
            if (q.cn * 6 + 6 > q.cur.length) { if (q.cn >= 65532 - 4) { q.flush(); } else q.cur = Arrays.copyOf(q.cur, q.cur.length * 2); }
            int b = q.cn * 6;
            q.cur[b] = Float.floatToRawIntBits((float) x); q.cur[b + 1] = Float.floatToRawIntBits((float) y); q.cur[b + 2] = Float.floatToRawIntBits((float) z);
            q.cur[b + 3] = ((int) Math.round(nx * 127 + 128) & 255) | (((int) Math.round(ny * 127 + 128) & 255) << 8) | (((int) Math.round(nz * 127 + 128) & 255) << 16) | ((mat & 255) << 24);
            q.cur[b + 4] = col;
            int uu = (int) Math.max(0, Math.min(65535, Math.round(u * 65535))), vv = (int) Math.max(0, Math.min(65535, Math.round(w * 65535)));
            q.cur[b + 5] = uu | (vv << 16);
            q.cn++;
        }
        void begin() { if (o.cn >= 65532 - 4) o.flush(); }
    }

    static int rgba(int rgb, int a, double shade) {
        int r = (int) Math.min(255, ((rgb >> 16) & 255) * shade), g = (int) Math.min(255, ((rgb >> 8) & 255) * shade), b = (int) Math.min(255, (rgb & 255) * shade);
        return r | (g << 8) | (b << 16) | (a << 24);
    }

    static int tileFor(int m) {
        switch (m) {
            case 256: return M_PLASTIC; case 272: return M_PLASTIC; case 288: return M_PLASTIC;
            case 512: return GameTex.WOOD; case 528: return M_WOODP;
            case 784: case 832: case 816: case 836: case 864: return M_CONCRETE;
            case 788: case 800: case 896: case 912: case 820: return GameTex.ROCK;
            case 804: return GameTex.ROCK;
            case 848: return GameTex.BRICK; case 880: return M_COBBLE;
            case 1040: case 1056: case 1072: case 1088: return M_METAL;
            case 1280: case 1284: return M_GRASS; case 1296: return GameTex.SAND_P; case 1312: return M_FABRIC;
            case 1328: return M_SNOW; case 1344: case 1360: return M_GROUND; case 1376: return M_ASPHALT; case 1392: return M_CONCRETE;
            case 1536: case 1552: case 1568: case 1584: return M_PLASTIC;
            default: return M_PLASTIC;
        }
    }

    private static final double[][] FACES = {
        // normal, then 4 corner signs (local, CCW dari luar)
        {1, 0, 0, 1, -1, -1, 1, -1, 1, 1, 1, 1, 1, 1, -1},
        {-1, 0, 0, -1, -1, 1, -1, -1, -1, -1, 1, -1, -1, 1, 1},
        {0, 1, 0, -1, 1, -1, 1, 1, -1, 1, 1, 1, -1, 1, 1},
        {0, -1, 0, -1, -1, 1, 1, -1, 1, 1, -1, -1, -1, -1, -1},
        {0, 0, 1, -1, -1, 1, -1, 1, 1, 1, 1, 1, 1, -1, 1},
        {0, 0, -1, 1, -1, -1, 1, 1, -1, -1, 1, -1, -1, -1, -1}};

    void emit(MB mb, int i, double shade, boolean far) {
        float[] c = f.cf; int o = i * 12;
        double sx = f.size[i * 3], sy = f.size[i * 3 + 1], sz = f.size[i * 3 + 2];
        int rgb = f.rgb[i], al = f.alpha[i] & 255, kind = f.kind[i];
        int tile = tileFor(f.mat[i]);
        if (kind == RbxlFile.CYL_Y && f.name[i] != null && (f.name[i].toLowerCase().contains("trunk") || f.name[i].toLowerCase().contains("log"))) tile = GameTex.BARK;
        int col = rgba(rgb, al, shade);
        double[] P = new double[3];
        switch (kind) {
            case RbxlFile.BOX: case RbxlFile.CYL_X: case RbxlFile.CYL_Y: case RbxlFile.CONE: case RbxlFile.BLOB: case RbxlFile.BALL: case RbxlFile.CROSS: break;
        }
        switch (kind) {
            case RbxlFile.BOX: {
                for (double[] fc : FACES) {
                    mb.begin();
                    for (int k = 0; k < 4; k++) pt(mb, c, o, sx, sy, sz, fc[3 + k * 3] * 0.5, fc[4 + k * 3] * 0.5, fc[5 + k * 3] * 0.5, fc[0], fc[1], fc[2], tile, col, 0, 0);
                }
                break;
            }
            case RbxlFile.WEDGE: case RbxlFile.CWEDGE: {
                double[] A = {-.5, -.5, -.5}, B = {.5, -.5, -.5}, Cc = {.5, -.5, .5}, D = {-.5, -.5, .5}, E = {-.5, .5, .5}, F = {.5, .5, .5};
                double ln = Math.hypot(sz, sy);
                quad4(mb, c, o, sx, sy, sz, D, Cc, B, A, 0, -1, 0, tile, col);                  // bawah
                quad4(mb, c, o, sx, sy, sz, Cc, D, E, F, 0, 0, 1, tile, col);                  // belakang
                quad4(mb, c, o, sx, sy, sz, A, B, F, E, 0, sz / ln, -sy / ln, tile, col);      // lereng
                quad4(mb, c, o, sx, sy, sz, B, Cc, F, F, 1, 0, 0, tile, col);                  // sisi +x
                quad4(mb, c, o, sx, sy, sz, D, A, E, E, -1, 0, 0, tile, col);                  // sisi -x
                break;
            }
            case RbxlFile.CYL_X: case RbxlFile.CYL_Y: case RbxlFile.CONE: {
                int ns = far ? 8 : 12;
                boolean ax = kind == RbxlFile.CYL_X;
                double r1 = kind == RbxlFile.CONE ? 0 : 0.5;
                for (int s = 0; s < ns; s++) {
                    double a0 = 2 * Math.PI * s / ns, a1 = 2 * Math.PI * (s + 1) / ns;
                    double c0 = Math.cos(a0) * 0.5, s0 = Math.sin(a0) * 0.5, c1 = Math.cos(a1) * 0.5, s1 = Math.sin(a1) * 0.5;
                    double m = (a0 + a1) / 2, nc = Math.cos(m), nsn = Math.sin(m);
                    mb.begin();
                    double t0 = kind == RbxlFile.CONE ? 0 : r1;
                    if (ax) {
                        pt(mb, c, o, sx, sy, sz, -.5, c0, s0, 0, nc, nsn, tile, col, 0, 0); pt(mb, c, o, sx, sy, sz, .5, c0, s0, 0, nc, nsn, tile, col, 0, 0);
                        pt(mb, c, o, sx, sy, sz, .5, c1, s1, 0, nc, nsn, tile, col, 0, 0); pt(mb, c, o, sx, sy, sz, -.5, c1, s1, 0, nc, nsn, tile, col, 0, 0);
                        mb.begin();
                        pt(mb, c, o, sx, sy, sz, .5, 0, 0, 1, 0, 0, tile, col, 0, 0); pt(mb, c, o, sx, sy, sz, .5, c0, s0, 1, 0, 0, tile, col, 0, 0);
                        pt(mb, c, o, sx, sy, sz, .5, c1, s1, 1, 0, 0, tile, col, 0, 0); pt(mb, c, o, sx, sy, sz, .5, c1, s1, 1, 0, 0, tile, col, 0, 0);
                    } else {
                        double tx0 = c0 * (kind == RbxlFile.CONE ? 0.0 : 1), tz0 = s0 * (kind == RbxlFile.CONE ? 0.0 : 1), tx1 = c1 * (kind == RbxlFile.CONE ? 0.0 : 1), tz1 = s1 * (kind == RbxlFile.CONE ? 0.0 : 1);
                        pt(mb, c, o, sx, sy, sz, c0, -.5, s0, nc, 0.2, nsn, tile, col, 0, 0); pt(mb, c, o, sx, sy, sz, c1, -.5, s1, nc, 0.2, nsn, tile, col, 0, 0);
                        pt(mb, c, o, sx, sy, sz, tx1, .5, tz1, nc, 0.2, nsn, tile, col, 0, 0); pt(mb, c, o, sx, sy, sz, tx0, .5, tz0, nc, 0.2, nsn, tile, col, 0, 0);
                        if (kind != RbxlFile.CONE) { mb.begin(); pt(mb, c, o, sx, sy, sz, 0, .5, 0, 0, 1, 0, tile, col, 0, 0); pt(mb, c, o, sx, sy, sz, c1, .5, s1, 0, 1, 0, tile, col, 0, 0); pt(mb, c, o, sx, sy, sz, c0, .5, s0, 0, 1, 0, tile, col, 0, 0); pt(mb, c, o, sx, sy, sz, c0, .5, s0, 0, 1, 0, tile, col, 0, 0); }
                    }
                }
                break;
            }
            case RbxlFile.BALL: case RbxlFile.BLOB: {
                int ns = far ? 6 : 8, nr = far ? 3 : 5;
                int bt = kind == RbxlFile.BLOB ? GameTex.NEEDLE : tile;
                for (int rr = 0; rr < nr; rr++) for (int s = 0; s < ns; s++) {
                    double t0 = Math.PI * rr / nr - Math.PI / 2, t1 = Math.PI * (rr + 1) / nr - Math.PI / 2;
                    double a0 = 2 * Math.PI * s / ns, a1 = 2 * Math.PI * (s + 1) / ns;
                    mb.begin();
                    double[][] q = {{t0, a0}, {t0, a1}, {t1, a1}, {t1, a0}};
                    for (double[] pq : q) {
                        double ex = Math.cos(pq[0]) * Math.cos(pq[1]), ey = Math.sin(pq[0]), ez = Math.cos(pq[0]) * Math.sin(pq[1]);
                        double ww = (pq[1] / (2 * Math.PI)), hh = (pq[0] / Math.PI + .5);
                        pt(mb, c, o, sx, sy, sz, ex * .5, ey * .5, ez * .5, ex, ey, ez, kind == RbxlFile.BLOB ? bt : tile, col, 0, 0);
                    }
                }
                break;
            }
            case RbxlFile.CROSS: {
                for (int k = 0; k < 2; k++) {
                    mb.begin();
                    double a = k == 0 ? 1 : 0, b = k == 0 ? 0 : 1;
                    pt(mb, c, o, sx, sy, sz, -.5 * a, -.5, -.5 * b, b, 0, a, GameTex.TUFT, col, 0, 1); pt(mb, c, o, sx, sy, sz, .5 * a, -.5, .5 * b, b, 0, a, GameTex.TUFT, col, 1, 1);
                    pt(mb, c, o, sx, sy, sz, .5 * a, .5, .5 * b, b, 0, a, GameTex.TUFT, col, 1, 0); pt(mb, c, o, sx, sy, sz, -.5 * a, .5, -.5 * b, b, 0, a, GameTex.TUFT, col, 0, 0);
                }
                break;
            }
        }
    }

    // titik lokal (x,y,z dalam [-.5,.5]) -> dunia
    void pt(MB mb, float[] c, int o, double sx, double sy, double sz, double lx, double ly, double lz, double nx, double ny, double nz, int tile, int col, double u, double w) {
        double x = lx * sx, y = ly * sy, z = lz * sz;
        double wx = c[o] * x + c[o + 1] * y + c[o + 2] * z + c[o + 9], wy = c[o + 3] * x + c[o + 4] * y + c[o + 5] * z + c[o + 10], wz = c[o + 6] * x + c[o + 7] * y + c[o + 8] * z + c[o + 11];
        double nxw = c[o] * nx + c[o + 1] * ny + c[o + 2] * nz, nyw = c[o + 3] * nx + c[o + 4] * ny + c[o + 5] * nz, nzw = c[o + 6] * nx + c[o + 7] * ny + c[o + 8] * nz;
        boolean vtx = tile == GameTex.TUFT || tile == GameTex.LEAF;
        mb.v(wx, wy, wz, nxw, nyw, nzw, vtx ? 128 + tile : tile, col, u, w);
    }

    void quad4(MB mb, float[] c, int o, double sx, double sy, double sz, double[] a, double[] b, double[] d, double[] e, double nx, double ny, double nz, int tile, int col) {
        mb.begin();
        double[][] q = {a, b, d, e};
        for (double[] p : q) pt(mb, c, o, sx, sy, sz, p[0], p[1], p[2], nx, ny, nz, tile, col, 0, 0);
    }

    /** Bangun mesh sel (cx,cz relatif grid). far = detail rendah. */
    public Out buildCell(int cx, int cz, boolean far) {
        Out opq = new Out(null) , dummy = null;
        Out res = new Out(null);
        // dua keluaran terpisah
        final ArrayList<Mesh> op = res.opaque, tr = res.trans;
        Out a = new Out(op), b = new Out(tr);
        MB ma = new MB(a), mbT = new MB(b);
        ma.ox = mbT.ox = (gx0 + cx) * (double) CELL; ma.oz = mbT.oz = (gz0 + cz) * (double) CELL;
        if (cx >= 0 && cz >= 0 && cx < gw && cz < gd) {
            int c = cz * gw + cx;
            for (int k = rStart[c]; k < rStart[c + 1]; k++) {
                int i = rOrder[k];
                if (far && rad[i] < 4.5f) continue;
                if (!far && rad[i] < 0.45f) continue;
                boolean t = (f.alpha[i] & 255) < 250;
                emit(t ? mbT : ma, i, 1.0, far);
            }
        }
        a.flush(); b.flush();
        return res;
    }

    public Out buildBig() {
        Out res = new Out(null);
        Out a = new Out(res.opaque), b = new Out(res.trans);
        MB ma = new MB(a), mbT = new MB(b);
        for (int i : big) {
            if ((f.flags[i] & RbxlFile.FL_VISIBLE) == 0) continue;
            emit((f.alpha[i] & 255) < 250 ? mbT : ma, i, 1.0, true);
        }
        a.flush(); b.flush();
        return res;
    }

    /** Ubin terrain 32x32 kolom (128 stud); step = langkah kolom (1 = detail penuh). */
    public Mesh buildTerrain(int tx, int tz, int step) {
        if (ter == null) return null;
        int w = ter.w, d = ter.d;
        int c0x = tx * 32, c0z = tz * 32;
        if (c0x >= w || c0z >= d) return null;
        double tox = (ter.x0 + c0x) * 4.0, toz = (ter.z0 + c0z) * 4.0;
        int n = 32 / step;
        int[] buf = new int[6 * 4 * n * n];
        int cnt = 0;
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            int[] ci = {c0x + i * step, c0x + (i + 1) * step, c0x + (i + 1) * step, c0x + i * step};
            int[] cj = {c0z + j * step, c0z + j * step, c0z + (j + 1) * step, c0z + (j + 1) * step};
            boolean ok = true; float[] hh = new float[4];
            for (int k = 0; k < 4; k++) {
                int xi = Math.min(w - 1, ci[k]), zj = Math.min(d - 1, cj[k]);
                hh[k] = ter.top[zj * w + xi];
                if (Float.isNaN(hh[k])) ok = false;
            }
            if (!ok) continue;
            // normal dari beda tinggi
            double dx1 = step * 4.0, ny = 1;
            double[] nx = new double[4], nz = new double[4];
            for (int k = 0; k < 4; k++) {
                int xi = Math.min(w - 1, ci[k]), zj = Math.min(d - 1, cj[k]);
                float hl = hAt(xi - step, zj, hh[k]), hr = hAt(xi + step, zj, hh[k]), hu = hAt(xi, zj - step, hh[k]), hd = hAt(xi, zj + step, hh[k]);
                double gx = (hl - hr) / (2.0 * step * 4), gz = (hu - hd) / (2.0 * step * 4);
                double l = Math.sqrt(gx * gx + 1 + gz * gz);
                nx[k] = gx / l; nz[k] = gz / l; hh[k] = hh[k];
                // simpan ny di slot terpisah
            }
            int[] mats = new int[4];
            for (int k = 0; k < 4; k++) { int xi = Math.min(w - 1, ci[k]), zj = Math.min(d - 1, cj[k]); mats[k] = ter.mat[zj * w + xi]; }
            int pm = mats[0];
            int tile = terTile(pm);
            for (int k = 0; k < 4; k++) {
                int xi = Math.min(w - 1, ci[k]), zj = Math.min(d - 1, cj[k]);
                double px = (ter.x0 + xi) * 4.0 + 2 - tox, pz = (ter.z0 + zj) * 4.0 + 2 - toz;
                double l = Math.sqrt(nx[k] * nx[k] + nz[k] * nz[k]); double nyy = Math.sqrt(Math.max(0.0001, 1 - l * l));
                int rgb = ter.colors[Math.min(22, Math.max(2, mats[k]))];
                int b = cnt * 6;
                buf[b] = Float.floatToRawIntBits((float) px); buf[b + 1] = Float.floatToRawIntBits(hh[k]); buf[b + 2] = Float.floatToRawIntBits((float) pz);
                buf[b + 3] = ((int) Math.round(nx[k] * 127 + 128) & 255) | (((int) Math.round(nyy * 127 + 128) & 255) << 8) | (((int) Math.round(nz[k] * 127 + 128) & 255) << 16) | (tile << 24);
                buf[b + 4] = (rgb >> 16 & 255) | ((rgb >> 8 & 255) << 8) | ((rgb & 255) << 16) | (255 << 24);
                buf[b + 5] = 0;
                cnt++;
            }
        }
        return cnt == 0 ? null : new Mesh(Arrays.copyOf(buf, cnt * 6), cnt);
    }

    float hAt(int xi, int zj, float def) {
        if (xi < 0 || zj < 0 || xi >= ter.w || zj >= ter.d) return def;
        float v = ter.top[zj * ter.w + xi];
        return Float.isNaN(v) ? def : v;
    }

    static int terTile(int m) {
        switch (m) {
            case 2: case 19: return M_GRASS; case 8: case 3: case 13: case 21: return GameTex.ROCK; case 10: case 9: case 18: return M_SNOW;
            case 14: case 12: return M_GROUND; case 6: case 11: return GameTex.SAND_P; case 4: case 22: case 20: return M_CONCRETE; case 16: return M_ASPHALT; case 17: return M_COBBLE;
            default: return M_PLASTIC;
        }
    }
}
