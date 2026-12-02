package com.blackwithersteve.lattedoom.wads;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;

public final class WadLumps {
    public final Path path;
    private final String[] names;
    private final int[] pos, size;

    private WadLumps(Path path, String[] names, int[] pos, int[] size) {
        this.path = path;
        this.names = names;
        this.pos = pos;
        this.size = size;
    }

    public static WadLumps open(Path p) {
        try (RandomAccessFile f = new RandomAccessFile(p.toFile(), "r")) {
            final byte[] head = new byte[12];
            f.readFully(head);
            final byte[] dir = directory(f, head);
            if (dir == null) {
                return null;
            }
            final int count = dir.length / 16;
            final ByteBuffer db = ByteBuffer.wrap(dir).order(ByteOrder.LITTLE_ENDIAN);
            final String[] names = new String[count];
            final int[] pos = new int[count], size = new int[count];
            for (int i = 0; i < count; i++) {
                pos[i] = db.getInt(i * 16);
                size[i] = db.getInt(i * 16 + 4);
                names[i] = lumpName(dir, i);
            }
            return new WadLumps(p, names, pos, size);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static byte[] directory(RandomAccessFile f, byte[] head) throws IOException {
        if (!(head[1] == 'W' && head[2] == 'A' && head[3] == 'D' && (head[0] == 'I' || head[0] == 'P'))) {
            return null;
        }
        final ByteBuffer hb = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        final int count = hb.getInt(4), at = hb.getInt(8);
        if (count < 0 || count > 1 << 20 || at < 12 || (long) at + (long) count * 16 > f.length()) {
            return null;
        }
        final byte[] dir = new byte[count * 16];
        f.seek(at);
        f.readFully(dir);
        return dir;
    }

    static String lumpName(byte[] dir, int i) {
        int end = 0;
        while (end < 8 && dir[i * 16 + 8 + end] != 0) {
            end++;
        }
        return new String(dir, i * 16 + 8, end, StandardCharsets.US_ASCII).toUpperCase(Locale.ROOT);
    }

    public int count() {
        return names.length;
    }

    public String name(int i) {
        return names[i];
    }

    public int find(String name) {
        final String n = name.toUpperCase(Locale.ROOT);
        for (int i = names.length - 1; i >= 0; i--) {
            if (names[i].equals(n)) {
                return i;
            }
        }
        return -1;
    }

    public byte[] read(String name) {
        final int i = find(name);
        return i < 0 ? null : read(i);
    }

    public byte[] read(int i) {
        try (RandomAccessFile f = new RandomAccessFile(path.toFile(), "r")) {
            if (size[i] < 0 || pos[i] < 0 || (long) pos[i] + size[i] > f.length()) {
                return null;
            }
            final byte[] out = new byte[size[i]];
            f.seek(pos[i]);
            f.readFully(out);
            return out;
        } catch (IOException e) {
            return null;
        }
    }
}
