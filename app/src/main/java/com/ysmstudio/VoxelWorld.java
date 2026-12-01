package com.ysmstudio;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Dunia Minecraft (Anvil .mca) yang dimuat per-chunk, dengan model blok custom dari JAR. */
public final class VoxelWorld {
    public static final int MINSEC = -4, NSEC = 24, MINY = -64;

    public static final class Chunk {
        public int cx, cz;
        public short[][] sec = new short[NSEC][];
        public boolean loaded;
    }

    public static final class Mesh {
        public short[] verts; public int nv;
        public short[] idx; public int ni;
        public int cx, cz, sy;
    }

    public interface Progress { void on(String msg, int pct); }

    public final File dir;
    public final McBake bake;
    public float[][] texRect = new float[0][];
    public int[] atlasPx; public int atlasW, atlasH;
    public int spawnX = 0, spawnY = 80, spawnZ = 0;
    public final HashSet<Long> chunkIndex = new HashSet<>();
    final HashMap<Long, Chunk> chunks = new HashMap<>();
    final HashMap<Long, RandomAccessFile> regions = new HashMap<>();
    public int minCX = 1 << 20, maxCX = -(1 << 20), minCZ = 1 << 20, maxCZ = -(1 << 20);

    public VoxelWorld(File worldDir, McBake bake) { this.dir = worldDir; this.bake = bake; }

    static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xFFFFFFFFL); }

    // ---- region ----
    synchronized byte[] readChunkBytes(int cx, int cz) throws IOException {
        int rx = Math.floorDiv(cx, 32), rz = Math.floorDiv(cz, 32);
        long k = key(rx, rz);
        RandomAccessFile f = regions.get(k);
        if (f == null) {
            File ff = new File(dir, "region/r." + rx + "." + rz + ".mca");
            if (!ff.exists() || ff.length() < 8192) return null;
            f = new RandomAccessFile(ff, "r");
            regions.put(k, f);
        }
        int lx = cx - rx * 32, lz = cz - rz * 32;
        f.seek(4L * (lx + lz * 32));
        int o = f.readInt();
        int off = (o >> 8) & 0xFFFFFF;
        if (off == 0) return null;
        f.seek(off * 4096L);
        int len = f.readInt();
        int ct = f.readUnsignedByte();
        byte[] raw = new byte[len - 1];
        f.readFully(raw);
        if (ct == 2) return inflate(raw, false);
        if (ct == 1) return inflate(raw, true);
        return raw;
    }

    static byte[] inflate(byte[] raw, boolean gz) throws IOException {
        try {
            InputStream in = gz ? new GZIPInputStream(new ByteArrayInputStream(raw)) : new InflaterInputStream(new ByteArrayInputStream(raw));
            ByteArrayOutputStream bo = new ByteArrayOutputStream(raw.length * 4);
            byte[] b = new byte[1 << 15]; int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            return bo.toByteArray();
        } catch (IOException e) { throw e; }
    }

    /** Daftar chunk yang ada di semua file region (cepat: hanya header). */
    public void indexChunks() throws IOException {
        File rd = new File(dir, "region");
        File[] fs = rd.listFiles();
        if (fs == null) throw new IOException("Folder region tidak ada");
        for (File f : fs) {
            String n = f.getName();
            if (!n.startsWith("r.") || !n.endsWith(".mca") || f.length() < 8192) continue;
            String[] p = n.split("\\.");
            int rx = Integer.parseInt(p[1]), rz = Integer.parseInt(p[2]);
            RandomAccessFile r = new RandomAccessFile(f, "r");
            byte[] h = new byte[4096];
            r.readFully(h);
            r.close();
            for (int i = 0; i < 1024; i++) {
                int o = ((h[i * 4] & 255) << 24) | ((h[i * 4 + 1] & 255) << 16) | ((h[i * 4 + 2] & 255) << 8) | (h[i * 4 + 3] & 255);
                if ((o >> 8) == 0) continue;
                int cx = rx * 32 + (i & 31), cz = rz * 32 + (i >> 5);
                chunkIndex.add(key(cx, cz));
                minCX = Math.min(minCX, cx); maxCX = Math.max(maxCX, cx); minCZ = Math.min(minCZ, cz); maxCZ = Math.max(maxCZ, cz);
            }
        }
    }

    public boolean hasChunk(int cx, int cz) { return chunkIndex.contains(key(cx, cz)); }

    public void readLevelDat() {
        try {
            File f = new File(dir, "level.dat");
            byte[] raw = Project.readAll(new GZIPInputStream(new FileInputStream(f)));
            Map<String, Object> m = McNbt.parse(raw);
            Map<String, Object> d = Json.map(m.get("Data"));
            if (d != null) {
                spawnX = ((Number) d.get("SpawnX")).intValue();
                spawnY = ((Number) d.get("SpawnY")).intValue();
                spawnZ = ((Number) d.get("SpawnZ")).intValue();
            }
        } catch (Throwable ignored) { }
    }

    // ---- pra-pindai: kumpulkan semua jenis blok-state ----
    @SuppressWarnings("unchecked")
    public static void scanPalettes(VoxelWorld w, Set<String> out, Progress pr) throws IOException {
        int done = 0, total = w.chunkIndex.size();
        for (long k : w.chunkIndex) {
            int cx = (int) (k >> 32), cz = (int) k;
            byte[] raw = w.readChunkBytes(cx, cz);
            if (raw != null) {
                Map<String, Object> c = McNbt.parse(raw);
                Object so = c.get("sections");
                if (so instanceof List) for (Object s : (List<Object>) so) {
                    Map<String, Object> bs = Json.map(((Map<String, Object>) s).get("block_states"));
                    if (bs == null || !(bs.get("palette") instanceof List)) continue;
                    for (Object pe : (List<Object>) bs.get("palette")) out.add(paletteKey((Map<String, Object>) pe));
                }
            }
            if (pr != null && (++done & 63) == 0) pr.on("Memindai blok…", done * 100 / Math.max(1, total));
        }
    }

    @SuppressWarnings("unchecked")
    static String paletteKey(Map<String, Object> pe) {
        String name = String.valueOf(pe.get("Name"));
        Map<String, Object> pr = Json.map(pe.get("Properties"));
        if (pr == null || pr.isEmpty()) return name;
        StringBuilder sb = new StringBuilder(name).append('[');
        boolean f = true;
        for (Map.Entry<String, Object> e : new TreeMap<>(pr).entrySet()) { if (!f) sb.append(','); f = false; sb.append(e.getKey()).append('=').append(e.getValue()); }
        return sb.append(']').toString();
    }

    public int stateFromKey(String key) {
        int i = key.indexOf('[');
        if (i < 0) return bake.stateId(key, null);
        HashMap<String, String> p = new HashMap<>();
        for (String kv : key.substring(i + 1, key.length() - 1).split(",")) { int e = kv.indexOf('='); if (e > 0) p.put(kv.substring(0, e), kv.substring(e + 1)); }
        return bake.stateId(key.substring(0, i), p);
    }

    // ---- atlas ----
    public boolean[] buildAtlas(ObjZipImport.Decoder dec, int maxAtlas) {
        int n = bake.texKeys.size();
        ArrayList<AtlasPack.Item> items = new ArrayList<>();
        boolean[] alpha = new boolean[n];
        for (int i = 0; i < n; i++) {
            String k = bake.texKeys.get(i);
            AtlasPack.Item it = null;
            if (!k.startsWith("#")) {
                String[] ns = McBake.split(k);
                String path = "assets/" + ns[0] + "/textures/" + ns[1] + ".png";
                byte[] d = bake.read(path);
                if (d != null) {
                    int[] sz = dec.size(d);
                    if (sz != null) {
                        boolean anim = bake.read(path + ".mcmeta") != null;
                        int s = 1;
                        while (sz[0] / (s * 2) >= 64 && !anim) s *= 2;
                        it = dec.decode(d, s);
                        if (it != null && anim && it.h > it.w) it = new AtlasPack.Item(it.w, it.w, Arrays.copyOf(it.px, it.w * it.w));
                    }
                }
            }
            if (it == null) {
                int rgb = k.startsWith("#") ? Integer.parseInt(k.substring(1), 16) : McColors.of(k);
                int[] px = new int[16];
                Arrays.fill(px, 0xFF000000 | rgb);
                it = new AtlasPack.Item(4, 4, px);
            }
            int ca = 0;
            for (int p : it.px) if ((p >>> 24) < 128) ca++;
            alpha[i] = ca > it.px.length * 0.004;
            items.add(it);
        }
        AtlasPack.Result r = AtlasPack.pack(items, maxAtlas, 2);
        atlasPx = r.px; atlasW = r.w; atlasH = r.h;
        texRect = new float[n][4];
        for (int i = 0; i < n; i++) {
            int[] q = r.rects[i];
            float e = 0.3f;
            texRect[i][0] = (q[0] + e) / r.w; texRect[i][1] = (q[1] + e) / r.h;
            texRect[i][2] = (q[0] + q[2] - e) / r.w; texRect[i][3] = (q[1] + q[3] - e) / r.h;
        }
        bake.finish(alpha);
        return alpha;
    }

    // ---- chunk ----
    @SuppressWarnings("unchecked")
    public synchronized Chunk load(int cx, int cz) {
        long k = key(cx, cz);
        Chunk c = chunks.get(k);
        if (c != null) return c;
        c = new Chunk(); c.cx = cx; c.cz = cz;
        try {
            byte[] raw = chunkIndex.contains(k) ? readChunkBytes(cx, cz) : null;
            if (raw != null) {
                Map<String, Object> m = McNbt.parse(raw);
                Object so = m.get("sections");
                if (so instanceof List) for (Object s : (List<Object>) so) {
                    Map<String, Object> sm = (Map<String, Object>) s;
                    int y = ((Number) sm.get("Y")).intValue();
                    int si = y - MINSEC;
                    if (si < 0 || si >= NSEC) continue;
                    Map<String, Object> bs = Json.map(sm.get("block_states"));
                    if (bs == null || !(bs.get("palette") instanceof List)) continue;
                    List<Object> pal = (List<Object>) bs.get("palette");
                    int[] ids = new int[pal.size()];
                    boolean allAir = true;
                    for (int i = 0; i < ids.length; i++) { ids[i] = stateFromKey(paletteKey((Map<String, Object>) pal.get(i))); if (ids[i] != 0) allAir = false; }
                    if (allAir) continue;
                    short[] blocks = new short[4096];
                    if (ids.length == 1) Arrays.fill(blocks, (short) ids[0]);
                    else {
                        long[] data = (long[]) bs.get("data");
                        if (data == null) continue;
                        int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(ids.length - 1));
                        int per = 64 / bits; long mask = (1L << bits) - 1;
                        for (int i = 0; i < 4096; i++) {
                            int li = i / per;
                            if (li >= data.length) break;
                            int v = (int) ((data[li] >>> ((i % per) * bits)) & mask);
                            blocks[i] = (short) (v < ids.length ? ids[v] : 0);
                        }
                    }
                    c.sec[si] = blocks;
                }
            }
        } catch (Throwable t) { /* chunk rusak: kosong */ }
        c.loaded = true;
        chunks.put(k, c);
        return c;
    }

    public synchronized void unload(int cx, int cz) { chunks.remove(key(cx, cz)); }
    public synchronized Chunk peek(int cx, int cz) { return chunks.get(key(cx, cz)); }

    /** id state di (x,y,z); -1 bila chunk belum dimuat. */
    public int stateAt(int x, int y, int z) {
        int cx = x >> 4, cz = z >> 4;
        Chunk c = peek(cx, cz);
        if (c == null) return -1;
        int si = (y >> 4) - MINSEC;
        if (si < 0 || si >= NSEC) return 0;
        short[] s = c.sec[si];
        if (s == null) return 0;
        return s[((y & 15) << 8) | ((z & 15) << 4) | (x & 15)];
    }

    // ---- mesh ----
    static final class VBuf {
        short[] v = new short[8 * 1024]; int nv;
        short[] ix = new short[6 * 1024]; int ni;
        boolean full() { return nv + 4 > 65000 / 1; }
    }

    public Mesh buildSection(int cx, int cz, int sy) {
        Chunk c = peek(cx, cz);
        if (c == null) return null;
        int si = sy - MINSEC;
        if (si < 0 || si >= NSEC || c.sec[si] == null) return null;
        short[] blocks = c.sec[si];
        short[] v = new short[8 * 2048]; int nv = 0;
        short[] ix = new short[6 * 2048]; int ni = 0;
        int baseX = cx * 16, baseY = sy * 16, baseZ = cz * 16;
        for (int by = 0; by < 16; by++) for (int bz = 0; bz < 16; bz++) for (int bx = 0; bx < 16; bx++) {
            int id = blocks[(by << 8) | (bz << 4) | bx];
            if (id == 0) continue;
            McBake.State st = bake.states.get(id);
            if (st.air) continue;
            int wx = baseX + bx, wy = baseY + by, wz = baseZ + bz;
            for (McBake.Quad q : st.quads) {
                if (q.cull >= 0) {
                    int[] d = McBake.DIR[q.cull];
                    int nx = bx + d[0], ny = by + d[1], nz = bz + d[2];
                    int nb;
                    if (nx >= 0 && nx < 16 && ny >= 0 && ny < 16 && nz >= 0 && nz < 16) nb = blocks[(ny << 8) | (nz << 4) | nx];
                    else nb = stateAt(wx + d[0], wy + d[1], wz + d[2]);
                    if (nb < 0) continue; // chunk tetangga belum ada
                    if (nb > 0) {
                        McBake.State ns = bake.states.get(nb);
                        if ((ns.solidFaces & (1 << (q.cull ^ 1))) != 0) continue;
                        if (st.fluid && ns.fluid) continue;
                    }
                }
                if (nv + 4 > 65000) break;
                if ((nv + 4) * 8 > v.length) v = Arrays.copyOf(v, v.length * 2);
                if (ni + 6 > ix.length) ix = Arrays.copyOf(ix, ix.length * 2);
                float[] r = texRect[q.tex];
                float sh = q.shade;
                float cr = sh, cg = sh, cb = sh;
                if (q.tint) { cr *= 0.50f; cg *= 0.78f; cb *= 0.32f; }
                int R = (int) (Math.min(1f, cr) * 255), G = (int) (Math.min(1f, cg) * 255), B = (int) (Math.min(1f, cb) * 255);
                for (int i = 0; i < 4; i++) {
                    int o = nv * 8;
                    v[o] = (short) Math.round((bx + q.v[i * 5]) * 1024);
                    v[o + 1] = (short) Math.round((by + q.v[i * 5 + 1]) * 1024);
                    v[o + 2] = (short) Math.round((bz + q.v[i * 5 + 2]) * 1024);
                    v[o + 3] = 0;
                    float u = r[0] + (r[2] - r[0]) * Math.max(0, Math.min(1, q.v[i * 5 + 3]));
                    float vv = r[1] + (r[3] - r[1]) * Math.max(0, Math.min(1, q.v[i * 5 + 4]));
                    v[o + 4] = (short) Math.round(u * 65535);
                    v[o + 5] = (short) Math.round(vv * 65535);
                    v[o + 6] = (short) ((G << 8) | R);
                    v[o + 7] = (short) (255 << 8 | B);
                    nv++;
                }
                int b = nv - 4;
                ix[ni++] = (short) b; ix[ni++] = (short) (b + 1); ix[ni++] = (short) (b + 2);
                ix[ni++] = (short) b; ix[ni++] = (short) (b + 2); ix[ni++] = (short) (b + 3);
            }
        }
        if (nv == 0) return null;
        Mesh m = new Mesh();
        m.verts = Arrays.copyOf(v, nv * 8); m.nv = nv; m.idx = Arrays.copyOf(ix, ni); m.ni = ni;
        m.cx = cx; m.cz = cz; m.sy = sy;
        return m;
    }

    public void close() {
        for (RandomAccessFile f : regions.values()) { try { f.close(); } catch (IOException ignored) { } }
        regions.clear();
    }
}
