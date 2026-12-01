package com.ysmstudio;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Karakter pemain: model YSM + animasi (idle/jalan/lompat dari paket, atau prosedural) + daftar emote (extra animation). */
public final class Avatar {
    public static final class Emote {
        public String id, label;
        public Anim anim;
    }

    public final Studio st = new Studio();
    public Project proj;
    public String name = "Avatar bawaan";
    public boolean isDefault;
    public final ArrayList<Emote> emotes = new ArrayList<>();
    Anim idle, walk, jump, fall;
    public static final int S_IDLE = 0, S_WALK = 1, S_AIR = 2, S_EMOTE = 3;
    int state = -1;
    public int currentEmote = -1;
    double walkSpeedScale = 1;
    double armSign = 1;

    public static File avatarFile(android.content.Context c) { return new File(c.getFilesDir(), "avatar.zip"); }
    public static File avatarDir(android.content.Context c) { File d = new File(c.getFilesDir(), "avatars"); d.mkdirs(); return d; }

    /** Muat avatar aktif (prefs "avatar_file" di folder avatars/), jatuh ke avatar.zip lama, lalu ke avatar bawaan. */
    public static Avatar load(android.content.Context c) {
        File f = activeFile(c);
        Avatar a = new Avatar();
        if (f != null && f.exists()) {
            try {
                FileInputStream in = new FileInputStream(f);
                a.proj = Project.load(in, "avatar");
                in.close();
                Object nm = null;
                try { nm = Json.map(a.proj.ysm.get("metadata")).get("name"); } catch (Throwable ignored) { }
                a.name = nm instanceof String && !((String) nm).isEmpty() ? (String) nm : f.getName().replace(".zip", "");
                a.init();
                return a;
            } catch (Throwable t) {
                android.util.Log.e("YSMWorld", "Avatar kustom gagal dimuat, pakai bawaan", t);
                a = new Avatar();
            }
        }
        a.proj = defaultProject(); a.isDefault = true;
        a.init();
        return a;
    }

    public static File activeFile(android.content.Context c) {
        String n = c.getSharedPreferences("ysmworld", 0).getString("avatar_file", null);
        if (n != null) { File f = new File(avatarDir(c), n); if (f.exists()) return f; }
        File old = avatarFile(c);
        return old.exists() ? old : null;
    }

    // ---- animasi per-slot ----
    public double heightPx = 32;
    Anim runA, fallA;
    public static final int S_RUN = 4, S_FALL = 5;
    double[] snapR, snapP, snapS;
    double blendT = 0;
    static final double BLEND = 0.16;

    Anim slotAnim(String slot) {
        YsmSlots.Ref r = YsmSlots.resolve(proj, slot);
        if (r == null) return null;
        Studio.AnimRef ar = new Studio.AnimRef();
        ar.file = r.file; ar.name = r.name;
        return st.loadAnim(ar);
    }

    void init() {
        st.setProject(proj);
        proj.parseAnimFiles();
        idle = slotAnim("idle");
        walk = slotAnim("walk");
        runA = slotAnim("run");
        jump = slotAnim("jump");
        fallA = slotAnim("fall");
        // tinggi model (px) untuk normalisasi skala
        double mn = 1e9, mx = -1e9;
        for (Model.Bone b : st.model.bones) {
            if (!b.hasGeo || b.bbMin == null) continue;
            mn = Math.min(mn, b.bbMin[1]); mx = Math.max(mx, b.bbMax[1]);
        }
        if (mx > mn && mx - mn > 4) heightPx = mx - mn;
        // emote = extra_animation yang berisi gerakan sungguhan (bukan tombol konfigurasi/menu "#...")
        Map<String, Object> ea = null;
        try { ea = Json.map(Json.map(proj.ysm.get("properties")).get("extra_animation")); } catch (Throwable ignored) { }
        Project.AnimFile ef = proj.animFiles.get(proj.extraPath);
        if (ef != null && ef.root != null) {
            Map<String, Object> am = Json.map(ef.root.get("animations"));
            java.util.LinkedHashMap<String, String> cand = new java.util.LinkedHashMap<>();
            if (ea != null) for (Map.Entry<String, Object> e : ea.entrySet()) {
                String key = e.getKey(), label = String.valueOf(e.getValue());
                if (key.startsWith("#") || label.startsWith("#")) continue;
                cand.put(key, label.isEmpty() ? key : label);
            }
            if (am != null) for (String key : am.keySet()) if (!cand.containsKey(key)) cand.put(key, key);
            for (Map.Entry<String, String> e : cand.entrySet()) {
                String key = e.getKey(), label = e.getValue();
                String lk = (key + label).toLowerCase(java.util.Locale.ROOT);
                if (lk.contains("重置") || lk.contains("---") || lk.contains("空动画") || lk.contains("reset") || lk.contains("动耳") || lk.contains("眨眼") || lk.contains("眼睛")) continue;
                if (am == null || !am.containsKey(key) || emotes.size() >= 64) continue;
                Studio.AnimRef ar = new Studio.AnimRef();
                ar.file = proj.extraPath; ar.name = key;
                Anim an = st.loadAnim(ar);
                if (an == null || an.bones.isEmpty() || an.length < 0.3) continue;
                Emote em = new Emote();
                em.id = key; em.label = label;
                an.loop = Boolean.TRUE;
                em.anim = an;
                emotes.add(em);
            }
        }
        if (idle == null) { idle = new Anim(); idle.name = "idle"; idle.length = 1; }
        idle.loop = Boolean.TRUE;
        if (walk == null && runA == null) { walk = proceduralWalk(0.8, 36); runA = proceduralWalk(0.55, 52); }
        if (walk == null) walk = runA;
        if (runA == null) runA = walk;
        walk.loop = Boolean.TRUE; runA.loop = Boolean.TRUE;
        if (jump == null) jump = proceduralJump();
        if (fallA == null) fallA = jump;
        if (idle.length < 0.2) idle.length = 1;
        detectArmSign();
        set(S_IDLE, idle);
        blendT = 0;
    }

    /** Animasi diam/jalan/lari/lompat bawaan paket model. */
    Anim pick(List<Studio.AnimRef> refs, String[] keys, String unused) { return null; }

    // ---- animasi prosedural (cadangan jika paket tidak punya gerakan) ----
    int findBone(String... pats) {
        for (int i = 0; i < st.model.bones.size(); i++) {
            String n = st.model.bones.get(i).name.toLowerCase(java.util.Locale.ROOT).replace("_", "").replace(" ", "");
            for (String p : pats) if (n.equals(p)) return i;
        }
        return -1;
    }

    int boneIdx(String n) { Integer i = st.model.index.get(n); if (i != null) return i; return -1; }

    String boneName(String... pats) { int i = findBone(pats); return i < 0 ? null : st.model.bones.get(i).name; }

    Anim proceduralWalk(double len, double amp) {
        Anim a = new Anim(); a.name = "walk_proc"; a.length = len; a.loop = Boolean.TRUE;
        String ra = boneName("rightarm", "armr", "rarm", "armright"), la = boneName("leftarm", "arml", "larm", "armleft");
        String rl = boneName("rightleg", "legr", "rleg", "legright"), ll = boneName("leftleg", "legl", "lleg", "legleft");
        if (ra != null) a.bakeSine(ra, 0, 0, amp * 0.9, 1, 0, 0);
        if (la != null) a.bakeSine(la, 0, 0, amp * 0.9, 1, 180, 0);
        if (rl != null) a.bakeSine(rl, 0, 0, amp, 1, 180, 0);
        if (ll != null) a.bakeSine(ll, 0, 0, amp, 1, 0, 0);
        return a;
    }

    Anim proceduralJump() {
        Anim a = new Anim(); a.name = "jump_proc"; a.length = 1; a.loop = Boolean.TRUE;
        return a;
    }

    /** Cari arah rotasi Z yang mengangkat tangan (konvensi rotasi tiap model bisa beda). */
    void detectArmSign() {
        String rn = boneName("rightarm", "armr", "rarm", "armright");
        int arm = rn == null ? -1 : boneIdx(rn);
        if (arm < 0) return;
        Model.Bone b = st.model.bones.get(arm);
        double[] w = new double[3];
        double[] rs = new double[2];
        for (int k = 0; k < 2; k++) {
            double s = k == 0 ? 1 : -1;
            synchronized (st) {
                st.computePose();
                st.rot[arm * 3 + 2] += s * 50;
                st.computeWorld();
                Mat.xform(st.world, arm * 16, -b.pivot[0], b.pivot[1] - 10, b.pivot[2], w);
            }
            rs[k] = w[1];
        }
        armSign = rs[0] >= rs[1] ? 1 : -1;
        st.computePose();
        if (jump.name.equals("jump_proc")) {
            String la = boneName("leftarm", "arml", "larm", "armleft");
            for (String s : new String[]{rn, la}) {
                if (s == null) continue;
                double zz = armSign * 140 * (s.equals(rn) ? 1 : -1);
                jump.track(s).rot.setConst(0, new double[]{0, 0, zz}, 1e-4);
                jump.track(s).rot.setConst(1, new double[]{0, 0, zz}, 1e-4);
            }
        }
    }

    void set(int s, Anim a) {
        synchronized (st) {
            if (st.rot.length > 0 && state >= 0) { snapR = st.rot.clone(); snapP = st.pos.clone(); snapS = st.scl.clone(); blendT = BLEND; }
            state = s;
            st.setEdit(a);
        }
    }

    public void playEmote(int i) {
        if (i < 0 || i >= emotes.size()) return;
        currentEmote = i;
        set(S_EMOTE, emotes.get(i).anim);
    }

    public void stopEmote() { if (state == S_EMOTE) { currentEmote = -1; set(S_IDLE, idle); } }

    /** Perbarui animasi. speed = laju gerak (m/dtk), mag = besar joystick 0..1, vy = kecepatan vertikal. */
    public void update(double dt, double speed, boolean onGround, boolean moving, double mag, double vy) {
        if (state == S_EMOTE && (moving || !onGround)) stopEmote();
        if (state != S_EMOTE) {
            int want;
            if (!onGround) want = vy < -4 ? S_FALL : S_AIR;
            else if (!moving) want = S_IDLE;
            else want = (mag < 0.6 && walk != runA) ? S_WALK : S_RUN;
            if (want != state) set(want, want == S_AIR ? jump : want == S_FALL ? fallA : want == S_WALK ? walk : want == S_RUN ? runA : idle);
        }
        double sc = 1;
        if (state == S_WALK) sc = Math.max(0.7, Math.min(1.6, speed / 2.6));
        else if (state == S_RUN) sc = Math.max(0.7, Math.min(1.5, speed / 5.0));
        synchronized (st) {
            st.advance(dt * sc);
            if (blendT > 0 && snapR != null && snapR.length == st.rot.length) {
                blendT = Math.max(0, blendT - dt);
                double w = blendT / BLEND; w = w * w;
                for (int i = 0; i < st.rot.length; i++) { st.rot[i] += (snapR[i] - st.rot[i]) * w; st.pos[i] += (snapP[i] - st.pos[i]) * w; st.scl[i] += (snapS[i] - st.scl[i]) * w; }
                st.computeWorld();
            }
        }
    }

    // ---- avatar bawaan: karakter blok ala boneka ----
    static Project defaultProject() {
        String json = "{\"format_version\":\"1.12.0\",\"minecraft:geometry\":[{\"description\":{\"identifier\":\"geometry.unknown\",\"texture_width\":64,\"texture_height\":64},\"bones\":["
            + "{\"name\":\"Root\",\"pivot\":[0,0,0]},"
            + "{\"name\":\"Body\",\"parent\":\"Root\",\"pivot\":[0,12,0],\"cubes\":[{\"origin\":[-4,12,-2],\"size\":[8,12,4],\"uv\":[16,16]}]},"
            + "{\"name\":\"Head\",\"parent\":\"Body\",\"pivot\":[0,24,0],\"cubes\":[{\"origin\":[-4,24,-4],\"size\":[8,8,8],\"uv\":[0,0]}]},"
            + "{\"name\":\"RightArm\",\"parent\":\"Body\",\"pivot\":[-5,22,0],\"cubes\":[{\"origin\":[-8,12,-2],\"size\":[4,12,4],\"uv\":[40,16]}]},"
            + "{\"name\":\"LeftArm\",\"parent\":\"Body\",\"pivot\":[5,22,0],\"cubes\":[{\"origin\":[4,12,-2],\"size\":[4,12,4],\"uv\":[32,48]}]},"
            + "{\"name\":\"RightLeg\",\"parent\":\"Root\",\"pivot\":[-2,12,0],\"cubes\":[{\"origin\":[-4,0,-2],\"size\":[4,12,4],\"uv\":[0,16]}]},"
            + "{\"name\":\"LeftLeg\",\"parent\":\"Root\",\"pivot\":[2,12,0],\"cubes\":[{\"origin\":[0,0,-2],\"size\":[4,12,4],\"uv\":[16,48]}]}"
            + "]}]}";
        Model m = Model.fromMap(Json.map(Json.parse(json)));
        Bitmap bm = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        Paint p = new Paint();
        p.setStyle(Paint.Style.FILL);
        int skin = 0xFFF2C94C, shirt = 0xFF3F7FD6, pants = 0xFF5BA05B;
        fill(c, p, 0, 0, 32, 16, skin);
        fill(c, p, 16, 16, 24, 16, shirt);
        fill(c, p, 40, 16, 16, 16, skin);
        fill(c, p, 32, 48, 16, 16, skin);
        fill(c, p, 0, 16, 16, 16, pants);
        fill(c, p, 16, 48, 16, 16, pants);
        p.setColor(0xFF1A1A1A);
        c.drawRect(10, 11, 12, 13, p); c.drawRect(14, 11, 16, 13, p);
        c.drawRect(11, 14, 15, 15, p);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.PNG, 100, bo);
        bm.recycle();
        return Project.empty(m, bo.toByteArray());
    }

    static void fill(Canvas c, Paint p, int x, int y, int w, int h, int col) {
        p.setColor(col);
        c.drawRect(x, y, x + w, y + h, p);
    }
}
