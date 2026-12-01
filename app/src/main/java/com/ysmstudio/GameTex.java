package com.ysmstudio;

/** Tekstur prosedural (tanpa file gambar) untuk dunia YSM Plaza. */
public final class GameTex {
    public static final int T = 64, GRID = 8, ATLAS = T * GRID;
    public static final int BARK = 0, LEAF = 1, NEEDLE = 2, TUFT = 3, FL_RED = 4, FL_YEL = 5, FL_WHITE = 6, ROCK = 7, PLASTER = 8, BRICK = 9,
        ROOF_RED = 10, ROOF_BLUE = 11, WOOD = 12, WINDOW = 13, DOOR = 14, PATH = 15, WHITE = 16, DARK = 17, LEAF2 = 18, WATER = 19, SAND_P = 20;
    public static final int TG = 0, TD = 1, TS = 2, TR = 3, TSZ = 128, TATLAS = 256;

    static int hash(int x, int y, int s) {
        int h = x * 374761393 + y * 668265263 + s * 144665 + 1013904223;
        h = (h ^ (h >>> 13)) * 1274126177;
        return (h ^ (h >>> 16)) & 0xFFFFFF;
    }

    static double rnd(int x, int y, int s) { return hash(x, y, s) / (double) 0x1000000; }

    /** Value noise tileable dengan periode per (px). */
    static double vn(double x, double y, int per, int seed) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        double fx = x - xi, fy = y - yi;
        fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy);
        int x0 = Math.floorMod(xi, per), x1 = Math.floorMod(xi + 1, per), y0 = Math.floorMod(yi, per), y1 = Math.floorMod(yi + 1, per);
        double a = rnd(x0, y0, seed), b = rnd(x1, y0, seed), c = rnd(x0, y1, seed), d = rnd(x1, y1, seed);
        return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy;
    }

    static double fbm(double x, double y, int per, int seed) {
        return vn(x, y, per, seed) * 0.55 + vn(x * 2, y * 2, per * 2, seed + 7) * 0.3 + vn(x * 4, y * 4, per * 4, seed + 13) * 0.15;
    }

    static int rgb(double r, double g, double b) { return rgba(r, g, b, 255); }
    static int rgba(double r, double g, double b, int a) {
        return (a << 24) | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }
    static int clamp(double v) { return v < 0 ? 0 : v > 255 ? 255 : (int) v; }

    // ---------- terrain 2x2 ----------
    public static int[] terrain() {
        int[] px = new int[TATLAS * TATLAS];
        for (int t = 0; t < 4; t++) {
            int ox = (t & 1) * TSZ, oy = (t >> 1) * TSZ;
            for (int y = 0; y < TSZ; y++) for (int x = 0; x < TSZ; x++) {
                double u = x / (double) TSZ * 8, v = y / (double) TSZ * 8;
                double n = fbm(u, v, 8, t * 31 + 1), f = fbm(u * 3, v * 3, 24, t * 31 + 5);
                double r, g, b;
                if (t == TG) {
                    double blade = vn(x * 0.9, y * 0.18, 115, 91) ;
                    double sh = 0.75 + n * 0.5 + (blade - 0.5) * 0.35;
                    r = 62 * sh + f * 22; g = 128 * sh + f * 26; b = 40 * sh;
                    if (rnd(x, y, 77) > 0.985) { r += 40; g += 30; }
                } else if (t == TD) {
                    double sh = 0.7 + n * 0.6;
                    r = 120 * sh; g = 88 * sh; b = 58 * sh;
                    if (rnd(x >> 1, y >> 1, 12) > 0.93) { r *= 1.3; g *= 1.25; b *= 1.2; }
                } else if (t == TS) {
                    double sh = 0.88 + n * 0.25 + (rnd(x, y, 3) - 0.5) * 0.08;
                    r = 222 * sh; g = 202 * sh; b = 150 * sh;
                } else {
                    double cr = Math.abs(fbm(u * 1.2, v * 1.2, 9, 44) - 0.5);
                    double sh = 0.6 + n * 0.6 - (cr < 0.025 ? 0.35 : 0);
                    r = 128 * sh; g = 126 * sh; b = 124 * sh;
                }
                px[(oy + y) * TATLAS + ox + x] = rgb(r, g, b);
            }
        }
        return px;
    }

    // ---------- atlas properti 8x8 ----------
    public static int[] atlas() {
        int[] px = new int[ATLAS * ATLAS];
        for (int t = 0; t < GRID * GRID; t++) {
            int ox = (t % GRID) * T, oy = (t / GRID) * T;
            for (int y = 0; y < T; y++) for (int x = 0; x < T; x++) px[(oy + y) * ATLAS + ox + x] = tile(t, x, y);
        }
        return px;
    }

    static double ell(double x, double y, double cx, double cy, double rx, double ry) { double dx = (x - cx) / rx, dy = (y - cy) / ry; return dx * dx + dy * dy; }

    static int tile(int t, int x, int y) {
        double u = x / (double) T, v = y / (double) T;
        double n = fbm(u * 6, v * 6, 6, t * 17 + 3);
        switch (t) {
            case BARK: {
                double st = vn(x * 0.45, y * 0.07, 29, 5), c = vn(x * 0.25, y * 0.5, 16, 8);
                double sh = 0.55 + st * 0.7 + (c - 0.5) * 0.25;
                return rgb(95 * sh, 68 * sh, 42 * sh);
            }
            case LEAF: case LEAF2: {
                double best = 9; double shade = 0;
                for (int k = 0; k < 34; k++) {
                    double cx = rnd(k, 1, t) * T, cy = rnd(k, 2, t) * T;
                    double rr = 4.5 + rnd(k, 3, t) * 4;
                    double e = ell(x, y, cx, cy, rr, rr * 0.62);
                    double e2 = ell(x + T, y, cx, cy, rr, rr * 0.62), e3 = ell(x - T, y, cx, cy, rr, rr * 0.62);
                    e = Math.min(e, Math.min(e2, e3));
                    if (e < best) { best = e; shade = rnd(k, 4, t); }
                }
                if (best > 1) return 0;
                double sh = 0.7 + shade * 0.6 - best * 0.18;
                double gr = t == LEAF ? 1.0 : 0.82;
                return rgba(70 * sh * gr + (t == LEAF2 ? 40 : 0), 135 * sh, 45 * sh, 255);
            }
            case NEEDLE: {
                double sh = 0.6 + fbm(u * 20, v * 4, 20, 3) * 0.7 + (rnd(x, y, 9) - 0.5) * 0.25;
                return rgb(30 * sh, 90 * sh, 48 * sh);
            }
            case TUFT: {
                double bestA = 0, col = 0;
                for (int k = 0; k < 9; k++) {
                    double bx = 6 + rnd(k, 1, 40) * (T - 12), lean = (rnd(k, 2, 40) - 0.5) * 22, h = 34 + rnd(k, 3, 40) * 28;
                    double yy = T - 1 - y;
                    if (yy < 0 || yy > h) continue;
                    double cx = bx + lean * (yy / h) * (yy / h);
                    double wdt = 2.6 * (1 - yy / h);
                    if (Math.abs(x - cx) < wdt) { bestA = 1; col = 0.7 + yy / h * 0.5 + rnd(k, 5, 40) * 0.2; }
                }
                if (bestA == 0) return 0;
                return rgba(65 * col, 135 * col, 38 * col, 255);
            }
            case FL_RED: case FL_YEL: case FL_WHITE: {
                int[] pc = t == FL_RED ? new int[]{225, 50, 60} : t == FL_YEL ? new int[]{250, 205, 50} : new int[]{245, 245, 240};
                double yy = T - 1 - y;
                if (Math.abs(x - 32) < 1.6 && yy < 36) return rgb(60, 130, 50);
                if (ell(x, y, 22, 40, 7, 4) < 1 && yy < 30) return rgb(60, 130, 50);
                double ang = Math.atan2(y - 22, x - 32), r = Math.hypot(x - 32, y - 22);
                double petal = 9 + 5 * Math.abs(Math.cos(ang * 2.5));
                if (r < 3.5) return rgb(250, 200, 40);
                if (r < petal) return rgb(pc[0] * (0.85 + 0.15 * Math.sin(r)), pc[1] * 0.9, pc[2] * 0.9);
                return 0;
            }
            case ROCK: {
                double cr = Math.abs(fbm(u * 3, v * 3, 3, 9) - 0.5);
                double sh = 0.55 + n * 0.7 - (cr < 0.03 ? 0.3 : 0);
                return rgb(125 * sh, 122 * sh, 118 * sh);
            }
            case PLASTER: {
                double sh = 0.93 + (n - 0.5) * 0.12 + (rnd(x, y, 5) - 0.5) * 0.04;
                return rgb(238 * sh, 228 * sh, 205 * sh);
            }
            case BRICK: {
                int row = y / 8; int off = (row & 1) * 8;
                boolean mortar = y % 8 == 0 || (x + off) % 16 == 0;
                double sh = 0.8 + rnd((x + off) / 16, row, 4) * 0.35;
                if (mortar) return rgb(190, 184, 172);
                return rgb(155 * sh, 80 * sh, 62 * sh);
            }
            case ROOF_RED: case ROOF_BLUE: {
                int row = y / 8; int off = (row & 1) * 6;
                boolean edge = y % 8 == 7 || (x + off) % 12 == 0;
                double sh = (0.75 + rnd((x + off) / 12, row, 8) * 0.3) * (edge ? 0.6 : 1) * (0.85 + (y % 8) / 8.0 * 0.2);
                return t == ROOF_RED ? rgb(170 * sh, 62 * sh, 48 * sh) : rgb(58 * sh, 90 * sh, 150 * sh);
            }
            case WOOD: {
                boolean gap = y % 16 == 0;
                double gr = vn(x * 0.08, y * 0.8, 5, 14);
                double sh = 0.75 + gr * 0.45 + rnd(0, y / 16, 6) * 0.2;
                return gap ? rgb(70, 48, 30) : rgb(170 * sh, 120 * sh, 72 * sh);
            }
            case WINDOW: {
                boolean frame = x < 4 || x > T - 5 || y < 4 || y > T - 5 || Math.abs(x - 32) < 2 || Math.abs(y - 32) < 2;
                if (frame) return rgb(245, 245, 240);
                double sh = 0.6 + v * 0.5;
                return rgb(80 * sh + 30, 120 * sh + 40, 170 * sh + 50);
            }
            case DOOR: {
                boolean panel = (x > 8 && x < 28 || x > 36 && x < 56) && (y > 6 && y < 28 || y > 34 && y < 58);
                double sh = 0.7 + n * 0.5;
                if (ell(x, y, 52, 34, 2.5, 2.5) < 1) return rgb(230, 190, 70);
                return panel ? rgb(120 * sh, 76 * sh, 44 * sh) : rgb(92 * sh, 58 * sh, 34 * sh);
            }
            case PATH: {
                boolean joint = x % 32 < 2 || y % 32 < 2;
                int bx = x / 32, by = y / 32;
                double sh = 0.75 + rnd(bx, by, 11) * 0.3 + (n - 0.5) * 0.15;
                return joint ? rgb(110, 108, 104) : rgb(176 * sh, 170 * sh, 160 * sh);
            }
            case WHITE: {
                double sh = 0.97 + (rnd(x, y, 1) - 0.5) * 0.04 + (x < 2 || y < 2 ? -0.06 : 0);
                return rgb(255 * sh, 255 * sh, 255 * sh);
            }
            case DARK: {
                double sh = 0.8 + (n - 0.5) * 0.3;
                return rgb(52 * sh, 54 * sh, 66 * sh);
            }
            case 21: { double sh = 0.96 + (rnd(x, y, 1) - 0.5) * 0.05 + (n - 0.5) * 0.04; return rgb(255 * sh, 255 * sh, 255 * sh); }
            case 22: { double sh = 0.86 + (n - 0.5) * 0.18 + (rnd(x, y, 2) - 0.5) * 0.12; boolean j = x % 32 == 0 || y % 32 == 0; return rgb(236 * sh * (j ? 0.8 : 1), 236 * sh * (j ? 0.8 : 1), 232 * sh * (j ? 0.8 : 1)); }
            case 23: { double sh = 0.72 + (n - 0.5) * 0.2 + (rnd(x, y, 3) - 0.5) * 0.35; return rgb(210 * sh, 212 * sh, 215 * sh); }
            case 24: { double bl = vn(x * 0.9, y * 0.25, 58, 91); double sh = 0.78 + n * 0.45 + (bl - 0.5) * 0.3 + (rnd(x, y, 4) > 0.97 ? 0.15 : 0); return rgb(240 * sh, 248 * sh, 232 * sh); }
            case 25: { double sh = 0.88 + vn(x * 0.05, y * 1.1, 6, 7) * 0.2; return rgb(235 * sh, 238 * sh, 245 * sh); }
            case 26: { double cx = (x % 16) - 8, cy = (y % 16) - 8; double sh = 0.7 + 0.35 * (1 - Math.min(1, (cx * cx + cy * cy) / 64.0)) + rnd(x / 16, y / 16, 6) * 0.15; return rgb(225 * sh, 222 * sh, 215 * sh); }
            case 27: { double sh = 0.75 + n * 0.5 + (rnd(x, y, 8) - 0.5) * 0.25; return rgb(235 * sh, 225 * sh, 210 * sh); }
            case 28: { boolean gap = y % 16 == 0; double gr = vn(x * 0.07, y * 0.9, 4, 14); double sh = 0.8 + gr * 0.3 + rnd(0, y / 16, 6) * 0.1; return gap ? rgb(140, 130, 120) : rgb(245 * sh, 235 * sh, 225 * sh); }
            case 29: { double sh = 0.88 + ((x + y) % 4 < 2 ? 0.08 : 0) + (rnd(x, y, 9) - 0.5) * 0.1; return rgb(240 * sh, 240 * sh, 240 * sh); }
            case 30: { double sh = 0.92 + (rnd(x, y, 10) - 0.5) * 0.12 + (n - 0.5) * 0.06 + (rnd(x, y, 11) > 0.99 ? 0.1 : 0); return rgb(255 * sh, 255 * sh, 255 * sh); }
            case WATER: return rgb(60, 130, 200);
            default: return rgb(200, 200, 200);
        }
    }
}
