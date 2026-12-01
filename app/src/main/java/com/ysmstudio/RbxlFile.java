package com.ysmstudio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Pembaca langsung file tempat Roblox (.rbxl / .rbxm biner, kompresi LZ4 & Zstd) — tanpa konversi.
 * Mengambil: part (Part, Wedge, Mesh, Union, Seat, ...), Terrain (SmoothGrid), Lighting/Atmosphere, SpawnLocation.
 * Satuan = stud Roblox. Sumbu sama dengan Roblox (Y atas).
 */
public final class RbxlFile {
    // jenis bentuk
    public static final int BOX = 0, WEDGE = 1, CYL_X = 2, BALL = 3, CYL_Y = 4, BLOB = 5, CROSS = 6, CWEDGE = 7, CONE = 8;
    public static final int FL_VISIBLE = 1, FL_COLLIDE = 2;

    /** Hasil: array paralel per prim. */
    public int n;
    public float[] cf;        // 12/prim: R00 R01 R02 R10 R11 R12 R20 R21 R22 px py pz
    public float[] size;      // 3/prim
    public int[] rgb;         // 0xRRGGBB
    public byte[] kind;
    public short[] mat;       // enum Material Roblox
    public byte[] alpha;      // 0..255 opasitas
    public byte[] flags;
    public String[] name;

    public Terrain terrain;
    public float[] spawn;     // x,y,z atau null
    public float clockTime = 14f, brightness = 2f;
    public int ambient = 0x8C8C8C, outdoorAmbient = 0x8C8C8C, fogColor = 0xC0C0C0, atmoColor = 0xC7D1E6;
    public float fogEnd = 100000f, atmoDensity = 0.3f, atmoHaze = 0f;
    public boolean hasAtmosphere;

    public static final class Terrain {
        public int x0, z0, w, d;        // kolom (satuan voxel 4 stud), asal voxel min
        public float[] top;             // tinggi permukaan padat (stud), NaN = kosong
        public byte[] mat;              // id material internal
        public float[] water;           // tinggi air (stud), NaN = tidak ada
        public int[] colors = new int[23]; // indeks = id material internal
    }

    // ---------- util ----------
    static byte[] lz4(byte[] src, int off, int len, int outLen) {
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

    static int[] untransform(byte[] b, int off, int cnt) {
        int[] r = new int[cnt];
        for (int i = 0; i < cnt; i++) {
            int v = ((b[off + i] & 255) << 24) | ((b[off + cnt + i] & 255) << 16) | ((b[off + 2 * cnt + i] & 255) << 8) | (b[off + 3 * cnt + i] & 255);
            r[i] = (v >>> 1) ^ -(v & 1);
        }
        return r;
    }

    static int[] planeU32(byte[] b, int off, int cnt) {
        int[] r = new int[cnt];
        for (int i = 0; i < cnt; i++) r[i] = ((b[off + i] & 255) << 24) | ((b[off + cnt + i] & 255) << 16) | ((b[off + 2 * cnt + i] & 255) << 8) | (b[off + 3 * cnt + i] & 255);
        return r;
    }

    static float[] floats(byte[] b, int off, int cnt) {
        float[] r = new float[cnt];
        for (int i = 0; i < cnt; i++) {
            int v = ((b[off + i] & 255) << 24) | ((b[off + cnt + i] & 255) << 16) | ((b[off + 2 * cnt + i] & 255) << 8) | (b[off + 3 * cnt + i] & 255);
            r[i] = Float.intBitsToFloat((v >>> 1) | (v << 31));
        }
        return r;
    }

    // tabel rotasi sumbu-sejajar (baris-mayor R00..R22)
    static final int[] ROT_IDS = {0x02, 0x03, 0x05, 0x06, 0x07, 0x09, 0x0a, 0x0c, 0x0d, 0x0e, 0x10, 0x11, 0x14, 0x15, 0x17, 0x18, 0x19, 0x1b, 0x1c, 0x1e, 0x1f, 0x20, 0x22, 0x23};
    static final byte[][] ROT = {
        {1, 0, 0, 0, 1, 0, 0, 0, 1}, {1, 0, 0, 0, 0, -1, 0, 1, 0}, {1, 0, 0, 0, -1, 0, 0, 0, -1}, {1, 0, 0, 0, 0, 1, 0, -1, 0},
        {0, 1, 0, 1, 0, 0, 0, 0, -1}, {0, 0, 1, 1, 0, 0, 0, 1, 0}, {0, -1, 0, 1, 0, 0, 0, 0, 1}, {0, 0, -1, 1, 0, 0, 0, -1, 0},
        {0, 1, 0, 0, 0, 1, 1, 0, 0}, {0, 0, -1, 0, 1, 0, 1, 0, 0}, {0, -1, 0, 0, 0, -1, 1, 0, 0}, {0, 0, 1, 0, -1, 0, 1, 0, 0},
        {-1, 0, 0, 0, 1, 0, 0, 0, -1}, {-1, 0, 0, 0, 0, 1, 0, 1, 0}, {-1, 0, 0, 0, -1, 0, 0, 0, 1}, {-1, 0, 0, 0, 0, -1, 0, -1, 0},
        {0, 1, 0, -1, 0, 0, 0, 0, 1}, {0, 0, -1, -1, 0, 0, 0, 1, 0}, {0, -1, 0, -1, 0, 0, 0, 0, -1}, {0, 0, 1, -1, 0, 0, 0, -1, 0},
        {0, 1, 0, 0, 0, -1, -1, 0, 0}, {0, 0, 1, 0, 1, 0, -1, 0, 0}, {0, -1, 0, 0, 0, 1, -1, 0, 0}, {0, 0, -1, 0, -1, 0, -1, 0, 0}};

    static byte[] rotFor(int id) {
        for (int i = 0; i < ROT_IDS.length; i++) if (ROT_IDS[i] == id) return ROT[i];
        return ROT[0];
    }

    static final class Cls { String name; int[] refs; }

    // ---------- parser utama ----------
    public static RbxlFile parse(byte[] d) throws Exception {
        if (d.length < 32 || !new String(d, 0, 8, StandardCharsets.ISO_8859_1).equals("<roblox!")) throw new Exception("Bukan file Roblox biner (.rbxl)");
        ByteBuffer hb = ByteBuffer.wrap(d, 16, 8).order(ByteOrder.LITTLE_ENDIAN);
        int nCls = hb.getInt(), nInst = hb.getInt();
        int p = 32;
        Cls[] cls = new Cls[nCls + 1];
        int N = nInst + 1;
        int[] parent = new int[N];
        java.util.Arrays.fill(parent, -1);
        // buffer properti per referent
        float[] cfA = null, szA = null; int[] rgbA = null; short[] matA = null; byte[] trA = null, colA = null, shapeA = null, meshT = null;
        float[] scA = null; String[] nameA = new String[N]; String[] meshId = new String[N];
        byte[] isPart = new byte[N], isMod = new byte[N], isMesh = new byte[N];
        cfA = new float[N * 12]; szA = new float[N * 3]; rgbA = new int[N]; matA = new short[N]; trA = new byte[N]; colA = new byte[N]; shapeA = new byte[N]; meshT = new byte[N]; scA = new float[N * 3];
        byte[] anchored = new byte[N];
        java.util.Arrays.fill(colA, (byte) 1);
        java.util.Arrays.fill(shapeA, (byte) 1);
        java.util.Arrays.fill(rgbA, 0xA3A2A5);
        java.util.Arrays.fill(matA, (short) 256);
        RbxlFile r = new RbxlFile();
        HashMap<String, String> intern = new HashMap<>();
        Terrain tr = null; int terrainRef = -1, workspaceRef = -1, lightingRef = -1, atmoRef = -1, cameraRef = -1;
        byte[] sgData = null, mcData = null;
        String timeOfDay = null;
        ArrayList<Integer> spawns = new ArrayList<>();
        float[][] light = new float[8][];

        while (p + 16 <= d.length) {
            String nm = new String(d, p, 4, StandardCharsets.ISO_8859_1).replace("\0", "");
            ByteBuffer ch = ByteBuffer.wrap(d, p + 4, 8).order(ByteOrder.LITTLE_ENDIAN);
            int cl = ch.getInt(), ul = ch.getInt();
            p += 16;
            if (nm.equals("SSTR") || nm.equals("META") || nm.equals("SIGN")) { p += cl > 0 ? cl : ul; continue; }
            byte[] pl;
            if (cl > 0) {
                if (d[p] == 0x28 && d[p + 1] == (byte) 0xB5 && d[p + 2] == 0x2F && d[p + 3] == (byte) 0xFD) pl = Zstd.decompress(d, p, cl, ul);
                else pl = lz4(d, p, cl, ul);
                p += cl;
            } else { pl = java.util.Arrays.copyOfRange(d, p, p + ul); p += ul; }
            ByteBuffer b = ByteBuffer.wrap(pl).order(ByteOrder.LITTLE_ENDIAN);
            if (nm.equals("END")) break;
            if (nm.equals("INST")) {
                int cid = b.getInt(), sl = b.getInt();
                String cn = new String(pl, 8, sl, StandardCharsets.UTF_8);
                int o = 8 + sl + 1;
                int cnt = b.getInt(o); o += 4;
                int[] dl = untransform(pl, o, cnt);
                int acc = 0; int[] refs = new int[cnt];
                for (int i = 0; i < cnt; i++) { acc += dl[i]; refs[i] = acc; }
                Cls c = new Cls(); c.name = cn; c.refs = refs;
                if (cid >= cls.length) cls = java.util.Arrays.copyOf(cls, cid + 8);
                cls[cid] = c;
                boolean part = isPartClass(cn), mod = cn.equals("SpecialMesh") || cn.equals("BlockMesh") || cn.equals("CylinderMesh");
                for (int rf : refs) {
                    if (rf < 0 || rf >= N) continue;
                    if (part) isPart[rf] = 1;
                    if (cn.equals("MeshPart")) isMesh[rf] = 1;
                    if (mod) isMod[rf] = (byte) (cn.equals("BlockMesh") ? 1 : cn.equals("CylinderMesh") ? 2 : 3);
                    if (cn.equals("Terrain")) terrainRef = rf;
                    else if (cn.equals("Workspace")) workspaceRef = rf;
                    else if (cn.equals("Lighting")) lightingRef = rf;
                    else if (cn.equals("Atmosphere")) atmoRef = rf;
                    else if (cn.equals("SpawnLocation")) spawns.add(rf);
                }
                if (cn.equals("WedgePart")) for (int rf : refs) shapeA[rf] = 10;
                else if (cn.equals("CornerWedgePart")) for (int rf : refs) shapeA[rf] = 11;
            } else if (nm.equals("PROP")) {
                int cid = b.getInt(), sl = b.getInt();
                String pn = new String(pl, 8, sl, StandardCharsets.UTF_8);
                int o = 8 + sl;
                int type = pl[o] & 255; o++;
                if (cid >= cls.length || cls[cid] == null) continue;
                Cls c = cls[cid];
                int[] refs = c.refs; int cnt = refs.length;
                boolean part = isPartClass(c.name), mod = c.name.equals("SpecialMesh") || c.name.equals("BlockMesh") || c.name.equals("CylinderMesh");
                boolean lit = c.name.equals("Lighting") || c.name.equals("Atmosphere");
                boolean ter = c.name.equals("Terrain");
                if (!part && !mod && !lit && !ter) continue;
                if (pn.equals("Name") && type == 1 && (part)) {
                    for (int i = 0; i < cnt; i++) { int l = b.getInt(o); String s = new String(pl, o + 4, l, StandardCharsets.UTF_8); o += 4 + l; String in = intern.get(s); if (in == null) { intern.put(s, s); in = s; } nameA[refs[i]] = in; }
                } else if ((pn.equals("size") || pn.equals("Size")) && type == 14 && (part || ter)) {
                    float[] x = floats(pl, o, cnt), y = floats(pl, o + 4 * cnt, cnt), z = floats(pl, o + 8 * cnt, cnt);
                    for (int i = 0; i < cnt; i++) { szA[refs[i] * 3] = x[i]; szA[refs[i] * 3 + 1] = y[i]; szA[refs[i] * 3 + 2] = z[i]; }
                } else if (pn.equals("Scale") && type == 14 && mod) {
                    float[] x = floats(pl, o, cnt), y = floats(pl, o + 4 * cnt, cnt), z = floats(pl, o + 8 * cnt, cnt);
                    for (int i = 0; i < cnt; i++) { scA[refs[i] * 3] = x[i]; scA[refs[i] * 3 + 1] = y[i]; scA[refs[i] * 3 + 2] = z[i]; }
                } else if (pn.equals("MeshType") && type == 0x12 && mod) {
                    int[] v = planeU32(pl, o, cnt);
                    for (int i = 0; i < cnt; i++) meshT[refs[i]] = (byte) v[i];
                } else if (pn.equals("MeshId") && type == 1 && (mod || part)) {
                    for (int i = 0; i < cnt; i++) { int l = b.getInt(o); meshId[refs[i]] = l == 0 ? null : "x"; o += 4 + l; }
                } else if (pn.equals("CFrame") && type == 0x10 && (part || ter)) {
                    int q = o;
                    float[][] rm = new float[cnt][];
                    for (int i = 0; i < cnt; i++) {
                        int id = pl[q++] & 255;
                        float[] m = new float[9];
                        if (id == 0) { for (int k = 0; k < 9; k++) { m[k] = b.getFloat(q); q += 4; } }
                        else { byte[] t = rotFor(id); for (int k = 0; k < 9; k++) m[k] = t[k]; }
                        rm[i] = m;
                    }
                    float[] x = floats(pl, q, cnt), y = floats(pl, q + 4 * cnt, cnt), z = floats(pl, q + 8 * cnt, cnt);
                    for (int i = 0; i < cnt; i++) {
                        int rf = refs[i];
                        System.arraycopy(rm[i], 0, cfA, rf * 12, 9);
                        cfA[rf * 12 + 9] = x[i]; cfA[rf * 12 + 10] = y[i]; cfA[rf * 12 + 11] = z[i];
                    }
                } else if (pn.equals("Color3uint8") && type == 0x1A && part) {
                    for (int i = 0; i < cnt; i++) rgbA[refs[i]] = ((pl[o + i] & 255) << 16) | ((pl[o + cnt + i] & 255) << 8) | (pl[o + 2 * cnt + i] & 255);
                } else if (pn.equals("Material") && type == 0x12 && part) {
                    int[] v = planeU32(pl, o, cnt);
                    for (int i = 0; i < cnt; i++) matA[refs[i]] = (short) v[i];
                } else if (pn.equals("Transparency") && type == 4 && part) {
                    float[] v = floats(pl, o, cnt);
                    for (int i = 0; i < cnt; i++) trA[refs[i]] = (byte) Math.round(Math.max(0, Math.min(1, v[i])) * 255);
                } else if (pn.equals("CanCollide") && type == 2 && part) {
                    for (int i = 0; i < cnt; i++) colA[refs[i]] = pl[o + i];
                } else if (pn.equals("shape") && type == 0x12 && part) {
                    int[] v = planeU32(pl, o, cnt);
                    for (int i = 0; i < cnt; i++) shapeA[refs[i]] = (byte) v[i];
                } else if (pn.equals("SmoothGrid") && type == 1 && ter) {
                    int l = b.getInt(o); sgData = java.util.Arrays.copyOfRange(pl, o + 4, o + 4 + l);
                } else if (pn.equals("MaterialColors") && type == 1 && ter) {
                    int l = b.getInt(o); mcData = java.util.Arrays.copyOfRange(pl, o + 4, o + 4 + l);
                } else if (lit && cnt == 1) {
                    if (pn.equals("TimeOfDay") && type == 1) { int l = b.getInt(o); timeOfDay = new String(pl, o + 4, l, StandardCharsets.UTF_8); }
                    else if (pn.equals("ClockTime") && type == 5) { r.clockTime = (float) b.getDouble(o); }
                    else if (type == 4) { float v = floats(pl, o, 1)[0]; if (pn.equals("Brightness")) r.brightness = v; else if (pn.equals("FogEnd")) r.fogEnd = v; else if (pn.equals("Density")) r.atmoDensity = v; else if (pn.equals("Haze")) r.atmoHaze = v; }
                    else if (type == 0x0C) {
                        float[] cr = floats(pl, o, 1), cg = floats(pl, o + 4, 1), cb = floats(pl, o + 8, 1);
                        int col = (clamp8(cr[0]) << 16) | (clamp8(cg[0]) << 8) | clamp8(cb[0]);
                        if (c.name.equals("Lighting")) { if (pn.equals("Ambient")) r.ambient = col; else if (pn.equals("OutdoorAmbient")) r.outdoorAmbient = col; else if (pn.equals("FogColor")) r.fogColor = col; }
                        else if (pn.equals("Color")) r.atmoColor = col;
                    }
                }
            } else if (nm.equals("PRNT")) {
                int cnt = b.getInt(1);
                int[] chd = untransform(pl, 5, cnt), par = untransform(pl, 5 + cnt * 4, cnt);
                int a = 0, c = 0;
                for (int i = 0; i < cnt; i++) { a += chd[i]; c += par[i]; if (a >= 0 && a < N) parent[a] = c; }
            }
        }
        if (timeOfDay != null) { try { String[] t = timeOfDay.split(":"); r.clockTime = Integer.parseInt(t[0]) + Integer.parseInt(t[1]) / 60f; } catch (Exception ignored) { } }
        r.hasAtmosphere = atmoRef >= 0;

        // ---- filter: hanya turunan Workspace ----
        byte[] inWs = new byte[N]; // 0 belum, 1 ya, 2 tidak
        if (workspaceRef >= 0 && workspaceRef < N) inWs[workspaceRef] = 1;
        int total = 0;
        for (int i = 0; i < N; i++) if (isPart[i] == 1) total++;
        r.cf = new float[total * 12]; r.size = new float[total * 3]; r.rgb = new int[total]; r.kind = new byte[total];
        r.mat = new short[total]; r.alpha = new byte[total]; r.flags = new byte[total]; r.name = new String[total];
        int[] stack = new int[4096];
        int m = 0;
        // modifier mesh -> part induk
        int[] modOf = new int[N];
        java.util.Arrays.fill(modOf, -1);
        for (int i = 0; i < N; i++) if (isMod[i] != 0 && parent[i] >= 0 && parent[i] < N && isPart[parent[i]] == 1) modOf[parent[i]] = i;
        for (int i = 0; i < N; i++) {
            if (isPart[i] != 1) continue;
            // cek workspace
            int sp = 0, cur = i; byte res = 2;
            while (true) {
                if (cur < 0 || cur >= N) { res = 2; break; }
                if (inWs[cur] == 1) { res = 1; break; }
                if (inWs[cur] == 2) { res = 2; break; }
                if (sp >= stack.length) { res = 2; break; }
                stack[sp++] = cur;
                cur = parent[cur];
            }
            for (int k = 0; k < sp; k++) inWs[stack[k]] = res;
            if (res != 1) continue;
            float sx = szA[i * 3], sy = szA[i * 3 + 1], sz = szA[i * 3 + 2];
            if (!(sx > 0) || !(sy > 0) || !(sz > 0)) continue;
            String nmn = nameA[i] == null ? "" : nameA[i];
            int kind = BOX, rgb = rgbA[i];
            int sh = shapeA[i];
            if (sh == 10) kind = WEDGE; else if (sh == 11) kind = CWEDGE;
            else if (sh == 0) kind = BALL; else if (sh == 2) kind = CYL_X;
            float[] size = {sx, sy, sz};
            int mi = modOf[i];
            if (mi >= 0) {
                int mt = isMod[mi];
                float[] sc = {scA[mi * 3], scA[mi * 3 + 1], scA[mi * 3 + 2]};
                if (mt == 1) { kind = BOX; }
                else if (mt == 2) { kind = CYL_Y; }
                else {
                    int t = meshT[mi];
                    if (t == 2) kind = WEDGE; else if (t == 7) kind = CWEDGE; else if (t == 9) kind = BALL; else if (t == 10) kind = CYL_Y; else if (t == 8) kind = BOX;
                    else if (t == 11 || t == 0 || t == 1 || t == 3 || t == 4 || t == 5 || t == 6) kind = guessMesh(nmn, kind);
                }
            }
            r.name[m] = nmn;
            if (isMesh[i] == 1) { kind = guessMesh(nmn, BOX); rgb = tintMesh(nmn, rgb, i); }
            System.arraycopy(cfA, i * 12, r.cf, m * 12, 12);
            r.size[m * 3] = size[0]; r.size[m * 3 + 1] = size[1]; r.size[m * 3 + 2] = size[2];
            r.rgb[m] = rgb; r.kind[m] = (byte) kind; r.mat[m] = matA[i];
            int tr8 = trA[i] & 255;
            r.alpha[m] = (byte) (255 - tr8);
            int fl = 0;
            if (tr8 < 250) fl |= FL_VISIBLE;
            if (colA[i] != 0 && kind != BLOB && kind != CROSS && kind != CONE) fl |= FL_COLLIDE;
            r.flags[m] = (byte) fl;
            m++;
        }
        r.n = m;
        // spawn
        for (int sRef : spawns) {
            if (inWs[sRef] == 1 || true) { r.spawn = new float[]{cfA[sRef * 12 + 9], cfA[sRef * 12 + 10] + szA[sRef * 3 + 1] / 2 + 1, cfA[sRef * 12 + 11]}; break; }
        }
        // terrain
        if (sgData != null && sgData.length > 8) {
            r.terrain = decodeTerrain(sgData, mcData);
        }
        return r;
    }

    static boolean isPartClass(String c) {
        switch (c) {
            case "Part": case "WedgePart": case "CornerWedgePart": case "TrussPart": case "SpawnLocation": case "Seat": case "VehicleSeat":
            case "MeshPart": case "UnionOperation": case "NegateOperation": case "IntersectOperation": return true;
            default: return false;
        }
    }

    static int clamp8(float v) { int i = Math.round(v * 255); return i < 0 ? 0 : i > 255 ? 255 : i; }

    static int guessMesh(String n, int def) {
        String s = n.toLowerCase();
        if (s.contains("trunk") || s.contains("log") || s.contains("pole") || s.contains("post")) return CYL_Y;
        if (s.contains("redwood") && s.contains("leaf")) return CONE;
        if (s.contains("leaf") || s.contains("leaves") || s.contains("canopy") || s.contains("bush") || s.contains("brush") || s.contains("hedge") || s.contains("foliage") || s.contains("shrub")) return BLOB;
        if (s.contains("wheat") || s.contains("grass") || s.contains("flower") || s.contains("weed") || s.contains("fern")) return CROSS;
        return def;
    }

    static int tintMesh(String n, int rgb, int salt) {
        String s = n.toLowerCase();
        boolean gray = rgb == 0xA3A2A5 || rgb == 0xFFFFFF || (Math.abs(((rgb >> 16) & 255) - ((rgb >> 8) & 255)) < 20 && Math.abs(((rgb >> 8) & 255) - (rgb & 255)) < 24);
        int v = (salt * 2654435761L) >>> 24 > 127 ? 1 : 0;
        if (s.contains("trunk") || s.contains("log")) return gray ? 0x5A4C42 : rgb;
        if (s.contains("wheat")) return 0xB7A24A;
        if (s.contains("grass") || s.contains("fern")) return gray ? 0x5C8A3A : rgb;
        if (s.contains("leaf") || s.contains("leaves") || s.contains("canopy") || s.contains("bush") || s.contains("brush") || s.contains("hedge") || s.contains("foliage") || s.contains("shrub"))
            return gray || (rgb & 255) > 160 ? (v == 1 ? 0x3F7A2F : 0x4D8A35) : rgb;
        return rgb;
    }

    // ---------- Terrain SmoothGrid ----------
    static final int[] DEF_COLORS = {0, 0x0000FF /*water*/, 0x6A7F3F, 0x3F7F6B, 0x7F663F, 0x8A563E, 0x8F7E5F, 0x8B6D4F, 0x666C6F, 0x65B0EA, 0xC3C7DA, 0x895A47, 0x3A2E24, 0x1E1E25, 0x665C3B, 0xE89C4A, 0x737B6B, 0x847B5A, 0x96B8E0, 0x73844A, 0xC6BDB5, 0xCEAD94, 0x94948C};

    static Terrain decodeTerrain(byte[] g, byte[] mc) {
        Terrain t = new Terrain();
        System.arraycopy(DEF_COLORS, 0, t.colors, 0, 23);
        if (mc != null && mc.length >= 6 + 63) for (int i = 0; i < 21; i++) t.colors[2 + i] = ((mc[6 + i * 3] & 255) << 16) | ((mc[7 + i * 3] & 255) << 8) | (mc[8 + i * 3] & 255);
        // pass 1: kumpulkan batas chunk
        int p = 2, cx = 0, cy = 0, cz = 0, minx = 1 << 30, maxx = -(1 << 30), minz = 1 << 30, maxz = -(1 << 30);
        int cnt = 0;
        int[] rec = new int[1024 * 3]; int nrec = 0; int[] recPos = new int[1024];
        while (p + 12 <= g.length) {
            int[] dd = new int[3];
            for (int i = 0; i < 3; i++) { int u = ((g[p + i] & 255) << 24) | ((g[p + 3 + i] & 255) << 16) | ((g[p + 6 + i] & 255) << 8) | (g[p + 9 + i] & 255); dd[i] = (u >>> 1) ^ -(u & 1); if (false) dd[i] = u; }
            // header memakai int32 biasa (bukan zigzag)
            for (int i = 0; i < 3; i++) dd[i] = ((g[p + i] & 255) << 24) | ((g[p + 3 + i] & 255) << 16) | ((g[p + 6 + i] & 255) << 8) | (g[p + 9 + i] & 255);
            cx += dd[0]; cy += dd[1]; cz += dd[2];
            if (nrec >= recPos.length) { recPos = java.util.Arrays.copyOf(recPos, nrec * 2); rec = java.util.Arrays.copyOf(rec, nrec * 6); }
            recPos[nrec] = p + 12; rec[nrec * 3] = cx; rec[nrec * 3 + 1] = cy; rec[nrec * 3 + 2] = cz; nrec++;
            minx = Math.min(minx, cx); maxx = Math.max(maxx, cx); minz = Math.min(minz, cz); maxz = Math.max(maxz, cz);
            // lompati data voxel
            int q = p + 12, vox = 0;
            while (vox < 32768 && q < g.length) {
                int mb = g[q++] & 255; int run = 1;
                if ((mb & 0x40) != 0) q++;
                if ((mb & 0x80) != 0) run = (g[q++] & 255) + 1;
                vox += run;
            }
            p = q;
        }
        if (nrec == 0) return null;
        t.x0 = minx * 32; t.z0 = minz * 32; t.w = (maxx - minx + 1) * 32; t.d = (maxz - minz + 1) * 32;
        int cols = t.w * t.d;
        t.top = new float[cols]; t.mat = new byte[cols]; t.water = new float[cols];
        java.util.Arrays.fill(t.top, Float.NaN); java.util.Arrays.fill(t.water, Float.NaN);
        float[] topv = new float[cols]; java.util.Arrays.fill(topv, -1e9f);
        float[] watv = new float[cols]; java.util.Arrays.fill(watv, -1e9f);
        for (int ci = 0; ci < nrec; ci++) {
            int q = recPos[ci], ccx = rec[ci * 3], ccy = rec[ci * 3 + 1], ccz = rec[ci * 3 + 2];
            int bx = (ccx - minx) * 32, bz = (ccz - minz) * 32, by = ccy * 32;
            int idx = 0;
            while (idx < 32768) {
                int mb = g[q++] & 255; int occ = 255, run = 1;
                if ((mb & 0x40) != 0) occ = g[q++] & 255;
                if ((mb & 0x80) != 0) run = (g[q++] & 255) + 1;
                int mt = mb & 0x3F;
                if (mt != 0 && occ > 0) {
                    float fr = occ / 255f;
                    for (int k = 0; k < run; k++) {
                        int ix = (idx + k) & 31, iz = ((idx + k) >> 5) & 31, iy = (idx + k) >> 10;
                        int col = (bz + iz) * t.w + bx + ix;
                        float h = by + iy + fr;
                        if (mt == 1) { if (h > watv[col]) watv[col] = h; }
                        else if (h > topv[col]) { topv[col] = h; t.mat[col] = (byte) mt; }
                    }
                }
                idx += run;
            }
        }
        for (int i = 0; i < cols; i++) {
            if (topv[i] > -1e8f) t.top[i] = topv[i] * 4f;
            if (watv[i] > -1e8f) t.water[i] = watv[i] * 4f;
        }
        return t;
    }
}
