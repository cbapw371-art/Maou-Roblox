package com.ysmstudio;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;

/** Layar utama gaya Roblox mobile (tampilan sendiri): sidebar, bar atas, tab, kartu game, profil/avatar, pengaturan. */
public class HomeActivity extends Activity {
    static final int RQ_AVATAR = 100, RQ_MAP = 101;
    static final int BG = 0xFF232527, BAR = 0xFF1B1C1F, CARD = 0xFF393B3D, CARD2 = 0xFF2E3033, TXT = 0xFFFFFFFF, SUB = 0xFFB0B4BC, ACC = 0xFF2C7BFF, GREEN = 0xFF1FBF6B;
    static final String[] PAGES = {"Beranda", "Peta", "Avatar", "Pengaturan", "Bantuan"};

    float dp;
    SharedPreferences pr;
    FrameLayout root;
    LinearLayout tabs, body;
    ScrollView scroll;
    View drawer, scrim, gearMenu;
    boolean drawerOpen;
    int page = 0;
    String query = "";
    EditText search;
    TextView title;
    Ico.V avatarBtn;
    LinearLayout topBar;

    int px(float v) { return (int) (v * dp + 0.5f); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        pr = getSharedPreferences("ysmworld", 0);
        getWindow().setStatusBarColor(BAR);
        getWindow().setNavigationBarColor(BAR);
        migrateLegacy();

        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        root.addView(main, new FrameLayout.LayoutParams(-1, -1));

        // bar atas: hamburger | judul/pencarian | avatar | cari | gear
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(BAR);
        topBar.setPadding(px(6), 0, px(6), 0);
        Ico.V ham = ibtn(Ico.MENU);
        ham.setOnClickListener(v -> toggleDrawer(true));
        topBar.addView(ham, new LinearLayout.LayoutParams(px(44), px(52)));
        title = text("YSM World", 20, TXT, true);
        title.setPadding(px(6), 0, 0, 0);
        topBar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        search = new EditText(this);
        search.setHint("Cari peta");
        search.setHintTextColor(0xFF7E8590);
        search.setTextColor(TXT);
        search.setTextSize(14);
        search.setSingleLine(true);
        search.setBackground(round(CARD2, 18));
        search.setPadding(px(14), 0, px(14), 0);
        search.setVisibility(View.GONE);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            public void onTextChanged(CharSequence s, int a, int b2, int c) { query = s.toString().trim().toLowerCase(); render(); }
            public void afterTextChanged(Editable s) { }
        });
        topBar.addView(search, new LinearLayout.LayoutParams(0, px(38), 1));
        avatarBtn = ibtn(Ico.AVATAR);
        avatarBtn.bg = CARD; avatarBtn.circle = true; avatarBtn.scale = 0.3f;
        avatarBtn.setOnClickListener(v -> go(2));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(px(36), px(36));
        al.setMargins(px(4), 0, px(4), 0);
        topBar.addView(avatarBtn, al);
        Ico.V sb = ibtn(Ico.SEARCH);
        sb.setOnClickListener(v -> toggleSearch());
        topBar.addView(sb, new LinearLayout.LayoutParams(px(44), px(52)));
        Ico.V gb = ibtn(Ico.GEAR);
        gb.setOnClickListener(v -> toggleGear());
        topBar.addView(gb, new LinearLayout.LayoutParams(px(44), px(52)));
        main.addView(topBar, new LinearLayout.LayoutParams(-1, px(52)));

        // tab
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setBackgroundColor(BAR);
        tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < PAGES.length; i++) {
            final int k = i;
            TextView t = text(PAGES[i], 14, SUB, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(px(16), 0, px(16), 0);
            t.setOnClickListener(v -> go(k));
            tabs.addView(t, new LinearLayout.LayoutParams(-2, px(40)));
        }
        hs.addView(tabs);
        main.addView(hs, new LinearLayout.LayoutParams(-1, px(40)));

        scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(px(14), px(12), px(14), px(24));
        scroll.addView(body, new ViewGroup.LayoutParams(-1, -2));
        main.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        buildDrawer();
        setContentView(root);
        render();
    }

    @Override protected void onResume() { super.onResume(); render(); }

    @Override public void onBackPressed() {
        if (gearMenu != null) { closeGear(); return; }
        if (drawerOpen) { toggleDrawer(false); return; }
        if (search.getVisibility() == View.VISIBLE) { toggleSearch(); return; }
        if (page != 0) { go(0); return; }
        super.onBackPressed();
    }

    // ------------------------------------------------------------ navigasi
    void go(int p) {
        page = p;
        if (drawerOpen) toggleDrawer(false);
        closeGear();
        render();
    }

    void toggleSearch() {
        boolean on = search.getVisibility() != View.VISIBLE;
        search.setVisibility(on ? View.VISIBLE : View.GONE);
        title.setVisibility(on ? View.GONE : View.VISIBLE);
        if (on) {
            if (page != 0 && page != 1) page = 0;
            search.requestFocus();
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            im.showSoftInput(search, 0);
        } else {
            search.setText("");
            query = "";
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            im.hideSoftInputFromWindow(search.getWindowToken(), 0);
        }
        render();
    }

    void buildDrawer() {
        scrim = new View(this);
        scrim.setBackgroundColor(0x99000000);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(v -> toggleDrawer(false));
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout d = new LinearLayout(this);
        d.setOrientation(LinearLayout.VERTICAL);
        d.setBackgroundColor(BAR);
        d.setClickable(true);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(16), px(18), px(16), px(14));
        Ico.V lg = new Ico.V(this, Ico.LOGO);
        lg.color = ACC; lg.scale = 0.4f; lg.setClickable(false);
        head.addView(lg, new LinearLayout.LayoutParams(px(38), px(38)));
        LinearLayout hn = new LinearLayout(this);
        hn.setOrientation(LinearLayout.VERTICAL);
        hn.setPadding(px(10), 0, 0, 0);
        hn.addView(text("YSM World", 17, TXT, true));
        hn.addView(text("Mode offline", 12, SUB, false));
        head.addView(hn);
        d.addView(head);
        addItem(d, Ico.HOME, "Beranda", () -> go(0));
        addItem(d, Ico.PERSON, "Profil", () -> go(2));
        addItem(d, Ico.AVATAR, "Avatar", () -> go(2));
        addItem(d, Ico.BAG, "Inventaris", () -> soon("Inventaris"));
        addItem(d, Ico.MAIL, "Pesan", () -> soon("Pesan"));
        addItem(d, Ico.FRIENDS, "Teman", () -> soon("Teman"));
        addItem(d, Ico.PLAY, "Model (YSM Studio)", () -> { toggleDrawer(false); startActivity(new Intent(this, MainActivity.class)); });
        addItem(d, Ico.GEAR, "Pengaturan", () -> go(3));
        addItem(d, Ico.STAR, "Bantuan & Keamanan", () -> go(4));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(270), -1, Gravity.START);
        drawer = d;
        d.setTranslationX(-px(280));
        root.addView(d, lp);
    }

    void addItem(LinearLayout d, int ic, String label, final Runnable r) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(16), 0, px(16), 0);
        Ico.V i = new Ico.V(this, ic);
        i.scale = 0.38f; i.color = 0xFFE6E9EF; i.setClickable(false);
        row.addView(i, new LinearLayout.LayoutParams(px(32), px(32)));
        TextView t = text(label, 15, 0xFFE6E9EF, false);
        t.setPadding(px(12), 0, 0, 0);
        row.addView(t);
        row.setOnClickListener(v -> r.run());
        d.addView(row, new LinearLayout.LayoutParams(-1, px(50)));
    }

    void soon(String s) { toast(s + ": segera hadir"); }

    void toggleDrawer(boolean open) {
        drawerOpen = open;
        if (open) { scrim.setVisibility(View.VISIBLE); scrim.setAlpha(0); scrim.animate().alpha(1).setDuration(160).start(); drawer.animate().translationX(0).setDuration(200).start(); }
        else { scrim.animate().alpha(0).setDuration(160).withEndAction(() -> scrim.setVisibility(View.GONE)).start(); drawer.animate().translationX(-px(280)).setDuration(200).start(); }
    }

    void toggleGear() {
        if (gearMenu != null) { closeGear(); return; }
        FrameLayout f = new FrameLayout(this);
        f.setOnClickListener(v -> closeGear());
        LinearLayout m = new LinearLayout(this);
        m.setOrientation(LinearLayout.VERTICAL);
        m.setBackground(round(0xFF2E3033, 10));
        m.setClickable(true);
        TextView a = text("Pengaturan", 15, TXT, false);
        a.setPadding(px(18), px(14), px(28), px(14));
        a.setOnClickListener(v -> go(3));
        TextView c = text("Bantuan & Keamanan", 15, TXT, false);
        c.setPadding(px(18), px(14), px(28), px(14));
        c.setOnClickListener(v -> go(4));
        TextView s = text("Model (YSM Studio)", 15, TXT, false);
        s.setPadding(px(18), px(14), px(28), px(14));
        s.setOnClickListener(v -> { closeGear(); startActivity(new Intent(this, MainActivity.class)); });
        m.addView(a); m.addView(c); m.addView(s);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        lp.setMargins(0, px(50), px(8), 0);
        f.addView(m, lp);
        gearMenu = f;
        root.addView(f, new FrameLayout.LayoutParams(-1, -1));
    }

    void closeGear() { if (gearMenu != null) { root.removeView(gearMenu); gearMenu = null; } }

    // ------------------------------------------------------------ halaman
    void render() {
        if (body == null) return;
        for (int i = 0; i < tabs.getChildCount(); i++) {
            TextView t = (TextView) tabs.getChildAt(i);
            t.setTextColor(i == page ? TXT : SUB);
            t.setBackground(i == page ? underline() : null);
        }
        title.setText(PAGES[page].equals("Beranda") ? "YSM World" : PAGES[page]);
        body.removeAllViews();
        switch (page) {
            case 0: pageHome(); break;
            case 1: pageMaps(); break;
            case 2: pageAvatar(); break;
            case 3: pageSettings(); break;
            default: pageHelp(); break;
        }
    }

    android.graphics.drawable.Drawable underline() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0);
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{g, new ColorDrawable(TXT)});
        l.setLayerInset(1, px(10), px(37), px(10), 0);
        return l;
    }

    String avatarLabel() {
        File f = Avatar.activeFile(this);
        return f == null ? "Avatar bawaan" : pretty(f.getName());
    }

    void pageHome() {
        // kartu avatar/sapaan
        LinearLayout hi = new LinearLayout(this);
        hi.setOrientation(LinearLayout.HORIZONTAL);
        hi.setGravity(Gravity.CENTER_VERTICAL);
        hi.setBackground(round(CARD, 14));
        hi.setPadding(px(14), px(12), px(14), px(12));
        Ico.V av = new Ico.V(this, Ico.AVATAR);
        av.bg = CARD2; av.circle = true; av.scale = 0.34f; av.setClickable(false);
        hi.addView(av, new LinearLayout.LayoutParams(px(52), px(52)));
        LinearLayout n = new LinearLayout(this);
        n.setOrientation(LinearLayout.VERTICAL);
        n.setPadding(px(12), 0, 0, 0);
        n.addView(text("Halo, " + avatarLabel(), 16, TXT, true));
        n.addView(text("Pilih peta di bawah untuk mulai bermain", 12, SUB, false));
        hi.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        TextView ch = pill("Ubah", CARD2);
        ch.setOnClickListener(v -> go(2));
        hi.addView(ch, new LinearLayout.LayoutParams(px(70), px(34)));
        body.addView(hi, new LinearLayout.LayoutParams(-1, -2));

        body.addView(sectionTitle("Rekomendasi untuk kamu"));
        mapRow(false);
        body.addView(sectionTitle("Impor peta Roblox"));
        LinearLayout imp = new LinearLayout(this);
        imp.setOrientation(LinearLayout.VERTICAL);
        imp.setBackground(round(CARD, 14));
        imp.setPadding(px(14), px(12), px(14), px(14));
        imp.addView(text("Punya file .rbxl lain? Tambahkan langsung, dibuka dalam format Roblox aslinya tanpa konversi.", 12, SUB, false));
        TextView b = pill("Impor peta (.rbxl)", ACC);
        b.setOnClickListener(v -> pickMap());
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, px(42));
        bl.topMargin = px(10);
        imp.addView(b, bl);
        body.addView(imp, new LinearLayout.LayoutParams(-1, -2));
    }

    void pageMaps() {
        ArrayList<Maps.Info> l = filtered();
        if (l.isEmpty()) body.addView(text("Tidak ada peta yang cocok.", 14, SUB, false));
        for (final Maps.Info m : l) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(round(CARD, 14));
            row.setPadding(px(10), px(10), px(10), px(10));
            Thumb th = new Thumb(m.kind);
            row.addView(th, new LinearLayout.LayoutParams(px(110), px(70)));
            LinearLayout n = new LinearLayout(this);
            n.setOrientation(LinearLayout.VERTICAL);
            n.setPadding(px(12), 0, 0, 0);
            n.addView(text(m.title, 15, TXT, true));
            n.addView(text(m.desc, 11, SUB, false));
            n.addView(text("👍 98%   •   Offline, 1 pemain", 11, SUB, false));
            row.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
            if (m.file != null) {
                Ico.V del = ibtn(Ico.TRASH);
                del.color = 0xFFFF7A7A; del.scale = 0.36f;
                del.setOnClickListener(v -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Hapus peta?").setMessage(m.title)
                    .setPositiveButton("Hapus", (d, w) -> { new File(m.file).delete(); render(); }).setNegativeButton("Batal", null).show());
                row.addView(del, new LinearLayout.LayoutParams(px(40), px(40)));
            }
            row.setOnClickListener(v -> gamePage(m));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            rl.bottomMargin = px(10);
            body.addView(row, rl);
        }
        TextView b = pill("Impor peta (.rbxl)", ACC);
        b.setOnClickListener(v -> pickMap());
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, px(44));
        bl.topMargin = px(6);
        body.addView(b, bl);
    }

    ArrayList<Maps.Info> filtered() {
        ArrayList<Maps.Info> all = Maps.list(this), out = new ArrayList<>();
        for (Maps.Info m : all) if (query.isEmpty() || m.title.toLowerCase().contains(query) || m.desc.toLowerCase().contains(query)) out.add(m);
        return out;
    }

    void mapRow(boolean unused) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        ArrayList<Maps.Info> l = filtered();
        if (l.isEmpty()) row.addView(text("Tidak ada peta yang cocok.", 14, SUB, false));
        for (final Maps.Info m : l) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.addView(new Thumb(m.kind), new LinearLayout.LayoutParams(px(160), px(160)));
            TextView t = text(m.title, 14, TXT, true);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setPadding(0, px(6), 0, 0);
            card.addView(t, new LinearLayout.LayoutParams(px(160), -2));
            card.addView(text("👍 98%   •   Offline", 11, SUB, false));
            card.setOnClickListener(v -> gamePage(m));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
            cl.rightMargin = px(12);
            row.addView(card, cl);
        }
        hs.addView(row);
        body.addView(hs, new LinearLayout.LayoutParams(-1, -2));
    }

    void gamePage(final Maps.Info m) {
        final Dialog d = new Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(BG, 16));
        c.setPadding(px(14), px(14), px(14), px(14));
        Thumb th = new Thumb(m.kind);
        c.addView(th, new LinearLayout.LayoutParams(-1, px(170)));
        TextView t = text(m.title, 20, TXT, true);
        t.setPadding(0, px(10), 0, 0);
        c.addView(t);
        c.addView(text("👍 98%    👤 Offline • 1 pemain    ⚙ Format .rbxl asli", 12, SUB, false));
        TextView ds = text(m.desc + ". Dimuat langsung dari file Roblox tanpa dikonversi.", 13, 0xFFD5D9E2, false);
        ds.setPadding(0, px(8), 0, px(12));
        c.addView(ds);
        TextView play = pill("▶  Main", GREEN);
        play.setTextSize(18);
        play.setOnClickListener(v -> { d.dismiss(); startActivity(new Intent(this, GameActivity.class).putExtra(GameActivity.EXTRA_MAP, m.id)); });
        c.addView(play, new LinearLayout.LayoutParams(-1, px(52)));
        d.setContentView(c);
        d.getWindow().setBackgroundDrawable(new ColorDrawable(0));
        d.getWindow().setLayout(Math.min(px(420), (int) (getResources().getDisplayMetrics().widthPixels * 0.92f)), ViewGroup.LayoutParams.WRAP_CONTENT);
        d.show();
    }

    // ---- avatar / profil ----
    void pageAvatar() {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        head.setBackground(round(CARD, 14));
        head.setPadding(px(14), px(16), px(14), px(16));
        Ico.V av = new Ico.V(this, Ico.AVATAR);
        av.bg = CARD2; av.circle = true; av.scale = 0.34f; av.setClickable(false);
        head.addView(av, new LinearLayout.LayoutParams(px(84), px(84)));
        TextView nm = text(avatarLabel(), 17, TXT, true);
        nm.setPadding(0, px(8), 0, 0);
        head.addView(nm);
        head.addView(text("Avatar aktif dipakai di game", 12, SUB, false));
        body.addView(head, new LinearLayout.LayoutParams(-1, -2));

        body.addView(sectionTitle("Model tersimpan"));
        // bawaan
        modelRow(null, "Avatar bawaan (karakter blok)", "", Avatar.activeFile(this) == null);
        File[] fs = Avatar.avatarDir(this).listFiles();
        File act = Avatar.activeFile(this);
        if (fs != null) {
            java.util.Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (File f : fs) if (f.getName().toLowerCase().endsWith(".zip")) modelRow(f, pretty(f.getName()), (f.length() / 1024) + " KB", act != null && act.equals(f));
        }
        TextView add = pill("Tambah model (ZIP YSM)", ACC);
        add.setOnClickListener(v -> pickAvatar());
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, px(44));
        al.topMargin = px(8);
        body.addView(add, al);
        TextView st = pill("Buka YSM Studio (edit pose, animasi, emote)", CARD2);
        st.setOnClickListener(v -> startActivity(new Intent(this, MainActivity.class)));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, px(44));
        sl.topMargin = px(8);
        body.addView(st, sl);
        TextView n = text("Tips: di YSM Studio buka model → tab Model → 'Jadikan avatar game (YSM World)'. Model otomatis masuk daftar ini.", 11, SUB, false);
        n.setPadding(0, px(10), 0, 0);
        body.addView(n);
    }

    void modelRow(final File f, String name, String sub, boolean active) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(round(active ? 0xFF1F4F9E : CARD, 12));
        row.setPadding(px(12), px(8), px(8), px(8));
        Ico.V i = new Ico.V(this, active ? Ico.STAR : Ico.AVATAR);
        i.scale = 0.38f; i.setClickable(false);
        row.addView(i, new LinearLayout.LayoutParams(px(34), px(34)));
        LinearLayout n = new LinearLayout(this);
        n.setOrientation(LinearLayout.VERTICAL);
        n.setPadding(px(10), 0, 0, 0);
        n.addView(text(name, 14, TXT, true));
        n.addView(text(active ? "Dipakai" + (sub.isEmpty() ? "" : "  •  " + sub) : sub.isEmpty() ? "Ketuk untuk memakai" : "Ketuk untuk memakai  •  " + sub, 11, active ? 0xFFCFE0FF : SUB, false));
        row.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        if (f != null) {
            Ico.V del = ibtn(Ico.TRASH);
            del.color = 0xFFFF7A7A; del.scale = 0.36f;
            del.setOnClickListener(v -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Hapus model?").setMessage(name)
                .setPositiveButton("Hapus", (d, w) -> {
                    boolean wasActive = pr.getString("avatar_file", "").equals(f.getName());
                    f.delete();
                    if (wasActive) pr.edit().remove("avatar_file").apply();
                    render();
                }).setNegativeButton("Batal", null).show());
            row.addView(del, new LinearLayout.LayoutParams(px(40), px(40)));
        }
        row.setOnClickListener(v -> {
            if (f == null) { pr.edit().remove("avatar_file").apply(); Avatar.avatarFile(this).delete(); }
            else pr.edit().putString("avatar_file", f.getName()).apply();
            render();
        });
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
        rl.bottomMargin = px(8);
        body.addView(row, rl);
    }

    static String pretty(String fn) {
        String s = fn.replaceAll("(?i)\\.zip$", "");
        s = s.replaceAll("_[0-9a-z]{6,9}$", "");
        return s.replace('_', ' ');
    }

    /** avatar.zip dari versi lama dipindah ke folder avatars supaya muncul di daftar. */
    void migrateLegacy() {
        try {
            File old = Avatar.avatarFile(this);
            if (old.exists()) {
                File dst = new File(Avatar.avatarDir(this), "avatar_lama.zip");
                if (!dst.exists() && old.renameTo(dst) && pr.getString("avatar_file", null) == null) pr.edit().putString("avatar_file", dst.getName()).apply();
            }
        } catch (Throwable ignored) { }
    }

    // ---- pengaturan ----
    void pageSettings() {
        LinearLayout st = new LinearLayout(this);
        st.setOrientation(LinearLayout.HORIZONTAL);
        st.setGravity(Gravity.CENTER_VERTICAL);
        st.setBackground(round(CARD, 14));
        st.setPadding(px(14), px(14), px(14), px(14));
        Ico.V i = new Ico.V(this, Ico.PLAY);
        i.scale = 0.38f; i.setClickable(false);
        st.addView(i, new LinearLayout.LayoutParams(px(34), px(34)));
        LinearLayout n = new LinearLayout(this);
        n.setOrientation(LinearLayout.VERTICAL);
        n.setPadding(px(10), 0, 0, 0);
        n.addView(text("Model (YSM Studio)", 15, TXT, true));
        n.addView(text("Edit pose, animasi, emote, dan konversi animasi Roblox", 11, SUB, false));
        st.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        Ico.V ar = new Ico.V(this, Ico.ARROW);
        ar.scale = 0.35f; ar.setClickable(false);
        st.addView(ar, new LinearLayout.LayoutParams(px(30), px(30)));
        st.setOnClickListener(v -> startActivity(new Intent(this, MainActivity.class)));
        body.addView(st, new LinearLayout.LayoutParams(-1, -2));

        boolean low = ((android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryClass() <= 128;
        body.addView(sectionTitle("Grafis (nilai awal saat main)"));
        body.addView(label("Kualitas"));
        body.addView(seg(new String[]{"Rendah", "Sedang", "Tinggi"}, pr.getInt("quality", low ? 0 : 1), k -> pr.edit().putInt("quality", k).apply()));
        body.addView(label("Bayangan"));
        body.addView(seg(new String[]{"Mati", "Sedang", "Tajam"}, pr.getInt("shadow", low ? 0 : 1), k -> pr.edit().putInt("shadow", k).apply()));
        final TextView vt = label("Jarak render: " + pr.getInt("view", low ? 3 : 4) * 128 + " stud");
        body.addView(vt);
        SeekBar vs = new SeekBar(this);
        vs.setMax(5);
        vs.setProgress(pr.getInt("view", low ? 3 : 4) - 1);
        vs.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) { vt.setText("Jarak render: " + (p + 1) * 128 + " stud"); if (u) pr.edit().putInt("view", p + 1).apply(); }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        body.addView(vs);
        final TextView ct = label("Sensitivitas kamera: " + Math.round(pr.getFloat("sens", 1f) * 100) + "%");
        body.addView(ct);
        SeekBar cs = new SeekBar(this);
        cs.setMax(150);
        cs.setProgress(Math.round(pr.getFloat("sens", 1f) * 100) - 25);
        cs.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) { ct.setText("Sensitivitas kamera: " + (p + 25) + "%"); if (u) pr.edit().putFloat("sens", (p + 25) / 100f).apply(); }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        body.addView(cs);
        body.addView(label("Tampilkan FPS & posisi"));
        body.addView(seg(new String[]{"Mati", "Hidup"}, pr.getBoolean("fps", true) ? 1 : 0, k -> pr.edit().putBoolean("fps", k == 1).apply()));
        TextView t = text("HP RAM 2 GB: pakai Rendah + bayangan Mati + jarak render 2–3 untuk peta kota besar (Clearview City).", 11, SUB, false);
        t.setPadding(0, px(12), 0, 0);
        body.addView(t);
    }

    void pageHelp() {
        body.addView(sectionTitle("Bantuan & Keamanan"));
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 14));
        c.setPadding(px(16), px(14), px(16), px(16));
        TextView t = text("Cara main\n• Joystick kiri = jalan, tombol panah = lompat\n• Geser layar = putar kamera, cubit dua jari = zoom\n• Tombol ≡ di kiri atas = menu: Pemain, Emote, Pengaturan, Bantuan, Keluar\n• Roda emote ada di menu → Emote (extra animasi model YSM-mu)\n\nPeta\n• File .rbxl Roblox dibuka langsung (terrain, part, wedge, silinder, bola). MeshPart/Union ditampilkan sebagai bentuk perkiraan karena model aslinya tersimpan di server Roblox, bukan di file peta.\n• Peta besar berat untuk HP RAM kecil: turunkan grafis di Pengaturan.\n\nKeamanan & privasi\n• Semua berjalan offline. Tidak ada akun, iklan, atau pengiriman data.\n• Obrolan dan suara saat ini hanya tampilan (belum online).", 13, 0xFFD5D9E2, false);
        t.setLineSpacing(0, 1.15f);
        c.addView(t);
        body.addView(c, new LinearLayout.LayoutParams(-1, -2));
    }

    // ------------------------------------------------------------ impor
    void pickAvatar() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, RQ_AVATAR);
    }

    void pickMap() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, RQ_MAP);
    }

    @Override
    protected void onActivityResult(int rq, int res, Intent data) {
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri u = data.getData();
        if (rq == RQ_AVATAR) {
            new Thread(() -> {
                try {
                    InputStream in = getContentResolver().openInputStream(u);
                    byte[] bytes = Project.readAll(in);
                    in.close();
                    Project.load(new java.io.ByteArrayInputStream(bytes), "avatar"); // validasi
                    String base = displayName(u, "model").replaceAll("(?i)\\.zip$", "").replaceAll("[^A-Za-z0-9._-]", "_");
                    File f = new File(Avatar.avatarDir(this), base + "_" + Long.toString(System.currentTimeMillis() / 1000, 36) + ".zip");
                    FileOutputStream os = new FileOutputStream(f);
                    os.write(bytes);
                    os.close();
                    pr.edit().putString("avatar_file", f.getName()).apply();
                    runOnUiThread(() -> { render(); toast("Model ditambahkan dan dipakai"); });
                } catch (Throwable t) {
                    final String m = String.valueOf(t);
                    runOnUiThread(() -> toast("ZIP bukan model YSM yang valid: " + m));
                }
            }).start();
        } else if (rq == RQ_MAP) {
            new Thread(() -> {
                try {
                    InputStream in = getContentResolver().openInputStream(u);
                    File dir = new File(getFilesDir(), "maps");
                    dir.mkdirs();
                    String base = displayName(u, "peta.rbxl").replaceAll("[^A-Za-z0-9._-]", "_");
                    if (!base.toLowerCase().endsWith(".rbxl")) base += ".rbxl";
                    File tmp = new File(dir, base + ".tmp");
                    FileOutputStream os = new FileOutputStream(tmp);
                    byte[] buf = new byte[1 << 16];
                    int n;
                    byte[] head = new byte[8];
                    int got = 0;
                    while ((n = in.read(buf)) > 0) {
                        if (got < 8) { System.arraycopy(buf, 0, head, got, Math.min(8 - got, n)); got += Math.min(8 - got, n); }
                        os.write(buf, 0, n);
                    }
                    os.close();
                    in.close();
                    if (!new String(head, "ISO-8859-1").startsWith("<roblox!")) { tmp.delete(); throw new Exception("bukan file .rbxl biner (format XML .rbxlx belum didukung)"); }
                    File f = new File(dir, base);
                    f.delete();
                    tmp.renameTo(f);
                    runOnUiThread(() -> { render(); toast("Peta ditambahkan"); });
                } catch (Throwable t) {
                    final String m = String.valueOf(t);
                    runOnUiThread(() -> toast("Gagal impor peta: " + m));
                }
            }).start();
        }
    }

    String displayName(Uri u, String def) {
        try {
            android.database.Cursor c = getContentResolver().query(u, null, null, null, null);
            if (c != null) {
                try { if (c.moveToFirst()) { int i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME); if (i >= 0) { String s = c.getString(i); if (s != null && !s.isEmpty()) return s; } } } finally { c.close(); }
            }
        } catch (Throwable ignored) { }
        return def;
    }

    // ------------------------------------------------------------ util UI
    final class Thumb extends View {
        final int kind;
        final Path clip = new Path();
        Thumb(int k) { super(HomeActivity.this); kind = k; }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            clip.reset();
            clip.addRoundRect(new RectF(0, 0, w, h), px(12), px(12), Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            if (kind <= 1) Maps.paint(c, kind, w, h);
            else {
                android.graphics.Paint p = new android.graphics.Paint();
                p.setColor(0xFF4C5A6B);
                c.drawRect(0, 0, w, h, p);
                Ico.draw(c, Ico.HOME, w / 2, h / 2, Math.min(w, h) * 0.25f, 0xFFFFFFFF);
            }
            c.restore();
        }
    }

    TextView sectionTitle(String s) {
        TextView t = text(s, 17, TXT, true);
        t.setPadding(0, px(18), 0, px(8));
        return t;
    }

    TextView label(String s) {
        TextView t = text(s, 13, 0xFFC5CAD6, true);
        t.setPadding(0, px(12), 0, px(4));
        return t;
    }

    interface IntCb { void on(int i); }

    View seg(String[] names, int sel, final IntCb cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] ts = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            TextView t = text(names[i], 13, TXT, true);
            t.setGravity(Gravity.CENTER);
            t.setBackground(round(i == sel ? ACC : CARD, 8));
            t.setOnClickListener(v -> { for (int j = 0; j < ts.length; j++) ts[j].setBackground(round(j == k ? ACC : CARD, 8)); cb.on(k); });
            ts[i] = t;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(38), 1);
            lp.setMargins(px(2), 0, px(2), 0);
            row.addView(t, lp);
        }
        return row;
    }

    TextView pill(String s, int col) {
        TextView t = text(s, 14, TXT, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(col, 12));
        return t;
    }

    Ico.V ibtn(int t) {
        Ico.V v = new Ico.V(this, t);
        v.color = TXT;
        v.scale = 0.34f;
        return v;
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    GradientDrawable round(int c, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(px(r)); return g; }

    TextView text(String s, int sp, int col, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(col);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
}
