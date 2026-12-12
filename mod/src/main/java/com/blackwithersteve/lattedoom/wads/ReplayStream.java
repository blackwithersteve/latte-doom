package com.blackwithersteve.lattedoom.wads;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class ReplayStream {
    private static final int HEAD = 12, ENTRY = 5, STREAM = 1, EXACT = 2, RECORD = 8, DRIVE = 1, BYTES = 9;

    // 0.82's lumps: no EXACT, one entry short, each entry a tic early
    public static byte[] exact(byte[] lump, int tics) {
        if (lump == null || lump.length < HEAD || (lump[5] & EXACT) != 0) {
            return lump;
        }
        final int n = ByteBuffer.wrap(lump).order(ByteOrder.LITTLE_ENDIAN).getInt(8);
        if (n < 0 || n != tics - 1 || HEAD + (long) n * ENTRY > lump.length) {
            return lump;
        }
        final byte[] out = new byte[lump.length + ENTRY];
        System.arraycopy(lump, 0, out, 0, HEAD);
        System.arraycopy(lump, HEAD, out, HEAD + ENTRY, lump.length - HEAD);
        ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).putInt(8, n + 1);
        out[5] |= EXACT;
        return out;
    }

    // a record: tic (4 bytes), kind, 0, count (2 bytes), count ints (kind 9: bytes); kind 1: Steve drives
    public static boolean steve(byte[] lump) {
        if (lump == null || lump.length < HEAD || (lump[5] & STREAM) == 0) {
            return false;
        }
        final ByteBuffer b = ByteBuffer.wrap(lump).order(ByteOrder.LITTLE_ENDIAN);
        final long at = HEAD + (long) b.getInt(8) * ENTRY;
        if (at < HEAD || at + 4 > lump.length) {
            return false;
        }
        final int end = (int) Math.min(lump.length, at + 4 + Math.max(0, b.getInt((int) at)));
        for (int r = (int) at + 4; r + RECORD <= end; ) {
            final int kind = b.get(r + 4), n = b.getShort(r + 6) & 0xffff;
            if (kind == DRIVE && n == 1 && r + RECORD + 4 <= end && b.getInt(r + RECORD) != 0) {
                return true;
            }
            r += RECORD + (kind == BYTES ? n : n * 4);
        }
        return false;
    }

    private ReplayStream() {
    }
}
