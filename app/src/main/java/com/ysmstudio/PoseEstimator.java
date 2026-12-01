package com.ysmstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;

import org.tensorflow.lite.Interpreter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;

/**
 * Deteksi pose offline: MoveNet (cari orang) -> BlazePose GHUM Full (landmark 3D dunia, meter).
 * Model dibundel di assets: movenet.tflite & blazepose.tflite (Apache-2.0).
 */
public final class PoseEstimator {
    public static final class Result {
        public boolean ok, is3d;
        /** Keyakinan BlazePose (0..1) bahwa ini manusia utuh; rendah = landmark tidak bisa dipercaya. */
        public float flag;
        /** Posisi sendi 17 titik (urutan COCO) di ruang tampilan editor, meter. Hanya valid jika is3d. */
        public final double[][] p3 = new double[17][3];
        public final float[] conf = new float[17];
        /** {y, x, skor} ternormalisasi terhadap bitmap sumber (MoveNet / hasil BlazePose). */
        public float[][] kp2d = new float[17][3];
        public int w, h;
    }

    private static final int MS = 192, BS = 256;
    private static final int[] COCO_TO_BLAZE = {0, 2, 5, 7, 8, 11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28};

    private final Interpreter move;
    private Interpreter blaze;
    private final ByteBuffer moveIn = ByteBuffer.allocateDirect(MS * MS * 3).order(ByteOrder.nativeOrder());
    private final float[][][][] moveOut = new float[1][1][17][3];
    private final ByteBuffer blazeIn = ByteBuffer.allocateDirect(BS * BS * 3 * 4).order(ByteOrder.nativeOrder());
    private final float[][] oLd = new float[1][195], oFlag = new float[1][1], oWorld = new float[1][117];
    private final float[][][][] oSeg = new float[1][BS][BS][1], oHeat = new float[1][64][64][39];

    public PoseEstimator(Context c) throws IOException {
        move = load(c, "movenet.tflite");
        try { blaze = load(c, "blazepose.tflite"); } catch (Throwable t) { blaze = null; }
    }

    public boolean has3D() { return blaze != null; }

    private static Interpreter load(Context c, String name) throws IOException {
        InputStream is = c.getAssets().open(name);
        byte[] b = Project.readAll(is);
        is.close();
        ByteBuffer mb = ByteBuffer.allocateDirect(b.length).order(ByteOrder.nativeOrder());
        mb.put(b);
        mb.rewind();
        Interpreter.Options o = new Interpreter.Options();
        o.setNumThreads(2);
        return new Interpreter(mb, o);
    }

    private float[][] runMove(Bitmap src) {
        int sw = src.getWidth(), sh = src.getHeight();
        float scale = (float) MS / Math.max(sw, sh);
        int nw = Math.max(1, Math.round(sw * scale)), nh = Math.max(1, Math.round(sh * scale));
        int padX = (MS - nw) / 2, padY = (MS - nh) / 2;
        Bitmap sq = Bitmap.createBitmap(MS, MS, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(sq);
        cv.drawColor(Color.BLACK);
        cv.drawBitmap(src, null, new Rect(padX, padY, padX + nw, padY + nh), new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] px = new int[MS * MS];
        sq.getPixels(px, 0, MS, 0, 0, MS, MS);
        sq.recycle();
        moveIn.rewind();
        for (int v : px) { moveIn.put((byte) ((v >> 16) & 255)); moveIn.put((byte) ((v >> 8) & 255)); moveIn.put((byte) (v & 255)); }
        moveIn.rewind();
        move.run(moveIn, moveOut);
        float[][] r = new float[17][3];
        for (int i = 0; i < 17; i++) {
            float y = moveOut[0][0][i][0] * MS, x = moveOut[0][0][i][1] * MS;
            r[i][0] = Math.max(0f, Math.min(1f, (y - padY) / scale / sh));
            r[i][1] = Math.max(0f, Math.min(1f, (x - padX) / scale / sw));
            r[i][2] = moveOut[0][0][i][2];
        }
        return r;
    }

    private static float sigmoid(float x) { return 1f / (1f + (float) Math.exp(-x)); }

    public synchronized Result run(Bitmap src) {
        Result res = new Result();
        res.w = src.getWidth(); res.h = src.getHeight();
        float[][] kp = runMove(src);
        res.kp2d = kp;
        int good = 0;
        for (int i = 0; i < 17; i++) { res.conf[i] = kp[i][2]; if (kp[i][2] > 0.2f) good++; }
        res.ok = good >= 6;
        if (blaze == null) return res;
        // ROI orang
        double minX = 1e9, minY = 1e9, maxX = -1e9, maxY = -1e9;
        int cnt = 0;
        for (int i = 0; i < 17; i++) {
            if (kp[i][2] < 0.15f) continue;
            double x = kp[i][1] * res.w, y = kp[i][0] * res.h;
            minX = Math.min(minX, x); maxX = Math.max(maxX, x); minY = Math.min(minY, y); maxY = Math.max(maxY, y); cnt++;
        }
        double cx, cy, side;
        int big = Math.max(res.w, res.h);
        if (cnt >= 5) {
            cx = (minX + maxX) / 2; cy = (minY + maxY) / 2;
            side = Math.max(maxX - minX, maxY - minY) * 1.45;
            side = Math.max(side, big * 0.25);
        } else { cx = res.w / 2.0; cy = res.h / 2.0; side = big; }
        Bitmap sq = Bitmap.createBitmap(BS, BS, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(sq);
        cv.drawColor(Color.BLACK);
        Matrix m = new Matrix();
        float sc = (float) (BS / side);
        m.postTranslate((float) -(cx - side / 2), (float) -(cy - side / 2));
        m.postScale(sc, sc);
        cv.drawBitmap(src, m, new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] px = new int[BS * BS];
        sq.getPixels(px, 0, BS, 0, 0, BS, BS);
        sq.recycle();
        blazeIn.rewind();
        for (int v : px) {
            blazeIn.putFloat(((v >> 16) & 255) / 255f);
            blazeIn.putFloat(((v >> 8) & 255) / 255f);
            blazeIn.putFloat((v & 255) / 255f);
        }
        blazeIn.rewind();
        Map<Integer, Object> outs = new HashMap<>();
        outs.put(0, oLd); outs.put(1, oFlag); outs.put(2, oSeg); outs.put(3, oHeat); outs.put(4, oWorld);
        blaze.runForMultipleInputsOutputs(new Object[]{blazeIn}, outs);
        res.flag = oFlag[0][0];
        if (oFlag[0][0] < 0.3f) return res; // BlazePose tidak yakin ada orang: pakai 2D MoveNet
        float[] ld = oLd[0], wd = oWorld[0];
        for (int i = 0; i < 17; i++) {
            int b = COCO_TO_BLAZE[i];
            res.p3[i][0] = -wd[b * 3];
            res.p3[i][1] = -wd[b * 3 + 1];
            res.p3[i][2] = wd[b * 3 + 2];
            float vis = sigmoid(ld[b * 5 + 3]);
            res.conf[i] = vis;
            double sx = cx - side / 2 + ld[b * 5] / BS * side, sy = cy - side / 2 + ld[b * 5 + 1] / BS * side;
            res.kp2d[i][0] = (float) Math.max(0, Math.min(1, sy / res.h));
            res.kp2d[i][1] = (float) Math.max(0, Math.min(1, sx / res.w));
            res.kp2d[i][2] = vis;
        }
        res.is3d = true;
        res.ok = true;
        return res;
    }

    /** Buang batang hitam (letterbox) atas/bawah/kiri/kanan agar orang tampak lebih besar bagi detektor. */
    public static Bitmap cropBars(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int top = 0, bot = h - 1, l = 0, r = w - 1;
        while (top < bot && rowDark(b, top, w)) top++;
        while (bot > top && rowDark(b, bot, w)) bot--;
        while (l < r && colDark(b, l, top, bot)) l++;
        while (r > l && colDark(b, r, top, bot)) r--;
        if (top == 0 && l == 0 && bot == h - 1 && r == w - 1) return b;
        if (bot - top < h / 4 || r - l < w / 4) return b;
        return Bitmap.createBitmap(b, l, top, r - l + 1, bot - top + 1);
    }

    private static boolean rowDark(Bitmap b, int y, int w) {
        for (int x = 0; x < w; x += Math.max(1, w / 24)) { int c = b.getPixel(x, y); if (((c >> 16) & 255) + ((c >> 8) & 255) + (c & 255) > 36) return false; }
        return true;
    }

    private static boolean colDark(Bitmap b, int x, int y0, int y1) {
        for (int y = y0; y <= y1; y += Math.max(1, (y1 - y0) / 24)) { int c = b.getPixel(x, y); if (((c >> 16) & 255) + ((c >> 8) & 255) + (c & 255) > 36) return false; }
        return true;
    }

    public void close() { move.close(); if (blaze != null) blaze.close(); }
}
