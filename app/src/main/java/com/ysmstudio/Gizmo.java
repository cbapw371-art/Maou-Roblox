package com.ysmstudio;

/** Geometri & hit-test gizmo gaya Roblox Studio: panah geser, cincin putar, kotak skala. */
public final class Gizmo {
    private Gizmo() {}

    public static final int RING_SEGS = 48;
    public static final double RING_R = 0.85;

    public static void ringBasis(double[] a, double[] u, double[] v) {
        double hx = Math.abs(a[1]) < 0.9 ? 0 : 1, hy = Math.abs(a[1]) < 0.9 ? 1 : 0, hz = 0;
        double ux = a[1] * hz - a[2] * hy, uy = a[2] * hx - a[0] * hz, uz = a[0] * hy - a[1] * hx;
        double l = Math.sqrt(ux * ux + uy * uy + uz * uz);
        u[0] = ux / l; u[1] = uy / l; u[2] = uz / l;
        v[0] = a[1] * u[2] - a[2] * u[1];
        v[1] = a[2] * u[0] - a[0] * u[2];
        v[2] = a[0] * u[1] - a[1] * u[0];
    }

    public static void ringPoint(double[] o, double[] a, double r, int i, double[] out) {
        double[] u = new double[3], v = new double[3];
        ringBasis(a, u, v);
        double t = 2 * Math.PI * i / RING_SEGS, c = Math.cos(t) * r, s = Math.sin(t) * r;
        for (int k = 0; k < 3; k++) out[k] = o[k] + u[k] * c + v[k] * s;
    }

    static double segDist(double px, double py, double ax, double ay, double bx, double by) {
        double vx = bx - ax, vy = by - ay, wx = px - ax, wy = py - ay;
        double l2 = vx * vx + vy * vy;
        double t = l2 < 1e-9 ? 0 : Math.max(0, Math.min(1, (wx * vx + wy * vy) / l2));
        return Math.hypot(px - (ax + t * vx), py - (ay + t * vy));
    }

    /** Hasil: 0..2 sumbu, 3 = titik tengah (skala seragam), -1 tidak kena. */
    public static int hit(int mode, Camera c, double[] o, double[][] ax, double L, double x, double y, double dp) {
        double[] s0 = new double[3], s1 = new double[3], s2 = new double[3], p = new double[3];
        if (!c.project(o[0], o[1], o[2], s0)) return -1;
        int best = -1;
        double bd = 1e9;
        for (int k = 0; k < 3; k++) {
            double d = 1e9;
            if (mode == Studio.M_ROT) {
                double[] prev = null;
                double[] first = null;
                for (int i = 0; i <= RING_SEGS; i++) {
                    ringPoint(o, ax[k], L * RING_R, i % RING_SEGS, p);
                    if (!c.project(p[0], p[1], p[2], s1)) { prev = null; continue; }
                    if (prev != null) d = Math.min(d, segDist(x, y, prev[0], prev[1], s1[0], s1[1]));
                    prev = new double[]{s1[0], s1[1]};
                }
                d -= 4 * dp;
                if (d < 22 * dp && d < bd) { bd = d; best = k; }
            } else {
                if (!c.project(o[0] + ax[k][0] * L, o[1] + ax[k][1] * L, o[2] + ax[k][2] * L, s1)) continue;
                double dTip = Math.hypot(s1[0] - x, s1[1] - y);
                double dSeg = segDist(x, y, s0[0], s0[1], s1[0], s1[1]);
                d = Math.min(dTip - 14 * dp, dSeg);
                if (d < 22 * dp && d < bd) { bd = d; best = k; }
            }
        }
        if (best < 0 && mode == Studio.M_SCALE && Math.hypot(s0[0] - x, s0[1] - y) < 28 * dp) best = 3;
        return best;
    }
}
