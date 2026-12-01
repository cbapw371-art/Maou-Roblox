package com.ysmstudio;

import java.util.*;

/** Pembaca NBT minimal (hasil: Map/List/Number/String/long[]/int[]/byte[]). */
public final class McNbt {
    private final byte[] b;
    private int p;

    private McNbt(byte[] b) { this.b = b; }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parse(byte[] data) {
        McNbt n = new McNbt(data);
        int t = n.b[n.p++];
        int len = n.u16();
        n.p += len;
        return (Map<String, Object>) n.tag(t);
    }

    int u16() { int v = ((b[p] & 255) << 8) | (b[p + 1] & 255); p += 2; return v; }
    int i32() { int v = ((b[p] & 255) << 24) | ((b[p + 1] & 255) << 16) | ((b[p + 2] & 255) << 8) | (b[p + 3] & 255); p += 4; return v; }
    long i64() { long hi = i32() & 0xFFFFFFFFL, lo = i32() & 0xFFFFFFFFL; return (hi << 32) | lo; }

    Object tag(int t) {
        switch (t) {
            case 1: return (int) b[p++];
            case 2: { int v = (short) u16(); return v; }
            case 3: return i32();
            case 4: return i64();
            case 5: return Float.intBitsToFloat(i32());
            case 6: return Double.longBitsToDouble(i64());
            case 7: { int n = i32(); byte[] r = Arrays.copyOfRange(b, p, p + n); p += n; return r; }
            case 8: { int n = u16(); String s = new String(b, p, n, java.nio.charset.StandardCharsets.UTF_8); p += n; return s; }
            case 9: {
                int it = b[p++]; int n = i32();
                ArrayList<Object> l = new ArrayList<>(Math.max(0, Math.min(n, 4096)));
                for (int i = 0; i < n; i++) l.add(tag(it));
                return l;
            }
            case 10: {
                LinkedHashMap<String, Object> m = new LinkedHashMap<>();
                while (true) {
                    int tt = b[p++];
                    if (tt == 0) break;
                    int n = u16();
                    String k = new String(b, p, n, java.nio.charset.StandardCharsets.UTF_8); p += n;
                    m.put(k, tag(tt));
                }
                return m;
            }
            case 11: { int n = i32(); int[] r = new int[n]; for (int i = 0; i < n; i++) r[i] = i32(); return r; }
            case 12: { int n = i32(); long[] r = new long[n]; for (int i = 0; i < n; i++) r[i] = i64(); return r; }
            default: throw new RuntimeException("NBT tag tak dikenal " + t);
        }
    }
}
