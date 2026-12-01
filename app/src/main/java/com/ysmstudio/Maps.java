package com.ysmstudio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;

/** Daftar peta (file .rbxl asli Roblox) + pembuat gambar kartu. Peta bawaan ada di assets/maps, peta impor di filesDir/maps. */
public final class Maps {
    public static final class Info {
        public String id, title, desc, asset, file;
        public int kind; // 0 alpine, 1 clearview, 2 lainnya
        public int color1, color2;
    }

    public static ArrayList<Info> list(Context c) {
        ArrayList<Info> l = new ArrayList<>();
        Info a = new Info(); a.id = "alpine"; a.title = "Alpine Road Terrain"; a.desc = "Jalan pegunungan bersalju dengan terrain Roblox asli"; a.asset = "maps/alpine.rbxl"; a.kind = 0; l.add(a);
        Info b = new Info(); b.id = "clearview"; b.title = "Clearview City"; b.desc = "Kota besar ala Amerika untuk roleplay (peta .rbxl asli)"; b.asset = "maps/clearview.rbxl"; b.kind = 1; l.add(b);
        File d = new File(c.getFilesDir(), "maps");
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) {
            if (!f.getName().toLowerCase().endsWith(".rbxl")) continue;
            Info i = new Info(); i.id = "file:" + f.getName(); i.title = f.getName().replace(".rbxl", "").replace('_', ' '); i.desc = "Peta impor (.rbxl)"; i.file = f.getAbsolutePath(); i.kind = 2; l.add(i);
        }
        return l;
    }

    public static Info find(Context c, String id) {
        for (Info i : list(c)) if (i.id.equals(id)) return i;
        return null;
    }

    public static byte[] read(Context c, Info i) throws Exception {
        InputStream in = i.asset != null ? c.getAssets().open(i.asset) : new java.io.FileInputStream(i.file);
        try {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(Math.max(1 << 16, in.available()));
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toByteArray();
        } finally { in.close(); }
    }

    /** Gambar kartu peta (tanpa file gambar). */
    public static void paint(Canvas c, int kind, float w, float h) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (kind == 0) {
            p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFF5B8FD6, 0xFFB7D3F0, 0xFFE9F2FB}, new float[]{0, 0.6f, 1}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p); p.setShader(null);
            p.setColor(0xFFFFF3C4); c.drawCircle(w * 0.78f, h * 0.2f, h * 0.07f, p);
            peak(c, p, w * 0.1f, h * 0.78f, w * 0.34f, h * 0.22f, w * 0.62f, 0xFF7C8FA6, 0xFFF4F8FF);
            peak(c, p, w * 0.45f, h * 0.8f, w * 0.7f, h * 0.12f, w * 1.05f, 0xFF6A7C94, 0xFFFFFFFF);
            peak(c, p, -w * 0.1f, h * 0.85f, w * 0.15f, h * 0.38f, w * 0.45f, 0xFF52657C, 0xFFE3ECF7);
            p.setColor(0xFF4B7A45); c.drawRect(0, h * 0.78f, w, h, p);
            p.setColor(0xFF8A8F98); Path road = new Path(); road.moveTo(w * 0.42f, h * 0.78f); road.lineTo(w * 0.58f, h * 0.78f); road.lineTo(w * 0.9f, h); road.lineTo(w * 0.1f, h); road.close(); c.drawPath(road, p);
            p.setColor(0xFFF2D44B); for (int i = 0; i < 4; i++) { float t = 0.1f + i * 0.22f; float y = h * (0.8f + 0.2f * t); c.drawRect(w * 0.495f - t * 4, y, w * 0.505f + t * 4, y + h * 0.02f * (0.4f + t), p); }
            for (int i = 0; i < 9; i++) pine(c, p, w * (0.04f + i * 0.115f + (i % 2) * 0.03f), h * (0.84f + (i % 3) * 0.05f), h * (0.16f + (i % 2) * 0.05f));
        } else {
            p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFF2E3F7A, 0xFFE78A5C, 0xFFFFD08A}, new float[]{0, 0.65f, 1}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p); p.setShader(null);
            p.setColor(0xFFFFE6A8); c.drawCircle(w * 0.2f, h * 0.55f, h * 0.09f, p);
            float[] bw = {0.09f, 0.07f, 0.11f, 0.08f, 0.1f, 0.07f, 0.12f, 0.09f, 0.08f, 0.1f};
            float[] bh = {0.5f, 0.34f, 0.66f, 0.44f, 0.58f, 0.3f, 0.72f, 0.4f, 0.52f, 0.36f};
            float x = 0;
            for (int i = 0; i < bw.length; i++) {
                float ww = bw[i] * w, hh = bh[i] * h;
                p.setColor(i % 2 == 0 ? 0xFF2A2F45 : 0xFF353B55);
                c.drawRect(x, h * 0.8f - hh, x + ww, h * 0.8f, p);
                p.setColor(0xFFFFD66B);
                for (int yy = 0; yy < hh / (h * 0.045f) - 1; yy++) for (int xx = 0; xx < 3; xx++) if (((i * 7 + yy * 3 + xx * 5) % 4) != 0) c.drawRect(x + ww * (0.15f + xx * 0.27f), h * 0.8f - hh + h * 0.035f + yy * h * 0.045f, x + ww * (0.15f + xx * 0.27f + 0.15f), h * 0.8f - hh + h * 0.035f + yy * h * 0.045f + h * 0.022f, p);
                x += ww + w * 0.005f;
            }
            p.setColor(0xFF3A3D48); c.drawRect(0, h * 0.8f, w, h, p);
            p.setColor(0xFFE9C94B); for (int i = 0; i < 6; i++) c.drawRect(w * (0.04f + i * 0.17f), h * 0.9f, w * (0.04f + i * 0.17f + 0.08f), h * 0.915f, p);
        }
    }

    static void peak(Canvas c, Paint p, float x0, float y0, float xt, float yt, float x1, int rock, int snow) {
        Path t = new Path(); t.moveTo(x0, y0); t.lineTo(xt, yt); t.lineTo(x1, y0); t.close();
        p.setColor(rock); c.drawPath(t, p);
        float k = 0.3f;
        Path s = new Path(); s.moveTo(xt, yt); s.lineTo(xt - (xt - x0) * k, yt + (y0 - yt) * k); s.lineTo(xt - (xt - x0) * k * 0.4f, yt + (y0 - yt) * k * 0.8f); s.lineTo(xt + (x1 - xt) * k * 0.2f, yt + (y0 - yt) * k); s.lineTo(xt + (x1 - xt) * k, yt + (y0 - yt) * k); s.close();
        p.setColor(snow); c.drawPath(s, p);
    }

    static void pine(Canvas c, Paint p, float x, float y, float h) {
        p.setColor(0xFF4A3A2A); c.drawRect(x - h * 0.03f, y - h * 0.15f, x + h * 0.03f, y, p);
        p.setColor(0xFF1F5A3A);
        for (int i = 0; i < 3; i++) { float yy = y - h * 0.12f - i * h * 0.27f; Path t = new Path(); t.moveTo(x - h * (0.3f - i * 0.07f), yy); t.lineTo(x, yy - h * 0.4f); t.lineTo(x + h * (0.3f - i * 0.07f), yy); t.close(); c.drawPath(t, p); }
    }
}
