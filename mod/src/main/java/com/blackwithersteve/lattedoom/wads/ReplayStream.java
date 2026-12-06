package com.blackwithersteve.lattedoom.wads;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

public final class ReplayStream {
    private static final int HEAD = 12, ENTRY = 5, REC_HEAD = 8, MC = 9, STEVE = 1, EXACT = 2;

    // 0.82's lumps: no EXACT, one entry short, each entry and record a tic early
    public static byte[] exact(byte[] lump, int tics) {
        if (lump == null || lump.length < HEAD || (lump[5] & EXACT) != 0) {
            return lump;
        }
        final ByteBuffer in = ByteBuffer.wrap(lump).order(ByteOrder.LITTLE_ENDIAN);
        final int n = in.getInt(8);
        final long at = HEAD + (long) n * ENTRY;
        if (n < 0 || n != tics - 1 || at > lump.length) {
            return lump;
        }
        final byte[] out = new byte[lump.length + ENTRY];
        System.arraycopy(lump, 0, out, 0, HEAD);
        System.arraycopy(lump, HEAD, out, HEAD + ENTRY, lump.length - HEAD);
        final ByteBuffer o = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
        o.putInt(8, n + 1);
        out[5] |= EXACT;
        if ((lump[5] & STEVE) != 0 && at + 4 <= lump.length) {
            final int from = (int) at + 4 + ENTRY, end = (int) Math.min(out.length, (long) from + Math.max(0, in.getInt((int) at)));
            for (int r = from; r + REC_HEAD <= end; ) {
                final int kind = out[r + 4], c = o.getShort(r + 6) & 0xffff;
                o.putInt(r, o.getInt(r) + 1);
                r += REC_HEAD + (kind == MC ? c : c * 4);
            }
        }
        return out;
    }

    public record Tape(byte[] bytes, int[] starts, int[] tics) {
        public int ticAt(int offset) {
            int lo = 0, hi = starts.length - 1, at = -1;
            while (lo <= hi) {
                final int mid = (lo + hi) >>> 1;
                if (starts[mid] <= offset) {
                    at = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            return at < 0 ? -1 : tics[at];
        }
    }

    public static Tape tape(byte[] lump) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final List<int[]> starts = new ArrayList<>();
        if (lump != null && lump.length >= HEAD && (lump[5] & STEVE) != 0) {
            final ByteBuffer b = ByteBuffer.wrap(lump).order(ByteOrder.LITTLE_ENDIAN);
            final long at = HEAD + (long) b.getInt(8) * ENTRY;
            if (at >= HEAD && at + 4 <= lump.length) {
                final int end = (int) Math.min(lump.length, at + 4 + Math.max(0, b.getInt((int) at)));
                for (int r = (int) at + 4; r + REC_HEAD <= end; ) {
                    final int tic = b.getInt(r), kind = b.get(r + 4), n = b.getShort(r + 6) & 0xffff;
                    final int size = kind == MC ? n : n * 4;
                    if (r + REC_HEAD + size > end) {
                        break;
                    }
                    if (kind == MC && size > 0) {
                        starts.add(new int[]{bytes.size(), tic});
                        bytes.write(lump, r + REC_HEAD, size);
                    }
                    r += REC_HEAD + size;
                }
            }
        }
        final int[] s = new int[starts.size()], t = new int[starts.size()];
        for (int i = 0; i < s.length; i++) {
            s[i] = starts.get(i)[0];
            t[i] = starts.get(i)[1];
        }
        return new Tape(bytes.toByteArray(), s, t);
    }

    private ReplayStream() {
    }
}
