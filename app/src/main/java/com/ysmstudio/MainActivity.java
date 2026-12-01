package com.ysmstudio;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {
    static final int RQ_OPEN_ZIP = 1, RQ_SAVE_ZIP = 2, RQ_OPEN_OBJ = 3, RQ_OPEN_IMG = 4, RQ_OPEN_VIDEO = 5, RQ_OPEN_TEX = 6,
            RQ_SAVE_ANIM = 7, RQ_SAVE_MODEL = 8, RQ_IMPORT_ZIP = 9, RQ_OPEN_VMD = 10, RQ_OPEN_ANIMJSON = 11, RQ_OPEN_RBX = 12,
            RQ_CHECK_EXTRA = 13, RQ_MERGE_EXTRA = 14, RQ_SAVE_MERGED = 15, RQ_OBJZIP = 16;
    String pendingMergedJson = "";

    final Studio st = new Studio();
    Renderer rd;
    GLSurfaceView gl;
    TimelineView timeline;
    TextView status, timeLabel, boneLabel;
    final Handler ui = new Handler(Looper.getMainLooper());
    float dp;
    boolean updating;
    boolean lowMem;

    // panel
    FrameLayout panelHost;
    final ArrayList<View> tabs = new ArrayList<>();
    final ArrayList<Button> tabBtns = new ArrayList<>();
    final IconView[] modeBtns = new IconView[5];
    IconView playBtn;
    Button ikBtn;
    boolean uiPlaying;

    // pose sliders
    SeekBar[] sbRot = new SeekBar[3], sbPos = new SeekBar[3], sbScl = new SeekBar[3];
    TextView[] tvRot = new TextView[3], tvPos = new TextView[3], tvScl = new TextView[3];

    // bone list
    ListView boneList;
    EditText boneFilter;
    ArrayAdapter<String> boneAdapter;
    final ArrayList<Integer> shownBones = new ArrayList<>();

    // ref
    Uri videoUri;
    MediaMetadataRetriever mmr;
    long videoDurMs = 0;
    boolean videoSync;
    double videoOffset = 0, videoRate = 1;
    volatile boolean frameBusy;
    volatile long framePending = -1;
    SeekBar sbVideo;
    TextView tvVideo;

    // pending ops
    ObjImport pendingObj;
    Project pendingImport;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        lowMem = am.isLowRamDevice() || am.getMemoryClass() <= 128;
        if (lowMem) renderScale = 0.75f;
        buildUi();
        // model kosong awal: bikin proyek kosong supaya renderer tidak null
        toast("Buka ZIP model YSM, atau impor OBJ lewat tab Model");
        setStatus("Belum ada model. Tap [Buka ZIP].");
        ui.postDelayed(tick, 100);
    }

    // ------------------------------------------------------------------ UI
    int px(int v) { return (int) (v * dp + 0.5f); }

    Drawable rounded(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(r));
        return g;
    }

    static final int C_BG = 0xFF0A0C10, C_SURF = 0xFF12151C, C_CARD = 0xFF1A1E28, C_STROKE = 0xFF262C3A, C_TEXT = 0xFFF1F4FA,
        C_SUB = 0xFF8C96AB, C_ACC = 0xFF7C9CFF, C_ACC2 = 0xFF3DDC97;

    Drawable ripple(int color) { return ripple(color, 12); }

    Drawable ripple(int color, int r) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rounded(color, r), null);
    }

    void sel(Button b, boolean on) {
        b.setBackground(ripple(on ? C_ACC : C_CARD, 16));
        b.setTextColor(on ? 0xFF0B0D12 : C_TEXT);
    }

    Button btn(String t, View.OnClickListener l) {
        Button x = new Button(this);
        x.setText(t);
        x.setTextSize(12);
        x.setAllCaps(false);
        x.setTypeface(Typeface.DEFAULT_BOLD);
        x.setTextColor(C_TEXT);
        x.setMinWidth(0); x.setMinimumWidth(0); x.setMinHeight(0); x.setMinimumHeight(0);
        x.setPadding(px(13), px(9), px(13), px(9));
        x.setBackground(ripple(C_CARD, 14));
        x.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(px(3), px(3), px(3), px(3));
        x.setLayoutParams(lp);
        x.setOnClickListener(l);
        return x;
    }

    Button accentBtn(String t, View.OnClickListener l) {
        Button x = btn(t, l);
        x.setBackground(ripple(C_ACC, 14));
        x.setTextColor(0xFF0B0D12);
        x.setTextSize(13);
        return x;
    }

    IconView icon(int type, int dpSize, View.OnClickListener l) {
        IconView v = new IconView(this, type).size(dpSize);
        v.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(px(3), px(3), px(3), px(3));
        v.setLayoutParams(lp);
        return v;
    }

    void tint(SeekBar sb) {
        if (Build.VERSION.SDK_INT >= 21) {
            sb.setProgressTintList(ColorStateList.valueOf(C_ACC));
            sb.setThumbTintList(ColorStateList.valueOf(C_TEXT));
            sb.setProgressBackgroundTintList(ColorStateList.valueOf(C_STROKE));
        }
    }

    TextView card(String title, String body) {
        TextView v = new TextView(this);
        v.setText(title + "\n" + body);
        v.setTextColor(C_SUB);
        v.setTextSize(12);
        v.setPadding(px(12), px(10), px(12), px(10));
        v.setBackground(rounded(C_CARD, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(px(4), px(4), px(4), px(4));
        v.setLayoutParams(lp);
        return v;
    }

    TextView label(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(C_SUB);
        v.setTextSize(12);
        v.setPadding(px(4), px(4), px(4), px(2));
        return v;
    }

    HorizontalScrollView hrow(View... vs) {
        HorizontalScrollView sv = new HorizontalScrollView(this);
        sv.setHorizontalScrollBarEnabled(false);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        for (View v : vs) l.addView(v);
        sv.addView(l);
        return sv;
    }

    LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(6), px(4), px(6), px(4));
        return l;
    }

    LinearLayout wrapRow(View... vs) {
        // baris yang membungkus (pakai beberapa HorizontalScroll)
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        for (View v : vs) l.addView(v);
        return l;
    }

    LinearLayout root, boxA, boxB;

    void buildUi() {
        getWindow().setStatusBarColor(C_BG);
        if (Build.VERSION.SDK_INT >= 21) getWindow().setNavigationBarColor(C_BG);
        root = new LinearLayout(this);
        root.setBackgroundColor(C_BG);
        boxA = new LinearLayout(this);
        boxA.setOrientation(LinearLayout.VERTICAL);
        boxB = new LinearLayout(this);
        boxB.setOrientation(LinearLayout.VERTICAL);
        boxB.setBackgroundColor(C_SURF);

        // bar atas
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(px(6), px(2), px(6), px(2));
        TextView logo = new TextView(this);
        logo.setText("YSM Studio");
        logo.setTextColor(C_TEXT);
        logo.setTypeface(Typeface.DEFAULT_BOLD);
        logo.setTextSize(15);
        logo.setPadding(px(6), 0, px(10), 0);
        top.addView(logo);
        top.addView(accentBtn("Buka ZIP", v -> pickFile(RQ_OPEN_ZIP, "*/*")));
        top.addView(btn("Simpan ZIP", v -> saveZip()));
        top.addView(btn("Ekspor JSON", v -> exportMenu()));
        status = new TextView(this);
        status.setTextColor(C_SUB);
        status.setTextSize(11);
        status.setSingleLine(true);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setPadding(px(8), 0, px(8), 0);
        status.setMaxWidth(px(260));
        top.addView(status);
        HorizontalScrollView topScroll = hrow(top);
        topScroll.setBackgroundColor(C_BG);
        boxA.addView(topScroll);

        // viewport
        FrameLayout vp = new FrameLayout(this);
        gl = new GLSurfaceView(this);
        gl.setEGLContextClientVersion(2);
        gl.setEGLConfigChooser(8, 8, 8, 0, 16, 0);
        gl.setPreserveEGLContextOnPause(true);
        rd = new Renderer(st);
        rd.view = gl;
        rd.density = dp;
        rd.texSource = this::decodeTexture;
        rd.pickCb = bone -> ui.post(() -> onPicked(bone));
        gl.setRenderer(rd);
        gl.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        gl.setOnTouchListener(this::onViewportTouch);
        gl.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> {
            int w = r - l, h = b - t;
            if (w != rd.viewW || h != rd.viewH) { rd.viewW = w; rd.viewH = h; applyRenderScale(); }
        });
        vp.addView(gl, new FrameLayout.LayoutParams(-1, -1));
        boneLabel = new TextView(this);
        boneLabel.setTextColor(0xFFFFE08A);
        boneLabel.setTextSize(11);
        boneLabel.setShadowLayer(5, 0, 0, Color.BLACK);
        boneLabel.setPadding(px(8), px(8), px(8), px(6));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        blp.leftMargin = px(56); blp.rightMargin = px(54);
        vp.addView(boneLabel, blp);

        // rail alat (kiri)
        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setPadding(px(4), px(4), px(4), px(4));
        rail.setBackground(rounded(0x99090B10, 18));
        int[] modeOf = {Studio.M_MOVE, Studio.M_ROT, Studio.M_SCALE, Studio.M_PULL, Studio.M_PIVOT};
        int[] icoOf = {IconView.MOVE, IconView.ROTATE, IconView.SCALE, IconView.PULL, IconView.PIVOT};
        for (int i = 0; i < 5; i++) {
            final int m = modeOf[i];
            IconView iv = icon(icoOf[i], 36, v -> setMode(m));
            modeBtns[m] = iv;
            rail.addView(iv);
        }
        ikBtn = btn("R2", v -> { st.ikChain = st.ikChain % 4 + 1; ikBtn.setText("R" + st.ikChain); toast("Tarik: rantai " + st.ikChain + " tulang"); });
        ikBtn.setPadding(px(4), px(8), px(4), px(8));
        ikBtn.setBackground(ripple(0xCC141821, 12));
        rail.addView(ikBtn, new LinearLayout.LayoutParams(px(36), -2));
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL);
        rlp.leftMargin = px(8);
        vp.addView(rail, rlp);

        // kontrol kanan atas
        LinearLayout rt = new LinearLayout(this);
        rt.setOrientation(LinearLayout.VERTICAL);
        rt.addView(icon(IconView.UNDO, 34, v -> { if (st.undo()) afterEdit(); else toast("Tidak ada yang bisa di-undo"); }));
        rt.addView(icon(IconView.REDO, 34, v -> { if (st.redo()) afterEdit(); else toast("Tidak ada yang bisa di-redo"); }));
        rt.addView(icon(IconView.PLUS, 34, v -> zoomBy(0.8)));
        rt.addView(icon(IconView.MINUS, 34, v -> zoomBy(1.25)));
        rt.addView(icon(IconView.FIT, 34, v -> resetCamera()));
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        tlp.topMargin = px(8); tlp.rightMargin = px(6);
        vp.addView(rt, tlp);
        boxA.addView(vp, new LinearLayout.LayoutParams(-1, 0, 1.0f));

        // timeline
        playBtn = icon(IconView.PLAY, 42, v -> togglePlay());
        LinearLayout tl = new LinearLayout(this);
        tl.setGravity(Gravity.CENTER_VERTICAL);
        tl.addView(icon(IconView.PREV, 38, v -> jumpKey(-1)));
        tl.addView(playBtn);
        tl.addView(icon(IconView.NEXT, 38, v -> jumpKey(1)));
        tl.addView(icon(IconView.KEY, 38, v -> { if (st.sel >= 0) { st.pushUndo(); st.keyBone(st.sel, false); afterEdit(); } else toast("Pilih tulang dulu"); }));
        timeLabel = label("-");
        timeLabel.setPadding(px(10), 0, px(10), 0);
        timeLabel.setSingleLine(true);
        tl.addView(timeLabel);
        boxB.addView(hrow(tl));
        timeline = new TimelineView(this, st);
        timeline.scrub = t -> { synchronized (st) { st.playing = false; } setPlayingUi(false); st.setTime(t); afterTime(); };
        boxB.addView(timeline, new LinearLayout.LayoutParams(-1, px(40)));

        // tab
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setPadding(px(4), px(4), px(4), px(2));
        String[] tn = {"Impor", "Pose", "Tulang", "Animasi", "Referensi", "Model", "Setelan", "ZIP OBJ"};
        for (int i = 0; i < tn.length; i++) {
            final int k = i;
            Button t = btn(tn[i], v -> showTab(k));
            tabBtns.add(t);
            tabRow.addView(t);
        }
        boxB.addView(hrow(tabRow));
        panelHost = new FrameLayout(this);
        tabs.add(buildImportTab());
        slideUndo = true;
        tabs.add(buildPoseTab());
        slideUndo = false;
        tabs.add(buildBoneTab());
        tabs.add(buildAnimTab());
        tabs.add(buildRefTab());
        tabs.add(buildModelTab());
        tabs.add(buildSettingsTab());
        tabs.add(buildObjZipTab());
        for (View v : tabs) panelHost.addView(v, new FrameLayout.LayoutParams(-1, -1));
        boxB.addView(panelHost);
        root.addView(boxA);
        root.addView(boxB);
        applyOrientation();
        showTab(0);
        setMode(Studio.M_ROT);
        setContentView(root);
    }

    boolean slideUndo;
    float renderScale = 1f;

    boolean tabsShown;
    boolean panelOpen = true;
    int curTab = 0;

    void applyOrientation() {
        boolean land = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int sh = getResources().getDisplayMetrics().heightPixels;
        root.setOrientation(land ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        boxA.setLayoutParams(land ? new LinearLayout.LayoutParams(0, -1, 1f) : new LinearLayout.LayoutParams(-1, 0, 1f));
        if (land) boxB.setLayoutParams(new LinearLayout.LayoutParams(px(340), -1));
        else boxB.setLayoutParams(new LinearLayout.LayoutParams(-1, panelOpen ? (int) (sh * 0.42f) : -2));
        panelHost.setVisibility(panelOpen ? View.VISIBLE : View.GONE);
        panelHost.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1f));
        root.requestLayout();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        applyOrientation();
    }

    void applyRenderScale() {
        if (rd.viewW < 2 || rd.viewH < 2) return;
        if (renderScale >= 0.99f) gl.getHolder().setSizeFromLayout();
        else gl.getHolder().setFixedSize(Math.max(64, (int) (rd.viewW * renderScale)), Math.max(64, (int) (rd.viewH * renderScale)));
        gl.requestRender();
    }

    void showTab(int k) {
        if (k == curTab && tabsShown) panelOpen = !panelOpen; else panelOpen = true;
        tabsShown = true;
        curTab = k;
        applyOrientation();
        for (int i = 0; i < tabs.size(); i++) {
            tabs.get(i).setVisibility(i == k ? View.VISIBLE : View.GONE);
            sel(tabBtns.get(i), i == k);
        }
    }

    ScrollView scroll(View inner) {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(C_SURF);
        sv.addView(inner);
        return sv;
    }

    // ---- sliders
    interface SbCb { void on(double value); }

    SeekBar addSlider(LinearLayout parent, String name, final double min, final double max, final double step, final TextView[] tvOut, final int idx, final SbCb cb) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = label(name);
        n.setMinWidth(px(52));
        row.addView(n);
        final boolean undoFlag = slideUndo;
        SeekBar sb = new SeekBar(this);
        tint(sb);
        sb.setMax((int) Math.round((max - min) / step));
        row.addView(sb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final TextView tv = label("0");
        tv.setMinWidth(px(50));
        tv.setGravity(Gravity.END);
        row.addView(tv);
        if (tvOut != null) tvOut[idx] = tv;
        sb.setTag(new double[]{min, step});
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                double v = min + p * step;
                tv.setText(fmt(v));
                if (fromUser && !updating) cb.on(v);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { if (undoFlag) st.pushUndo(); }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        parent.addView(row);
        return sb;
    }

    static String fmt(double v) { return String.format(java.util.Locale.US, "%.2f", v); }

    void setSb(SeekBar sb, TextView tv, double v) {
        double[] mm = (double[]) sb.getTag();
        int p = (int) Math.round((v - mm[0]) / mm[1]);
        p = Math.max(0, Math.min(sb.getMax(), p));
        sb.setProgress(p);
        tv.setText(fmt(v));
    }

    View buildPoseTab() {
        LinearLayout l = vbox();
        l.addView(hrow(btn("Key semua", v -> { st.pushUndo(); st.keyAll(); afterEdit(); }),
            btn("Hapus key", v -> { st.pushUndo(); st.deleteKey(st.sel); afterEdit(); }),
            btn("Salin", v -> { st.copyPose(); toast("Pose disalin"); }),
            btn("Tempel", v -> { st.pushUndo(); st.pastePose(); afterEdit(); }),
            btn("Mirror", v -> { st.pushUndo(); st.mirrorPose(); afterEdit(); }),
            btn("Reset pose", v -> { st.pushUndo(); st.resetPoseAtTime(); afterEdit(); })));
        l.addView(label("Rotasi (derajat) · Posisi (px) · Skala — otomatis jadi keyframe di waktu sekarang"));
        String[] ax = {"X", "Y", "Z"};
        for (int i = 0; i < 3; i++) {
            final int a = i;
            sbRot[i] = addSlider(l, "Rot " + ax[i], -180, 180, 0.5, tvRot, i, v -> editVec(0, a, v));
        }
        for (int i = 0; i < 3; i++) {
            final int a = i;
            sbPos[i] = addSlider(l, "Pos " + ax[i], -60, 60, 0.25, tvPos, i, v -> editVec(1, a, v));
        }
        for (int i = 0; i < 3; i++) {
            final int a = i;
            sbScl[i] = addSlider(l, "Skala " + ax[i], 0, 4, 0.01, tvScl, i, v -> editVec(2, a, v));
        }
        l.addView(hrow(btn("Reset tulang ini", v -> { st.resetBone(st.sel); afterEdit(); }),
            btn("Skala seragam 1", v -> { if (st.sel >= 0) { st.setChannel(st.sel, 2, new double[]{1, 1, 1}); afterEdit(); } })));
        return scroll(l);
    }

    void editVec(int ch, int axis, double v) {
        if (st.sel < 0) return;
        synchronized (st) {
            double[] cur = st.get(st.sel, ch);
            cur[axis] = v;
            st.setChannel(st.sel, ch, cur);
        }
        gl.requestRender();
        timeline.invalidate();
    }

    void refreshSliders() {
        updating = true;
        try {
            boolean has = st.model != null && st.sel >= 0 && st.sel < st.model.bones.size();
            for (int a = 0; a < 3; a++) {
                double r = has ? st.get(st.sel, 0)[a] : 0, p = has ? st.get(st.sel, 1)[a] : 0, s = has ? st.get(st.sel, 2)[a] : 1;
                setSb(sbRot[a], tvRot[a], r); setSb(sbPos[a], tvPos[a], p); setSb(sbScl[a], tvScl[a], s);
            }
            boneLabel.setText((has ? "Tulang: " + st.model.bones.get(st.sel).name : "Tap model untuk memilih tulang") + "\n" + modeHint);
        } finally { updating = false; }
    }

    // ---- bone tab
    View buildBoneTab() {
        LinearLayout l = vbox();
        l.setBackgroundColor(C_SURF);
        boneFilter = new EditText(this);
        boneFilter.setHint("cari tulang…");
        boneFilter.setTextColor(0xFFFFFFFF);
        boneFilter.setHintTextColor(0xFF6B7385);
        boneFilter.setTextSize(13);
        boneFilter.setSingleLine(true);
        boneFilter.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { rebuildBoneList(); }
            public void afterTextChanged(android.text.Editable e) { }
        });
        l.addView(boneFilter);
        l.addView(hrow(btn("Sembunyi/tampil", v -> { if (ok() && st.sel >= 0) { Model.Bone b = st.model.bones.get(st.sel); b.visible = !b.visible; rebuildBoneList(); gl.requestRender(); } }),
            btn("Solo (+anak)", v -> soloSel()),
            btn("Tampil semua", v -> { if (ok()) { for (Model.Bone b : st.model.bones) b.visible = true; rebuildBoneList(); gl.requestRender(); } }),
            btn("Sembunyi non-geometri", v -> { if (ok()) { rebuildBoneList(); toast("Hanya bone berbentuk yang digambar; rangka tetap tampil"); } })));
        boneList = new ListView(this);
        boneAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, new ArrayList<String>()) {
            @Override public View getView(int pos, View cv, ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, cv, parent);
                t.setTextColor(pos < shownBones.size() && shownBones.get(pos) == st.sel ? 0xFFFFD866 : 0xFFE8ECF4);
                t.setTextSize(12);
                t.setPadding(px(6), px(5), px(6), px(5));
                t.setMinHeight(0);
                return t;
            }
        };
        boneList.setAdapter(boneAdapter);
        boneList.setOnItemClickListener((p, v, pos, id) -> { if (pos < shownBones.size()) selectBone(shownBones.get(pos)); });
        l.addView(boneList, new LinearLayout.LayoutParams(-1, 0, 1));
        return l;
    }

    boolean ok() { return st.model != null; }

    void soloSel() {
        if (!ok() || st.sel < 0) return;
        boolean[] keep = new boolean[st.model.bones.size()];
        markSub(st.sel, keep);
        for (int i = 0; i < keep.length; i++) st.model.bones.get(i).visible = keep[i];
        rebuildBoneList();
        gl.requestRender();
    }

    void markSub(int i, boolean[] k) {
        k[i] = true;
        for (int c : st.model.bones.get(i).children) markSub(c, k);
    }

    int depth(int i) {
        int d = 0;
        while (st.model.bones.get(i).parent >= 0 && d < 40) { i = st.model.bones.get(i).parent; d++; }
        return d;
    }

    void rebuildBoneList() {
        if (boneAdapter == null) return;
        boneAdapter.clear();
        shownBones.clear();
        if (st.model == null) { boneAdapter.notifyDataSetChanged(); return; }
        String f = boneFilter.getText().toString().trim().toLowerCase();
        int cnt = 0;
        for (int k = 0; k < st.model.order.length && cnt < 1500; k++) {
            int i = st.model.order[k];
            Model.Bone b = st.model.bones.get(i);
            if (!f.isEmpty() && !b.name.toLowerCase().contains(f)) continue;
            StringBuilder sb = new StringBuilder();
            int d = f.isEmpty() ? Math.min(depth(i), 8) : 0;
            for (int j = 0; j < d; j++) sb.append("  ");
            sb.append(b.visible ? "[v] " : "[ ] ").append(b.name);
            if (b.hasGeo) sb.append("  *");
            boneAdapter.add(sb.toString());
            shownBones.add(i);
            cnt++;
        }
        boneAdapter.notifyDataSetChanged();
    }

    void selectBone(int i) {
        synchronized (st) { st.sel = i; }
        refreshSliders();
        rebuildBoneList();
        timeline.invalidate();
        gl.requestRender();
    }

    void onPicked(int bone) {
        if (bone >= 0) selectBone(bone);
        else toast("Tidak kena model — pilih lewat tab Tulang");
    }

    // ---- animasi tab
    View buildAnimTab() {
        LinearLayout l = vbox();
        l.addView(label("Animasi dasar (pose acuan) & animasi yang diedit"));
        l.addView(hrow(btn("Pilih animasi dasar", v -> chooseBase()),
            btn("Dasar ikut waktu", v -> { st.baseFollowTime = !st.baseFollowTime; st.computePose(); gl.requestRender(); toast("Dasar ikut waktu: " + st.baseFollowTime); }),
            btn("Tanpa dasar", v -> { st.setBase(null, "-"); gl.requestRender(); })));
        l.addView(hrow(btn("Animasi baru", v -> newAnimDialog()),
            btn("Edit / duplikat…", v -> chooseEdit()),
            btn("Simpan ke paket", v -> commitDialog()),
            btn("Hapus dari paket", v -> removeExtraDialog())));
        l.addView(hrow(btn("Durasi", v -> promptNum("Durasi (detik)", st.edit == null ? 1 : st.edit.length, x -> { if (st.edit != null) { st.edit.retime(Math.max(0.1, x)); afterEdit(); } })),
            btn("Loop: ganti", v -> cycleLoop()),
            btn("Kecepatan", v -> promptNum("Kecepatan putar (1=normal)", st.speed, x -> st.speed = Math.max(0.05, x))),
            btn("Loop mulus", v -> { if (st.edit != null) { st.edit.makeLoopClosed(); afterEdit(); toast("Frame awal disalin ke akhir, loop aktif"); } }),
            btn("Ping-pong", v -> { if (st.edit != null) { st.edit.pingPong(); afterEdit(); } }),
            btn("Balik", v -> { if (st.edit != null) { st.edit.reverse(); st.computePose(); afterEdit(); } })));
        l.addView(hrow(btn("Gerakan sinus (goyang)", v -> sineDialog()),
            btn("Variabel Molang", v -> molangDialog()),
            btn("Hapus semua key di waktu ini", v -> { st.deleteAllKeysAtTime(); afterEdit(); })));
        l.addView(label("Alat animasi lanjutan (untuk animasi yang sedang diedit):"));
        l.addView(hrow(btn("Cermin kiri↔kanan", v -> animOp(() -> st.edit.mirror(), "Dicermin")),
            btn("Kuat/lemah gerakan", v -> promptNum("Faktor rotasi (1=asli, 1.3=lebih besar, 0.6=lebih halus)", 1.0, x -> animOp(() -> st.edit.amplify(x), "Faktor " + fmt(x)))),
            btn("Haluskan", v -> animOp(() -> st.edit.smooth(2), "Dihaluskan")),
            btn("Rapatkan 30fps", v -> animOp(() -> st.edit.rebake(30, null), "Di-bake 30 fps"))));
        l.addView(hrow(btn("Potong rentang", v -> trimDialog()),
            btn("Loop tanpa loncat (crossfade)", v -> promptNum("Panjang campur (detik)", 0.5, x -> animOp(() -> st.edit.crossfadeLoop(x), "Loop mulus"))),
            btn("Geser awal loop", v -> promptNum("Geser (detik, boleh negatif)", 0.5, x -> animOp(() -> st.edit.shiftLoop(30, x), "Digeser"))),
            btn("Reset gerak tulang terpilih", v -> animOp(() -> { if (st.sel >= 0) st.edit.removeBone(st.model.bones.get(st.sel).name); }, "Tulang direset"))));
        l.addView(hrow(btn("Periksa model", v -> checkModel())));
        return scroll(l);
    }

    void setAsGameAvatar() {
        if (st.proj == null) { toast("Muat model dulu"); return; }
        final Project p = st.proj;
        setStatus("Menyimpan avatar game…");
        new Thread(() -> {
            try {
                String base = "model";
                try { Object nm = Json.map(p.ysm.get("metadata")).get("name"); if (nm instanceof String && !((String) nm).isEmpty()) base = (String) nm; } catch (Throwable ignored) { }
                base = base.replaceAll("[^A-Za-z0-9_\\-]", "_");
                if (base.length() > 24) base = base.substring(0, 24);
                final String fn = base + "_" + Long.toString(System.currentTimeMillis() % 100000000L, 36) + ".zip";
                java.io.FileOutputStream os = new java.io.FileOutputStream(new java.io.File(Avatar.avatarDir(this), fn));
                p.save(os);
                os.close();
                getSharedPreferences("ysmworld", 0).edit().putString("avatar_file", fn).apply();
                runOnUiThread(() -> { toast("Model disimpan di Profil & dipakai di game."); setStatus("Model tersimpan di Profil"); });
            } catch (Throwable t) {
                final String m = String.valueOf(t);
                runOnUiThread(() -> toast("Gagal: " + m));
            }
        }).start();
    }

    void animOp(Runnable r, String msg) {
        if (st.edit == null) { toast("Pilih/buat animasi untuk diedit dulu"); return; }
        st.pushUndo();
        try { r.run(); } catch (Throwable t) { toast("Gagal: " + t); return; }
        st.computePose();
        afterEdit();
        toast(msg);
    }

    void trimDialog() {
        if (st.edit == null) { toast("Pilih/buat animasi untuk diedit dulu"); return; }
        final LinearLayout l = vbox();
        final EditText a = numField("0"), b = numField(fmt(st.edit.length));
        l.addView(label("Dari (detik)")); l.addView(a);
        l.addView(label("Sampai (detik) — total " + fmt(st.edit.length)));
        l.addView(b);
        new AlertDialog.Builder(this).setTitle("Potong rentang").setView(scroll(l))
            .setPositiveButton("Potong", (d, w) -> {
                try {
                    final double x = Double.parseDouble(a.getText().toString()), y = Double.parseDouble(b.getText().toString());
                    animOp(() -> st.edit.trim(x, y), "Dipotong");
                } catch (Exception e) { toast("Angka tidak valid"); }
            }).setNegativeButton("Batal", null).show();
    }

    void checkModel() {
        if (st.proj == null || st.model == null) { toast("Muat model dulu"); return; }
        StringBuilder sb = new StringBuilder();
        int n = st.model.bones.size();
        sb.append("Tulang: ").append(n).append("\n");
        String[] need = {"Head", "UpBody", "DownBody", "RightArm", "LeftArm", "RightLeg", "LeftLeg"};
        StringBuilder miss = new StringBuilder();
        for (String s : need) if (st.model.index.get(s) == null) miss.append(s).append(' ');
        sb.append(miss.length() == 0 ? "✓ Tulang standar YSM lengkap\n" : "⚠ Tulang standar tidak ada: " + miss + "\n");
        byte[] tex = st.proj.files.get(st.proj.texPath);
        if (tex == null) sb.append("⚠ Tidak ada tekstur\n");
        else {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(tex, 0, tex.length, o);
            sb.append("Tekstur: ").append(o.outWidth).append("×").append(o.outHeight).append(" (").append(tex.length / 1024).append(" KB)\n");
            if (Math.max(o.outWidth, o.outHeight) > 2048) sb.append("⚠ Tekstur besar; HP RAM kecil bisa berat, perkecil ke ≤1024\n");
        }
        int anims = 0;
        for (Studio.AnimRef r : st.listAnims()) anims++;
        sb.append("Animasi terbaca: ").append(anims).append("\n");
        try {
            Object ex = Json.map(st.proj.ysm.get("properties")).get("extra_animation");
            sb.append("Extra terdaftar di ysm.json: ").append(ex instanceof Map ? ((Map<?, ?>) ex).keySet() : "-").append("\n");
        } catch (Throwable ignored) { }
        new AlertDialog.Builder(this).setTitle("Periksa model").setMessage(sb.toString()).setPositiveButton("OK", null).show();
    }

    void chooseBase() {
        if (st.proj == null) return;
        final List<Studio.AnimRef> l = st.listAnims();
        showList("Animasi dasar", names(l), i -> { Anim a = st.loadAnim(l.get(i)); st.setBase(a, l.get(i).toString()); gl.requestRender(); setStatus("Dasar: " + l.get(i)); });
    }

    void chooseEdit() {
        if (st.proj == null) return;
        final List<Studio.AnimRef> l = st.listAnims();
        showList("Pilih animasi untuk diedit", names(l), i -> {
            Studio.AnimRef r = l.get(i);
            Anim a = st.loadAnim(r);
            if (a == null) return;
            if (!r.file.equals(st.proj.extraPath)) a.name = "extra_" + r.name.replaceAll("[^A-Za-z0-9_]", "_");
            st.setEdit(a);
            afterEdit();
            setStatus("Mengedit: " + a.name);
        });
    }

    List<String> names(List<Studio.AnimRef> l) {
        ArrayList<String> r = new ArrayList<>();
        for (Studio.AnimRef a : l) r.add(a.toString());
        return r;
    }

    interface IntCb { void on(int i); }

    void showList(String title, List<String> items, final IntCb cb) {
        new AlertDialog.Builder(this).setTitle(title)
            .setItems(items.toArray(new String[0]), (d, w) -> cb.on(w)).setNegativeButton("Batal", null).show();
    }

    interface StrCb { void on(String s); }
    interface NumCb { void on(double v); }

    void prompt(String title, String def, final StrCb cb) {
        final EditText e = new EditText(this);
        e.setText(def);
        e.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle(title).setView(e)
            .setPositiveButton("OK", (d, w) -> cb.on(e.getText().toString().trim())).setNegativeButton("Batal", null).show();
    }

    void promptNum(String title, double def, final NumCb cb) {
        final EditText e = new EditText(this);
        e.setText(fmt(def));
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        new AlertDialog.Builder(this).setTitle(title).setView(e).setPositiveButton("OK", (d, w) -> {
            try { cb.on(Double.parseDouble(e.getText().toString().trim())); } catch (NumberFormatException ex) { toast("Angka tidak valid"); }
        }).setNegativeButton("Batal", null).show();
    }

    void newAnimDialog() {
        if (st.model == null) { toast("Muat model dulu"); return; }
        prompt("Nama animasi (id, tanpa spasi)", "extra_baru", s -> {
            String n = s.replaceAll("[^A-Za-z0-9_]", "_");
            if (n.isEmpty()) n = "extra_baru";
            st.newAnim(n, 2.0);
            afterEdit();
            setStatus("Animasi baru: " + n + " (2 detik)");
        });
    }

    void commitDialog() {
        if (st.edit == null) { toast("Belum ada animasi yang diedit"); return; }
        prompt("Nama tampil di roda emote YSM", st.edit.name, s -> {
            st.commitEdit(s);
            toast("Tersimpan di paket. Tap Simpan ZIP untuk menulis file.");
        });
    }

    void removeExtraDialog() {
        if (st.edit == null || st.proj == null) return;
        st.proj.removeExtra(st.edit.name);
        toast("Dihapus dari paket: " + st.edit.name);
    }

    void cycleLoop() {
        if (st.edit == null) return;
        Object lp = st.edit.loop;
        if (Boolean.TRUE.equals(lp)) st.edit.loop = "hold_on_last_frame";
        else if ("hold_on_last_frame".equals(lp)) st.edit.loop = Boolean.FALSE;
        else st.edit.loop = Boolean.TRUE;
        toast("Loop: " + st.edit.loop);
    }

    void sineDialog() {
        if (st.edit == null) newAnimDialogThen(); else sineDialog2();
    }

    void newAnimDialogThen() {
        st.newAnim("extra_goyang", 2.0);
        sineDialog2();
    }

    void sineDialog2() {
        if (st.sel < 0) { toast("Pilih tulang dulu"); return; }
        final LinearLayout l = vbox();
        final EditText amp = numField("15"), cyc = numField("2"), ph = numField("0"), axis = numField("0");
        l.addView(label("Amplitudo (derajat)")); l.addView(amp);
        l.addView(label("Jumlah siklus dalam durasi")); l.addView(cyc);
        l.addView(label("Fase awal (derajat)")); l.addView(ph);
        l.addView(label("Sumbu rotasi: 0=X 1=Y 2=Z")); l.addView(axis);
        new AlertDialog.Builder(this).setTitle("Gerakan sinus pada " + st.model.bones.get(st.sel).name).setView(l)
            .setPositiveButton("Buat", (d, w) -> {
                try {
                    Model.Bone b = st.model.bones.get(st.sel);
                    int ax = Math.max(0, Math.min(2, (int) Double.parseDouble(axis.getText().toString())));
                    synchronized (st) {
                        st.edit.bakeSine(b.name, 0, ax, Double.parseDouble(amp.getText().toString()), Double.parseDouble(cyc.getText().toString()), Double.parseDouble(ph.getText().toString()), 0);
                        st.edit.loop = Boolean.TRUE;
                        st.computePose();
                    }
                    afterEdit();
                } catch (Exception ex) { toast("Input tidak valid"); }
            }).setNegativeButton("Batal", null).show();
    }

    EditText numField(String def) {
        EditText e = new EditText(this);
        e.setText(def);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        return e;
    }

    void molangDialog() {
        if (Molang.SEEN_VARS.isEmpty()) { toast("Tidak ada variabel v.* terdeteksi (pilih animasi dasar dulu)"); return; }
        final LinearLayout l = vbox();
        final LinkedHashMap<String, EditText> fields = new LinkedHashMap<>();
        int c = 0;
        for (String k : Molang.SEEN_VARS) {
            if (c++ > 80) break;
            Double cur = st.ctx.vars.get(k);
            EditText e = numField(cur == null ? "0" : fmt(cur));
            fields.put(k, e);
            l.addView(label(k)); l.addView(e);
        }
        new AlertDialog.Builder(this).setTitle("Variabel Molang (toggle bagian model)").setView(scroll(l))
            .setPositiveButton("Terapkan", (d, w) -> {
                for (Map.Entry<String, EditText> e : fields.entrySet()) {
                    try { st.ctx.vars.put(e.getKey(), Double.parseDouble(e.getValue().getText().toString())); } catch (Exception ignored) { }
                }
                st.computePose();
                gl.requestRender();
            }).setNegativeButton("Batal", null).show();
    }

    // ---- referensi tab
    View buildRefTab() {
        LinearLayout l = vbox();
        l.addView(hrow(btn("Foto referensi", v -> pickFile(RQ_OPEN_IMG, "image/*")), btn("Video referensi", v -> pickFile(RQ_OPEN_VIDEO, "video/*")),
            btn("Hapus ref", v -> { rd.setBackground(null); releaseVideo(); })));
        addSlider(l, "Opasitas ref", 0, 1, 0.01, null, 0, v -> { rd.refAlpha = (float) v; gl.requestRender(); }).setProgress(60);
        addSlider(l, "Opasitas model", 0.1, 1, 0.01, null, 0, v -> { st.modelAlpha = v; gl.requestRender(); }).setProgress(90);
        addSlider(l, "Zoom ref", 0.3, 3, 0.01, null, 0, v -> { rd.refZoom = (float) v; gl.requestRender(); }).setProgress(70);
        addSlider(l, "Geser X ref", -1, 1, 0.01, null, 0, v -> { rd.refX = (float) v; gl.requestRender(); }).setProgress(100);
        addSlider(l, "Geser Y ref", -1, 1, 0.01, null, 0, v -> { rd.refY = (float) v; gl.requestRender(); }).setProgress(100);
        l.addView(label("Video: geser untuk pilih frame, lalu pose model mengikuti (jiplak)"));
        tvVideo = label("video: -");
        l.addView(tvVideo);
        sbVideo = new SeekBar(this);
        tint(sbVideo);
        sbVideo.setMax(1000);
        sbVideo.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser && videoDurMs > 0) requestFrame(videoDurMs * p / 1000);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        l.addView(sbVideo);
        CheckBox cb = new CheckBox(this);
        cb.setText("Sinkron video dengan timeline");
        cb.setTextColor(C_TEXT);
        cb.setOnCheckedChangeListener((v, c) -> { videoSync = c; if (c) syncVideo(); });
        l.addView(cb);
        l.addView(hrow(btn("Offset video (detik)", v -> promptNum("Waktu video saat timeline = 0", videoOffset, x -> { videoOffset = x; syncVideo(); })),
            btn("Laju video", v -> promptNum("Detik video per detik timeline", videoRate, x -> { videoRate = x; syncVideo(); }))));
        return scroll(l);
    }

    // ---- model tab
    View buildModelTab() {
        LinearLayout l = vbox();
        l.addView(label("Buat/rapikan model & rangka"));
        l.addView(hrow(accentBtn("Jadikan avatar game (YSM World)", v -> setAsGameAvatar())));
        l.addView(hrow(btn("Impor OBJ → rangka", v -> pickFile(RQ_OPEN_OBJ, "*/*")),
            btn("Ganti tekstur (PNG)", v -> pickFile(RQ_OPEN_TEX, "image/*")),
            btn("Impor animasi dari ZIP lain", v -> pickFile(RQ_IMPORT_ZIP, "*/*"))));
        l.addView(hrow(btn("Tambah tulang", v -> addBone()),
            btn("Hapus tulang", v -> delBone()),
            btn("Ganti nama", v -> renameBone()),
            btn("Ganti induk", v -> reparent()),
            btn("Pivot ke tengah", v -> { if (ok() && st.sel >= 0) { st.model.centerPivot(st.sel); st.proj.modelDirty = true; st.computePose(); gl.requestRender(); } })));
        l.addView(label("Atur pivot: mode Pivot lalu tarik panah. Lakukan saat pose diam (Reset pose)."));
        l.addView(label("OBJ: grup/objek jadi tulang, atau Auto-rig humanoid (nama tulang ala YSM: Head, RightArm, LeftLeg…)"));
        return scroll(l);
    }

    void addBone() {
        if (!ok()) return;
        prompt("Nama tulang baru", "bone_baru", s -> {
            if (s.isEmpty()) return;
            double[] pv = new double[]{0, 0, 0};
            if (st.sel >= 0) pv = st.model.bones.get(st.sel).pivot.clone();
            Model.Bone b = st.model.addBone(s, st.sel, pv);
            st.proj.modelDirty = true;
            st.structureChanged();
            selectBone(st.model.index.get(b.name));
            gl.requestRender();
        });
    }

    void delBone() {
        if (!ok() || st.sel < 0) return;
        final String n = st.model.bones.get(st.sel).name;
        new AlertDialog.Builder(this).setTitle("Hapus tulang " + n + "?").setMessage("Anak tulang dipindah ke induknya. Geometri tulang ini ikut hilang.")
            .setPositiveButton("Hapus", (d, w) -> {
                st.model.removeBone(st.sel);
                st.model.buildGeometry();
                st.proj.modelDirty = true;
                st.sel = -1;
                st.structureChanged();
                rebuildBoneList();
                refreshSliders();
                gl.requestRender();
            }).setNegativeButton("Batal", null).show();
    }

    void renameBone() {
        if (!ok() || st.sel < 0) return;
        prompt("Nama baru", st.model.bones.get(st.sel).name, s -> {
            st.model.renameBone(st.sel, s);
            st.proj.modelDirty = true;
            st.structureChanged();
            rebuildBoneList();
            refreshSliders();
            toast("Catatan: animasi yang memakai nama lama tidak akan cocok lagi");
        });
    }

    void reparent() {
        if (!ok() || st.sel < 0) return;
        final ArrayList<String> n = new ArrayList<>();
        n.add("(tanpa induk)");
        for (Model.Bone b : st.model.bones) n.add(b.name);
        showList("Induk baru untuk " + st.model.bones.get(st.sel).name, n, i -> {
            st.model.setParent(st.sel, i - 1);
            st.proj.modelDirty = true;
            st.structureChanged();
            rebuildBoneList();
            gl.requestRender();
        });
    }

    // ---- MMD (.vmd) dan animasi JSON
    void loadMotion(final Uri u, final boolean roblox) {
        if (!ok()) { toast("Buka ZIP model dulu"); return; }
        setStatus("Membaca file gerakan…");
        new Thread(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(u);
                byte[] b = Project.readAll(in);
                in.close();
                final MotionSource src;
                if (roblox) {
                    RobloxImport r = RobloxImport.parse(b);
                    if (!r.usable()) throw new Exception("rbxm ini bukan animasi karakter R15");
                    src = r;
                } else {
                    VmdImport v = VmdImport.parse(b);
                    if (!v.usable()) throw new Exception("VMD ini tidak berisi gerakan badan (mungkin hanya kamera/ekspresi)");
                    src = v;
                }
                runOnUiThread(() -> motionDialog(src));
            } catch (Throwable t) {
                final String m = String.valueOf(t);
                runOnUiThread(() -> { toast("Gagal: " + m); setStatus("Impor gagal"); });
            }
        }).start();
    }

    void motionDialog(final MotionSource src) {
        final double dur = src.duration();
        final LinearLayout l = vbox();
        final EditText a = numField("0"), b = numField(fmt(Math.min(dur, 60))), f = numField(src instanceof RobloxImport ? "60" : "30"), nm = new EditText(this), dn = new EditText(this);
        nm.setText("extra0"); nm.setTextColor(C_TEXT); nm.setSingleLine(true);
        dn.setText("Dance"); dn.setTextColor(C_TEXT); dn.setSingleLine(true);
        final CheckBox rootCb = new CheckBox(this);
        rootCb.setText("Ikut gerak badan naik/turun & geser");
        rootCb.setTextColor(C_TEXT); rootCb.setChecked(true);
        l.addView(label("Panjang gerakan: " + fmt(dur) + " detik"));
        l.addView(label("Mulai (detik)")); l.addView(a);
        l.addView(label("Selesai (detik)")); l.addView(b);
        l.addView(label("Frame per detik (maks 60; Roblox: 60 = paling akurat)")); l.addView(f);
        final android.widget.Spinner sp = new android.widget.Spinner(this);
        final String[] slotNames = {null, "idle", "walk", "run", "jump", "fall", "sneak", "swim"};
        sp.setAdapter(new android.widget.ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, new String[]{"Extra (roda emote)", "Diam (idle) — ganti/buat di ZIP", "Jalan (walk)", "Lari (run)", "Lompat (jump)", "Jatuh (fall)", "Jongkok (sneak)", "Renang (swim)"}));
        l.addView(label("Simpan sebagai")); l.addView(sp);
        l.addView(label("ID animasi YSM (extra0 … extra7 untuk roda emote; diabaikan untuk slot diam/jalan/…)")); l.addView(nm);
        l.addView(label("Nama yang tampil di roda emote")); l.addView(dn);
        l.addView(rootCb);
        new AlertDialog.Builder(this).setTitle("Impor " + src.label()).setView(scroll(l))
            .setPositiveButton("Konversi", (d, w) -> {
                try {
                    double t0 = Math.max(0, Double.parseDouble(a.getText().toString()));
                    double t1 = Math.min(dur, Double.parseDouble(b.getText().toString()));
                    int fps = (int) Math.max(5, Math.min(60, Double.parseDouble(f.getText().toString())));
                    if (t1 - t0 < 0.1) { toast("Rentang terlalu pendek"); return; }
                    String id = nm.getText().toString().replaceAll("[^A-Za-z0-9_]", "_");
                    String disp = dn.getText().toString().trim();
                    String slot = slotNames[sp.getSelectedItemPosition()];
                    runMotion(src, t0, t1, fps, slot != null ? slot : (id.isEmpty() ? "extra0" : id), disp.isEmpty() ? "Dance" : disp, rootCb.isChecked(), slot);
                } catch (Exception ex) { toast("Angka tidak valid"); }
            }).setNegativeButton("Batal", null).show();
    }

    void runMotion(final MotionSource v, final double t0, final double t1, final int fps, final String id, final String disp, final boolean rootMotion, final String slot) {
        final java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean(false);
        final AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Mengonversi gerakan…").setMessage("Memulai…")
            .setCancelable(false).setNegativeButton("Batal", (d, w) -> cancel.set(true)).create();
        dlg.show();
        synchronized (st) { st.playing = false; }
        setPlayingUi(false);
        st.pushUndo();
        new Thread(() -> {
            try {
                final int n = (int) Math.round((t1 - t0) * fps) + 1;
                st.newAnim(id, t1 - t0);
                float[] conf = new float[17];
                java.util.Arrays.fill(conf, 1f);
                double[] r0 = new double[3], rt = new double[3];
                v.sample(t0, r0);
                final boolean full = v.bones() != null;
                st.retargetReset();
                st.keyGrid = full ? 0 : 60;
                double[] snapPrev = null;
                double tPrev = 0;
                double px = st.pxPerMeter();
                int done = 0;
                for (int i = 0; i < n && !cancel.get(); i++) {
                    double tt = i / (double) fps;
                    double[][] P = v.sample(t0 + tt, rt);
                    synchronized (st) {
                        st.setTime(tt);
                        if (full) {
                            st.applyRetarget(v.bones());
                            double[] snapCur = st.retargetSnapshot();
                            if (snapPrev != null) snapCur = st.retargetRefine(v, t0, tPrev, snapPrev, tt, snapCur, 0, 0.12);
                            snapPrev = snapCur; tPrev = tt;
                            st.setTime(tt);
                        } else st.applyPose3D(P, conf, 0.5, v.ori());
                        if (rootMotion) st.applyRoot(rt[0] - r0[0], rt[1] - r0[1], rt[2] - r0[2], px);
                    }
                    done++;
                    if (i % 8 == 0) { final int ii = i; ui.post(() -> dlg.setMessage("Frame " + (ii + 1) + " / " + n)); }
                }
                final int fin = done;
                final boolean cn = cancel.get();
                if (st.edit != null) { st.edit.length = Math.max(0.1, t1 - t0); st.edit.simplify(full ? 0.05 : 0.6, full ? 0.01 : 0.04); }
                st.keyGrid = 60;
                st.setTime(0);
                final String[] slotMsg = {null};
                if (!cn) {
                    if (slot != null && st.edit != null && st.proj != null) {
                        synchronized (st) { String nmw = st.proj.commitMain(st.edit, slot); slotMsg[0] = "Slot '" + slot + "' di ZIP diperbarui (animasi: " + nmw + ")"; }
                    } else st.commitEdit(disp);
                }
                runOnUiThread(() -> { dlg.dismiss(); if (slotMsg[0] != null) toast(slotMsg[0]); traceDone(id, fin, n, cn); });
            } catch (Throwable t) {
                final String m = String.valueOf(t);
                st.keyGrid = 60;
                runOnUiThread(() -> { dlg.dismiss(); toast("Gagal konversi: " + m); });
            }
        }).start();
    }

    // ---- periksa & gabung extra animasi (JSON)
    void readExtraFiles(final List<Uri> uris, final boolean merge) {
        setStatus("Membaca " + uris.size() + " file…");
        new Thread(() -> {
            final ArrayList<ExtraTools.Item> items = new ArrayList<>();
            final StringBuilder err = new StringBuilder();
            for (Uri u : uris) {
                String nm = nameOf(u);
                try {
                    InputStream in = getContentResolver().openInputStream(u);
                    byte[] b = Project.readAll(in);
                    in.close();
                    items.addAll(ExtraTools.read(nm, b));
                } catch (Throwable t) { err.append("• ").append(nm).append(": ").append(t.getMessage() == null ? String.valueOf(t) : t.getMessage()).append('\n'); }
            }
            runOnUiThread(() -> {
                setStatus("Siap");
                if (items.isEmpty()) { new AlertDialog.Builder(this).setTitle("Tidak ada animasi terbaca").setMessage(err.length() == 0 ? "File kosong" : err.toString()).setPositiveButton("OK", null).show(); return; }
                if (merge) showMergeDialog(items, err.toString()); else showCheckList(items, err.toString());
            });
        }).start();
    }

    void showCheckList(final List<ExtraTools.Item> items, final String err) {
        ExtraTools.sortNatural(items);
        ArrayList<String> t = new ArrayList<>();
        for (ExtraTools.Item it : items) t.add(ExtraTools.title(it, st.model));
        if (err.length() > 0) toast("Sebagian file gagal dibaca");
        showList("Periksa extra (" + items.size() + " animasi) — pilih untuk laporan", t, i -> {
            final ExtraTools.Item it = items.get(i);
            new AlertDialog.Builder(this).setTitle(it.id).setMessage(ExtraTools.report(it, ok() ? st.model : null))
                .setPositiveButton("Pratinjau di model", (d, w) -> previewExtra(it))
                .setNegativeButton("Tutup", null).show();
        });
    }

    /** Muat animasi ke editor untuk dilihat (tidak menambah tulang & tidak mengubah paket). */
    void previewExtra(ExtraTools.Item it) {
        if (!ok()) { toast("Buka ZIP model dulu untuk pratinjau"); return; }
        Anim a = Anim.fromMap(it.id, it.anim);
        st.pushUndo();
        st.setEdit(a);
        afterEdit();
        synchronized (st) { st.playing = true; }
        setPlayingUi(true);
        setStatus("Pratinjau: " + it.id + " (" + it.file + ") — belum disimpan ke paket");
    }

    void showMergeDialog(final List<ExtraTools.Item> items, String err) {
        final ExtraTools.Merged m = ExtraTools.merge(items);
        StringBuilder sb = new StringBuilder();
        sb.append(m.ids.size()).append(" animasi digabung: ").append(m.ids.get(0));
        if (m.ids.size() > 1) sb.append(" … ").append(m.ids.get(m.ids.size() - 1));
        sb.append("\nIsi animasi disalin apa adanya (tidak diubah).\n");
        for (String n : m.notes) sb.append("• ").append(n).append('\n');
        if (err.length() > 0) sb.append("File gagal dibaca:\n").append(err);
        pendingMergedJson = m.json;
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Gabung → extra.animation.json").setMessage(sb.toString())
            .setPositiveButton("Simpan file", (d, w) -> createFile(RQ_SAVE_MERGED, "extra.animation.json", "application/json"))
            .setNegativeButton("Tutup", null);
        if (ok()) b.setNeutralButton("Masukkan ke paket", (d, w) -> {
            st.pushUndo();
            for (String id : m.ids) {
                Anim a = Anim.fromMap(id, m.anims.get(id));
                a.name = id;
                st.proj.commitExtra(a, null);
            }
            toast(m.ids.size() + " animasi masuk paket. Tap Simpan ZIP untuk menulis file.");
        });
        b.show();
    }

    void loadAnimJson(final Uri u) {
        if (!ok()) { toast("Buka ZIP model dulu"); return; }
        try {
            InputStream in = getContentResolver().openInputStream(u);
            byte[] b = Project.readAll(in);
            in.close();
            Map<String, Object> rootMap = Json.map(Json.parse(new String(b, StandardCharsets.UTF_8)));
            final Map<String, Object> an = rootMap == null ? null : Json.map(rootMap.get("animations"));
            if (an == null || an.isEmpty()) { toast("Tidak ada \"animations\" di JSON ini"); return; }
            final List<String> names = new ArrayList<>(an.keySet());
            if (names.size() == 1) useLoadedAnim(names.get(0), an);
            else showList("Pilih animasi dari file", names, i -> useLoadedAnim(names.get(i), an));
        } catch (Throwable t) { toast("JSON gagal: " + t); }
    }

    void useLoadedAnim(String name, Map<String, Object> an) {
        Map<String, Object> m = Json.map(an.get(name));
        if (m == null) { toast("Animasi rusak"); return; }
        Anim a = Anim.fromMap(name.replaceAll("[^A-Za-z0-9_.]", "_"), m);
        int match = 0;
        for (String bn : a.bones.keySet()) if (st.model.index.containsKey(bn)) match++;
        int added = 0;
        for (String bn : new ArrayList<>(a.bones.keySet())) if (!st.model.index.containsKey(bn)) { st.addMissingBone(bn); added++; }
        match += added;
        st.pushUndo();
        st.setEdit(a);
        afterEdit();
        if (added > 0) toast(added + " tulang yang belum ada ditambahkan otomatis ke model");
        setStatus("Animasi '" + a.name + "' dimuat · " + match + "/" + a.bones.size() + " tulang cocok dengan model");
        toast(match == 0 ? "Nama tulang tidak ada yang cocok dengan model ini" : "Animasi dimuat (" + match + " tulang cocok)");
    }

    // ---- Tiru AI (video -> animasi, foto -> pose)
    TextView tvAi;
    PoseEstimator est;

    View buildImportTab() {
        LinearLayout l = vbox();
        l.addView(card("Cara termudah bikin dance", "1) Buka ZIP model YSM  2) Impor MMD (.vmd) atau emot Roblox (.rbxm)  3) Otomatis jadi extra animasi & terdaftar di ysm.json. Putar, lalu Simpan ZIP."));
        tvAi = label("");
        l.addView(tvAi);
        l.addView(hrow(accentBtn("Impor MMD (.vmd)", v -> pickFile(RQ_OPEN_VMD, "*/*")), accentBtn("Impor emot Roblox (.rbxm)", v -> pickFile(RQ_OPEN_RBX, "*/*")), btn("Impor animasi JSON", v -> pickFile(RQ_OPEN_ANIMJSON, "*/*"))));
        l.addView(hrow(accentBtn("ZIP OBJ + tekstur → atlas → model YSM", v -> pickFile(RQ_OBJZIP, "*/*"))));
        l.addView(label("Alat extra animasi (JSON):"));
        l.addView(hrow(btn("Periksa extra.json (pratinjau)", v -> pickFiles(RQ_CHECK_EXTRA)), btn("Gabung extra0, extra1… → extra.animation.json", v -> pickFiles(RQ_MERGE_EXTRA))));
        l.addView(label("Eksperimen (tidak selalu rapi, lebih cocok untuk orang sungguhan):"));
        l.addView(hrow(btn("Pilih video", v -> pickFile(RQ_OPEN_VIDEO, "video/*")), btn("Tiru gerakan video (beta)", v -> videoDialog())));
        l.addView(hrow(btn("Pilih foto", v -> pickFile(RQ_OPEN_IMG, "image/*")), btn("Tiru pose foto (beta)", v -> poseFromImage())));
        return scroll(l);
    }

    synchronized PoseEstimator estimator() {
        if (est == null) {
            try { est = new PoseEstimator(this); } catch (Throwable t) { final String m = String.valueOf(t); runOnUiThread(() -> toast("Model AI gagal dimuat: " + m)); }
        }
        return est;
    }

    void poseFromImage() {
        if (!ok()) { toast("Muat model dulu"); return; }
        final Bitmap bm = rd.getBackground();
        if (bm == null) { toast("Pilih foto dulu (atau video lalu geser ke frame)"); return; }
        setStatus("Mendeteksi pose…");
        new Thread(() -> {
            PoseEstimator e = estimator();
            if (e == null) return;
            final PoseEstimator.Result r = e.run(bm);
            runOnUiThread(() -> {
                if (!r.ok) { toast("Orang tidak terdeteksi jelas. Coba foto badan penuh."); setStatus("Pose gagal"); return; }
                st.pushUndo();
                if (st.edit == null) st.newAnim("extra_pose", 1.0);
                int n = r.is3d ? st.applyPose3D(r.p3, r.conf, 0.3) : st.applyKeypoints(r.kp2d, r.w, r.h, 0.25);
                afterEdit();
                setStatus("Pose ditiru (" + n + " bagian, " + (r.is3d ? "3D" : "2D") + "). Ekspor JSON/Simpan ZIP.");
                tvAi.setText("Pose foto ditiru: " + n + " bagian");
            });
        }).start();
    }

    void videoDialog() {
        if (!ok()) { toast("Muat model dulu"); return; }
        if (videoUri == null || videoDurMs <= 0) { toast("Pilih video dulu"); return; }
        final double dur = videoDurMs / 1000.0;
        final LinearLayout l = vbox();
        final EditText a = numField("0"), b = numField(fmt(Math.min(dur, 8))), f = numField("10"), nm = new EditText(this);
        nm.setText("extra0"); nm.setTextColor(C_TEXT); nm.setSingleLine(true);
        l.addView(label("Mulai (detik)")); l.addView(a);
        l.addView(label("Selesai (detik, video " + fmt(dur) + ")")); l.addView(b);
        l.addView(label("Frame per detik (10 hemat, 15-24 lebih halus tapi lama)")); l.addView(f);
        l.addView(label("Nama animasi (id YSM: extra0 … extra7 untuk roda emote)")); l.addView(nm);
        new AlertDialog.Builder(this).setTitle("Tiru gerakan video").setView(scroll(l))
            .setPositiveButton("Mulai", (d, w) -> {
                try {
                    double t0 = Math.max(0, Double.parseDouble(a.getText().toString()));
                    double t1 = Math.min(dur, Double.parseDouble(b.getText().toString()));
                    int fps = (int) Math.max(2, Math.min(30, Double.parseDouble(f.getText().toString())));
                    if (t1 - t0 < 0.2) { toast("Rentang terlalu pendek"); return; }
                    if ((t1 - t0) * fps > 900) { toast("Terlalu banyak frame, kurangi rentang/fps"); return; }
                    String id = nm.getText().toString().replaceAll("[^A-Za-z0-9_]", "_");
                    runTrace(t0, t1, fps, id.isEmpty() ? "extra0" : id);
                } catch (Exception ex) { toast("Angka tidak valid"); }
            }).setNegativeButton("Batal", null).show();
    }

    void runTrace(final double t0, final double t1, final int fps, final String id) {
        final java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean(false);
        final AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Meniru gerakan…").setMessage("Menyiapkan model AI…")
            .setCancelable(false).setNegativeButton("Batal", (d, w) -> cancel.set(true)).create();
        dlg.show();
        videoSync = false;
        synchronized (st) { st.playing = false; }
        setPlayingUi(false);
        st.pushUndo();
        new Thread(() -> {
            MediaMetadataRetriever r = null;
            int okFrames = 0, total = 0;
            try {
                PoseEstimator e = estimator();
                if (e == null) { runOnUiThread(dlg::dismiss); return; }
                r = new MediaMetadataRetriever();
                r.setDataSource(this, videoUri);
                final int n = (int) Math.round((t1 - t0) * fps) + 1;
                st.newAnim(id, t1 - t0);
                double[][] sm = new double[17][3];
                                boolean have = false;
                final double al = 0.6;
                for (int i = 0; i < n && !cancel.get(); i++) {
                    total++;
                    double tt = i / (double) fps;
                    Bitmap bm = r.getFrameAtTime((long) ((t0 + tt) * 1e6), MediaMetadataRetriever.OPTION_CLOSEST);
                    if (bm == null) continue;
                    bm = PoseEstimator.cropBars(bm);
                    int mx = 512;
                    if (Math.max(bm.getWidth(), bm.getHeight()) > mx) {
                        float sc = (float) mx / Math.max(bm.getWidth(), bm.getHeight());
                        bm = Bitmap.createScaledBitmap(bm, Math.max(1, (int) (bm.getWidth() * sc)), Math.max(1, (int) (bm.getHeight() * sc)), true);
                    }
                    PoseEstimator.Result pr = e.run(bm);
                    if (pr.ok && pr.is3d && pr.flag >= 0.5f) {
                        for (int k = 0; k < 17; k++) {
                            if (pr.conf[k] < 0.3f && have) { pr.p3[k] = sm[k].clone(); continue; }
                            for (int c = 0; c < 3; c++) sm[k][c] = have ? sm[k][c] * (1 - al) + pr.p3[k][c] * al : pr.p3[k][c];
                            pr.p3[k] = sm[k].clone();
                        }
                        have = true;
                        synchronized (st) {
                            st.setTime(tt);
                            st.applyPose3D(pr.p3, pr.conf, 0.3);
                        }
                        okFrames++;
                    }
                    rd.setBackground(bm);
                    final int ii = i, ok2 = okFrames;
                    ui.post(() -> { dlg.setMessage("Frame " + (ii + 1) + " / " + n + "  (terdeteksi " + ok2 + ")"); timeline.invalidate(); gl.requestRender(); });
                }
                final int fin = okFrames, tot = total;
                final boolean cn = cancel.get();
                if (st.edit != null) { st.edit.length = Math.max(0.1, t1 - t0); st.edit.simplify(0.7, 0.05); }
                st.setTime(0);
                runOnUiThread(() -> { dlg.dismiss(); traceDone(id, fin, tot, cn); });
            } catch (Throwable t) {
                final String m = String.valueOf(t);
                runOnUiThread(() -> { dlg.dismiss(); toast("Gagal meniru: " + m); });
            } finally { if (r != null) try { r.release(); } catch (Throwable ignored) { } }
        }).start();
    }

    String lastDisp(String id) {
        try { Map<String, Object> ea = Json.path(st.proj.ysm, "properties", "extra_animation"); Object o = ea == null ? null : ea.get(id); return o == null ? id : String.valueOf(o); } catch (Throwable t) { return id; }
    }

    void traceDone(final String id, int ok, int total, boolean cancelled) {
        afterEdit();
        tvAi.setText("Selesai: " + ok + "/" + total + " frame");
        setStatus("Animasi '" + id + "' siap · " + (st.edit == null ? 0 : st.edit.keyCount()) + " keyframe");
        if (ok == 0) { toast("Tidak ada orang terdeteksi. Pakai video badan penuh, menghadap kamera."); return; }
        new AlertDialog.Builder(this).setTitle(cancelled ? "Dihentikan" : "Selesai").setMessage(ok + " dari " + total + " frame ditiru" + (ok < total ? " (frame ragu dilewati, diisi interpolasi)" : "") + ". Putar dulu hasilnya, lalu simpan.")
            .setPositiveButton("Putar", (d, w) -> { synchronized (st) { st.time = 0; } if (!st.playing) togglePlay(); })
            .setNeutralButton("Simpan JSON", (d, w) -> createFile(RQ_SAVE_ANIM, id + ".animation.json", "application/json"))
            .setNegativeButton("Simpan ZIP", (d, w) -> { st.commitEdit(id.equals(st.edit == null ? "" : st.edit.name) ? lastDisp(id) : id); saveZip(); }).show();
    }

    void setLod(final double cell) {
        if (!ok()) return;
        setStatus("Menyusun ulang mesh…");
        new Thread(() -> {
            synchronized (st) { st.model.lodCell = cell; st.model.buildGeometry(); }
            runOnUiThread(() -> { gl.requestRender(); setStatus("Mesh: " + (st.model.vertexCount / 3) + " segitiga"); });
        }).start();
    }

    // ---- setelan
    View buildSettingsTab() {
        LinearLayout l = vbox();
        l.addView(check("Tampilkan rangka (tulang & sendi)", true, c -> { st.showBones = c; gl.requestRender(); }));
        l.addView(check("Tampilkan grid lantai", true, c -> { st.showGrid = c; gl.requestRender(); }));
        l.addView(check("Hemat daya (30 FPS saat play)", true, c -> rd.lowPower = c));
        l.addView(label("Jika arah putaran terbalik dibanding game, balik sumbunya:"));
        l.addView(check("Balik rotasi X", false, c -> { st.invX = c; st.computePose(); gl.requestRender(); }));
        l.addView(check("Balik rotasi Y", false, c -> { st.invY = c; st.computePose(); gl.requestRender(); }));
        l.addView(check("Balik rotasi Z", false, c -> { st.invZ = c; st.computePose(); gl.requestRender(); }));
        l.addView(label("Resolusi render (lebih kecil = lebih ringan & hemat baterai):"));
        l.addView(hrow(btn("50%", v -> { renderScale = 0.5f; applyRenderScale(); }), btn("75%", v -> { renderScale = 0.75f; applyRenderScale(); }), btn("100%", v -> { renderScale = 1f; applyRenderScale(); })));
        l.addView(label("Poly mesh berat? Preview ringan (kurangi segitiga, ekspor tetap penuh):"));
        l.addView(hrow(btn("Penuh", v -> setLod(0)), btn("Ringan", v -> setLod(0.12)), btn("Sangat ringan", v -> setLod(0.25))));
        l.addView(label("Kontrol: 1 jari = putar kamera, 2 jari = zoom (cubit) + geser, tap model = pilih tulang."));
        return scroll(l);
    }

    interface BoolCb { void on(boolean b); }

    CheckBox check(String t, boolean def, final BoolCb cb) {
        CheckBox c = new CheckBox(this);
        c.setText(t);
        c.setTextColor(C_TEXT);
        c.setChecked(def);
        c.setOnCheckedChangeListener((v, b) -> cb.on(b));
        return c;
    }

    // ------------------------------------------------------------------ kontrol
    static final String[] HINTS = {
        "Geser: tarik panah warna untuk menggeser tulang",
        "Putar: tarik cincin warna melingkar (seperti Roblox Studio)",
        "Skala: tarik kotak warna; titik putih = skala seragam",
        "Tarik: seret titik merah di ujung tulang, rantai ikut (IK)",
        "Pivot: geser titik sendi tulang (pakai pose diam)"};

    void setMode(int m) {
        st.mode = m;
        for (int i = 0; i < 5; i++) if (modeBtns[i] != null) modeBtns[i].setActive(i == m);
        modeHint = HINTS[m == Studio.M_MOVE ? 0 : m == Studio.M_ROT ? 1 : m == Studio.M_SCALE ? 2 : m == Studio.M_PULL ? 3 : 4];
        refreshSliders();
        gl.requestRender();
    }

    String modeHint = "";

    void setPlayingUi(boolean p) {
        uiPlaying = p;
        playBtn.setType(p ? IconView.PAUSE : IconView.PLAY);
        playBtn.setActive(p);
        gl.setRenderMode(p ? GLSurfaceView.RENDERMODE_CONTINUOUSLY : GLSurfaceView.RENDERMODE_WHEN_DIRTY);
    }

    void togglePlay() {
        if (!ok()) return;
        synchronized (st) {
            st.playing = !st.playing;
            if (st.playing && st.time >= st.duration() - 1e-3) st.time = 0;
        }
        setPlayingUi(st.playing);
    }

    void jumpKey(int dir) {
        synchronized (st) { st.playing = false; }
        setPlayingUi(false);
        st.setTime(st.stepKey(dir));
        afterTime();
    }

    void afterTime() {
        refreshSliders();
        timeline.invalidate();
        updateTimeLabel();
        syncVideo();
        gl.requestRender();
    }

    void afterEdit() {
        refreshSliders();
        timeline.invalidate();
        updateTimeLabel();
        gl.requestRender();
    }

    void updateTimeLabel() {
        double t = st.edit != null ? st.edit.effectiveTime(st.time) : Math.min(st.time, st.duration());
        String nm = st.edit != null ? st.edit.name : (st.base != null ? "(dasar) " + st.baseLabel : "-");
        timeLabel.setText(String.format(java.util.Locale.US, "%s   %.2f / %.2f s", nm, t, st.duration()));
    }

    final Runnable tick = new Runnable() {
        @Override public void run() {
            if (st.model != null) {
                if (st.playing) { timeline.invalidate(); updateTimeLabel(); syncVideo(); }
                else if (uiPlaying) setPlayingUi(false);
            }
            ui.postDelayed(this, 100);
        }
    };

    void zoomBy(double f) {
        rd.camUI.dist = Math.max(3, Math.min(2000, rd.camUI.dist * f));
        gl.requestRender();
    }

    void resetCamera() { frameModel(); }

    void frameModel() {
        if (!ok()) return;
        double[] mn = {1e9, 1e9, 1e9}, mx = {-1e9, -1e9, -1e9};
        for (Model.Bone b : st.model.bones) if (b.hasGeo) for (int k = 0; k < 3; k++) { mn[k] = Math.min(mn[k], b.bbMin[k]); mx[k] = Math.max(mx[k], b.bbMax[k]); }
        if (mn[0] > mx[0]) { mn = new double[]{-10, 0, -10}; mx = new double[]{10, 30, 10}; }
        Camera c = rd.camUI;
        c.tx = (mn[0] + mx[0]) / 2; c.ty = (mn[1] + mx[1]) / 2; c.tz = (mn[2] + mx[2]) / 2;
        double ext = Math.max(mx[1] - mn[1], Math.max(mx[0] - mn[0], mx[2] - mn[2]));
        c.dist = Math.max(10, ext * 1.9);
        c.yaw = 0; c.pitch = 8;
        gl.requestRender();
    }

    void focusSel() {
        if (!ok() || st.sel < 0) return;
        double[] o = new double[3];
        synchronized (st) { st.boneWorldPivot(st.sel, o); }
        rd.camUI.tx = o[0]; rd.camUI.ty = o[1]; rd.camUI.tz = o[2];
        rd.camUI.dist = Math.max(8, rd.camUI.dist * 0.6);
        gl.requestRender();
    }

    // ---- sentuhan viewport
    static final int T_NONE = 0, T_ORBIT = 1, T_GIZMO = 2, T_PULL = 3, T_MULTI = 4;
    int touch = T_NONE, gAxis = -1;
    float lx, ly, downX, downY, lastDist, lastMx, lastMy;
    boolean moved;
    double ringTh;
    final double[] go = new double[3];
    final double[][] gax = new double[3][3];
    final double[] sc0 = new double[3], sc1 = new double[3];

    boolean onViewportTouch(View v, MotionEvent e) {
        int w = v.getWidth(), h = v.getHeight();
        Camera c = rd.camUI;
        c.update(w, h);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                lx = downX = e.getX(); ly = downY = e.getY();
                moved = false;
                touch = T_ORBIT;
                gAxis = -1;
                if (ok() && st.sel >= 0) {
                    if (st.mode == Studio.M_PULL) {
                        double[] tw = new double[3];
                        if (rd.tipWorld(tw) && c.project(tw[0], tw[1], tw[2], sc0)) {
                            if (Math.hypot(sc0[0] - lx, sc0[1] - ly) < 60 * dp) { touch = T_PULL; st.pushUndo(); }
                        }
                    } else if (rd.gizmoFrame(go, gax)) {
                        gAxis = Gizmo.hit(st.mode, c, go, gax, rd.gizmoLen(c), lx, ly, dp);
                        if (gAxis >= 0) {
                            touch = T_GIZMO;
                            st.pushUndo();
                            rd.activeAxis = gAxis;
                            if (c.project(go[0], go[1], go[2], sc0)) ringTh = Math.atan2(-(ly - sc0[1]), lx - sc0[0]);
                            gl.requestRender();
                            v.getParent().requestDisallowInterceptTouchEvent(true);
                        }
                    }
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (e.getPointerCount() == 2) {
                    if (touch == T_GIZMO) { rd.activeAxis = -1; }
                    touch = T_MULTI;
                    lastDist = dist2(e);
                    lastMx = (e.getX(0) + e.getX(1)) / 2; lastMy = (e.getY(0) + e.getY(1)) / 2;
                }
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                if (touch == T_MULTI && e.getPointerCount() >= 2) {
                    float d = dist2(e);
                    if (lastDist > 1 && d > 1) c.dist = Math.max(3, Math.min(2000, c.dist * lastDist / d));
                    lastDist = d;
                    float mx = (e.getX(0) + e.getX(1)) / 2, my = (e.getY(0) + e.getY(1)) / 2;
                    c.pan(mx - lastMx, my - lastMy);
                    lastMx = mx; lastMy = my;
                    gl.requestRender();
                    break;
                }
                float x = e.getX(), y = e.getY(), dx = x - lx, dy = y - ly;
                if (Math.hypot(x - downX, y - downY) > 8 * dp) moved = true;
                if (touch == T_ORBIT) {
                    c.yaw += dx * 0.4;
                    c.pitch = Math.max(-89, Math.min(89, c.pitch + dy * 0.4));
                    gl.requestRender();
                } else if (touch == T_GIZMO) {
                    dragGizmo(c, x, y, dx, dy);
                } else if (touch == T_PULL) {
                    double[] tw = new double[3], target = new double[3];
                    if (rd.tipWorld(tw)) {
                        c.planePoint(x, y, tw[0], tw[1], tw[2], target);
                        st.pull(st.sel, target, st.ikChain);
                        refreshSliders();
                        timeline.invalidate();
                        gl.requestRender();
                    }
                }
                lx = x; ly = y;
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (touch == T_ORBIT && !moved && e.getActionMasked() == MotionEvent.ACTION_UP) rd.requestPick((int) e.getX(), (int) e.getY());
                if (touch == T_GIZMO || touch == T_PULL) { rd.activeAxis = -1; timeline.invalidate(); gl.requestRender(); }
                touch = T_NONE;
                break;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                if (touch == T_MULTI) touch = T_NONE;
                break;
            }
            default: break;
        }
        return true;
    }

    float dist2(MotionEvent e) {
        float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    void dragGizmo(Camera c, float x, float y, float dx, float dy) {
        if (!rd.gizmoFrame(go, gax)) return;
        double L = rd.gizmoLen(c);
        if (gAxis == 3) {
            st.dragUniformScale(st.sel, -dy * 0.01);
        } else if (st.mode == Studio.M_ROT) {
            if (!c.project(go[0], go[1], go[2], sc0)) return;
            double th = Math.atan2(-(y - sc0[1]), x - sc0[0]);
            double d = th - ringTh;
            while (d > Math.PI) d -= 2 * Math.PI;
            while (d < -Math.PI) d += 2 * Math.PI;
            ringTh = th;
            double facing = gax[gAxis][0] * (c.eye[0] - go[0]) + gax[gAxis][1] * (c.eye[1] - go[1]) + gax[gAxis][2] * (c.eye[2] - go[2]);
            st.rotateAxisParent(st.sel, gAxis, facing >= 0 ? d : -d);
        } else {
            if (!c.project(go[0], go[1], go[2], sc0) || !c.project(go[0] + gax[gAxis][0] * L, go[1] + gax[gAxis][1] * L, go[2] + gax[gAxis][2] * L, sc1)) return;
            double ux = sc1[0] - sc0[0], uy = sc1[1] - sc0[1];
            double len = Math.hypot(ux, uy);
            if (len < 1e-3) { ux = 1; uy = 0; len = 1; }
            double nx = ux / len, ny = uy / len;
            double amount;
            if (st.mode == Studio.M_SCALE) amount = (dx * nx + dy * ny) * 0.01;
            else amount = (dx * nx + dy * ny) / Math.max(1e-3, len / L);
            st.dragAxis(st.sel, gAxis, amount);
        }
        refreshSliders();
        timeline.invalidate();
        gl.requestRender();
    }

    // ------------------------------------------------------------------ file IO
    void pickFile(int rq, String mime) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        startActivityForResult(i, rq);
    }

    void pickFiles(int rq) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, rq);
    }

    void createFile(int rq, String name, String mime) {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        i.putExtra(Intent.EXTRA_TITLE, name);
        startActivityForResult(i, rq);
    }

    String nameOf(Uri u) {
        try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) { }
        return "model";
    }

    @Override
    protected void onActivityResult(int rq, int res, Intent data) {
        super.onActivityResult(rq, res, data);
        if ((rq == RQ_CHECK_EXTRA || rq == RQ_MERGE_EXTRA) && res == RESULT_OK && data != null) {
            ArrayList<Uri> us = new ArrayList<>();
            ClipData cd = data.getClipData();
            if (cd != null) for (int k = 0; k < cd.getItemCount(); k++) us.add(cd.getItemAt(k).getUri());
            else if (data.getData() != null) us.add(data.getData());
            if (!us.isEmpty()) readExtraFiles(us, rq == RQ_MERGE_EXTRA);
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri u = data.getData();
        switch (rq) {
            case RQ_OPEN_ZIP: loadZip(u); break;
            case RQ_SAVE_ZIP: writeOut(u, os -> st.proj.save(os), "ZIP tersimpan"); break;
            case RQ_OPEN_OBJ: loadObj(u); break;
            case RQ_OBJZIP: loadObjZip(u); break;
            case RQ_OPEN_IMG: loadImage(u); break;
            case RQ_OPEN_VIDEO: loadVideo(u); break;
            case RQ_OPEN_TEX: replaceTexture(u); break;
            case RQ_IMPORT_ZIP: importZip(u); break;
            case RQ_OPEN_VMD: loadMotion(u, false); break;
            case RQ_OPEN_RBX: loadMotion(u, true); break;
            case RQ_OPEN_ANIMJSON: loadAnimJson(u); break;
            case RQ_SAVE_ANIM: {
                final String json = animJson();
                writeOut(u, os -> os.write(json.getBytes(StandardCharsets.UTF_8)), "JSON animasi tersimpan");
                break;
            }
            case RQ_SAVE_MERGED: {
                final String json = pendingMergedJson;
                writeOut(u, os -> os.write(json.getBytes(StandardCharsets.UTF_8)), "extra.animation.json tersimpan");
                break;
            }
            case RQ_SAVE_MODEL: {
                final String json = st.model.toJson();
                writeOut(u, os -> os.write(json.getBytes(StandardCharsets.UTF_8)), "JSON model tersimpan");
                break;
            }
            default: break;
        }
    }

    interface Writer { void write(OutputStream os) throws Exception; }

    void writeOut(final Uri u, final Writer w, final String okMsg) {
        setStatus("Menulis file…");
        new Thread(() -> {
            try (OutputStream os = getContentResolver().openOutputStream(u, "wt")) {
                w.write(os);
                os.flush();
                runOnUiThread(() -> { toast(okMsg); setStatus(okMsg); });
            } catch (Throwable t) {
                final String m = String.valueOf(t);
                runOnUiThread(() -> toast("Gagal menulis: " + m));
            }
        }).start();
    }

    String animJson() {
        LinkedHashMap<String, Object> root = new LinkedHashMap<>();
        root.put("format_version", "1.8.0");
        LinkedHashMap<String, Object> an = new LinkedHashMap<>();
        if (st.edit != null) an.put(st.edit.name, st.edit.toMap());
        root.put("animations", an);
        return Json.write(root);
    }

    void exportMenu() {
        if (!ok()) { toast("Muat model dulu"); return; }
        showList("Ekspor JSON", java.util.Arrays.asList("Animasi yang diedit (.animation.json)", "Model/rangka (geometry .json)"), i -> {
            if (i == 0) {
                if (st.edit == null) { toast("Belum ada animasi yang diedit"); return; }
                createFile(RQ_SAVE_ANIM, st.edit.name + ".animation.json", "application/json");
            } else createFile(RQ_SAVE_MODEL, "model.json", "application/json");
        });
    }

    void saveZip() {
        if (st.proj == null) { toast("Belum ada proyek"); return; }
        if (st.edit != null && !st.edit.bones.isEmpty()) st.commitEdit(null);
        createFile(RQ_SAVE_ZIP, (st.proj.name.replaceAll("\\.zip$", "")) + "_edit.zip", "application/zip");
    }

    void loadZip(final Uri u) {
        setStatus("Memuat ZIP…");
        new Thread(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(u);
                final Project p = Project.load(in, nameOf(u));
                in.close();
                p.parseAnimFiles();
                runOnUiThread(() -> { openProject(p); toast("Dimuat: " + p.model.bones.size() + " tulang"); });
            } catch (Throwable t) {
                final String m = String.valueOf(t);
                runOnUiThread(() -> { toast("Gagal memuat: " + m); setStatus("Gagal: " + m); });
            }
        }).start();
    }

    void openProject(Project p) {
        synchronized (st) { st.setProject(p); }
        if (lowMem && p.model.vertexCount / 3 > 120000) { p.model.lodCell = 0.12; p.model.buildGeometry(); toast("Model berat: preview diringankan otomatis (Setelan → Penuh untuk mengembalikan)"); }
        rd.markTextureDirty();
        frameModel();
        rebuildBoneList();
        refreshSliders();
        // pakai animasi idle sebagai dasar bila ada
        for (Studio.AnimRef r : st.listAnims()) {
            if (r.name.equals("idle")) { Anim a = st.loadAnim(r); if (a != null && !a.bones.isEmpty()) { st.setBase(a, r.toString()); break; } }
        }
        updateTimeLabel();
        timeline.invalidate();
        setStatus(p.name + " · " + p.model.bones.size() + " tulang · " + (p.model.vertexCount / 3) + " segitiga");
        gl.requestRender();
    }

    void importZip(final Uri u) {
        if (st.proj == null) { toast("Muat/buat model dulu"); return; }
        setStatus("Memuat ZIP sumber animasi…");
        new Thread(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(u);
                final Project o = Project.load(in, nameOf(u));
                in.close();
                final int n = st.proj.importAnimationsFrom(o);
                st.proj.parseAnimFiles();
                runOnUiThread(() -> { toast("Diimpor " + n + " file animasi/controller. Nama tulang harus cocok."); setStatus("Animasi diimpor"); });
            } catch (Throwable t) {
                final String m = String.valueOf(t);
                runOnUiThread(() -> toast("Gagal: " + m));
            }
        }).start();
    }

    // ---- ZIP OBJ + tekstur -> 1 atlas -> model YSM
    View buildObjZipTab() {
        LinearLayout l = vbox();
        l.addView(card("ZIP OBJ → model YSM (1 atlas)", "Pilih ZIP berisi file .obj (+ .mtl) dan semua teksturnya (png/jpg/webp/bmp). Semua tekstur otomatis disusun rapi ke SATU atlas (dengan bleed tepi anti-garis), UV dipetakan ulang, lalu dijadikan model YSM (poly_mesh + auto-rig). Hasil bisa langsung disimpan lewat Simpan ZIP."));
        l.addView(hrow(accentBtn("Pilih ZIP OBJ + tekstur", v -> pickFile(RQ_OBJZIP, "*/*"))));
        l.addView(label("Catatan: tekstur tile (UV di luar 0..1) hanya didukung per-face sederhana; TGA/DDS tidak bisa dibaca (dipakai warna Kd dari MTL)."));
        return scroll(l);
    }

    static final class AndroidDecoder implements ObjZipImport.Decoder {
        public int[] size(byte[] d) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            return o.outWidth > 0 && o.outHeight > 0 ? new int[]{o.outWidth, o.outHeight} : null;
        }
        public AtlasPack.Item decode(byte[] d, int sample) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = Math.max(1, sample);
            Bitmap b = BitmapFactory.decodeByteArray(d, 0, d.length, o);
            if (b == null) return null;
            int w = b.getWidth(), h = b.getHeight();
            int[] px = new int[w * h];
            b.getPixels(px, 0, w, 0, 0, w, h);
            b.recycle();
            return new AtlasPack.Item(w, h, px);
        }
        public byte[] encodePng(int[] px, int w, int h) {
            Bitmap b = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, bo);
            b.recycle();
            return bo.toByteArray();
        }
    }

    void loadObjZip(final Uri u) {
        final LinearLayout l = vbox();
        final CheckBox flip = new CheckBox(this);
        flip.setText("Depan model = -Z (Roblox/Blender). Matikan jika depan = +Z");
        flip.setChecked(true);
        flip.setTextColor(C_TEXT);
        final CheckBox auto = new CheckBox(this);
        auto.setText("Auto-rig humanoid (kepala, tangan, kaki)");
        auto.setChecked(true);
        auto.setTextColor(C_TEXT);
        final EditText hh = numField("30"), at = numField(lowMem ? "1024" : "2048"), pd = numField("4");
        final EditText tor = numField("20"), neck = numField("80"), hip = numField("47");
        l.addView(flip); l.addView(auto);
        l.addView(label("Tinggi model (px, 30 ≈ tinggi pemain)")); l.addView(hh);
        l.addView(label("Ukuran atlas maksimum (px: 512/1024/2048/4096)")); l.addView(at);
        l.addView(label("Padding bleed antar tekstur (px)")); l.addView(pd);
        l.addView(label("Lebar badan setengah (% tinggi)")); l.addView(tor);
        l.addView(label("Tinggi leher (% tinggi)")); l.addView(neck);
        l.addView(label("Tinggi pinggul (% tinggi)")); l.addView(hip);
        new AlertDialog.Builder(this).setTitle("Opsi ZIP OBJ → YSM").setView(scroll(l))
            .setPositiveButton("Susun atlas & buat model", (d, w) -> {
                final ObjImport.Opts op = new ObjImport.Opts();
                op.flipX = flip.isChecked(); op.flipZ = !flip.isChecked();
                op.autoRig = auto.isChecked();
                int atl = 2048, pad = 4;
                try {
                    op.targetHeight = Double.parseDouble(hh.getText().toString());
                    op.torsoHalf = Double.parseDouble(tor.getText().toString()) / 100;
                    op.neckY = Double.parseDouble(neck.getText().toString()) / 100;
                    op.hipY = Double.parseDouble(hip.getText().toString()) / 100;
                    atl = Integer.parseInt(at.getText().toString().trim());
                    pad = Integer.parseInt(pd.getText().toString().trim());
                } catch (Exception ignored) { }
                final int atlas = Math.max(256, Math.min(4096, atl)), padding = Math.max(0, Math.min(16, pad));
                setStatus("Membaca ZIP OBJ…");
                new Thread(() -> {
                    try {
                        InputStream in = getContentResolver().openInputStream(u);
                        java.util.LinkedHashMap<String, byte[]> files = ObjZipImport.readZip(in);
                        in.close();
                        runOnUiThread(() -> setStatus("Menyusun atlas tekstur…"));
                        ObjZipImport.Result r = ObjZipImport.convert(files, new AndroidDecoder(), atlas, padding);
                        files = null;
                        op.texW = r.atlasW; op.texH = r.atlasH;
                        Model m = r.obj.build(op);
                        final Project old = st.proj;
                        final Project np = Project.empty(m, r.atlasPng);
                        np.name = "obj_atlas";
                        int copied = 0;
                        if (old != null) copied = np.importAnimationsFrom(old);
                        np.parseAnimFiles();
                        final int cp = copied;
                        final String sum = r.objCount + " OBJ, " + r.texCount + " tekstur + " + r.solidCount + " warna → atlas " + r.atlasW + "×" + r.atlasH
                            + " (terisi " + Math.round(r.fill * 100) + "%" + (r.scale < 0.999 ? ", diperkecil " + Math.round(r.scale * 100) + "%" : "") + ")"
                            + (r.warnings.isEmpty() ? "" : "\n⚠ " + android.text.TextUtils.join("\n⚠ ", r.warnings));
                        runOnUiThread(() -> {
                            openProject(np);
                            rd.markTextureDirty();
                            setStatus("Atlas siap");
                            new AlertDialog.Builder(this).setTitle("Selesai").setMessage(sum + (cp > 0 ? "\nAnimasi proyek sebelumnya disalin (" + cp + " file)." : "") + "\n\nSimpan lewat tombol Simpan ZIP.").setPositiveButton("OK", null).show();
                        });
                    } catch (Throwable t) {
                        final String msg = String.valueOf(t);
                        runOnUiThread(() -> { toast("Gagal: " + msg); setStatus("Gagal"); });
                    }
                }).start();
            }).setNegativeButton("Batal", null).show();
    }

    void loadObj(final Uri u) {
        setStatus("Membaca OBJ…");
        new Thread(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(u);
                final ObjImport o = ObjImport.parse(new java.io.BufferedInputStream(in, 1 << 16));
                in.close();
                runOnUiThread(() -> objDialog(o));
            } catch (Throwable t) {
                final String m = String.valueOf(t);
                runOnUiThread(() -> toast("OBJ gagal: " + m));
            }
        }).start();
    }

    void objDialog(final ObjImport o) {
        final LinearLayout l = vbox();
        l.addView(label(o.faceCount() + " face, " + o.groupCount() + " grup"));
        final CheckBox flip = new CheckBox(this);
        flip.setText("Depan model = -Z (Roblox/Blender). Matikan jika depan = +Z");
        flip.setChecked(true);
        flip.setTextColor(C_TEXT);
        final CheckBox auto = new CheckBox(this);
        auto.setText("Auto-rig humanoid (kepala, tangan, kaki)");
        auto.setChecked(true);
        auto.setTextColor(C_TEXT);
        final EditText hh = numField("30");
        final EditText tor = numField("20"), neck = numField("80"), hip = numField("47");
        l.addView(flip); l.addView(auto);
        l.addView(label("Tinggi model (px, 30 ≈ tinggi pemain)")); l.addView(hh);
        l.addView(label("Lebar badan setengah (% tinggi)")); l.addView(tor);
        l.addView(label("Tinggi leher (% tinggi)")); l.addView(neck);
        l.addView(label("Tinggi pinggul (% tinggi)")); l.addView(hip);
        new AlertDialog.Builder(this).setTitle("Opsi impor OBJ").setView(scroll(l))
            .setPositiveButton("Buat model", (d, w) -> {
                final ObjImport.Opts op = new ObjImport.Opts();
                op.flipX = flip.isChecked(); op.flipZ = !flip.isChecked();
                op.autoRig = auto.isChecked();
                try {
                    op.targetHeight = Double.parseDouble(hh.getText().toString());
                    op.torsoHalf = Double.parseDouble(tor.getText().toString()) / 100;
                    op.neckY = Double.parseDouble(neck.getText().toString()) / 100;
                    op.hipY = Double.parseDouble(hip.getText().toString()) / 100;
                } catch (Exception ignored) { }
                setStatus("Membangun model dari OBJ…");
                new Thread(() -> {
                    try {
                        Model m = o.build(op);
                        final Project old = st.proj;
                        final Project np = Project.empty(m, null);
                        np.name = "obj_model";
                        int copied = 0;
                        if (old != null) { copied = np.importAnimationsFrom(old); }
                        np.parseAnimFiles();
                        final int cp = copied;
                        runOnUiThread(() -> { openProject(np); toast("Model OBJ siap" + (cp > 0 ? ", animasi dari proyek sebelumnya disalin (" + cp + " file)" : "") + ". Tambah tekstur lewat tab Model."); });
                    } catch (Throwable t) {
                        final String msg = String.valueOf(t);
                        runOnUiThread(() -> toast("Gagal: " + msg));
                    }
                }).start();
            }).setNegativeButton("Batal", null).show();
    }

    void replaceTexture(Uri u) {
        if (st.proj == null) { toast("Muat model dulu"); return; }
        try {
            InputStream in = getContentResolver().openInputStream(u);
            byte[] b = Project.readAll(in);
            in.close();
            st.proj.setTexture(b);
            rd.markTextureDirty();
            toast("Tekstur diganti");
        } catch (Throwable t) { toast("Gagal: " + t); }
    }

    Bitmap decodeTexture() {
        byte[] b = st.proj == null ? null : st.proj.files.get(st.proj.texPath);
        if (b == null) {
            Bitmap w = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
            w.eraseColor(0xFFD0D4DC);
            return w;
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        int max = lowMem ? 1024 : 2048;
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / s > max) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        Bitmap r = BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (r == null) { r = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888); r.eraseColor(0xFFD0D4DC); }
        return r;
    }

    // ------------------------------------------------------------------ referensi
    void loadImage(Uri u) {
        try {
            releaseVideo();
            InputStream in = getContentResolver().openInputStream(u);
            byte[] b = Project.readAll(in);
            in.close();
            rd.setBackground(decodeScaled(b, 1280));
            tvVideo.setText("foto referensi dimuat");
        } catch (Throwable t) { toast("Gagal: " + t); }
    }

    Bitmap decodeScaled(byte[] b, int max) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / s > max) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        return BitmapFactory.decodeByteArray(b, 0, b.length, o);
    }

    void releaseVideo() {
        videoSync = false;
        if (mmr != null) { try { mmr.release(); } catch (Throwable ignored) { } mmr = null; }
        videoUri = null; videoDurMs = 0;
    }

    void loadVideo(Uri u) {
        releaseVideo();
        try {
            mmr = new MediaMetadataRetriever();
            mmr.setDataSource(this, u);
            String d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            videoDurMs = d == null ? 0 : Long.parseLong(d);
            videoUri = u;
            tvVideo.setText("video " + (videoDurMs / 1000.0) + " dtk — geser slider");
            requestFrame(0);
        } catch (Throwable t) { toast("Video gagal: " + t); releaseVideo(); }
    }

    void syncVideo() {
        if (mmr == null || !videoSync) return;
        double t = st.edit != null ? st.edit.effectiveTime(st.time) : st.time;
        long ms = (long) ((videoOffset + t * videoRate) * 1000);
        ms = Math.max(0, Math.min(videoDurMs, ms));
        requestFrame(ms);
    }

    void requestFrame(final long ms) {
        if (mmr == null) return;
        framePending = ms;
        if (frameBusy) return;
        frameBusy = true;
        final MediaMetadataRetriever r = mmr;
        new Thread(() -> {
            try {
                while (framePending >= 0) {
                    long m = framePending;
                    framePending = -1;
                    Bitmap bm = r.getFrameAtTime(m * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (bm != null) {
                        int mw = 720;
                        if (Math.max(bm.getWidth(), bm.getHeight()) > mw) {
                            float f = (float) mw / Math.max(bm.getWidth(), bm.getHeight());
                            bm = Bitmap.createScaledBitmap(bm, Math.max(1, (int) (bm.getWidth() * f)), Math.max(1, (int) (bm.getHeight() * f)), true);
                        }
                        rd.setBackground(bm);
                        final long mm = m;
                        runOnUiThread(() -> tvVideo.setText(String.format(java.util.Locale.US, "video %.2f / %.2f s", mm / 1000.0, videoDurMs / 1000.0)));
                    }
                }
            } catch (Throwable ignored) {
            } finally { frameBusy = false; }
        }).start();
    }

    // ------------------------------------------------------------------ util
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    void setStatus(String s) { if (status != null) status.setText(s); }

    @Override protected void onPause() { super.onPause(); gl.onPause(); }
    @Override protected void onResume() { super.onResume(); gl.onResume(); }
    @Override protected void onDestroy() { super.onDestroy(); releaseVideo(); ui.removeCallbacksAndMessages(null); }
}
