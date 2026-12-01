package com.ysmstudio;

import java.util.*;

/**
 * Slot animasi utama YSM (idle, walk, run, jump, ...). Pada model YSM asli, animasi bernama "idle/walk/run"
 * sering KOSONG; gerakan sebenarnya dipanggil lewat state di controller (mis. "行走" -> "走").
 * Kelas ini mencari animasi yang BENAR-BENAR dipakai tiap slot.
 */
public final class YsmSlots {
    public static final String[] SLOTS = {"idle", "walk", "run", "jump", "fall", "sneak", "swim"};
    public static final String[] LABELS = {"Diam (idle)", "Jalan (walk)", "Lari (run)", "Lompat (jump)", "Jatuh (fall)", "Jongkok (sneak)", "Berenang (swim)"};

    static final String[][] STATES = {
        {"idle", "站姿", "空闲", "待机", "stand", "standing"},
        {"walk", "行走", "walking", "走"},
        {"run", "奔跑", "running", "跑"},
        {"jump", "起跳", "跳", "起跳2"},
        {"fall", "下落", "落下"},
        {"sneak", "潜行", "sneaking", "潜行中"},
        {"swim", "游泳", "swimming"},
    };
    static final String[][] ANIMS = {
        {"idle", "idle1", "站姿", "待机", "stand"},
        {"walk", "走", "walk2", "行走"},
        {"run", "奔跑", "run_new", "run2", "跑"},
        {"jump", "跳1", "jump2", "起跳"},
        {"fall", "下落", "falling"},
        {"sneak", "sneaking", "潜行1", "潜行中1"},
        {"swim", "swim_stand"},
    };

    public static final class Ref {
        public String file, name;
        public boolean viaController;
    }

    static int slotIndex(String slot) { for (int i = 0; i < SLOTS.length; i++) if (SLOTS[i].equals(slot)) return i; return -1; }

    static boolean hasBones(Map<String, Object> an) {
        if (an == null) return false;
        Map<String, Object> b = Json.map(an.get("bones"));
        return b != null && !b.isEmpty();
    }

    /** Cari animasi (file+nama) untuk slot; null jika model tidak punya. */
    public static Ref resolve(Project p, String slot) {
        int si = slotIndex(slot);
        if (si < 0) return null;
        p.parseAnimFiles();
        // 1) lewat controller
        List<Object> ctlPaths = new ArrayList<>();
        Map<String, Object> player = Json.path(p.ysm, "files", "player");
        if (player != null && player.get("animation_controllers") instanceof List) ctlPaths = Json.list(player.get("animation_controllers"));
        for (Object cp : ctlPaths) {
            byte[] raw = p.files.get(String.valueOf(cp));
            if (raw == null) continue;
            Map<String, Object> root;
            try { root = Json.map(Json.parse(new String(raw, "UTF-8"))); } catch (Throwable t) { continue; }
            Map<String, Object> ctls = root == null ? null : Json.map(root.get("animation_controllers"));
            if (ctls == null) continue;
            for (String stName : STATES[si]) {
                for (Map.Entry<String, Object> ce : ctls.entrySet()) {
                    Map<String, Object> states = Json.map(Json.map(ce.getValue()).get("states"));
                    if (states == null) continue;
                    Map<String, Object> st = null;
                    for (Map.Entry<String, Object> se : states.entrySet()) if (se.getKey().equalsIgnoreCase(stName)) st = Json.map(se.getValue());
                    if (st == null || !(st.get("animations") instanceof List)) continue;
                    for (Object ent : Json.list(st.get("animations"))) {
                        String nm = ent instanceof String ? (String) ent : ent instanceof Map && !((Map<?, ?>) ent).isEmpty() ? String.valueOf(((Map<?, ?>) ent).keySet().iterator().next()) : null;
                        Ref r = find(p, nm, true);
                        if (r != null) { r.viaController = true; return r; }
                    }
                }
            }
        }
        // 2) nama langsung
        for (String n : ANIMS[si]) { Ref r = find(p, n, true); if (r != null) return r; }
        return null;
    }

    /** Animasi bernama nm (berisi gerakan) di file selain extra. */
    static Ref find(Project p, String nm, boolean needBones) {
        if (nm == null) return null;
        for (Project.AnimFile f : p.animFiles.values()) {
            if (f.root == null || f.path.equals(p.extraPath)) continue;
            Map<String, Object> am = Json.map(f.root.get("animations"));
            if (am == null || !am.containsKey(nm)) continue;
            if (needBones && !hasBones(Json.map(am.get(nm)))) continue;
            Ref r = new Ref(); r.file = f.path; r.name = nm;
            return r;
        }
        return null;
    }

    public static Ref any(Project p, String nm) { return find(p, nm, false); }
}
