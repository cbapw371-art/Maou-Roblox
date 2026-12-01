package com.ysmstudio;

import java.util.*;

/** Susun banyak gambar ARGB ke SATU atlas (shelf packing), dengan bleed tepi agar tidak ada garis/seam. */
public final class AtlasPack {
    public static final class Item {
        public int w, h;
        public int[] px;
        public Item(int w, int h, int[] px) { this.w = w; this.h = h; this.px = px; }
    }

    public static final class Result {
        public int w, h;
        public int[] px;
        /** per item: x, y, w, h (piksel, tanpa padding). */
        public int[][] rects;
        public double scale = 1;
        public double fill;
    }

    static final int[] SIZES = {64, 128, 256, 512, 1024, 2048, 4096};

    public static Result pack(List<Item> items, int maxSize, int pad) {
        int n = items.size();
        double scale = 1;
        for (int iter = 0; iter < 12; iter++) {
            int[] iw = new int[n], ih = new int[n];
            double area = 0;
            for (int i = 0; i < n; i++) {
                iw[i] = Math.max(1, (int) Math.round(items.get(i).w * scale));
                ih[i] = Math.max(1, (int) Math.round(items.get(i).h * scale));
                area += (double) (iw[i] + 2 * pad) * (ih[i] + 2 * pad);
            }
            // kandidat ukuran atlas, urut dari luas terkecil
            ArrayList<int[]> cand = new ArrayList<>();
            for (int a : SIZES) for (int b : SIZES) {
                if (a > maxSize || b > maxSize) continue;
                if ((double) a * b < area) continue;
                cand.add(new int[]{a, b});
            }
            Collections.sort(cand, (x, y) -> {
                long ax = (long) x[0] * x[1], ay = (long) y[0] * y[1];
                if (ax != ay) return Long.compare(ax, ay);
                return Integer.compare(Math.abs(x[0] - x[1]), Math.abs(y[0] - y[1]));
            });
            Integer[] order = new Integer[n];
            for (int i = 0; i < n; i++) order[i] = i;
            final int[] fih = ih, fiw = iw;
            Arrays.sort(order, (a, b) -> fih[b] != fih[a] ? Integer.compare(fih[b], fih[a]) : Integer.compare(fiw[b], fiw[a]));
            for (int[] c : cand) {
                int[][] pos = shelf(order, iw, ih, pad, c[0], c[1]);
                if (pos != null) return render(items, iw, ih, pos, pad, c[0], c[1], scale, area);
            }
            scale *= 0.85;
        }
        throw new IllegalStateException("Tekstur terlalu banyak untuk atlas " + maxSize);
    }

    static int[][] shelf(Integer[] order, int[] iw, int[] ih, int pad, int W, int H) {
        int n = iw.length;
        int[][] pos = new int[n][2];
        int x = 0, y = 0, rowH = 0;
        for (int k = 0; k < n; k++) {
            int i = order[k];
            int bw = iw[i] + 2 * pad, bh = ih[i] + 2 * pad;
            if (bw > W || bh > H) return null;
            if (x + bw > W) { y += rowH; x = 0; rowH = 0; }
            if (y + bh > H) return null;
            pos[i][0] = x + pad; pos[i][1] = y + pad;
            x += bw; rowH = Math.max(rowH, bh);
        }
        return pos;
    }

    static Result render(List<Item> items, int[] iw, int[] ih, int[][] pos, int pad, int W, int H, double scale, double area) {
        Result r = new Result();
        r.w = W; r.h = H; r.scale = scale;
        r.fill = area / ((double) W * H);
        r.px = new int[W * H];
        r.rects = new int[items.size()][];
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            int[] src = it.px; int sw = it.w, sh = it.h;
            if (iw[i] != sw || ih[i] != sh) { src = resize(it.px, sw, sh, iw[i], ih[i]); sw = iw[i]; sh = ih[i]; }
            int x0 = pos[i][0], y0 = pos[i][1];
            r.rects[i] = new int[]{x0, y0, sw, sh};
            // isi area + padding dengan piksel tepi (edge extrusion)
            for (int yy = -pad; yy < sh + pad; yy++) {
                int sy = Math.max(0, Math.min(sh - 1, yy));
                int dy = y0 + yy;
                if (dy < 0 || dy >= H) continue;
                for (int xx = -pad; xx < sw + pad; xx++) {
                    int sx = Math.max(0, Math.min(sw - 1, xx));
                    int dx = x0 + xx;
                    if (dx < 0 || dx >= W) continue;
                    r.px[dy * W + dx] = src[sy * sw + sx];
                }
            }
        }
        return r;
    }

    /** Resize bilinear (cukup untuk skala turun kecil; skala besar sudah di-sample saat decode). */
    public static int[] resize(int[] s, int sw, int sh, int dw, int dh) {
        int[] d = new int[dw * dh];
        double fx = (double) sw / dw, fy = (double) sh / dh;
        for (int y = 0; y < dh; y++) {
            double y0 = y * fy, y1 = Math.min(sh, (y + 1) * fy);
            int ya = (int) y0, yb = Math.max(ya, (int) Math.ceil(y1) - 1);
            for (int x = 0; x < dw; x++) {
                double x0 = x * fx, x1 = Math.min(sw, (x + 1) * fx);
                int xa = (int) x0, xb = Math.max(xa, (int) Math.ceil(x1) - 1);
                double a = 0, rr = 0, g = 0, b = 0, wt = 0;
                for (int yy = ya; yy <= yb && yy < sh; yy++) {
                    double wy = Math.min(y1, yy + 1) - Math.max(y0, yy);
                    if (wy <= 0) wy = 1e-6;
                    for (int xx = xa; xx <= xb && xx < sw; xx++) {
                        double wx = Math.min(x1, xx + 1) - Math.max(x0, xx);
                        if (wx <= 0) wx = 1e-6;
                        int c = s[yy * sw + xx];
                        double al = (c >>> 24) * wx * wy; // pra-kali alpha agar tepi transparan tidak berwarna hitam
                        a += al; rr += ((c >> 16) & 255) * al; g += ((c >> 8) & 255) * al; b += (c & 255) * al;
                        wt += wx * wy;
                    }
                }
                int A = a <= 0 ? 0 : (int) Math.round(a / wt);
                int R = a <= 0 ? 0 : (int) Math.round(rr / a), G = a <= 0 ? 0 : (int) Math.round(g / a), B = a <= 0 ? 0 : (int) Math.round(b / a);
                d[y * dw + x] = (A << 24) | (R << 16) | (G << 8) | B;
            }
        }
        return d;
    }
}
