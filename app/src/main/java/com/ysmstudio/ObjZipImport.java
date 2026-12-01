package com.ysmstudio;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** ZIP berisi OBJ(+MTL)+tekstur -> satu OBJ gabungan dengan SEMUA tekstur tersusun dalam satu atlas, UV sudah dipetakan ulang. */
public final class ObjZipImport {
    public interface Decoder {
        /** {lebar, tinggi} atau null jika format tak didukung. */
        int[] size(byte[] data);
        /** Decode dengan sampleSize pangkat 2; null jika gagal. */
        AtlasPack.Item decode(byte[] data, int sample);
        byte[] encodePng(int[] px, int w, int h);
    }

    public static final class Result {
        public ObjImport obj;
        public byte[] atlasPng;
        public int atlasW, atlasH, objCount, texCount, solidCount;
        public double fill, scale;
        public ArrayList<String> warnings = new ArrayList<>();
    }

    static final class Mtl { String map; int color = 0xFFB0B0B0; }

    public static LinkedHashMap<String, byte[]> readZip(InputStream in) throws IOException {
        LinkedHashMap<String, byte[]> m = new LinkedHashMap<>();
        ZipInputStream z = new ZipInputStream(new BufferedInputStream(in, 1 << 16));
        ZipEntry e;
        while ((e = z.getNextEntry()) != null) {
            if (e.isDirectory()) continue;
            String n = e.getName().replace('\\', '/');
            String l = n.toLowerCase(Locale.ROOT);
            if (l.startsWith("__macosx/")) continue;
            if (l.endsWith(".obj") || l.endsWith(".mtl") || l.endsWith(".png") || l.endsWith(".jpg") || l.endsWith(".jpeg")
                || l.endsWith(".webp") || l.endsWith(".bmp") || l.endsWith(".gif") || l.endsWith(".tga") || l.endsWith(".dds"))
                m.put(n, Project.readAll(z));
        }
        return m;
    }

    static String dir(String p) { int i = p.lastIndexOf('/'); return i < 0 ? "" : p.substring(0, i + 1); }
    static String base(String p) { int i = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\')); return i < 0 ? p : p.substring(i + 1); }

    static String norm(String p) {
        String[] t = p.replace('\\', '/').split("/");
        ArrayList<String> o = new ArrayList<>();
        for (String s : t) { if (s.isEmpty() || s.equals(".")) continue; if (s.equals("..")) { if (!o.isEmpty()) o.remove(o.size() - 1); } else o.add(s); }
        return String.join("/", o);
    }

    /** Cari berkas di zip: path relatif ke folder rujukan, lalu nama dasar (tanpa pedulikan huruf besar/kecil). */
    static String find(Map<String, byte[]> files, String refDir, String name) {
        if (name == null || name.isEmpty()) return null;
        String p = norm(refDir + name.replace('\\', '/'));
        for (String k : files.keySet()) if (k.equalsIgnoreCase(p)) return k;
        String b = base(name);
        for (String k : files.keySet()) if (base(k).equalsIgnoreCase(b)) return k;
        return null;
    }

    static void parseMtl(byte[] data, Map<String, Mtl> out) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(data), "UTF-8"));
        String line; Mtl cur = null;
        while ((line = r.readLine()) != null) {
            line = line.trim();
            if (line.startsWith("newmtl")) { cur = new Mtl(); out.put(line.substring(6).trim(), cur); }
            else if (cur != null && (line.startsWith("map_Kd") || line.startsWith("map_kd"))) {
                String[] t = line.split("\\s+");
                // abaikan opsi (-s, -o, dll.): ambil sisa baris setelah opsi
                int i = 1;
                while (i < t.length && t[i].startsWith("-")) { String o = t[i]; i++; int skip = o.equals("-s") || o.equals("-o") || o.equals("-t") ? 3 : o.equals("-bm") || o.equals("-mm") ? 2 : 1; i += skip; if (o.equals("-mm")) i += 0; }
                if (i < t.length) { StringBuilder sb = new StringBuilder(t[i]); for (int k = i + 1; k < t.length; k++) sb.append(' ').append(t[k]); cur.map = sb.toString(); }
            } else if (cur != null && line.startsWith("Kd ")) {
                String[] t = line.split("\\s+");
                if (t.length >= 4) {
                    try {
                        int R = c255(t[1]), G = c255(t[2]), B = c255(t[3]);
                        cur.color = 0xFF000000 | (R << 16) | (G << 8) | B;
                    } catch (NumberFormatException ignored) { }
                }
            }
        }
    }

    static int c255(String s) { return Math.max(0, Math.min(255, (int) Math.round(Float.parseFloat(s) * 255))); }

    public static Result convert(Map<String, byte[]> files, Decoder dec, int maxAtlas, int pad) throws IOException {
        Result res = new Result();
        ArrayList<String> objNames = new ArrayList<>();
        for (String k : files.keySet()) if (k.toLowerCase(Locale.ROOT).endsWith(".obj")) objNames.add(k);
        if (objNames.isEmpty()) throw new IOException("Tidak ada file .obj di dalam ZIP");
        Collections.sort(objNames);
        res.objCount = objNames.size();

        // item atlas: kunci "T:path" atau "C:argb"
        ArrayList<String> itemKey = new ArrayList<>();
        ArrayList<byte[]> itemData = new ArrayList<>();
        ArrayList<Integer> itemColor = new ArrayList<>();
        HashMap<String, Integer> itemIdx = new HashMap<>();

        ObjImport all = null;
        for (String on : objNames) {
            ObjImport o = ObjImport.parse(new ByteArrayInputStream(files.get(on)));
            files.put(on, null); // bebaskan memori
            String d = dir(on);
            HashMap<String, Mtl> mtl = new HashMap<>();
            ArrayList<String> libs = new ArrayList<>(o.mtllibs);
            if (libs.isEmpty()) for (String k : files.keySet()) if (k.toLowerCase(Locale.ROOT).endsWith(".mtl") && dir(k).equals(d)) libs.add(k.substring(d.length()));
            for (String lib : libs) {
                String mk = find(files, d, lib);
                if (mk != null && files.get(mk) != null) parseMtl(files.get(mk), mtl);
            }
            int[] map = new int[Math.max(1, o.mats.size())];
            for (int m = 0; m < o.mats.size(); m++) {
                Mtl mt = mtl.get(o.mats.get(m));
                String tk = null; int col = 0xFFB0B0B0;
                if (mt != null) {
                    col = mt.color;
                    String f = find(files, d, mt.map);
                    if (f != null && files.get(f) != null) {
                        int[] sz = dec.size(files.get(f));
                        if (sz != null) tk = f; else res.warnings.add("Format tekstur tidak didukung: " + base(f) + " (dipakai warna Kd)");
                    } else if (mt.map != null) res.warnings.add("Tekstur tidak ditemukan: " + mt.map + " (dipakai warna Kd)");
                }
                String key = tk != null ? "T:" + tk : "C:" + col;
                Integer id = itemIdx.get(key);
                if (id == null) { id = itemKey.size(); itemIdx.put(key, id); itemKey.add(key); itemData.add(tk != null ? files.get(tk) : null); itemColor.add(col); }
                map[m] = id;
            }
            for (int f = 0; f < o.faceMat.size(); f++) { int m = o.faceMat.get(f); if (m >= 0) o.faceMat.set(f, map[m]); }
            if (all == null) all = o; else all.append(o, null); // faceMat sudah berisi indeks item global
        }
        res.obj = all;

        int defItem = -1;
        int[] faceItem = new int[all.faces.size()];
        for (int f = 0; f < faceItem.length; f++) {
            int m = all.faceMat.get(f);
            if (m < 0) {
                if (defItem < 0) {
                    String key = "C:" + 0xFFB0B0B0;
                    Integer id = itemIdx.get(key);
                    if (id == null) { id = itemKey.size(); itemIdx.put(key, id); itemKey.add(key); itemData.add(null); itemColor.add(0xFFB0B0B0); }
                    defItem = id;
                }
                m = defItem;
            }
            faceItem[f] = m;
        }

        // ukuran gambar -> skala global agar muat, lalu decode hemat memori
        int n = itemKey.size();
        double total = 0;
        int[][] sz = new int[n][];
        for (int i = 0; i < n; i++) {
            if (itemData.get(i) != null) { sz[i] = dec.size(itemData.get(i)); total += (double) sz[i][0] * sz[i][1]; }
            else total += 16;
        }
        double g = Math.min(1.0, Math.sqrt(0.7 * maxAtlas * (double) maxAtlas / Math.max(1, total)));
        ArrayList<AtlasPack.Item> items = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (itemData.get(i) != null) {
                int s = 1;
                while (s * 2 <= 1.0 / g && s < 64) s *= 2;
                AtlasPack.Item it = dec.decode(itemData.get(i), s);
                if (it == null) { res.warnings.add("Gagal decode " + base(itemKey.get(i).substring(2))); it = solid(itemColor.get(i)); res.solidCount++; }
                else res.texCount++;
                items.add(it);
            } else { items.add(solid(itemColor.get(i))); res.solidCount++; }
            itemData.set(i, null);
        }
        AtlasPack.Result ar = AtlasPack.pack(items, maxAtlas, pad);
        res.atlasW = ar.w; res.atlasH = ar.h; res.fill = ar.fill; res.scale = ar.scale;
        double[][] rect = new double[n][4];
        for (int i = 0; i < n; i++) {
            int[] r = ar.rects[i];
            rect[i][0] = (double) r[0] / ar.w;
            rect[i][2] = (double) (r[0] + r[2]) / ar.w;
            rect[i][3] = 1.0 - (double) r[1] / ar.h;          // v atas
            rect[i][1] = 1.0 - (double) (r[1] + r[3]) / ar.h; // v bawah
        }
        all.applyAtlas(faceItem, rect);
        res.atlasPng = dec.encodePng(ar.px, ar.w, ar.h);
        return res;
    }

    static AtlasPack.Item solid(int c) {
        int[] p = new int[16];
        Arrays.fill(p, c);
        return new AtlasPack.Item(4, 4, p);
    }
}
