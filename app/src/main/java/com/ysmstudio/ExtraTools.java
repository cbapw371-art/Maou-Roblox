package com.ysmstudio;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Alat untuk file extra animasi: periksa (laporan) dan gabung extra0, extra1, … jadi satu extra.animation.json. */
public final class ExtraTools {
    private ExtraTools() {}

    public static final class Item {
        public String file, id, version;
        public Map<String, Object> anim;
    }

    public static final class Merged {
        public String json;
        public final List<String> ids = new ArrayList<>();
        public final List<String> notes = new ArrayList<>();
        public final LinkedHashMap<String, Map<String, Object>> anims = new LinkedHashMap<>();
    }

    private static final Pattern EXTRA = Pattern.compile("(?i)^extra(\\d+)$");
    private static final Pattern NUM = Pattern.compile("(\\d+)");

    static String baseName(String f) {
        String n = f == null ? "" : f;
        int sl = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (sl >= 0) n = n.substring(sl + 1);
        String low = n.toLowerCase(Locale.ROOT);
        if (low.endsWith(".animation.json")) return n.substring(0, n.length() - 15);
        if (low.endsWith(".json")) return n.substring(0, n.length() - 5);
        int d = n.lastIndexOf('.');
        return d > 0 ? n.substring(0, d) : n;
    }

    /** Baca satu file JSON animasi → daftar animasi di dalamnya. */
    public static List<Item> read(String fileName, byte[] data) throws Exception {
        Object o = Json.parse(new String(data, StandardCharsets.UTF_8));
        Map<String, Object> root = Json.map(o);
        Map<String, Object> an = root == null ? null : Json.map(root.get("animations"));
        if (an == null || an.isEmpty()) throw new Exception("tidak ada \"animations\" di " + fileName);
        String ver = root.get("format_version") instanceof String ? (String) root.get("format_version") : null;
        List<Item> r = new ArrayList<>();
        String base = baseName(fileName);
        boolean single = an.size() == 1;
        for (Map.Entry<String, Object> e : an.entrySet()) {
            Map<String, Object> m = Json.map(e.getValue());
            if (m == null) continue;
            Item it = new Item();
            it.file = fileName; it.version = ver; it.anim = m;
            String key = e.getKey();
            Matcher mk = EXTRA.matcher(key);
            Matcher mb = EXTRA.matcher(base);
            if (mk.matches()) it.id = "extra" + new java.math.BigInteger(mk.group(1));
            else if (single && mb.matches()) it.id = "extra" + new java.math.BigInteger(mb.group(1));
            else it.id = key.replaceAll("[^A-Za-z0-9_.]", "_");
            r.add(it);
        }
        return r;
    }

    private static long numOf(String s) {
        Matcher m = NUM.matcher(s);
        if (m.find()) { try { return Long.parseLong(m.group(1)); } catch (Exception ignored) { } }
        return Long.MAX_VALUE;
    }

    /** Urutkan nama file/ID secara natural: extra2 sebelum extra10. */
    public static void sortNatural(List<Item> items) {
        Collections.sort(items, (a, b) -> {
            boolean ea = EXTRA.matcher(a.id).matches(), eb = EXTRA.matcher(b.id).matches();
            if (ea != eb) return ea ? -1 : 1;
            if (ea) return Long.compare(numOf(a.id), numOf(b.id));
            return a.id.compareToIgnoreCase(b.id);
        });
    }

    /** Gabungkan semua animasi menjadi satu file; isi animasi disalin apa adanya (tanpa diubah sedikit pun). */
    public static Merged merge(List<Item> items) {
        Merged m = new Merged();
        List<Item> sorted = new ArrayList<>(items);
        sortNatural(sorted);
        String ver = null;
        Set<String> used = new HashSet<>();
        for (Item it : sorted) if (ver == null && it.version != null) ver = it.version;
        for (Item it : sorted) {
            String id = it.id;
            if (used.contains(id)) {
                int n = 0;
                while (used.contains("extra" + n)) n++;
                String nid = "extra" + n;
                m.notes.add("ID " + id + " dari " + it.file + " sudah dipakai → jadi " + nid);
                id = nid;
            }
            used.add(id);
            m.anims.put(id, it.anim);
        }
        // urutkan akhir berdasar nomor agar rapi (extra0, extra1, …)
        List<Item> fin = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> e : m.anims.entrySet()) { Item x = new Item(); x.id = e.getKey(); x.anim = e.getValue(); fin.add(x); }
        sortNatural(fin);
        LinkedHashMap<String, Object> an = new LinkedHashMap<>();
        for (Item x : fin) { an.put(x.id, x.anim); m.ids.add(x.id); }
        LinkedHashMap<String, Object> root = new LinkedHashMap<>();
        root.put("format_version", ver == null ? "1.8.0" : ver);
        root.put("animations", an);
        m.json = Json.write(root);
        return m;
    }

    /** Ringkasan satu baris untuk daftar pilihan. */
    public static String title(Item it, Model model) {
        Anim a = Anim.fromMap(it.id, it.anim);
        int jumps = countJumps(a, 90, null);
        return it.id + " · " + fmt(a.length) + " dtk · " + a.bones.size() + " tulang" + (jumps > 0 ? " · ⚠ " + jumps + " lompatan" : " · ✓");
    }

    private static String fmt(double d) { return String.format(Locale.US, "%.2f", d); }

    /** Hitung lompatan rotasi antar key bertetangga yang lebih besar dari batas (derajat). Opsional: kumpulkan yang terburuk. */
    static int countJumps(Anim a, double limit, List<String> worst) {
        int n = 0;
        List<Object[]> all = new ArrayList<>();
        for (Map.Entry<String, Anim.Track> e : a.bones.entrySet()) {
            List<Anim.Key> ks = e.getValue().rot.keys;
            for (int i = 1; i < ks.size(); i++) {
                Anim.Key p = ks.get(i - 1), k = ks.get(i);
                double mx = 0;
                for (int c = 0; c < 3; c++) {
                    if (!(p.post[c] instanceof Double) || !(k.pre[c] instanceof Double)) continue;
                    mx = Math.max(mx, Math.abs((Double) k.pre[c] - (Double) p.post[c]));
                }
                if (mx > limit) { n++; all.add(new Object[]{mx, e.getKey(), k.t}); }
            }
        }
        if (worst != null) {
            Collections.sort(all, (x, y) -> Double.compare((Double) y[0], (Double) x[0]));
            for (int i = 0; i < Math.min(5, all.size()); i++) worst.add(all.get(i)[1] + " @" + fmt((Double) all.get(i)[2]) + "s: " + Math.round((Double) all.get(i)[0]) + "°");
        }
        return n;
    }

    /** Laporan pemeriksaan: kecocokan tulang dengan model, lompatan sudut, key kosong. */
    public static String report(Item it, Model model) {
        Anim a = Anim.fromMap(it.id, it.anim);
        StringBuilder sb = new StringBuilder();
        sb.append("Animasi: ").append(it.id).append("\nFile: ").append(it.file).append('\n');
        sb.append("Durasi: ").append(fmt(a.length)).append(" dtk · Loop: ").append(a.loop).append('\n');
        sb.append("Tulang dianimasikan: ").append(a.bones.size()).append(" · Total key: ").append(a.keyCount()).append('\n');
        int rotKeys = 0, posKeys = 0;
        for (Anim.Track t : a.bones.values()) { rotKeys += t.rot.keys.size(); posKeys += t.pos.keys.size(); }
        sb.append("Key rotasi: ").append(rotKeys).append(" · key posisi: ").append(posKeys).append('\n');
        if (a.length > 0 && rotKeys > 0) {
            int maxKeys = 0;
            for (Anim.Track t : a.bones.values()) maxKeys = Math.max(maxKeys, t.rot.keys.size());
            sb.append("Kerapatan key tertinggi: ").append(fmt(maxKeys / a.length)).append(" key/dtk\n");
        }
        if (model != null) {
            List<String> miss = new ArrayList<>();
            int ok = 0;
            for (String b : a.bones.keySet()) { if (model.index.containsKey(b)) ok++; else miss.add(b); }
            sb.append("Cocok dengan model: ").append(ok).append('/').append(a.bones.size()).append('\n');
            if (!miss.isEmpty()) sb.append("Tulang TIDAK ada di model (gerakannya hilang): ").append(join(miss, 12)).append('\n');
        } else sb.append("(Buka ZIP model untuk cek kecocokan tulang & pratinjau)\n");
        List<String> worst = new ArrayList<>();
        int j = countJumps(a, 90, worst);
        if (j > 0) {
            sb.append("⚠ Lompatan rotasi >90° antar key: ").append(j).append(" (kemungkinan sudut Euler terbalik / gerakan patah). Terburuk:\n");
            for (String w : worst) sb.append("  • ").append(w).append('\n');
        } else sb.append("✓ Tidak ada lompatan rotasi mencurigakan antar key\n");
        return sb.toString();
    }

    private static String join(List<String> l, int max) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size() && i < max; i++) { if (i > 0) sb.append(", "); sb.append(l.get(i)); }
        if (l.size() > max) sb.append(" … (+").append(l.size() - max).append(')');
        return sb.toString();
    }
}
