package com.blackwithersteve.lattedoom.coop;

import net.minecraft.network.FriendlyByteBuf;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// in the game's order; a file is its hash, not its name
public record WadList(List<Entry> files) {
    public static final int GAME = 0, FILE = 1, PATCH = 2;
    static final WadList NONE = new WadList(List.of());

    public record Entry(int kind, String name, String hash) {
    }

    private record Known(long size, long time, String hash) {
    }

    private static final Map<Path, Known> KNOWN = new ConcurrentHashMap<>();

    public static String hash(Path file) throws IOException {
        final long size = Files.size(file), time = Files.getLastModifiedTime(file).toMillis();
        final Known had = KNOWN.get(file);
        if (had != null && had.size() == size && had.time() == time) {
            return had.hash();
        }
        try (InputStream in = Files.newInputStream(file)) {
            final MessageDigest d = MessageDigest.getInstance("SHA-256");
            final byte[] b = new byte[1 << 16];
            for (int n; (n = in.read(b)) > 0; ) {
                d.update(b, 0, n);
            }
            final String hash = HexFormat.of().formatHex(d.digest());
            KNOWN.put(file, new Known(size, time, hash));
            return hash;
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    public List<String> names() {
        return files.stream().map(Entry::name).toList();
    }

    public void write(FriendlyByteBuf b) {
        b.writeVarInt(files.size());
        for (Entry e : files) {
            b.writeByte(e.kind()).writeUtf(e.name()).writeUtf(e.hash(), 64);
        }
    }

    static WadList read(FriendlyByteBuf b) {
        final List<Entry> all = new ArrayList<>();
        for (int n = Math.min(b.readVarInt(), 256); n > 0; n--) {
            all.add(new Entry(b.readByte(), b.readUtf(), b.readUtf(64)));
        }
        return new WadList(List.copyOf(all));
    }
}
