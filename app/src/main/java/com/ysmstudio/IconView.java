package com.ysmstudio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Ikon vektor ringan (digambar dengan Canvas, tanpa font/gambar) untuk tampilan modern. */
public final class IconView extends View {
    public static final int MOVE = 0, ROTATE = 1, SCALE = 2, PULL = 3, PIVOT = 4, PLAY = 5, PAUSE = 6, PREV = 7, NEXT = 8, KEY = 9,
        UNDO = 10, REDO = 11, PLUS = 12, MINUS = 13, FIT = 14;

    private int type;
    private boolean active;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final float d;
    private int sizeDp = 44;
    public int accent = 0xFF7C9CFF, idle = 0xFFD5DBE8, panel = 0xCC141821;

    public IconView(Context c, int type) {
        super(c);
        this.type = type;
        d = c.getResources().getDisplayMetrics().density;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        setClickable(true);
    }

    public IconView size(int dp) { sizeDp = dp; requestLayout(); return this; }
    public void setType(int t) { type = t; invalidate(); }
    public void setActive(boolean a) { active = a; invalidate(); }

    @Override
    protected void onMeasure(int w, int h) {
        int s = (int) (sizeDp * d);
        setMeasuredDimension(s, s);
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2) { c.drawLine(x1, y1, x2, y2, p); }

    private void arrowHead(Canvas c, float x, float y, float dx, float dy) {
        // kepala panah kecil di (x,y) menunjuk arah (dx,dy)
        float nx = -dy, ny = dx;
        path.reset();
        path.moveTo(x + dx * 2.2f + nx * 0f, y + dy * 2.2f);
        path.lineTo(x - dx * 1.2f + nx * 2.4f, y - dy * 1.2f + ny * 2.4f);
        path.lineTo(x - dx * 1.2f - nx * 2.4f, y - dy * 1.2f - ny * 2.4f);
        path.close();
        Paint.Style st = p.getStyle();
        p.setStyle(Paint.Style.FILL);
        c.drawPath(path, p);
        p.setStyle(st);
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = getWidth();
        bg.setColor(active ? accent : panel);
        c.drawRoundRect(0, 0, s, s, s * 0.28f, s * 0.28f, bg);
        int col = active ? 0xFF0B0D12 : idle;
        p.setColor(col);
        c.save();
        float k = s / 24f;
        c.scale(k, k);
        p.setStrokeWidth(1.9f);
        switch (type) {
            case MOVE:
                line(c, 12, 5, 12, 19); line(c, 5, 12, 19, 12);
                arrowHead(c, 12, 4, 0, -1); arrowHead(c, 12, 20, 0, 1); arrowHead(c, 4, 12, -1, 0); arrowHead(c, 20, 12, 1, 0);
                break;
            case ROTATE:
                rect.set(5, 5, 19, 19);
                c.drawArc(rect, -60, 270, false, p);
                arrowHead(c, 16.8f, 6.2f, 0.9f, -0.4f);
                break;
            case SCALE:
                rect.set(5, 9, 15, 19);
                c.drawRoundRect(rect, 1.5f, 1.5f, p);
                line(c, 12, 12, 19, 5); line(c, 14.5f, 5, 19, 5); line(c, 19, 5, 19, 9.5f);
                break;
            case PULL:
                c.drawCircle(7, 17, 2.2f, p);
                line(c, 8.6f, 15.4f, 15.5f, 8.5f);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(17.5f, 6.5f, 3f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case PIVOT:
                c.drawCircle(12, 12, 5.5f, p);
                line(c, 12, 3.5f, 12, 7); line(c, 12, 17, 12, 20.5f); line(c, 3.5f, 12, 7, 12); line(c, 17, 12, 20.5f, 12);
                break;
            case PLAY:
                path.reset(); path.moveTo(8, 5.5f); path.lineTo(19, 12); path.lineTo(8, 18.5f); path.close();
                p.setStyle(Paint.Style.FILL); c.drawPath(path, p); p.setStyle(Paint.Style.STROKE);
                break;
            case PAUSE:
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(7, 6, 10.5f, 18, 1, 1, p); c.drawRoundRect(13.5f, 6, 17, 18, 1, 1, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case PREV:
                line(c, 6.5f, 6, 6.5f, 18);
                path.reset(); path.moveTo(18, 6); path.lineTo(9.5f, 12); path.lineTo(18, 18); path.close();
                p.setStyle(Paint.Style.FILL); c.drawPath(path, p); p.setStyle(Paint.Style.STROKE);
                break;
            case NEXT:
                line(c, 17.5f, 6, 17.5f, 18);
                path.reset(); path.moveTo(6, 6); path.lineTo(14.5f, 12); path.lineTo(6, 18); path.close();
                p.setStyle(Paint.Style.FILL); c.drawPath(path, p); p.setStyle(Paint.Style.STROKE);
                break;
            case KEY:
                path.reset(); path.moveTo(12, 4.5f); path.lineTo(19.5f, 12); path.lineTo(12, 19.5f); path.lineTo(4.5f, 12); path.close();
                p.setStyle(Paint.Style.FILL); c.drawPath(path, p); p.setStyle(Paint.Style.STROKE);
                break;
            case UNDO: case REDO: {
                float fx = type == UNDO ? 1 : -1;
                c.save();
                if (type == REDO) c.scale(-1, 1, 12, 12);
                rect.set(6, 8, 19, 19);
                c.drawArc(rect, 180, 200, false, p);
                line(c, 6.5f, 13, 6.5f, 6.5f);
                arrowHead(c, 6.5f, 13.2f, 0, 1);
                c.restore();
                break;
            }
            case PLUS: line(c, 12, 6, 12, 18); line(c, 6, 12, 18, 12); break;
            case MINUS: line(c, 6, 12, 18, 12); break;
            case FIT:
                line(c, 5, 9, 5, 5); line(c, 5, 5, 9, 5); line(c, 15, 5, 19, 5); line(c, 19, 5, 19, 9);
                line(c, 5, 15, 5, 19); line(c, 5, 19, 9, 19); line(c, 15, 19, 19, 19); line(c, 19, 19, 19, 15);
                break;
            default: break;
        }
        c.restore();
    }
}
