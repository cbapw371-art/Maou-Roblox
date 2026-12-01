package com.ysmstudio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Ikon vektor sederhana untuk HUD game dan layar utama (tanpa file gambar). Logo = milik sendiri. */
public final class Ico {
    public static final int MENU = 0, CHAT = 1, MIC = 2, MIC_OFF = 3, SEARCH = 4, GEAR = 5, HOME = 6, PERSON = 7, AVATAR = 8, BAG = 9, MAIL = 10, FRIENDS = 11, CLOSE = 12, LOGO = 13, ARROW = 14, STAR = 15, PLAY = 16, BACK = 17, TRASH = 18;

    static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Gambar ikon di tengah (cx,cy) dengan "jari-jari" r. */
    public static void draw(Canvas c, int t, float cx, float cy, float r, int col) {
        Paint p = P;
        p.setColor(col);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, r * 0.17f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        switch (t) {
            case MENU:
                for (int i = -1; i <= 1; i++) c.drawLine(cx - r * 0.7f, cy + i * r * 0.5f, cx + r * 0.7f, cy + i * r * 0.5f, p);
                break;
            case CHAT: {
                RectF b = new RectF(cx - r * 0.8f, cy - r * 0.65f, cx + r * 0.8f, cy + r * 0.45f);
                c.drawRoundRect(b, r * 0.28f, r * 0.28f, p);
                Path tl = new Path(); tl.moveTo(cx - r * 0.35f, cy + r * 0.45f); tl.lineTo(cx - r * 0.55f, cy + r * 0.85f); tl.lineTo(cx - r * 0.05f, cy + r * 0.45f);
                c.drawPath(tl, p);
                p.setStyle(Paint.Style.FILL);
                for (int i = -1; i <= 1; i++) c.drawCircle(cx + i * r * 0.4f, cy - r * 0.1f, r * 0.1f, p);
                break;
            }
            case MIC:
            case MIC_OFF: {
                RectF b = new RectF(cx - r * 0.28f, cy - r * 0.8f, cx + r * 0.28f, cy + r * 0.2f);
                c.drawRoundRect(b, r * 0.28f, r * 0.28f, p);
                RectF a = new RectF(cx - r * 0.55f, cy - r * 0.35f, cx + r * 0.55f, cy + r * 0.5f);
                c.drawArc(a, 0, 180, false, p);
                c.drawLine(cx, cy + r * 0.5f, cx, cy + r * 0.8f, p);
                c.drawLine(cx - r * 0.3f, cy + r * 0.8f, cx + r * 0.3f, cy + r * 0.8f, p);
                if (t == MIC_OFF) { p.setColor(0xFFFF5B5B); c.drawLine(cx - r * 0.75f, cy - r * 0.8f, cx + r * 0.75f, cy + r * 0.8f, p); }
                break;
            }
            case SEARCH:
                c.drawCircle(cx - r * 0.1f, cy - r * 0.1f, r * 0.55f, p);
                c.drawLine(cx + r * 0.3f, cy + r * 0.3f, cx + r * 0.8f, cy + r * 0.8f, p);
                break;
            case GEAR: {
                c.drawCircle(cx, cy, r * 0.3f, p);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    c.drawLine((float) (cx + Math.cos(a) * r * 0.55f), (float) (cy + Math.sin(a) * r * 0.55f), (float) (cx + Math.cos(a) * r * 0.82f), (float) (cy + Math.sin(a) * r * 0.82f), p);
                }
                c.drawCircle(cx, cy, r * 0.55f, p);
                break;
            }
            case HOME: {
                Path h = new Path(); h.moveTo(cx - r * 0.8f, cy); h.lineTo(cx, cy - r * 0.75f); h.lineTo(cx + r * 0.8f, cy);
                c.drawPath(h, p);
                Path b = new Path(); b.moveTo(cx - r * 0.55f, cy - r * 0.1f); b.lineTo(cx - r * 0.55f, cy + r * 0.7f); b.lineTo(cx + r * 0.55f, cy + r * 0.7f); b.lineTo(cx + r * 0.55f, cy - r * 0.1f);
                c.drawPath(b, p);
                break;
            }
            case PERSON:
                c.drawCircle(cx, cy - r * 0.35f, r * 0.35f, p);
                c.drawArc(new RectF(cx - r * 0.7f, cy + r * 0.05f, cx + r * 0.7f, cy + r * 1.35f), 180, 180, false, p);
                break;
            case AVATAR: {
                c.drawCircle(cx, cy - r * 0.5f, r * 0.28f, p);
                RectF b = new RectF(cx - r * 0.38f, cy - r * 0.15f, cx + r * 0.38f, cy + r * 0.45f);
                c.drawRoundRect(b, r * 0.1f, r * 0.1f, p);
                c.drawLine(cx - r * 0.2f, cy + r * 0.45f, cx - r * 0.2f, cy + r * 0.85f, p);
                c.drawLine(cx + r * 0.2f, cy + r * 0.45f, cx + r * 0.2f, cy + r * 0.85f, p);
                break;
            }
            case BAG: {
                RectF b = new RectF(cx - r * 0.7f, cy - r * 0.3f, cx + r * 0.7f, cy + r * 0.75f);
                c.drawRoundRect(b, r * 0.15f, r * 0.15f, p);
                c.drawArc(new RectF(cx - r * 0.35f, cy - r * 0.8f, cx + r * 0.35f, cy - r * 0.05f), 180, 180, false, p);
                break;
            }
            case MAIL: {
                RectF b = new RectF(cx - r * 0.8f, cy - r * 0.55f, cx + r * 0.8f, cy + r * 0.55f);
                c.drawRoundRect(b, r * 0.12f, r * 0.12f, p);
                Path v = new Path(); v.moveTo(cx - r * 0.8f, cy - r * 0.5f); v.lineTo(cx, cy + r * 0.1f); v.lineTo(cx + r * 0.8f, cy - r * 0.5f);
                c.drawPath(v, p);
                break;
            }
            case FRIENDS:
                c.drawCircle(cx - r * 0.35f, cy - r * 0.35f, r * 0.28f, p);
                c.drawArc(new RectF(cx - r * 0.85f, cy + r * 0.0f, cx + r * 0.15f, cy + r * 1.1f), 180, 180, false, p);
                c.drawCircle(cx + r * 0.4f, cy - r * 0.25f, r * 0.24f, p);
                c.drawArc(new RectF(cx - r * 0.05f, cy + r * 0.1f, cx + r * 0.85f, cy + r * 1.0f), 200, 160, false, p);
                break;
            case CLOSE:
                c.drawLine(cx - r * 0.6f, cy - r * 0.6f, cx + r * 0.6f, cy + r * 0.6f, p);
                c.drawLine(cx + r * 0.6f, cy - r * 0.6f, cx - r * 0.6f, cy + r * 0.6f, p);
                break;
            case LOGO: { // logo milik sendiri: huruf "Y" dalam kotak miring
                p.setStyle(Paint.Style.FILL);
                p.setColor(col);
                c.save(); c.rotate(-8, cx, cy);
                c.drawRoundRect(new RectF(cx - r * 0.62f, cy - r * 0.62f, cx + r * 0.62f, cy + r * 0.62f), r * 0.16f, r * 0.16f, p);
                c.restore();
                break;
            }
            case ARROW: {
                Path a = new Path(); a.moveTo(cx - r * 0.25f, cy - r * 0.5f); a.lineTo(cx + r * 0.3f, cy); a.lineTo(cx - r * 0.25f, cy + r * 0.5f);
                c.drawPath(a, p);
                break;
            }
            case BACK: {
                Path a = new Path(); a.moveTo(cx + r * 0.3f, cy - r * 0.55f); a.lineTo(cx - r * 0.25f, cy); a.lineTo(cx + r * 0.3f, cy + r * 0.55f);
                c.drawPath(a, p);
                break;
            }
            case STAR: {
                p.setStyle(Paint.Style.FILL);
                Path s = new Path();
                for (int i = 0; i < 10; i++) {
                    double a = -Math.PI / 2 + i * Math.PI / 5;
                    float rr = (i % 2 == 0) ? r : r * 0.42f;
                    float x = (float) (cx + Math.cos(a) * rr), y = (float) (cy + Math.sin(a) * rr);
                    if (i == 0) s.moveTo(x, y); else s.lineTo(x, y);
                }
                s.close(); c.drawPath(s, p);
                break;
            }
            case PLAY: {
                p.setStyle(Paint.Style.FILL);
                Path s = new Path(); s.moveTo(cx - r * 0.4f, cy - r * 0.6f); s.lineTo(cx + r * 0.65f, cy); s.lineTo(cx - r * 0.4f, cy + r * 0.6f); s.close();
                c.drawPath(s, p);
                break;
            }
            case TRASH: {
                c.drawLine(cx - r * 0.7f, cy - r * 0.45f, cx + r * 0.7f, cy - r * 0.45f, p);
                c.drawRect(cx - r * 0.5f, cy - r * 0.45f, cx + r * 0.5f, cy + r * 0.75f, p);
                c.drawLine(cx - r * 0.2f, cy - r * 0.8f, cx + r * 0.2f, cy - r * 0.8f, p);
                break;
            }
        }
        p.setStyle(Paint.Style.FILL);
    }

    /** View ikon yang bisa diklik. */
    public static final class V extends View {
        public int type, color = 0xFFFFFFFF, bg = 0;
        public float scale = 0.5f;
        public boolean circle;
        final Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        public V(Context c, int type) { super(c); this.type = type; setClickable(true); }
        public V set(int t) { type = t; invalidate(); return this; }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (bg != 0) { q.setStyle(Paint.Style.FILL); q.setColor(bg); if (circle) c.drawCircle(w / 2, h / 2, Math.min(w, h) / 2, q); else c.drawRoundRect(new RectF(0, 0, w, h), h * 0.25f, h * 0.25f, q); }
            Ico.draw(c, type, w / 2, h / 2, Math.min(w, h) * scale, color);
        }
    }
}
