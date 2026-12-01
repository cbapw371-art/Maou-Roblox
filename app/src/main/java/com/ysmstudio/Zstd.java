package com.ysmstudio;

import java.util.Arrays;

/** Dekompresor Zstandard murni Java (RFC 8878), cukup untuk chunk file .rbxl Roblox. Tanpa dictionary. */
public final class Zstd {
    private Zstd() { }

    static final int[] LL_BASE = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 18, 20, 22, 24, 28, 32, 40, 48, 64, 128, 256, 512, 1024, 2048, 4096, 8192, 16384, 32768, 65536};
    static final int[] LL_BITS = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 3, 3, 4, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    static final int[] ML_BASE = {3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 37, 39, 41, 43, 47, 51, 59, 67, 83, 99, 131, 259, 515, 1027, 2051, 4099, 8195, 16387, 32771, 65539};
    static final int[] ML_BITS = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 3, 3, 4, 4, 5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    static final short[] LL_DEF = {4, 3, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 1, 1, 1, 2, 2, 2, 2, 2, 2, 2, 2, 2, 3, 2, 1, 1, 1, 1, 1, -1, -1, -1, -1};
    static final short[] ML_DEF = defs(new int[]{1, 4, 3, 2, 2, 2, 2, 2, 2}, 37, 1, 7);
    static final short[] OF_DEF = defs(new int[]{1, 1, 1, 1, 1, 1, 2, 2, 2}, 15, 1, 5);

    static short[] defs(int[] head, int ones, int one, int neg) {
        short[] r = new short[head.length + ones + neg];
        int i = 0;
        for (int h : head) r[i++] = (short) h;
        for (int k = 0; k < ones; k++) r[i++] = (short) one;
        for (int k = 0; k < neg; k++) r[i++] = -1;
        return r;
    }

    /** Tabel FSE: simbol, jumlah bit, dasar state baru. */
    static final class Fse {
        int log;
        byte[] sym; byte[] nb; int[] base;
        int rle = -1;
    }

    /** Pembaca bit mundur: bit data = di bawah bit sentinel pada byte terakhir. */
    static final class Back {
        final byte[] b; final int start; long pos; // pos = jumlah bit yang tersisa (indeks bit eksklusif, relatif ke start*8)
        Back(byte[] b, int start, int end) {
            this.b = b; this.start = start;
            int last = b[end - 1] & 255;
            if (last == 0) throw new IllegalStateException("zstd: bitstream tanpa sentinel");
            int h = 31 - Integer.numberOfLeadingZeros(last);
            pos = (long) (end - 1 - start) * 8 + h;
        }
        int bit(long i) { if (i < 0) return 0; int o = start + (int) (i >> 3); return (b[o] >> (i & 7)) & 1; }
        /** Baca n (0..32) bit; bit pertama = paling signifikan. Bit sebelum awal dianggap 0. */
        long read(int n) {
            if (n == 0) return 0;
            long lo = pos - n; pos = lo;
            long v = 0;
            if (lo >= 0 && n <= 25) {
                int o = start + (int) (lo >> 3), sh = (int) (lo & 7);
                long w = 0;
                int lim = b.length;
                for (int k = 0; k < 5; k++) if (o + k < lim) w |= (long) (b[o + k] & 255) << (8 * k);
                return (w >> sh) & ((1L << n) - 1);
            }
            for (int k = 0; k < n; k++) v |= (long) bit(lo + k) << k;
            return v;
        }
        long peek(int n) { long s = pos; long v = read(n); pos = s; return v; }
        void skip(int n) { pos -= n; }
        boolean overrun() { return pos < 0; }
    }

    static int hb(int v) { return 31 - Integer.numberOfLeadingZeros(v); }

    static Fse buildFse(short[] cnt, int nsym, int log) {
        Fse f = new Fse();
        int size = 1 << log;
        f.log = log; f.sym = new byte[size]; f.nb = new byte[size]; f.base = new int[size];
        int[] next = new int[nsym];
        int high = size - 1;
        for (int s = 0; s < nsym; s++) {
            if (cnt[s] == -1) { f.sym[high--] = (byte) s; next[s] = 1; } else next[s] = cnt[s];
        }
        int step = (size >> 1) + (size >> 3) + 3, mask = size - 1, pos = 0;
        for (int s = 0; s < nsym; s++) {
            for (int i = 0; i < cnt[s]; i++) {
                f.sym[pos] = (byte) s;
                do { pos = (pos + step) & mask; } while (pos > high);
            }
        }
        for (int i = 0; i < size; i++) {
            int s = f.sym[i] & 255;
            int ns = next[s]++;
            int nbits = log - hb(ns);
            f.nb[i] = (byte) nbits;
            f.base[i] = (ns << nbits) - size;
        }
        return f;
    }

    /** Baca deskripsi tabel FSE (maju, LSB dulu). Mengembalikan jumlah byte terpakai lewat used[0]. */
    static Fse readFse(byte[] src, int off, int end, int maxSym, int maxLog, int[] used) {
        long bits = 0; int have = 0; int p = off;
        // pembaca maju sederhana
        int bitPos = 0;
        int al = (int) fwd(src, off, bitPos, 4) + 5; bitPos += 4;
        if (al > maxLog) throw new IllegalStateException("zstd: accuracy log terlalu besar");
        int remaining = (1 << al) + 1, threshold = 1 << al, nbBits = al + 1, sym = 0;
        short[] cnt = new short[maxSym + 1];
        while (remaining > 1 && sym <= maxSym) {
            int max = (2 * threshold - 1) - remaining;
            int v = (int) fwd(src, off, bitPos, nbBits);
            int count;
            if ((v & (threshold - 1)) < max) { count = v & (threshold - 1); bitPos += nbBits - 1; }
            else { count = v & (2 * threshold - 1); if (count >= threshold) count -= max; bitPos += nbBits; }
            count--;
            remaining -= Math.abs(count);
            cnt[sym++] = (short) count;
            if (count == 0) {
                int r;
                do { r = (int) fwd(src, off, bitPos, 2); bitPos += 2; for (int k = 0; k < r && sym <= maxSym; k++) cnt[sym++] = 0; } while (r == 3);
            }
            while (remaining < threshold) { nbBits--; threshold >>= 1; }
        }
        used[0] = (bitPos + 7) >> 3;
        return buildFse(cnt, sym, al);
    }

    static long fwd(byte[] b, int off, int bitPos, int n) {
        long v = 0;
        int o = off + (bitPos >> 3), sh = bitPos & 7;
        for (int k = 0; k < 5; k++) if (o + k < b.length) v |= (long) (b[o + k] & 255) << (8 * k);
        return (v >> sh) & ((1L << n) - 1);
    }

    /** Tabel Huffman: lookup 2^maxBits entri (simbol, jumlah bit). */
    static final class Huf { int maxBits; byte[] sym; byte[] nb; }

    static Huf readHuf(byte[] src, int off, int[] used) {
        int hdr = src[off] & 255;
        int[] w = new int[256];
        int n;
        int consumed;
        if (hdr >= 128) {
            n = hdr - 127;
            for (int i = 0; i < n; i++) { int by = src[off + 1 + (i >> 1)] & 255; w[i] = (i & 1) == 0 ? by >> 4 : by & 15; }
            consumed = 1 + ((n + 1) >> 1);
        } else {
            int[] u = new int[1];
            Fse f = readFse(src, off + 1, off + 1 + hdr, 12, 6, u);
            Back br = new Back(src, off + 1 + u[0], off + 1 + hdr);
            // dua state bergantian
            int s1 = (int) br.read(f.log), s2 = (int) br.read(f.log);
            n = 0;
            boolean turn = true;
            while (n < 255) {
                int st = turn ? s1 : s2;
                w[n++] = f.sym[st] & 255;
                int nbits = f.nb[st];
                // bila bit tak cukup untuk update, akhiri setelah mengeluarkan state lainnya
                if (br.pos < nbits) {
                    int other = turn ? s2 : s1;
                    int nsv = f.base[st] + (int) br.read(nbits);
                    if (turn) s1 = nsv; else s2 = nsv;
                    w[n++] = f.sym[turn ? s2 : s1] & 255;
                    break;
                }
                int ns = f.base[st] + (int) br.read(nbits);
                if (turn) s1 = ns; else s2 = ns;
                turn = !turn;
            }
            consumed = 1 + hdr;
        }
        int sum = 0;
        for (int i = 0; i < n; i++) if (w[i] > 0) sum += 1 << (w[i] - 1);
        int maxBits = hb(sum) + 1;
        int rest = (1 << maxBits) - sum;
        w[n] = hb(rest) + 1;
        n++;
        Huf h = new Huf();
        h.maxBits = maxBits;
        int size = 1 << maxBits;
        h.sym = new byte[size]; h.nb = new byte[size];
        int pos = 0;
        for (int wt = 1; wt <= maxBits; wt++) {
            for (int s = 0; s < n; s++) {
                if (w[s] != wt) continue;
                int len = 1 << (wt - 1);
                byte nbv = (byte) (maxBits + 1 - wt);
                for (int k = 0; k < len; k++) { h.sym[pos] = (byte) s; h.nb[pos] = nbv; pos++; }
            }
        }
        used[0] = consumed;
        return h;
    }

    static void hufStream(Huf h, byte[] src, int a, int b, byte[] out, int o, int cnt) {
        Back br = new Back(src, a, b);
        int mb = h.maxBits;
        for (int i = 0; i < cnt; i++) {
            int idx = (int) br.peek(mb);
            out[o + i] = h.sym[idx];
            br.skip(h.nb[idx]);
        }
    }

    public static byte[] decompress(byte[] src, int off, int len, int outLen) {
        byte[] out = new byte[outLen];
        int end = off + len, p = off, o = 0;
        while (p < end && o < outLen) {
            int magic = (src[p] & 255) | ((src[p + 1] & 255) << 8) | ((src[p + 2] & 255) << 16) | ((src[p + 3] & 255) << 24);
            if (magic != 0xFD2FB528) throw new IllegalStateException("zstd: magic salah");
            p += 4;
            int fd = src[p++] & 255;
            int fcsFlag = fd >> 6, single = (fd >> 5) & 1, cks = (fd >> 2) & 1, did = fd & 3;
            if (single == 0) p++; // window descriptor
            p += did == 0 ? 0 : did == 1 ? 1 : did == 2 ? 2 : 4;
            int fcs = fcsFlag == 0 ? (single == 1 ? 1 : 0) : fcsFlag == 1 ? 2 : fcsFlag == 2 ? 4 : 8;
            p += fcs;
            int[] rep = {1, 4, 8};
            Fse tLL = null, tOF = null, tML = null;
            Huf huf = null;
            boolean last;
            do {
                int bh = (src[p] & 255) | ((src[p + 1] & 255) << 8) | ((src[p + 2] & 255) << 16);
                p += 3;
                last = (bh & 1) != 0;
                int type = (bh >> 1) & 3, size = bh >> 3;
                if (type == 0) { System.arraycopy(src, p, out, o, size); o += size; p += size; }
                else if (type == 1) { Arrays.fill(out, o, o + size, src[p]); o += size; p += 1; }
                else if (type == 2) {
                    int bend = p + size;
                    // --- literals ---
                    int b0 = src[p] & 255, lt = b0 & 3, sf = (b0 >> 2) & 3;
                    byte[] lit; int litLen;
                    if (lt <= 1) {
                        int hl;
                        if (sf == 0 || sf == 2) { litLen = b0 >> 3; hl = 1; }
                        else if (sf == 1) { litLen = (b0 >> 4) | ((src[p + 1] & 255) << 4); hl = 2; }
                        else { litLen = (b0 >> 4) | ((src[p + 1] & 255) << 4) | ((src[p + 2] & 255) << 12); hl = 3; }
                        p += hl;
                        lit = new byte[litLen];
                        if (lt == 0) { System.arraycopy(src, p, lit, 0, litLen); p += litLen; }
                        else { Arrays.fill(lit, src[p]); p += 1; }
                    } else {
                        int hl, nbit, streams;
                        if (sf == 0) { hl = 3; nbit = 10; streams = 1; }
                        else if (sf == 1) { hl = 3; nbit = 10; streams = 4; }
                        else if (sf == 2) { hl = 4; nbit = 14; streams = 4; }
                        else { hl = 5; nbit = 18; streams = 4; }
                        long hv = 0;
                        for (int k = 0; k < hl; k++) hv |= (long) (src[p + k] & 255) << (8 * k);
                        hv >>= 4;
                        litLen = (int) (hv & ((1L << nbit) - 1));
                        int csz = (int) ((hv >> nbit) & ((1L << nbit) - 1));
                        p += hl;
                        int cend = p + csz;
                        if (lt == 2) { int[] u = new int[1]; huf = readHuf(src, p, u); p += u[0]; }
                        else if (huf == null) throw new IllegalStateException("zstd: tabel huffman hilang");
                        lit = new byte[litLen];
                        if (streams == 1) hufStream(huf, src, p, cend, lit, 0, litLen);
                        else {
                            int s1 = (src[p] & 255) | ((src[p + 1] & 255) << 8), s2 = (src[p + 2] & 255) | ((src[p + 3] & 255) << 8), s3 = (src[p + 4] & 255) | ((src[p + 5] & 255) << 8);
                            int a = p + 6, b = a + s1, c = b + s2, d = c + s3;
                            int q = (litLen + 3) / 4;
                            hufStream(huf, src, a, b, lit, 0, q);
                            hufStream(huf, src, b, c, lit, q, q);
                            hufStream(huf, src, c, d, lit, 2 * q, q);
                            hufStream(huf, src, d, cend, lit, 3 * q, litLen - 3 * q);
                        }
                        p = cend;
                    }
                    // --- sequences ---
                    int nseq = src[p++] & 255;
                    if (nseq >= 128) {
                        if (nseq < 255) { nseq = ((nseq - 128) << 8) + (src[p++] & 255); }
                        else { nseq = (src[p] & 255) + ((src[p + 1] & 255) << 8) + 0x7F00; p += 2; }
                    }
                    int lp = 0;
                    if (nseq == 0) { System.arraycopy(lit, 0, out, o, litLen); o += litLen; }
                    else {
                        int modes = src[p++] & 255;
                        int[] u = new int[1];
                        int mLL = modes >> 6, mOF = (modes >> 4) & 3, mML = (modes >> 2) & 3;
                        if (mLL == 0) tLL = buildFse(LL_DEF, 36, 6); else if (mLL == 1) { tLL = rleTable(src[p++]); } else if (mLL == 2) { tLL = readFse(src, p, bend, 35, 9, u); p += u[0]; }
                        if (mOF == 0) tOF = buildFse(OF_DEF, 29, 5); else if (mOF == 1) { tOF = rleTable(src[p++]); } else if (mOF == 2) { tOF = readFse(src, p, bend, 31, 8, u); p += u[0]; }
                        if (mML == 0) tML = buildFse(ML_DEF, 53, 6); else if (mML == 1) { tML = rleTable(src[p++]); } else if (mML == 2) { tML = readFse(src, p, bend, 52, 9, u); p += u[0]; }
                        Back br = new Back(src, p, bend);
                        int sLL = (int) br.read(tLL.log), sOF = (int) br.read(tOF.log), sML = (int) br.read(tML.log);
                        for (int i = 0; i < nseq; i++) {
                            int ofc = tOF.sym[sOF] & 255, mlc = tML.sym[sML] & 255, llc = tLL.sym[sLL] & 255;
                            long ofv = (1L << ofc) + br.read(ofc);
                            int ml = ML_BASE[mlc] + (int) br.read(ML_BITS[mlc]);
                            int ll = LL_BASE[llc] + (int) br.read(LL_BITS[llc]);
                            if (i < nseq - 1) {
                                sLL = tLL.base[sLL] + (int) br.read(tLL.nb[sLL]);
                                sML = tML.base[sML] + (int) br.read(tML.nb[sML]);
                                sOF = tOF.base[sOF] + (int) br.read(tOF.nb[sOF]);
                            }
                            int offset;
                            if (ofv > 3) { offset = (int) (ofv - 3); rep[2] = rep[1]; rep[1] = rep[0]; rep[0] = offset; }
                            else {
                                int idx = (int) ofv - 1 + (ll == 0 ? 1 : 0);
                                if (idx == 0) offset = rep[0];
                                else {
                                    offset = idx == 3 ? rep[0] - 1 : rep[idx];
                                    if (idx >= 2) rep[2] = rep[1];
                                    rep[1] = rep[0]; rep[0] = offset;
                                }
                            }
                            System.arraycopy(lit, lp, out, o, ll); lp += ll; o += ll;
                            int m = o - offset;
                            for (int k = 0; k < ml; k++) out[o++] = out[m++];
                        }
                        System.arraycopy(lit, lp, out, o, litLen - lp); o += litLen - lp;
                    }
                    p = bend;
                } else throw new IllegalStateException("zstd: blok tidak valid");
            } while (!last);
            if (cks == 1) p += 4;
        }
        if (o != outLen) throw new IllegalStateException("zstd: ukuran hasil " + o + " != " + outLen);
        return out;
    }

    static Fse rleTable(byte s) {
        Fse f = new Fse();
        f.log = 0; f.sym = new byte[]{s}; f.nb = new byte[]{0}; f.base = new int[]{0}; f.rle = s & 255;
        return f;
    }
}
