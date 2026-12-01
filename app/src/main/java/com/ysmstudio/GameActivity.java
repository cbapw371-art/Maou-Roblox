package com.ysmstudio;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

/** Game "YSM World": memuat peta .rbxl asli Roblox, lalu HUD ala Roblox (logo, menu/chat/mic, joystick, lompat, menu Esc dengan emote). */
public class GameActivity extends Activity {
    public static final String EXTRA_MAP = "map";

    GLSurfaceView gl;
    GameRenderer rd;
    Avatar avatar;
    FrameLayout root, hud;
    LinearLayout loading;
    TextView loadText, loadSub;
    TextView info, tag;
    View menuView;
    EmoteWheel wheel;
    LinearLayout chatBox, chatLog;
    EditText chatIn;
    FrameLayout chatHolder;
    ScrollView chatScroll;
    SharedPreferences pr;
    float dp;
    boolean low, showFps = true, micOn = false, chatOpen = false, menuOpen = false;
    float sens = 1f;
    String mapTitle = "";
    volatile boolean dead;
    final android.os.Handler ui = new android.os.Handler();
    final ArrayList<String> chatLines = new ArrayList<>();

    int px(float v) { return (int) (v * dp + 0.5f); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        pr = getSharedPreferences("ysmworld", 0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        immersive();
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        low = am.isLowRamDevice() || am.getMemoryClass() <= 128;
        sens = pr.getFloat("sens", 1f);
        showFps = pr.getBoolean("fps", true);

        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0E1116);
        loading = new LinearLayout(this);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setGravity(Gravity.CENTER);
        TextView t1 = tv("YSM WORLD", 26, 0xFFFFFFFF, true);
        t1.setGravity(Gravity.CENTER);
        loading.addView(t1);
        loadText = tv("Menyiapkan…", 15, 0xFFE6E9EF, false);
        loadText.setGravity(Gravity.CENTER);
        loadText.setPadding(0, px(14), 0, px(4));
        loading.addView(loadText);
        loadSub = tv("", 12, 0xFF8E95A3, false);
        loadSub.setGravity(Gravity.CENTER);
        loading.addView(loadSub);
        root.addView(loading, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        ui.post(spin);

        String id = getIntent().getStringExtra(EXTRA_MAP);
        if (id == null) id = "alpine";
        final Maps.Info mi = Maps.find(this, id);
        if (mi == null) { Toast.makeText(this, "Peta tidak ditemukan", Toast.LENGTH_LONG).show(); finish(); return; }
        mapTitle = mi.title;
        loadText.setText("Memuat " + mi.title + "…");
        new Thread(() -> loadMap(mi), "map-loader").start();
    }

    int dots = 0;
    final Runnable spin = new Runnable() {
        public void run() {
            if (loading == null || loading.getParent() == null) return;
            dots = (dots + 1) % 4;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < dots; i++) sb.append('.');
            if (stage != null) loadSub.setText(stage + sb);
            ui.postDelayed(this, 400);
        }
    };
    volatile String stage = "Membaca file";

    void loadMap(Maps.Info mi) {
        try {
            long t0 = System.currentTimeMillis();
            stage = "Membaca file";
            byte[] data = Maps.read(this, mi);
            if (dead) return;
            stage = "Membuka format Roblox (" + (data.length / 1048576) + " MB)";
            RbxlFile f = RbxlFile.parse(data);
            data = null;
            if (dead) return;
            stage = "Menyusun dunia (" + f.n + " objek)";
            final RbxlWorld w = new RbxlWorld(f);
            final Avatar av = Avatar.load(this);
            android.util.Log.i("YSMWorld", "Peta " + mi.title + " dimuat dalam " + (System.currentTimeMillis() - t0) + " ms, objek=" + f.n);
            runOnUiThread(() -> { if (!dead) start(w, av); });
        } catch (final Throwable t) {
            android.util.Log.e("YSMWorld", "Gagal memuat peta", t);
            final String m = t instanceof OutOfMemoryError ? "Memori tidak cukup untuk peta ini. Tutup aplikasi lain lalu coba lagi." : String.valueOf(t);
            runOnUiThread(() -> {
                loadText.setText("Gagal memuat peta");
                loadSub.setText(m);
                stage = null;
            });
        }
    }

    void start(RbxlWorld w, Avatar av) {
        avatar = av;
        rd = new GameRenderer(av, w, low);
        rd.quality = pr.getInt("quality", low ? 0 : 1);
        rd.shadowMode = pr.getInt("shadow", low ? 0 : 1);
        rd.viewCells = pr.getInt("view", low ? 3 : 4);

        gl = new GLSurfaceView(this);
        gl.setEGLContextClientVersion(2);
        gl.setEGLConfigChooser(new SafeConfig());
        gl.setPreserveEGLContextOnPause(true);
        gl.setRenderer(rd);
        if (low) gl.getHolder().setFixedSize(Math.max(480, (int) (getResources().getDisplayMetrics().widthPixels * 0.7)), Math.max(270, (int) (getResources().getDisplayMetrics().heightPixels * 0.7)));
        root.addView(gl, 0, new FrameLayout.LayoutParams(-1, -1));
        gl.setOnTouchListener(new CamTouch());

        hud = new FrameLayout(this);
        root.addView(hud, new FrameLayout.LayoutParams(-1, -1));
        buildHud();
        root.removeView(loading);
        loading = null;
        ui.post(tick);
        if (av.emotes.isEmpty()) Toast.makeText(this, "Avatar belum punya emote. Buat di YSM Studio lalu 'Jadikan avatar game'.", Toast.LENGTH_LONG).show();
    }

    // ---------------------------------------------------------------- HUD
    void buildHud() {
        // logo (milik sendiri) + pil [menu][chat][mic] di kiri atas ala Roblox
        Ico.V logo = new Ico.V(this, Ico.LOGO);
        logo.color = 0xFFFFFFFF; logo.bg = 0x99202328; logo.circle = true; logo.scale = 0.34f;
        logo.setOnClickListener(v -> openMenu(0));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(40), px(40), Gravity.TOP | Gravity.START);
        lp.setMargins(px(10), px(8), 0, 0);
        hud.addView(logo, lp);

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setBackground(round(0x99202328, 20));
        pill.setGravity(Gravity.CENTER_VERTICAL);
        final Ico.V bMenu = pbtn(Ico.MENU), bChat = pbtn(Ico.CHAT), bMic = pbtn(Ico.MIC_OFF);
        bMenu.setOnClickListener(v -> openMenu(0));
        bChat.setOnClickListener(v -> toggleChat());
        bMic.setOnClickListener(v -> {
            micOn = !micOn;
            bMic.set(micOn ? Ico.MIC : Ico.MIC_OFF);
            Toast.makeText(this, micOn ? "Obrolan suara: tampilan saja (belum ada koneksi)" : "Mikrofon mati", Toast.LENGTH_SHORT).show();
        });
        pill.addView(bMenu, new LinearLayout.LayoutParams(px(40), px(40)));
        pill.addView(bChat, new LinearLayout.LayoutParams(px(40), px(40)));
        pill.addView(bMic, new LinearLayout.LayoutParams(px(40), px(40)));
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(-2, px(40), Gravity.TOP | Gravity.START);
        pp.setMargins(px(56), px(8), 0, 0);
        hud.addView(pill, pp);

        // jendela chat lokal
        chatHolder = new FrameLayout(this);
        chatHolder.setVisibility(View.GONE);
        chatBox = new LinearLayout(this);
        chatBox.setOrientation(LinearLayout.VERTICAL);
        chatBox.setBackground(round(0x88000000, 10));
        chatScroll = new ScrollView(this);
        chatLog = new LinearLayout(this);
        chatLog.setOrientation(LinearLayout.VERTICAL);
        chatLog.setPadding(px(8), px(6), px(8), px(6));
        chatScroll.addView(chatLog);
        chatBox.addView(chatScroll, new LinearLayout.LayoutParams(-1, px(96)));
        chatIn = new EditText(this);
        chatIn.setHint("Ketuk untuk mengobrol");
        chatIn.setHintTextColor(0xFFA0A6B2);
        chatIn.setTextColor(0xFFFFFFFF);
        chatIn.setTextSize(13);
        chatIn.setSingleLine(true);
        chatIn.setInputType(InputType.TYPE_CLASS_TEXT);
        chatIn.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        chatIn.setBackground(round(0x55FFFFFF, 8));
        chatIn.setPadding(px(10), px(4), px(10), px(4));
        chatIn.setOnEditorActionListener((v, a, e) -> { sendChat(); return true; });
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(-1, px(34));
        il.setMargins(px(6), 0, px(6), px(6));
        chatBox.addView(chatIn, il);
        chatHolder.addView(chatBox, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(px(270), -2, Gravity.TOP | Gravity.START);
        cp.setMargins(px(10), px(54), 0, 0);
        hud.addView(chatHolder, cp);
        addChat("Sistem", "Selamat datang di " + mapTitle + "!");

        // joystick (lebih kecil) dan lompat
        Joystick joy = new Joystick(this);
        FrameLayout.LayoutParams jl = new FrameLayout.LayoutParams(px(118), px(118), Gravity.BOTTOM | Gravity.START);
        jl.setMargins(px(22), 0, 0, px(18));
        hud.addView(joy, jl);

        JumpBtn jump = new JumpBtn(this);
        FrameLayout.LayoutParams jp = new FrameLayout.LayoutParams(px(62), px(62), Gravity.BOTTOM | Gravity.END);
        jp.setMargins(0, 0, px(34), px(34));
        jump.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) { rd.jumpReq = true; v.setAlpha(0.6f); }
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) v.setAlpha(1f);
            return true;
        });
        hud.addView(jump, jp);

        // nama pemain di atas kepala
        tag = tv(avatar.name, 12, 0xFFFFFFFF, true);
        tag.setShadowLayer(4, 0, 0, 0xFF000000);
        tag.setGravity(Gravity.CENTER);
        tag.setVisibility(View.INVISIBLE);
        hud.addView(tag, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));

        info = tv("", 10, 0xFFFFFFFF, false);
        info.setShadowLayer(3, 0, 0, 0xFF000000);
        info.setGravity(Gravity.END);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        ip.setMargins(0, px(8), px(12), 0);
        hud.addView(info, ip);
    }

    Ico.V pbtn(int t) {
        Ico.V v = new Ico.V(this, t);
        v.color = 0xFFFFFFFF;
        v.scale = 0.38f;
        return v;
    }

    final Runnable tick = new Runnable() {
        public void run() {
            if (rd == null || dead) return;
            info.setVisibility(showFps ? View.VISIBLE : View.GONE);
            info.setText(Math.round(rd.fps) + " FPS\n" + rd.posText);
            if (rd.tagOn && !menuOpen) {
                tag.setVisibility(View.VISIBLE);
                tag.measure(0, 0);
                float sx = rd.tagX / rd.vw * hud.getWidth(), sy = rd.tagY / rd.vh * hud.getHeight();
                tag.setTranslationX(sx - tag.getMeasuredWidth() / 2f);
                tag.setTranslationY(sy - tag.getMeasuredHeight());
            } else tag.setVisibility(View.INVISIBLE);
            ui.postDelayed(this, 60);
        }
    };

    // ---------------------------------------------------------------- chat
    void toggleChat() {
        chatOpen = !chatOpen;
        chatHolder.setVisibility(chatOpen ? View.VISIBLE : View.GONE);
        if (chatOpen) { chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN)); }
        else hideKb();
    }

    void sendChat() {
        String s = chatIn.getText().toString().trim();
        chatIn.setText("");
        if (s.isEmpty()) { hideKb(); return; }
        addChat(avatar.name, s);
        if (s.equalsIgnoreCase("/reset")) rd.resetReq = true;
        else if (s.toLowerCase().startsWith("/e ")) {
            String q = s.substring(3).trim().toLowerCase();
            for (int i = 0; i < avatar.emotes.size(); i++) if (avatar.emotes.get(i).label.toLowerCase().contains(q) || avatar.emotes.get(i).id.toLowerCase().contains(q)) { rd.emoteReq = i; break; }
        }
        hideKb();
    }

    void addChat(String who, String msg) {
        TextView t = tv(who + ": " + msg, 12, 0xFFFFFFFF, false);
        t.setShadowLayer(2, 0, 0, 0xFF000000);
        chatLog.addView(t);
        if (chatLog.getChildCount() > 40) chatLog.removeViewAt(0);
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    void hideKb() {
        try {
            InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            im.hideSoftInputFromWindow(chatIn.getWindowToken(), 0);
            chatIn.clearFocus();
        } catch (Throwable ignored) { }
        immersive();
    }

    // ---------------------------------------------------------------- menu Esc
    static final String[] TABS = {"Pemain", "Emote", "Pengaturan", "Bantuan", "Keluar"};
    LinearLayout tabRow, content;
    int curTab = 0;

    void openMenu(int tab) {
        if (menuOpen) { selectTab(tab); return; }
        menuOpen = true;
        hideKb();
        FrameLayout m = new FrameLayout(this);
        m.setBackgroundColor(0xCC0B0D12);
        m.setClickable(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-1, -1);
        cl.setMargins(px(60), px(8), px(60), px(10));
        m.addView(col, cl);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackground(round(0xEE1E2128, 12));
        tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < TABS.length; i++) {
            final int ti = i;
            TextView t = tv(TABS[i], 13, 0xFFB5BBC8, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(px(14), 0, px(14), 0);
            t.setOnClickListener(v -> selectTab(ti));
            tabRow.addView(t, new LinearLayout.LayoutParams(-2, px(42)));
        }
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(tabRow);
        top.addView(hs, new LinearLayout.LayoutParams(0, -2, 1));
        Ico.V close = new Ico.V(this, Ico.CLOSE);
        close.scale = 0.3f;
        close.setOnClickListener(v -> closeMenu());
        top.addView(close, new LinearLayout.LayoutParams(px(42), px(42)));
        col.addView(top, new LinearLayout.LayoutParams(-1, px(42)));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(round(0xE61A1D23, 12));
        LinearLayout.LayoutParams ccl = new LinearLayout.LayoutParams(-1, 0, 1);
        ccl.topMargin = px(6);
        col.addView(content, ccl);

        menuView = m;
        root.addView(m, new FrameLayout.LayoutParams(-1, -1));
        selectTab(tab);
    }

    void closeMenu() {
        if (!menuOpen) return;
        menuOpen = false;
        root.removeView(menuView);
        menuView = null;
        wheel = null;
        immersive();
    }

    void selectTab(int i) {
        curTab = i;
        for (int k = 0; k < tabRow.getChildCount(); k++) {
            TextView t = (TextView) tabRow.getChildAt(k);
            boolean on = k == i;
            t.setTextColor(on ? 0xFFFFFFFF : 0xFFB5BBC8);
            t.setBackground(on ? round(0xFF3A3F4A, 10) : null);
        }
        content.removeAllViews();
        wheel = null;
        switch (i) {
            case 0: tabPlayers(); break;
            case 1: tabEmote(); break;
            case 2: tabSettings(); break;
            case 3: tabHelp(); break;
            default: tabLeave(); break;
        }
    }

    void tabPlayers() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(16), px(12), px(16), px(12));
        r.setBackground(round(0x33FFFFFF, 10));
        Ico.V av = new Ico.V(this, Ico.AVATAR);
        av.bg = 0xFF3A3F4A; av.circle = true; av.scale = 0.34f;
        r.addView(av, new LinearLayout.LayoutParams(px(44), px(44)));
        LinearLayout n = new LinearLayout(this);
        n.setOrientation(LinearLayout.VERTICAL);
        n.setPadding(px(12), 0, 0, 0);
        n.addView(tv(avatar.name, 15, 0xFFFFFFFF, true));
        n.addView(tv("Kamu • peta: " + mapTitle, 12, 0xFF9AA1AF, false));
        r.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
        rl.setMargins(px(14), px(14), px(14), px(8));
        content.addView(r, rl);
        TextView note = tv("Mode 1 pemain (offline). Multiplayer lewat hotspot/internet akan menyusul.", 12, 0xFF8E95A3, false);
        note.setPadding(px(18), px(4), px(18), 0);
        content.addView(note);
        View sp = new View(this);
        content.addView(sp, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView reset = btn("Reset Karakter", 0xFF3A3F4A);
        reset.setOnClickListener(v -> { rd.resetReq = true; closeMenu(); });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, px(40));
        bl.setMargins(px(14), 0, px(14), px(14));
        content.addView(reset, bl);
    }

    void tabEmote() {
        wheel = new EmoteWheel(this);
        content.addView(wheel, new LinearLayout.LayoutParams(-1, -1));
    }

    void tabSettings() {
        ScrollView sv = new ScrollView(this);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(10), px(16), px(14));
        sv.addView(l);
        content.addView(sv, new LinearLayout.LayoutParams(-1, -1));

        l.addView(label("Kualitas grafis"));
        l.addView(seg(new String[]{"Rendah", "Sedang", "Tinggi"}, rd.quality, i -> { rd.quality = i; pr.edit().putInt("quality", i).apply(); }));
        l.addView(label("Bayangan"));
        l.addView(seg(new String[]{"Mati", "Sedang", "Tajam"}, rd.shadowMode, i -> { rd.shadowMode = i; pr.edit().putInt("shadow", i).apply(); }));
        final TextView vt = label("Jarak render: " + rd.viewCells * 128 + " stud");
        l.addView(vt);
        SeekBar vs = new SeekBar(this);
        vs.setMax(5);
        vs.setProgress(rd.viewCells - 1);
        vs.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) { int c = p + 1; rd.viewCells = c; vt.setText("Jarak render: " + c * 128 + " stud"); if (u) pr.edit().putInt("view", c).apply(); }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        l.addView(vs);
        final TextView st = label("Sensitivitas kamera: " + Math.round(sens * 100) + "%");
        l.addView(st);
        SeekBar ss = new SeekBar(this);
        ss.setMax(150);
        ss.setProgress((int) (sens * 100) - 25);
        ss.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) { sens = (p + 25) / 100f; st.setText("Sensitivitas kamera: " + (p + 25) + "%"); if (u) pr.edit().putFloat("sens", sens).apply(); }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        l.addView(ss);
        l.addView(label("Tampilkan FPS & posisi"));
        l.addView(seg(new String[]{"Mati", "Hidup"}, showFps ? 1 : 0, i -> { showFps = i == 1; pr.edit().putBoolean("fps", showFps).apply(); }));
        TextView n = tv("Perubahan berlaku langsung. Jika patah-patah: turunkan kualitas, matikan bayangan, atau kecilkan jarak render.", 11, 0xFF8E95A3, false);
        n.setPadding(0, px(10), 0, 0);
        l.addView(n);
    }

    void tabHelp() {
        ScrollView sv = new ScrollView(this);
        TextView t = tv("• Joystick kiri = jalan/lari, tombol panah = lompat\n• Geser layar = putar kamera, cubit dua jari = zoom\n• Menu → Emote = roda emote (extra animasi avatarmu)\n• Obrolan: tombol gelembung. Ketik /reset untuk kembali ke titik awal, /e <nama> untuk emote\n• Peta dimuat langsung dari file .rbxl Roblox. Terrain, part, wedge, silinder dan bola tampil asli; MeshPart/Union tampil sebagai bentuk perkiraan karena model aslinya ada di server Roblox\n• Ganti avatar: Beranda → Avatar. Buat emote/animasi: YSM Studio", 13, 0xFFD5D9E2, false);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(px(18), px(14), px(18), px(14));
        sv.addView(t);
        content.addView(sv, new LinearLayout.LayoutParams(-1, -1));
    }

    void tabLeave() {
        content.setGravity(Gravity.CENTER);
        TextView t = tv("Keluar dari " + mapTitle + "?", 16, 0xFFFFFFFF, true);
        t.setGravity(Gravity.CENTER);
        content.addView(t);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        TextView stay = btn("Lanjut main", 0xFF3A3F4A);
        stay.setOnClickListener(v -> closeMenu());
        TextView leave = btn("Keluar", 0xFFD13B3B);
        leave.setOnClickListener(v -> finish());
        TextView reset = btn("Reset karakter", 0xFF3A3F4A);
        reset.setOnClickListener(v -> { rd.resetReq = true; closeMenu(); });
        row.addView(stay, new LinearLayout.LayoutParams(px(140), px(42)));
        row.addView(spaceW(10));
        row.addView(reset, new LinearLayout.LayoutParams(px(140), px(42)));
        row.addView(spaceW(10));
        row.addView(leave, new LinearLayout.LayoutParams(px(140), px(42)));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2);
        rl.topMargin = px(16);
        content.addView(row, rl);
    }

    interface IntCb { void on(int i); }

    View seg(String[] names, int sel, final IntCb cb) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] ts = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            TextView t = tv(names[i], 13, 0xFFFFFFFF, true);
            t.setGravity(Gravity.CENTER);
            t.setBackground(round(i == sel ? 0xFF2C7BFF : 0xFF2E333D, 8));
            t.setOnClickListener(v -> {
                for (int j = 0; j < ts.length; j++) ts[j].setBackground(round(j == k ? 0xFF2C7BFF : 0xFF2E333D, 8));
                cb.on(k);
            });
            ts[i] = t;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(36), 1);
            lp.setMargins(px(2), 0, px(2), 0);
            row.addView(t, lp);
        }
        return row;
    }

    TextView label(String s) {
        TextView t = tv(s, 13, 0xFFC5CAD6, true);
        t.setPadding(0, px(10), 0, px(4));
        return t;
    }

    View spaceW(int w) { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(px(w), 1)); return v; }

    TextView btn(String s, int col) {
        TextView t = tv(s, 14, 0xFFFFFFFF, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(col, 10));
        return t;
    }

    TextView tv(String s, int sp, int col, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(col);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    GradientDrawable round(int c, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(px(r)); return g; }

    void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override public void onBackPressed() {
        if (rd == null) { finish(); return; }
        if (menuOpen) closeMenu(); else openMenu(0);
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) immersive(); }
    @Override protected void onResume() { super.onResume(); if (gl != null) gl.onResume(); }
    @Override protected void onPause() { super.onPause(); if (gl != null) gl.onPause(); }
    @Override protected void onDestroy() { dead = true; ui.removeCallbacksAndMessages(null); if (rd != null) rd.release(); super.onDestroy(); }

    /** Coba RGB888+depth16, lalu RGB565+depth16, lalu apa saja yang ada: tidak pernah gagal 'No config chosen'. */
    static final class SafeConfig implements GLSurfaceView.EGLConfigChooser {
        public javax.microedition.khronos.egl.EGLConfig chooseConfig(javax.microedition.khronos.egl.EGL10 egl, javax.microedition.khronos.egl.EGLDisplay d) {
            int[][] tries = {{8, 8, 8, 16}, {5, 6, 5, 16}, {8, 8, 8, 24}, {5, 6, 5, 0}};
            for (int[] t : tries) {
                int[] spec = {javax.microedition.khronos.egl.EGL10.EGL_RED_SIZE, t[0], javax.microedition.khronos.egl.EGL10.EGL_GREEN_SIZE, t[1], javax.microedition.khronos.egl.EGL10.EGL_BLUE_SIZE, t[2],
                    javax.microedition.khronos.egl.EGL10.EGL_DEPTH_SIZE, t[3], javax.microedition.khronos.egl.EGL10.EGL_RENDERABLE_TYPE, 4, javax.microedition.khronos.egl.EGL10.EGL_NONE};
                int[] n = new int[1];
                javax.microedition.khronos.egl.EGLConfig[] cfg = new javax.microedition.khronos.egl.EGLConfig[1];
                if (egl.eglChooseConfig(d, spec, cfg, 1, n) && n[0] > 0) return cfg[0];
            }
            int[] any = {javax.microedition.khronos.egl.EGL10.EGL_DEPTH_SIZE, 16, javax.microedition.khronos.egl.EGL10.EGL_RENDERABLE_TYPE, 4, javax.microedition.khronos.egl.EGL10.EGL_NONE};
            int[] n = new int[1];
            javax.microedition.khronos.egl.EGLConfig[] cfg = new javax.microedition.khronos.egl.EGLConfig[1];
            egl.eglChooseConfig(d, any, cfg, 1, n);
            return cfg[0];
        }
    }

    // ---- sentuhan kamera: 1 jari putar, 2 jari cubit zoom ----
    final class CamTouch implements View.OnTouchListener {
        float lx, ly, pd;
        boolean two;
        public boolean onTouch(View v, MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) { lx = e.getX(); ly = e.getY(); two = false; if (chatOpen && chatIn.hasFocus()) hideKb(); }
            else if (a == MotionEvent.ACTION_POINTER_DOWN && e.getPointerCount() == 2) { two = true; pd = dist(e); }
            else if (a == MotionEvent.ACTION_MOVE) {
                if (e.getPointerCount() >= 2) {
                    float d = dist(e);
                    if (pd > 1) rd.camZoom += (d - pd) / Math.max(200f, v.getHeight()) * 1.2f;
                    pd = d;
                } else if (!two) {
                    rd.camDYaw += (e.getX() - lx) * 0.30f * sens;
                    rd.camDPitch += (e.getY() - ly) * 0.25f * sens;
                    lx = e.getX(); ly = e.getY();
                }
            } else if (a == MotionEvent.ACTION_POINTER_UP) { two = true; }
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { two = false; }
            return true;
        }
        float dist(MotionEvent e) { float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1); return (float) Math.sqrt(dx * dx + dy * dy); }
    }

    // ---- joystick ----
    final class Joystick extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float kx, ky;
        boolean down;
        Joystick(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, R = Math.min(cx, cy) * 0.94f;
            p.setStyle(Paint.Style.FILL); p.setColor(0x30FFFFFF); c.drawCircle(cx, cy, R, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(px(1.5f)); p.setColor(0x77FFFFFF); c.drawCircle(cx, cy, R, p);
            p.setStyle(Paint.Style.FILL); p.setColor(down ? 0xCCFFFFFF : 0x88FFFFFF);
            c.drawCircle(cx + kx * R * 0.62f, cy + ky * R * 0.62f, R * 0.34f, p);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, R = Math.min(cx, cy) * 0.94f;
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { down = false; kx = ky = 0; rd.jx = 0; rd.jy = 0; invalidate(); return true; }
            down = true;
            float dx = (e.getX() - cx) / (R * 0.62f), dy = (e.getY() - cy) / (R * 0.62f);
            float l = (float) Math.sqrt(dx * dx + dy * dy);
            if (l > 1) { dx /= l; dy /= l; }
            kx = dx; ky = dy;
            rd.jx = dx; rd.jy = -dy;
            invalidate();
            return true;
        }
    }

    // ---- tombol lompat ----
    static final class JumpBtn extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        JumpBtn(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2, R = Math.min(w, h) / 2 - 2;
            p.setStyle(Paint.Style.FILL); p.setColor(0x44FFFFFF); c.drawCircle(cx, cy, R, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(R * 0.07f); p.setColor(0x99FFFFFF); c.drawCircle(cx, cy, R, p);
            p.setStyle(Paint.Style.FILL); p.setColor(0xEEFFFFFF);
            Path t = new Path();
            t.moveTo(cx, cy - R * 0.45f); t.lineTo(cx + R * 0.42f, cy + R * 0.05f); t.lineTo(cx + R * 0.16f, cy + R * 0.05f);
            t.lineTo(cx + R * 0.16f, cy + R * 0.45f); t.lineTo(cx - R * 0.16f, cy + R * 0.45f); t.lineTo(cx - R * 0.16f, cy + R * 0.05f);
            t.lineTo(cx - R * 0.42f, cy + R * 0.05f); t.close();
            c.drawPath(t, p);
        }
    }

    // ---- roda emote ala Roblox, tertanam di tab Emote ----
    final class EmoteWheel extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int page = 0, hover = -1;
        static final int PER = 8;
        EmoteWheel(Context c) { super(c); }
        int count() { return avatar.emotes.size(); }
        int pages() { return Math.max(1, (count() + PER - 1) / PER); }
        float R() { return Math.min(getWidth(), getHeight()) * 0.47f; }
        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, R = R(), r = R * 0.34f;
            RectF oval = new RectF(cx - R, cy - R, cx + R, cy + R);
            RectF in = new RectF(cx - r, cy - r, cx + r, cy + r);
            for (int i = 0; i < PER; i++) {
                float a0 = -90 - 22.5f + i * 45f + 1.5f, sw = 45f - 3f;
                int idx = page * PER + i;
                boolean has = idx < count();
                p.setStyle(Paint.Style.FILL);
                p.setColor(i == hover && has ? 0xFF2C7BFF : has ? 0xEE30353F : 0x66282C34);
                Path path = new Path();
                path.arcTo(oval, a0, sw);
                path.arcTo(in, a0 + sw, -sw);
                path.close();
                c.drawPath(path, p);
                if (has) {
                    double am = Math.toRadians(a0 + sw / 2);
                    float tx = (float) (cx + (R + r) / 2 * Math.cos(am)), ty = (float) (cy + (R + r) / 2 * Math.sin(am));
                    p.setColor(0xFFFFFFFF); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(px(11)); p.setFakeBoldText(true);
                    String s = avatar.emotes.get(idx).label;
                    if (s.length() > 12) s = s.substring(0, 11) + "…";
                    c.drawText(s, tx, ty + px(4), p);
                }
            }
            p.setColor(0xFF14161B); c.drawCircle(cx, cy, r - px(4), p);
            p.setColor(0xFFFFFFFF); p.setTextAlign(Paint.Align.CENTER); p.setFakeBoldText(true); p.setTextSize(px(13));
            c.drawText("Emote", cx, cy - px(2), p);
            p.setFakeBoldText(false); p.setTextSize(px(10)); p.setColor(0xFF9AA1AF);
            c.drawText(count() == 0 ? "belum ada" : pages() > 1 ? "ketuk tengah: hal " + (page + 1) + "/" + pages() : "", cx, cy + px(12), p);
            if (avatar.state == Avatar.S_EMOTE) { p.setColor(0xFFFF7A7A); c.drawText("stop", cx, cy + px(24), p); }
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, R = R(), r = R * 0.34f;
            float dx = e.getX() - cx, dy = e.getY() - cy, d = (float) Math.sqrt(dx * dx + dy * dy);
            int a = e.getActionMasked();
            int slot = -1;
            if (d > r && d < R * 1.1f) {
                double ang = Math.toDegrees(Math.atan2(dy, dx)) + 90 + 22.5;
                ang = (ang % 360 + 360) % 360;
                slot = (int) (ang / 45) % PER;
            }
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) { hover = slot; invalidate(); }
            if (a == MotionEvent.ACTION_UP) {
                if (d <= r - px(4)) {
                    if (avatar.state == Avatar.S_EMOTE) { rd.emoteReq = -1; closeMenu(); }
                    else if (pages() > 1) { page = (page + 1) % pages(); }
                } else if (slot >= 0) {
                    int idx = page * PER + slot;
                    if (idx < count()) { rd.emoteReq = idx; hover = -1; closeMenu(); return true; }
                }
                hover = -1;
                invalidate();
            }
            return true;
        }
    }
}
