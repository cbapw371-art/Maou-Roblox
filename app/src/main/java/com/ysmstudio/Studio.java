package com.ysmstudio;

import java.util.*;

/** Mesin editor: pose, keyframe, IK, gizmo. Tidak bergantung pada Android (bisa dites di JVM). */
public final class Studio {
    public static final int M_ROT = 0, M_MOVE = 1, M_SCALE = 2, M_PULL = 3, M_PIVOT = 4;
    public static final double EPS = 0.012;

    public Project proj;
    public Model model;
    public final Molang.Ctx ctx = new Molang.Ctx();
    public Anim base, edit;
    public String baseLabel = "-";
    public boolean baseFollowTime = false;
    public double time, speed = 1;
    public boolean playing;
    public int sel = -1;
    public int mode = M_ROT;
    public int ikChain = 2;
    public boolean invX, invY, invZ;
    public boolean showBones = true, showGrid = true;
    public double modelAlpha = 1;

    public double[] rot = new double[0], pos = new double[0], scl = new double[0], world = new double[0];
    public int version; // naik setiap pose berubah
    private boolean batch;

    // -------- muat --------
    public synchronized void setProject(Project p) {
        proj = p;
        model = p.model;
        base = null; edit = null; baseLabel = "-";
        time = 0; playing = false; sel = -1;
        structureChanged();
    }

    public synchronized void structureChanged() {
        int n = model.bones.size();
        rot = new double[n * 3]; pos = new double[n * 3]; scl = new double[n * 3]; world = new double[n * 16];
        if (sel >= n) sel = -1;
        computePose();
    }

    /** Tambah tulang kosong (tanpa geometri) agar animasi yang memakainya tetap valid. Induk ditebak dari nama humanoid. */
    public synchronized void addMissingBone(String name) {
        if (model == null || model.index.containsKey(name)) return;
        String[][] par = {{"Hand", "ForeArm", "LowerArm"}, {"ForeArm", "Arm", "UpperArm"}, {"LowerLeg", "Leg", "UpperLeg"}, {"Foot", "LowerLeg"},
            {"Head", "UpBody", "UpperBody", "UpperTorso"}, {"Arm", "UpBody", "UpperBody", "UpperTorso"}, {"UpperArm", "UpBody", "UpperBody", "UpperTorso"},
            {"Leg", "DownBody", "LowerTorso"}, {"UpperLeg", "DownBody", "LowerTorso"}};
        int parent = -1;
        String side = name.startsWith("Left") ? "Left" : name.startsWith("Right") ? "Right" : "";
        String core = name.substring(side.length());
        for (String[] row : par) {
            if (!row[0].equals(core)) continue;
            for (int k = 1; k < row.length && parent < 0; k++) {
                int f = findBone(side + row[k]);
                if (f < 0) f = findBone(row[k]);
                parent = f;
            }
            break;
        }
        double[] pv = parent >= 0 ? model.bones.get(parent).pivot.clone() : new double[]{0, 12, 0};
        model.addBone(name, parent, pv);
        if (proj != null) proj.modelDirty = true;
        structureChanged();
    }

    public double sgnX() { return invX ? 1 : -1; }
    public double sgnY() { return invY ? 1 : -1; }
    public double sgnZ() { return invZ ? -1 : 1; }

    public double duration() {
        if (edit != null) return Math.max(0.05, edit.length);
        if (base != null) return Math.max(0.05, base.length);
        return 1;
    }

    // -------- pose --------
    public synchronized void computePose() {
        if (model == null) return;
        int n = model.bones.size();
        for (int i = 0; i < n; i++) {
            Model.Bone b = model.bones.get(i);
            rot[i * 3] = b.rot[0]; rot[i * 3 + 1] = b.rot[1]; rot[i * 3 + 2] = b.rot[2];
            pos[i * 3] = pos[i * 3 + 1] = pos[i * 3 + 2] = 0;
            scl[i * 3] = scl[i * 3 + 1] = scl[i * 3 + 2] = 1;
        }
        if (base != null) base.sampleInto(baseFollowTime ? base.effectiveTime(time) : 0, ctx, model, rot, pos, scl);
        if (edit != null) edit.sampleInto(edit.effectiveTime(time), ctx, model, rot, pos, scl);
        computeWorld();
    }

    public void computeWorld() {
        double[] L = new double[16], R = new double[9];
        for (int idx = 0; idx < model.order.length; idx++) {
            int i = model.order[idx];
            Model.Bone b = model.bones.get(i);
            Mat.eulerZYX(Math.toRadians(sgnX() * rot[i * 3]), Math.toRadians(sgnY() * rot[i * 3 + 1]), Math.toRadians(sgnZ() * rot[i * 3 + 2]), R);
            double sx = scl[i * 3], sy = scl[i * 3 + 1], sz = scl[i * 3 + 2];
            double px = -b.pivot[0], py = b.pivot[1], pz = b.pivot[2];
            // A = R * diag(s)
            L[0] = R[0] * sx; L[1] = R[3] * sx; L[2] = R[6] * sx; L[3] = 0;
            L[4] = R[1] * sy; L[5] = R[4] * sy; L[6] = R[7] * sy; L[7] = 0;
            L[8] = R[2] * sz; L[9] = R[5] * sz; L[10] = R[8] * sz; L[11] = 0;
            double tx = px - pos[i * 3], ty = py + pos[i * 3 + 1], tz = pz + pos[i * 3 + 2];
            L[12] = tx - (L[0] * px + L[4] * py + L[8] * pz);
            L[13] = ty - (L[1] * px + L[5] * py + L[9] * pz);
            L[14] = tz - (L[2] * px + L[6] * py + L[10] * pz);
            L[15] = 1;
            if (b.parent >= 0) Mat.mul(world, b.parent * 16, L, 0, world, i * 16);
            else System.arraycopy(L, 0, world, i * 16, 16);
        }
        version++;
    }

    // -------- waktu --------
    public synchronized void setTime(double t) {
        time = Math.max(0, t);
        computePose();
    }

    public synchronized void advance(double dt) {
        if (edit == null && base == null) return;
        double len = duration();
        time += dt * speed;
        boolean loop = edit != null ? Boolean.TRUE.equals(edit.loop) : base != null && Boolean.TRUE.equals(base.loop);
        if (time >= len) {
            if (loop) time = time % len; else { time = len; playing = false; }
        }
        computePose();
    }

    // -------- animasi --------
    public synchronized Anim newAnim(String name, double len) {
        Anim a = new Anim();
        a.name = name; a.length = len; a.loop = Boolean.FALSE;
        edit = a;
        time = 0;
        computePose();
        return a;
    }

    public synchronized void setEdit(Anim a) { edit = a; time = 0; computePose(); }
    public synchronized void setBase(Anim a, String label) { base = a; baseLabel = label; computePose(); }

    private Anim ensureEdit() {
        if (edit == null) { edit = new Anim(); edit.name = "extra_baru"; edit.length = 1.0; }
        return edit;
    }

    /** Kisi waktu key (per detik). 0 = waktu persis tanpa pembulatan (dipakai konversi akurat 1:1). */
    public double keyGrid = 60;

    private double keyTime() {
        Anim a = ensureEdit();
        double t = a.effectiveTime(time);
        return keyGrid > 0 ? Math.rint(t * keyGrid) / keyGrid : t;
    }

    /** Terapkan nilai (ruang file; rot = total termasuk diam) ke keyframe pada waktu sekarang. */
    public synchronized void setChannel(int bone, int ch, double[] v) {
        if (bone < 0 || bone >= model.bones.size()) return;
        Model.Bone b = model.bones.get(bone);
        Anim a = ensureEdit();
        double[] kv = v.clone();
        if (ch == 0) for (int k = 0; k < 3; k++) kv[k] = v[k] - b.rot[k];
        Anim.Track tr = a.track(b.name);
        tr.ch(ch).setConst(keyTime(), kv, keyGrid > 0 ? EPS : 1e-7);
        double t = keyTime();
        if (t > a.length) a.length = t;
        // paksa nilai agar slider langsung terlihat
        double[] arr = ch == 0 ? rot : ch == 1 ? pos : scl;
        arr[bone * 3] = v[0]; arr[bone * 3 + 1] = v[1]; arr[bone * 3 + 2] = v[2];
        if (!batch) computeWorld();
    }

    public double[] get(int bone, int ch) {
        double[] arr = ch == 0 ? rot : ch == 1 ? pos : scl;
        return new double[]{arr[bone * 3], arr[bone * 3 + 1], arr[bone * 3 + 2]};
    }

    /** Key semua channel bone terpilih dengan nilai saat ini. */
    public synchronized void keyBone(int bone, boolean force) {
        if (bone < 0) return;
        Model.Bone b = model.bones.get(bone);
        Anim a = ensureEdit();
        Anim.Track tr = a.bones.get(b.name);
        double[] r = get(bone, 0), p = get(bone, 1), s = get(bone, 2);
        setChannel(bone, 0, r);
        boolean pd = p[0] != 0 || p[1] != 0 || p[2] != 0 || (tr != null && !tr.pos.keys.isEmpty());
        boolean sd = s[0] != 1 || s[1] != 1 || s[2] != 1 || (tr != null && !tr.scl.keys.isEmpty());
        if (pd || force) setChannel(bone, 1, p);
        if (sd || force) setChannel(bone, 2, s);
    }

    public synchronized void keyAll() {
        Anim a = ensureEdit();
        batch = true;
        try { keyAllInner(a); } finally { batch = false; computeWorld(); }
    }

    private void keyAllInner(Anim a) {
        for (int i = 0; i < model.bones.size(); i++) {
            Model.Bone b = model.bones.get(i);
            boolean changed = a.bones.containsKey(b.name);
            for (int k = 0; k < 3 && !changed; k++) {
                if (Math.abs(rot[i * 3 + k] - b.rot[k]) > 1e-6 || Math.abs(pos[i * 3 + k]) > 1e-6 || Math.abs(scl[i * 3 + k] - 1) > 1e-6) changed = true;
            }
            if (changed) keyBone(i, false);
        }
    }

    public synchronized void deleteKey(int bone) {
        if (edit == null || bone < 0) return;
        Anim.Track tr = edit.bones.get(model.bones.get(bone).name);
        if (tr == null) return;
        double t = keyTime();
        for (int i = 0; i < 3; i++) tr.ch(i).remove(t, EPS);
        if (tr.empty()) edit.bones.remove(model.bones.get(bone).name);
        computePose();
    }

    public synchronized void deleteAllKeysAtTime() {
        if (edit == null) return;
        double t = keyTime();
        ArrayList<String> rm = new ArrayList<>();
        for (Map.Entry<String, Anim.Track> e : edit.bones.entrySet()) {
            for (int i = 0; i < 3; i++) e.getValue().ch(i).remove(t, EPS);
            if (e.getValue().empty()) rm.add(e.getKey());
        }
        for (String r : rm) edit.bones.remove(r);
        computePose();
    }

    public synchronized void resetBone(int bone) {
        if (bone < 0 || edit == null) return;
        Model.Bone b = model.bones.get(bone);
        Anim.Track tr = edit.bones.get(b.name);
        double t = keyTime();
        if (tr != null) {
            setChannel(bone, 0, b.rot.clone());
            if (!tr.pos.keys.isEmpty()) setChannel(bone, 1, new double[]{0, 0, 0});
            if (!tr.scl.keys.isEmpty()) setChannel(bone, 2, new double[]{1, 1, 1});
        } else {
            // tidak ada track di edit: timpa nilai base dengan pose diam
            setChannel(bone, 0, b.rot.clone());
        }
    }

    public synchronized void resetPoseAtTime() {
        for (int i = 0; i < model.bones.size(); i++) {
            Model.Bone b = model.bones.get(i);
            if (edit != null && edit.bones.containsKey(b.name)) resetBone(i);
        }
        computePose();
    }

    /** Waktu keyframe sebelumnya/berikutnya (semua bone bila sel<0, kalau tidak bone terpilih). */
    public double stepKey(int dir) {
        if (edit == null) return time;
        TreeSet<Double> ts = new TreeSet<>();
        for (Map.Entry<String, Anim.Track> e : edit.bones.entrySet()) {
            if (sel >= 0 && !e.getKey().equals(model.bones.get(sel).name)) continue;
            for (int i = 0; i < 3; i++) for (Anim.Key k : e.getValue().ch(i).keys) ts.add(k.t);
        }
        double cur = edit.effectiveTime(time);
        Double r = dir > 0 ? ts.higher(cur + EPS) : ts.lower(cur - EPS);
        return r == null ? cur : r;
    }

    public double[] keyTimes(int bone, int ch) {
        if (edit == null || bone < 0 || bone >= model.bones.size()) return new double[0];
        Anim.Track tr = edit.bones.get(model.bones.get(bone).name);
        if (tr == null) return new double[0];
        ArrayList<Anim.Key> ks = tr.ch(ch).keys;
        double[] r = new double[ks.size()];
        for (int i = 0; i < r.length; i++) r[i] = ks.get(i).t;
        return r;
    }

    // -------- salin / tempel / mirror --------
    public double[][] clip;

    public synchronized void copyPose() {
        clip = new double[][]{rot.clone(), pos.clone(), scl.clone()};
    }

    public synchronized void pastePose() {
        if (clip == null || clip[0].length != rot.length) return;
        applyPoseArrays(clip[0], clip[1], clip[2]);
    }

    private void applyPoseArrays(double[] r, double[] p, double[] s) {
        batch = true;
        try { applyInner(r, p, s); } finally { batch = false; computeWorld(); }
    }

    private void applyInner(double[] r, double[] p, double[] s) {
        for (int i = 0; i < model.bones.size(); i++) {
            Model.Bone b = model.bones.get(i);
            boolean diff = false;
            for (int k = 0; k < 3; k++) {
                if (Math.abs(r[i * 3 + k] - rot[i * 3 + k]) > 1e-6 || Math.abs(p[i * 3 + k] - pos[i * 3 + k]) > 1e-6 || Math.abs(s[i * 3 + k] - scl[i * 3 + k]) > 1e-6) diff = true;
            }
            if (!diff) continue;
            setChannel(i, 0, new double[]{r[i * 3], r[i * 3 + 1], r[i * 3 + 2]});
            setChannel(i, 1, new double[]{p[i * 3], p[i * 3 + 1], p[i * 3 + 2]});
            setChannel(i, 2, new double[]{s[i * 3], s[i * 3 + 1], s[i * 3 + 2]});
        }
    }

    public static String mirrorName(String n) {
        String[][] pairs = {{"Left", "Right"}, {"left", "right"}, {"LEFT", "RIGHT"}, {"Right", "Left"}, {"right", "left"}, {"RIGHT", "LEFT"}};
        for (String[] p : pairs) {
            int i = n.indexOf(p[0]);
            if (i >= 0) return n.substring(0, i) + p[1] + n.substring(i + p[0].length());
        }
        if (n.endsWith("_L")) return n.substring(0, n.length() - 2) + "_R";
        if (n.endsWith("_R")) return n.substring(0, n.length() - 2) + "_L";
        if (n.startsWith("L_")) return "R_" + n.substring(2);
        if (n.startsWith("R_")) return "L_" + n.substring(2);
        return n;
    }

    public synchronized void mirrorPose() {
        int n = model.bones.size();
        double[] r = new double[n * 3], p = new double[n * 3], s = new double[n * 3];
        for (int i = 0; i < n; i++) {
            String mn = mirrorName(model.bones.get(i).name);
            Integer j = model.index.get(mn);
            int src = j == null ? i : j;
            Model.Bone bs = model.bones.get(src), bd = model.bones.get(i);
            // rotasi relatif terhadap diam, y & z dibalik; posisi x dibalik
            r[i * 3] = bd.rot[0] + (rot[src * 3] - bs.rot[0]);
            r[i * 3 + 1] = bd.rot[1] - (rot[src * 3 + 1] - bs.rot[1]);
            r[i * 3 + 2] = bd.rot[2] - (rot[src * 3 + 2] - bs.rot[2]);
            p[i * 3] = -pos[src * 3]; p[i * 3 + 1] = pos[src * 3 + 1]; p[i * 3 + 2] = pos[src * 3 + 2];
            s[i * 3] = scl[src * 3]; s[i * 3 + 1] = scl[src * 3 + 1]; s[i * 3 + 2] = scl[src * 3 + 2];
        }
        applyPoseArrays(r, p, s);
    }

    // -------- gizmo --------
    public void boneWorldPivot(int i, double[] out) {
        double[] pd = model.bones.get(i).pivotD();
        Mat.xform(world, i * 16, pd[0], pd[1], pd[2], out);
    }

    /** Sumbu gizmo (kerangka induk) -> axes[3][3]. */
    public void gizmoAxes(int i, double[][] axes) {
        Model.Bone b = model.bones.get(i);
        if (mode == M_PIVOT || b.parent < 0) {
            for (int a = 0; a < 3; a++) for (int k = 0; k < 3; k++) axes[a][k] = a == k ? 1 : 0;
            return;
        }
        double[] R = new double[9];
        Mat.rot3(world, b.parent * 16, R);
        for (int a = 0; a < 3; a++) { axes[a][0] = R[a]; axes[a][1] = R[3 + a]; axes[a][2] = R[6 + a]; }
    }

    /** Seret handle sumbu 'axis'. amount: derajat (rot), unit tampilan (move), log-faktor (scale). */
    public synchronized void dragAxis(int bone, int axis, double amount) {
        if (bone < 0) return;
        Model.Bone b = model.bones.get(bone);
        if (mode == M_ROT) {
            double[] r = get(bone, 0);
            double s = axis == 0 ? sgnX() : axis == 1 ? sgnY() : sgnZ();
            r[axis] += amount * s;
            setChannel(bone, 0, r);
        } else if (mode == M_MOVE) {
            double[] p = get(bone, 1);
            p[axis] += axis == 0 ? -amount : amount;
            setChannel(bone, 1, p);
        } else if (mode == M_SCALE) {
            double[] s = get(bone, 2);
            s[axis] = Math.max(0.001, s[axis] * Math.exp(amount));
            setChannel(bone, 2, s);
        } else if (mode == M_PIVOT) {
            if (axis == 0) b.pivot[0] -= amount; else b.pivot[axis] += amount;
            if (proj != null) proj.modelDirty = true;
            model.computeTips();
            computeWorld();
        }
    }

    public synchronized void dragUniformScale(int bone, double logf) {
        double[] s = get(bone, 2);
        for (int k = 0; k < 3; k++) s[k] = Math.max(0.001, s[k] * Math.exp(logf));
        setChannel(bone, 2, s);
    }

    // -------- IK CCD --------
    private static double nearest(double v, double ref) {
        while (v - ref > 180) v -= 360;
        while (v - ref < -180) v += 360;
        return v;
    }

    /** Tarik ujung (tip) bone terpilih ke target (ruang tampilan). */
    public synchronized void pull(int bone, double[] target, int chain) {
        if (bone < 0) return;
        ArrayList<Integer> ch = new ArrayList<>();
        int c = bone;
        for (int k = 0; k < chain && c >= 0; k++) { ch.add(c); c = model.bones.get(c).parent; }
        double[] pj = new double[3], tp = new double[3], R = new double[9], Rl = new double[9], P = new double[9], Rw = new double[9], eu = new double[3];
        double[] tipD = model.bones.get(bone).tip;
        for (int iter = 0; iter < 8; iter++) {
            for (int j : ch) {
                boneWorldPivot(j, pj);
                Mat.xform(world, bone * 16, tipD[0], tipD[1], tipD[2], tp);
                double ax = tp[0] - pj[0], ay = tp[1] - pj[1], az = tp[2] - pj[2];
                double bx = target[0] - pj[0], by = target[1] - pj[1], bz = target[2] - pj[2];
                double al = Math.sqrt(ax * ax + ay * ay + az * az), bl = Math.sqrt(bx * bx + by * by + bz * bz);
                if (al < 1e-6 || bl < 1e-6) continue;
                double cx = ay * bz - az * by, cy = az * bx - ax * bz, cz = ax * by - ay * bx;
                double cl = Math.sqrt(cx * cx + cy * cy + cz * cz);
                if (cl < 1e-9) continue;
                double ang = Math.atan2(cl, ax * bx + ay * by + az * bz);
                ang = Math.min(ang, Math.toRadians(35));
                Mat.axisAngle(cx / cl, cy / cl, cz / cl, ang, Rw);
                rotateWorld(j, Rw);
            }
        }
        for (int j : ch) setChannel(j, 0, new double[]{rot[j * 3], rot[j * 3 + 1], rot[j * 3 + 2]});
    }


    /** Putar bone j dengan rotasi dunia Rw (3x3 baris-mayor), perbarui rot[] & world. */
    private void rotateWorld(int j, double[] Rw) {
        Model.Bone mb = model.bones.get(j);
        double[] P = new double[9], Rl = new double[9], Pt = new double[9], M = new double[9], eu = new double[3];
        if (mb.parent >= 0) Mat.rot3(world, mb.parent * 16, P); else { Arrays.fill(P, 0); P[0] = P[4] = P[8] = 1; }
        Mat.eulerZYX(Math.toRadians(sgnX() * rot[j * 3]), Math.toRadians(sgnY() * rot[j * 3 + 1]), Math.toRadians(sgnZ() * rot[j * 3 + 2]), Rl);
        Mat.transpose3(P, Pt);
        Mat.mul3(Rw, P, M);
        Mat.mul3(Pt, M, M);
        Mat.mul3(M, Rl, M);
        setRotFromMatrix(j, M);
        computeWorld();
    }

    private void setRotFromMatrix(int j, double[] M) {
        double[] eu = new double[3];
        Mat.toEulerZYX(M, eu);
        rot[j * 3] = nearest(Math.toDegrees(eu[0]) * sgnX(), rot[j * 3]);
        rot[j * 3 + 1] = nearest(Math.toDegrees(eu[1]) * sgnY(), rot[j * 3 + 1]);
        rot[j * 3 + 2] = nearest(Math.toDegrees(eu[2]) * sgnZ(), rot[j * 3 + 2]);
    }

    /** Putar bone terhadap sumbu kerangka induk (gaya Roblox Studio): cincin putar. alpha = radian kanan-tangan di ruang tampilan. */
    public synchronized void rotateAxisParent(int bone, int axis, double alpha) {
        if (bone < 0 || bone >= model.bones.size()) return;
        double[] R = new double[9], Rl = new double[9], M = new double[9];
        double ex = axis == 0 ? 1 : 0, ey = axis == 1 ? 1 : 0, ez = axis == 2 ? 1 : 0;
        Mat.axisAngle(ex, ey, ez, alpha, R);
        Mat.eulerZYX(Math.toRadians(sgnX() * rot[bone * 3]), Math.toRadians(sgnY() * rot[bone * 3 + 1]), Math.toRadians(sgnZ() * rot[bone * 3 + 2]), Rl);
        Mat.mul3(R, Rl, M);
        setRotFromMatrix(bone, M);
        setChannel(bone, 0, new double[]{rot[bone * 3], rot[bone * 3 + 1], rot[bone * 3 + 2]});
    }

    // -------- undo / redo --------
    private static final class Snap { Map<String, Object> m; String name; }
    private final ArrayDeque<Snap> undoS = new ArrayDeque<>(), redoS = new ArrayDeque<>();

    private Snap snap() {
        Snap s = new Snap();
        if (edit != null) { s.m = edit.toMap(); s.name = edit.name; }
        return s;
    }

    private void restore(Snap s) {
        edit = s.m == null ? null : Anim.fromMap(s.name, s.m);
        computePose();
    }

    public synchronized void pushUndo() {
        undoS.push(snap());
        while (undoS.size() > 25) undoS.removeLast();
        redoS.clear();
    }

    public synchronized boolean undo() {
        if (undoS.isEmpty()) return false;
        redoS.push(snap());
        restore(undoS.pop());
        return true;
    }

    public synchronized boolean redo() {
        if (redoS.isEmpty()) return false;
        undoS.push(snap());
        restore(redoS.pop());
        return true;
    }

    // -------- pose dari foto/video (keypoint MoveNet 2D) --------
    private int findBone(String... names) {
        for (String n : names) {
            String k = n.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
            for (int i = 0; i < model.bones.size(); i++) {
                String b = model.bones.get(i).name.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
                if (b.equals(k)) return i;
            }
        }
        return -1;
    }

    /** Pergeseran pusat badan (meter, sumbu MMD) -> posisi bone akar (piksel model). */
    public synchronized void applyRoot(double dx, double dy, double dz, double pxPerM) {
        if (model == null) return;
        int r = findBone("AllBody", "Root", "Center", "Hips");
        if (r < 0) return;
        setChannel(r, 1, new double[]{dx * pxPerM, dy * pxPerM, dz * pxPerM});
    }

    /** Perkiraan piksel model per meter (tinggi karakter dianggap 1.6 m). */
    public synchronized double pxPerMeter() {
        double mn = 1e9, mx = -1e9;
        for (Model.Bone b : model.bones) if (b.hasGeo) { mn = Math.min(mn, b.bbMin[1]); mx = Math.max(mx, b.bbMax[1]); }
        if (mx <= mn) return 18;
        return (mx - mn) / 1.6;
    }

    private void aim(int bone, int endBone, double[] dir, double len2D, double expected) {
        if (bone < 0) return;
        double[] pj = new double[3], ej = new double[3], R = new double[9];
        boneWorldPivot(bone, pj);
        if (endBone >= 0) boneWorldPivot(endBone, ej);
        else { double[] t = model.bones.get(bone).tip; Mat.xform(world, bone * 16, t[0], t[1], t[2], ej); }
        double ax = ej[0] - pj[0], ay = ej[1] - pj[1], az = ej[2] - pj[2];
        double al = Math.sqrt(ax * ax + ay * ay + az * az);
        if (al < 1e-6) return;
        double dz = 0;
        if (expected > 1e-6 && len2D < expected) dz = -Math.sqrt(Math.max(0, expected * expected - len2D * len2D)); // menuju kamera (-Z)
        double bx = dir[0] * len2D, by = dir[1] * len2D, bz = dz;
        double bl = Math.sqrt(bx * bx + by * by + bz * bz);
        if (bl < 1e-9) return;
        bx /= bl; by /= bl; bz /= bl;
        double cx = (ay / al) * bz - (az / al) * by, cy = (az / al) * bx - (ax / al) * bz, cz = (ax / al) * by - (ay / al) * bx;
        double cl = Math.sqrt(cx * cx + cy * cy + cz * cz);
        double ang = Math.atan2(cl, (ax / al) * bx + (ay / al) * by + (az / al) * bz);
        if (cl < 1e-9) {
            if (ang < 1) return; // sudah searah
            cx = 0; cy = 0; cz = 1; cl = 1;
        }
        Mat.axisAngle(cx / cl, cy / cl, cz / cl, ang, R);
        rotateWorld(bone, R);
    }

    /** kp[17][3] = {y,x,skor} ternormalisasi di bingkai gambar imgW x imgH. Orang menghadap kamera. Mengembalikan jumlah segmen yang diterapkan. */
    public synchronized int applyKeypoints(float[][] kp, int imgW, int imgH, double minScore) {
        if (model == null) return 0;
        String[] side = {"Left", "Right"};
        int[][] sh = {{5, 7, 9}, {6, 8, 10}}, hp = {{11, 13, 15}, {12, 14, 16}};
        // skala orang vs model: panjang torso 2D / torso model
        double[] smid = new double[2], hmid = new double[2];
        for (int k = 0; k < 2; k++) {
            smid[k] = (k == 0 ? (kp[5][1] + kp[6][1]) * imgW : (kp[5][0] + kp[6][0]) * imgH) / 2;
            hmid[k] = (k == 0 ? (kp[11][1] + kp[12][1]) * imgW : (kp[11][0] + kp[12][0]) * imgH) / 2;
        }
        double torso2D = Math.hypot(smid[0] - hmid[0], smid[1] - hmid[1]);
        int lArm = findBone("LeftArm", "LeftUpperArm"), rArm = findBone("RightArm", "RightUpperArm");
        int pelvis = findBone("DownBody", "Hips", "Pelvis");
        double torsoM = 0;
        if (lArm >= 0 && rArm >= 0) {
            double[] a = new double[3], b = new double[3];
            boneWorldPivot(lArm, a); boneWorldPivot(rArm, b);
            double[] p = new double[3];
            if (pelvis >= 0) boneWorldPivot(pelvis, p); else { p[0] = (a[0] + b[0]) / 2; p[1] = a[1] - 10; p[2] = a[2]; }
            torsoM = Math.hypot((a[0] + b[0]) / 2 - p[0], (a[1] + b[1]) / 2 - p[1]);
        }
        double scale = (torso2D > 1 && torsoM > 0.1) ? torsoM / torso2D : 0; // px model per px gambar
        int applied = 0;
        String[][] armNames = {{"Arm", "UpperArm"}, {"ForeArm", "LowerArm"}, {"Hand", "Wrist"}};
        String[][] legNames = {{"Leg", "UpperLeg", "Thigh"}, {"LowerLeg", "Shin", "Calf"}, {"Foot", "Ankle"}};
        // reset limb ke pose diam lalu arahkan dari akar ke ujung
        for (int s = 0; s < 2; s++) {
            for (int g = 0; g < 2; g++) {
                int[] ids = g == 0 ? sh[s] : hp[s];
                String[][] nm = g == 0 ? armNames : legNames;
                int[] bi = new int[3];
                for (int k = 0; k < 3; k++) {
                    String[] cand = new String[nm[k].length * 2];
                    for (int c = 0; c < nm[k].length; c++) { cand[c * 2] = side[s] + nm[k][c]; cand[c * 2 + 1] = nm[k][c] + side[s]; }
                    bi[k] = findBone(cand);
                }
                for (int k = 0; k < 3; k++) if (bi[k] >= 0) { Model.Bone b = model.bones.get(bi[k]); rot[bi[k] * 3] = b.rot[0]; rot[bi[k] * 3 + 1] = b.rot[1]; rot[bi[k] * 3 + 2] = b.rot[2]; }
                computeWorld();
                for (int k = 0; k < 2; k++) {
                    int a = ids[k], b = ids[k + 1];
                    if (bi[k] < 0 || kp[a][2] < minScore || kp[b][2] < minScore) continue;
                    double dx = (kp[b][1] - kp[a][1]) * imgW, dy = (kp[b][0] - kp[a][0]) * imgH;
                    double len = Math.hypot(dx, dy);
                    if (len < 1e-6) continue;
                    double[] dir = {-dx / len, -dy / len, 0};
                    // panjang tulang model (rest) untuk estimasi foreshortening
                    double[] p0 = new double[3], p1 = new double[3];
                    boneWorldPivot(bi[k], p0);
                    if (bi[k + 1] >= 0) boneWorldPivot(bi[k + 1], p1); else { double[] t = model.bones.get(bi[k]).tip; Mat.xform(world, bi[k] * 16, t[0], t[1], t[2], p1); }
                    double expected = Math.sqrt(Math.pow(p1[0] - p0[0], 2) + Math.pow(p1[1] - p0[1], 2) + Math.pow(p1[2] - p0[2], 2));
                    double l2 = scale > 0 ? len * scale : expected;
                    if (l2 > expected) l2 = expected;
                    aim(bi[k], bi[k + 1], dir, l2, expected);
                    applied++;
                }
                for (int k = 0; k < 3; k++) if (bi[k] >= 0) setChannel(bi[k], 0, new double[]{rot[bi[k] * 3], rot[bi[k] * 3 + 1], rot[bi[k] * 3 + 2]});
            }
        }
        // kepala: kemiringan (roll) dari garis telinga/mata
        int head = findBone("Head");
        if (head >= 0 && kp[1][2] >= minScore && kp[2][2] >= minScore) {
            double dx = (kp[1][1] - kp[2][1]) * imgW, dy = (kp[1][0] - kp[2][0]) * imgH;
            double roll = Math.toDegrees(Math.atan2(dy, dx)); // 0 = tegak; positif = miring ke kanan gambar
            roll = Math.max(-45, Math.min(45, roll));
            double[] r = get(head, 0);
            Model.Bone hb = model.bones.get(head);
            r[2] = hb.rot[2] + roll * sgnZ() * -1;
            setChannel(head, 0, r);
            applied++;
        }
        computeWorld();
        return applied;
    }


    private void aimDir(int bone, int endBone, double[] dir) {
        if (bone < 0) return;
        double[] pj = new double[3], ej = new double[3], R = new double[9];
        boneWorldPivot(bone, pj);
        if (endBone >= 0) boneWorldPivot(endBone, ej);
        else { double[] t = model.bones.get(bone).tip; Mat.xform(world, bone * 16, t[0], t[1], t[2], ej); }
        double ax = ej[0] - pj[0], ay = ej[1] - pj[1], az = ej[2] - pj[2];
        double al = Math.sqrt(ax * ax + ay * ay + az * az);
        double bl = Math.sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]);
        if (al < 1e-6 || bl < 1e-9) return;
        ax /= al; ay /= al; az /= al;
        double bx = dir[0] / bl, by = dir[1] / bl, bz = dir[2] / bl;
        double cx = ay * bz - az * by, cy = az * bx - ax * bz, cz = ax * by - ay * bx;
        double cl = Math.sqrt(cx * cx + cy * cy + cz * cz);
        double ang = Math.atan2(cl, ax * bx + ay * by + az * bz);
        if (cl < 1e-9) {
            if (ang < 1) return;
            double[] pr = Math.abs(ax) < 0.9 ? new double[]{1, 0, 0} : new double[]{0, 0, 1};
            cx = ay * pr[2] - az * pr[1]; cy = az * pr[0] - ax * pr[2]; cz = ax * pr[1] - ay * pr[0];
            cl = Math.sqrt(cx * cx + cy * cy + cz * cz);
        }
        Mat.axisAngle(cx / cl, cy / cl, cz / cl, ang, R);
        rotateWorld(bone, R);
    }

    /** Putar bone mengelilingi sumbu (dunia) agar vektor 'from' sejajar 'to' (diproyeksi ke bidang tegak lurus sumbu). */
    private void twistAbout(int bone, double[] axis, double[] from, double[] to) {
        if (bone < 0) return;
        double al = Math.sqrt(axis[0] * axis[0] + axis[1] * axis[1] + axis[2] * axis[2]);
        if (al < 1e-9) return;
        double[] a = {axis[0] / al, axis[1] / al, axis[2] / al};
        double[] f = new double[3], t = new double[3];
        double df = from[0] * a[0] + from[1] * a[1] + from[2] * a[2], dt = to[0] * a[0] + to[1] * a[1] + to[2] * a[2];
        for (int k = 0; k < 3; k++) { f[k] = from[k] - a[k] * df; t[k] = to[k] - a[k] * dt; }
        double fl = Math.sqrt(f[0] * f[0] + f[1] * f[1] + f[2] * f[2]), tl = Math.sqrt(t[0] * t[0] + t[1] * t[1] + t[2] * t[2]);
        if (fl < 1e-6 || tl < 1e-6) return;
        double cx = f[1] * t[2] - f[2] * t[1], cy = f[2] * t[0] - f[0] * t[2], cz = f[0] * t[1] - f[1] * t[0];
        double ang = Math.atan2(a[0] * cx + a[1] * cy + a[2] * cz, f[0] * t[0] + f[1] * t[1] + f[2] * t[2]);
        double lim = Math.toRadians(75);
        ang = Math.max(-lim, Math.min(lim, ang));
        double[] R = new double[9];
        Mat.axisAngle(a[0], a[1], a[2], ang, R);
        rotateWorld(bone, R);
    }

    private static double[] sub(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    private static double[] mid(double[] a, double[] b) { return new double[]{(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2}; }

    private void resetBoneRot(int i) {
        if (i < 0) return;
        Model.Bone b = model.bones.get(i);
        rot[i * 3] = b.rot[0]; rot[i * 3 + 1] = b.rot[1]; rot[i * 3 + 2] = b.rot[2];
    }

    /**
     * Terapkan pose 3D. P[17] = posisi sendi di ruang tampilan (urutan COCO: 0 hidung,1 mata kiri,2 mata kanan,3 telinga kiri,4 telinga kanan,
     * 5/6 bahu kiri/kanan,7/8 siku,9/10 pergelangan,11/12 pinggul,13/14 lutut,15/16 mata kaki). conf[17] skor 0..1.
     */
    public synchronized int applyPose3D(double[][] P, float[] conf, double minC) { return applyPose3D(P, conf, minC, null); }

    private static double[] dispRot(double[] m) {
        // MMD -> ruang tampilan: konjugasi dengan cermin sumbu X
        double[] r = m.clone();
        r[1] = -r[1]; r[2] = -r[2]; r[3] = -r[3]; r[6] = -r[6];
        return r;
    }

    private void orient(int b, double[] Rd, double[] Rrest) {
        if (b < 0 || Rd == null) return;
        double[] Rt = new double[9], Rc = new double[9], RcT = new double[9], D = new double[9];
        Mat.mul3(Rd, Rrest, Rt);
        Mat.rot3(world, b * 16, Rc);
        Mat.transpose3(Rc, RcT);
        Mat.mul3(Rt, RcT, D);
        rotateWorld(b, D);
    }

    /**
     * Sama seperti applyPose3D, tetapi bila ori != null orientasi dunia pinggul/dada/kepala diambil langsung
     * (ori[0] pinggul, ori[1] UpBody, ori[2] kepala, ori[3] UpperBody; matriks 3x3 ruang tampilan relatif pose istirahat).
     */
    public synchronized int applyPose3D(double[][] P, float[] conf, double minC, double[][] ori) {
        if (model == null) return 0;
        int n = 0;
        String[] side = {"Left", "Right"};
        int dBody = findBone("DownBody", "Hips", "Pelvis"), uBody = findBone("UpBody", "Spine", "Chest"), head = findBone("Head");
        int[][] sh = {{5, 7, 9}, {6, 8, 10}}, hp = {{11, 13, 15}, {12, 14, 16}};
        String[][] armNames = {{"Arm", "UpperArm"}, {"ForeArm", "LowerArm"}, {"Hand", "Wrist"}};
        String[][] legNames = {{"Leg", "UpperLeg", "Thigh"}, {"LowerLeg", "Shin", "Calf"}, {"Foot", "Ankle"}};
        int[][][] chain = new int[2][2][3];
        ArrayList<Integer> touched = new ArrayList<>();
        for (int s = 0; s < 2; s++) for (int g = 0; g < 2; g++) {
            String[][] nm = g == 0 ? armNames : legNames;
            for (int k = 0; k < 3; k++) {
                String[] cand = new String[nm[k].length * 2];
                for (int c = 0; c < nm[k].length; c++) { cand[c * 2] = side[s] + nm[k][c]; cand[c * 2 + 1] = nm[k][c] + side[s]; }
                chain[s][g][k] = findBone(cand);
                if (chain[s][g][k] >= 0) touched.add(chain[s][g][k]);
            }
        }
        int upper = ori == null ? -1 : findBone("UpperBody", "Chest");
        if (upper == uBody) upper = -1;
        if (dBody >= 0) touched.add(dBody);
        if (uBody >= 0) touched.add(uBody);
        if (upper >= 0) touched.add(upper);
        if (head >= 0) touched.add(head);
        double[][] rest = null;
        if (ori != null) {
            double[] saveRot = rot.clone();
            for (int i = 0; i < model.bones.size(); i++) { Model.Bone mb = model.bones.get(i); rot[i * 3] = mb.rot[0]; rot[i * 3 + 1] = mb.rot[1]; rot[i * 3 + 2] = mb.rot[2]; }
            computeWorld();
            int[] ids = {dBody, uBody, head, upper};
            rest = new double[4][9];
            for (int k = 0; k < 4; k++) if (ids[k] >= 0) Mat.rot3(world, ids[k] * 16, rest[k]);
            System.arraycopy(saveRot, 0, rot, 0, saveRot.length);
        }
        for (int b : touched) resetBoneRot(b);
        computeWorld();
        if (ori != null) {
            orient(dBody, ori[0], rest[0]); computeWorld();
            orient(uBody, ori[1], rest[1]); computeWorld();
            if (upper >= 0) { orient(upper, ori[3], rest[3]); computeWorld(); }
            orient(head, ori[2], rest[2]); computeWorld();
            n += 3;
        }
        double[] up = {0, 1, 0};
        boolean hipsOk = conf[11] >= minC && conf[12] >= minC, shOk = conf[5] >= minC && conf[6] >= minC;
        // pinggul: putar mengikuti garis pinggul
        if (ori == null && dBody >= 0 && hipsOk) {
            int lL = chain[0][1][0], rL = chain[1][1][0];
            if (lL >= 0 && rL >= 0) {
                double[] a = new double[3], b = new double[3];
                boneWorldPivot(lL, a); boneWorldPivot(rL, b);
                twistAbout(dBody, up, sub(a, b), sub(P[11], P[12]));
                n++;
            }
        }
        // tulang belakang: condong + puntir bahu
        if (ori == null && uBody >= 0 && hipsOk && shOk) {
            double[] dir = sub(mid(P[5], P[6]), mid(P[11], P[12]));
            int end = findBone("UpperBody", "Chest", "Neck");
            if (end < 0 && !model.bones.get(uBody).children.isEmpty()) end = model.bones.get(uBody).children.get(0);
            aimDir(uBody, end, dir);
            int lA = chain[0][0][0], rA = chain[1][0][0];
            if (lA >= 0 && rA >= 0) {
                double[] a = new double[3], b = new double[3];
                boneWorldPivot(lA, a); boneWorldPivot(rA, b);
                twistAbout(uBody, dir, sub(a, b), sub(P[5], P[6]));
            }
            n++;
        }
        // kepala
        if (ori == null && head >= 0 && conf[3] >= minC && conf[4] >= minC && shOk) {
            double[] em = mid(P[3], P[4]);
            aimDir(head, -1, sub(em, mid(P[5], P[6])));
            double[] R = new double[9];
            Mat.rot3(world, head * 16, R);
            double[] headUp = {R[1], R[4], R[7]}, facing = {-R[2], -R[5], -R[8]};
            if (conf[0] >= minC) twistAbout(head, headUp, facing, sub(P[0], em));
            n++;
        }
        // lengan & kaki
        for (int s = 0; s < 2; s++) {
            for (int g = 0; g < 2; g++) {
                int[] ids = g == 0 ? sh[s] : hp[s];
                for (int k = 0; k < 2; k++) {
                    int bi = chain[s][g][k];
                    if (bi < 0 || conf[ids[k]] < minC || conf[ids[k + 1]] < minC) continue;
                    aimDir(bi, chain[s][g][k + 1], sub(P[ids[k + 1]], P[ids[k]]));
                    n++;
                }
            }
        }
        for (int b : touched) setChannel(b, 0, new double[]{rot[b * 3], rot[b * 3 + 1], rot[b * 3 + 2]});
        computeWorld();
        return n;
    }

    // -------- retarget penuh 1:1 (emot Roblox): orientasi dunia SETIAP tulang, termasuk puntiran, tangan & kaki --------
    private double[] retPrev;
    private int[] retBones = new int[0];
    private final HashMap<Integer, double[]> retBase = new HashMap<>();

    /** Panggil sebelum mengonversi satu gerakan (mengosongkan referensi frame sebelumnya). */
    public synchronized void retargetReset() { retPrev = null; retBase.clear(); }

    private static final class RbEnt {
        String rn; int bone = -1, end = -1; boolean align; RbEnt from; double[] A;
        RbEnt(String rn, int bone, int end, boolean align, RbEnt from) { this.rn = rn; this.bone = bone; this.end = end; this.align = align; this.from = from; }
    }

    private int findSide(String side, String[] names) {
        String[] cand = new String[names.length * 2];
        for (int c = 0; c < names.length; c++) { cand[c * 2] = side + names[c]; cand[c * 2 + 1] = names[c] + side; }
        return findBone(cand);
    }

    private ArrayList<RbEnt> rbEntries() {
        ArrayList<RbEnt> L = new ArrayList<>();
        int dBody = findBone("DownBody", "Hips", "Hip", "Pelvis", "LowerBody", "LowerTorso");
        int uBody = findBone("UpBody", "Spine", "Chest", "UpperTorso", "Torso");
        int upper = findBone("UpperBody", "Chest");
        if (upper == uBody) upper = -1;
        int head = findBone("Head");
        if (dBody >= 0) L.add(new RbEnt("LowerTorso", dBody, -1, false, null));
        if (uBody >= 0) L.add(new RbEnt("UpperTorso", uBody, -1, false, null));
        if (upper >= 0) L.add(new RbEnt("UpperTorso", upper, -1, false, null));
        if (head >= 0) L.add(new RbEnt("Head", head, -1, false, null));
        String[] side = {"Left", "Right"};
        String[] A1 = {"Arm", "UpperArm"}, A2 = {"ForeArm", "LowerArm", "Elbow"}, A3 = {"Hand", "Wrist"};
        String[] G1 = {"Leg", "UpperLeg", "Thigh"}, G2 = {"LowerLeg", "Shin", "Calf", "Knee"}, G3 = {"Foot", "Ankle"};
        for (int s = 0; s < 2; s++) {
            for (int g = 0; g < 2; g++) {
                String[] n1 = g == 0 ? A1 : G1, n2 = g == 0 ? A2 : G2, n3 = g == 0 ? A3 : G3;
                String pre = side[s];
                int b1 = findSide(pre, n1), b2 = findSide(pre, n2), b3 = findSide(pre, n3);
                String r1 = pre + (g == 0 ? "UpperArm" : "UpperLeg"), r2 = pre + (g == 0 ? "LowerArm" : "LowerLeg"), r3 = pre + (g == 0 ? "Hand" : "Foot");
                RbEnt e1 = b1 >= 0 ? new RbEnt(r1, b1, b2, true, null) : null;
                RbEnt e2 = b2 >= 0 ? new RbEnt(r2, b2, b3, true, null) : null;
                RbEnt e3 = b3 >= 0 ? new RbEnt(r3, b3, -1, false, e2 != null ? e2 : e1) : null;
                if (e1 != null) L.add(e1);
                if (e2 != null) L.add(e2);
                if (e3 != null) L.add(e3);
            }
        }
        return L;
    }

    private void retargetPrepare(ArrayList<RbEnt> L) {
        double[] saveRot = rot.clone();
        for (int i = 0; i < model.bones.size(); i++) { Model.Bone mb = model.bones.get(i); rot[i * 3] = mb.rot[0]; rot[i * 3 + 1] = mb.rot[1]; rot[i * 3 + 2] = mb.rot[2]; }
        computeWorld();
        double[] pj = new double[3], ej = new double[3];
        for (RbEnt e : L) {
            double[] Rm0 = new double[9];
            Mat.rot3(world, e.bone * 16, Rm0);
            double[] A = {1, 0, 0, 0, 1, 0, 0, 0, 1};
            if (e.align) {
                boneWorldPivot(e.bone, pj);
                if (e.end >= 0) boneWorldPivot(e.end, ej);
                else { double[] t = model.bones.get(e.bone).tip; Mat.xform(world, e.bone * 16, t[0], t[1], t[2], ej); }
                double dx = ej[0] - pj[0], dy = ej[1] - pj[1], dz = ej[2] - pj[2];
                double dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (dl > 1e-6) {
                    dx /= dl; dy /= dl; dz /= dl;
                    // putaran minimal dari arah istirahat tulang model ke "lurus ke bawah" (pose istirahat Roblox)
                    double cx = dy * 0 - dz * -1, cy = dz * 0 - dx * 0, cz = dx * -1 - dy * 0; // d x (0,-1,0)
                    double cl = Math.sqrt(cx * cx + cy * cy + cz * cz);
                    double ang = Math.atan2(cl, -dy);
                    if (cl > 1e-6 && ang < Math.toRadians(100)) Mat.axisAngle(cx / cl, cy / cl, cz / cl, ang, A);
                }
            } else if (e.from != null && e.from.A != null) {
                A = e.from.A;
            }
            e.A = A;
            double[] base = new double[9];
            Mat.mul3(A, Rm0, base);
            retBase.put(e.bone, base);
        }
        retBones = new int[L.size()];
        for (int q = 0; q < L.size(); q++) retBones[q] = L.get(q).bone;
        System.arraycopy(saveRot, 0, rot, 0, saveRot.length);
        computeWorld();
    }

    private void orientAbs(int j, double[] Rt) {
        Model.Bone mb = model.bones.get(j);
        double[] P = new double[9], Pt = new double[9], M = new double[9], eu = new double[3];
        if (mb.parent >= 0) Mat.rot3(world, mb.parent * 16, P); else { P[0] = P[4] = P[8] = 1; }
        Mat.transpose3(P, Pt);
        Mat.mul3(Pt, Rt, M);
        Mat.toEulerZYX(M, eu);
        double e0 = Math.toDegrees(eu[0]), e1 = Math.toDegrees(eu[1]), e2 = Math.toDegrees(eu[2]);
        double[] ref = {retPrev[j * 3], retPrev[j * 3 + 1], retPrev[j * 3 + 2]};
        double[] c1 = {nearest(e0 * sgnX(), ref[0]), nearest(e1 * sgnY(), ref[1]), nearest(e2 * sgnZ(), ref[2])};
        // representasi Euler kembar (ax+180, 180-ay, az+180): pilih yang paling dekat frame sebelumnya (cegah putaran liar saat interpolasi)
        double[] c2 = {nearest((e0 + 180) * sgnX(), ref[0]), nearest((180 - e1) * sgnY(), ref[1]), nearest((e2 + 180) * sgnZ(), ref[2])};
        double d1 = Math.abs(c1[0] - ref[0]) + Math.abs(c1[1] - ref[1]) + Math.abs(c1[2] - ref[2]);
        double d2 = Math.abs(c2[0] - ref[0]) + Math.abs(c2[1] - ref[1]) + Math.abs(c2[2] - ref[2]);
        double[] c = d2 < d1 - 1e-6 ? c2 : c1;
        rot[j * 3] = c[0]; rot[j * 3 + 1] = c[1]; rot[j * 3 + 2] = c[2];
        retPrev[j * 3] = c[0]; retPrev[j * 3 + 1] = c[1]; retPrev[j * 3 + 2] = c[2];
        computeWorld();
    }

    public synchronized double[] retargetSnapshot() { return rot.clone(); }

    private double retErr(double[] a, double[] b, double[] m) {
        double worst = 0;
        double[] R1 = new double[9], R2 = new double[9];
        for (int j : retBones) {
            double ex = (a[j * 3] + b[j * 3]) / 2, ey = (a[j * 3 + 1] + b[j * 3 + 1]) / 2, ez = (a[j * 3 + 2] + b[j * 3 + 2]) / 2;
            Mat.eulerZYX(Math.toRadians(sgnX() * ex), Math.toRadians(sgnY() * ey), Math.toRadians(sgnZ() * ez), R1);
            Mat.eulerZYX(Math.toRadians(sgnX() * m[j * 3]), Math.toRadians(sgnY() * m[j * 3 + 1]), Math.toRadians(sgnZ() * m[j * 3 + 2]), R2);
            double tr = 0;
            for (int k = 0; k < 9; k++) tr += R1[k] * R2[k];
            worst = Math.max(worst, Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (tr - 1) / 2)))));
        }
        return worst;
    }

    private void removeRotKeysAt(double t) {
        if (edit == null) return;
        for (int b : retBones) {
            Anim.Track tr = edit.bones.get(model.bones.get(b).name);
            if (tr != null) tr.rot.remove(t, 1e-7);
        }
    }

    /**
     * Subdivisi adaptif antara dua frame (ta..tb, detik animasi; sumber dibaca di t0+waktu). Bila interpolasi Euler linear di titik tengah
     * menyimpang lebih dari tolDeg dari gerak asli, key tambahan disisipkan (rekursif). Mengembalikan snapshot ujung kanan yang sudah konsisten.
     * Harus dipakai dengan keyGrid = 0.
     */
    public synchronized double[] retargetRefine(MotionSource v, double t0, double ta, double[] snapA, double tb, double[] snapB, int depth, double tolDeg) {
        if (depth > 6 || tb - ta < 1.0 / 2000) { retPrev = snapB.clone(); return snapB; }
        double tm = (ta + tb) / 2;
        double[] tmp = new double[3];
        v.sample(t0 + tm, tmp);
        retPrev = snapA.clone();
        setTime(tm);
        applyRetarget(v.bones());
        double[] snapM = rot.clone();
        if (retErr(snapA, snapB, snapM) <= tolDeg) {
            removeRotKeysAt(tm);
            retPrev = snapB.clone();
            return snapB;
        }
        double[] m2 = retargetRefine(v, t0, ta, snapA, tm, snapM, depth + 1, tolDeg);
        retPrev = m2.clone();
        v.sample(t0 + tb, tmp);
        setTime(tb);
        applyRetarget(v.bones());
        double[] b2 = rot.clone();
        double[] r = retargetRefine(v, t0, tm, m2, tb, b2, depth + 1, tolDeg);
        return r;
    }

    /** R = rotasi dunia (relatif pose istirahat Roblox) per sendi: LowerTorso, UpperTorso, Head, {Left,Right}{UpperArm,LowerArm,Hand,UpperLeg,LowerLeg,Foot}. */
    public synchronized int applyRetarget(Map<String, double[]> R) {
        if (model == null || R == null || R.isEmpty()) return 0;
        ArrayList<RbEnt> L = rbEntries();
        if (retPrev == null) {
            retPrev = new double[model.bones.size() * 3];
            for (int i = 0; i < model.bones.size(); i++) { Model.Bone mb = model.bones.get(i); retPrev[i * 3] = mb.rot[0]; retPrev[i * 3 + 1] = mb.rot[1]; retPrev[i * 3 + 2] = mb.rot[2]; }
            retBase.clear();
        }
        if (retBase.isEmpty() || retPrev.length != model.bones.size() * 3) {
            if (retPrev.length != model.bones.size() * 3) retPrev = new double[model.bones.size() * 3];
            retargetPrepare(L);
        }
        ArrayList<Integer> touched = new ArrayList<>();
        for (RbEnt e : L) {
            double[] Rd = R.get(e.rn), base = retBase.get(e.bone);
            if (Rd == null || base == null) continue;
            double[] Rt = new double[9];
            Mat.mul3(Rd, base, Rt);
            orientAbs(e.bone, Rt);
            touched.add(e.bone);
        }
        for (int b : touched) setChannel(b, 0, new double[]{rot[b * 3], rot[b * 3 + 1], rot[b * 3 + 2]});
        computeWorld();
        return touched.size();
    }

    // -------- ekspor / simpan --------
    public synchronized void commitEdit(String display) {
        if (edit == null || proj == null) return;
        proj.commitExtra(edit, display);
    }

    public static final class AnimRef {
        public String file, name;
        @Override public String toString() { return file.replace("animations/", "").replace(".animation.json", "") + " : " + name; }
    }

    public List<AnimRef> listAnims() {
        ArrayList<AnimRef> r = new ArrayList<>();
        if (proj == null) return r;
        for (Project.AnimFile f : proj.animFiles.values()) {
            if (f.root == null) continue;
            Map<String, Object> am = Json.map(f.root.get("animations"));
            if (am == null) continue;
            for (String n : am.keySet()) {
                AnimRef a = new AnimRef();
                a.file = f.path; a.name = n;
                r.add(a);
            }
        }
        return r;
    }

    public Anim loadAnim(AnimRef r) {
        Project.AnimFile f = proj.animFiles.get(r.file);
        if (f == null || f.root == null) return null;
        Map<String, Object> m = Json.map(f.anims().get(r.name));
        return m == null ? null : Anim.fromMap(r.name, m);
    }
}
