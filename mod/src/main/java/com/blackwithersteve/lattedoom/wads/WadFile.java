package com.blackwithersteve.lattedoom.wads;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public record WadFile(Path path, String name, Kind kind, char scheme, int maps, boolean dehacked, String complevel,
                      boolean umapinfo, String foreign, long size) {
    public enum Kind { GAME, MOD, PATCH }

    public static final char EPISODES = 'E', MAPS = 'M', BOTH = 'B', NONE = 'A';

    private static final String[][] FOREIGN = {{"VELLOGO", "Strife"}, {"RGELOGO", "Strife"}, {"M_HTIC", "Heretic"},
        {"WINNOWR", "Hexen"}, {"TINTTAB", "Hexen"}};

    public String stem() {
        final int dot = name.lastIndexOf('.');
        return (dot > 0 ? name.substring(0, dot) : name).toLowerCase(Locale.ROOT);
    }

    public boolean archive() {
        final String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".zip") || n.endsWith(".pk3") || n.endsWith(".pke");
    }

    public static WadFile read(Path p) {
        final String name = p.getFileName().toString(), lower = name.toLowerCase(Locale.ROOT);
        try {
            final long size = Files.size(p);
            if (lower.endsWith(".deh") || lower.endsWith(".bex")) {
                return new WadFile(p, name, Kind.PATCH, NONE, 0, true, null, false, null, size);
            }
            if (lower.endsWith(".zip") || lower.endsWith(".pk3") || lower.endsWith(".pke")) {
                return new WadFile(p, name, Kind.MOD, NONE, 0, false, null, false, null, size);
            }
            if (!lower.endsWith(".wad")) {
                return null;
            }
            try (RandomAccessFile f = new RandomAccessFile(p.toFile(), "r")) {
                final byte[] head = new byte[12];
                f.readFully(head);
                final byte[] dir = WadLumps.directory(f, head);
                if (dir == null) {
                    return null;
                }
                final int count = dir.length / 16;
                final ByteBuffer db = ByteBuffer.wrap(dir).order(ByteOrder.LITTLE_ENDIAN);
                boolean palette = false, dehacked = false, umapinfo = false;
                int episodes = 0, maps = 0;
                String complevel = null, foreign = null;
                for (int i = 0; i < count; i++) {
                    final String lump = WadLumps.lumpName(dir, i);
                    switch (lump) {
                        case "PLAYPAL" -> palette = true;
                        case "DEHACKED" -> dehacked = true;
                        case "UMAPINFO" -> umapinfo = true;
                        case "COMPLVL" -> {
                            final int pos = db.getInt(i * 16), len = db.getInt(i * 16 + 4);
                            if (len > 0 && len <= 32 && (long) pos + len <= f.length()) {
                                final byte[] text = new byte[len];
                                f.seek(pos);
                                f.readFully(text);
                                complevel = new String(text, StandardCharsets.US_ASCII).trim().toLowerCase(Locale.ROOT);
                            }
                        }
                        default -> {
                            for (String[] g : FOREIGN) {
                                if (g[0].equals(lump)) {
                                    foreign = g[1];
                                }
                            }
                            if (i + 1 < count) {
                                final String next = WadLumps.lumpName(dir, i + 1);
                                if (next.equals("THINGS") || next.equals("TEXTMAP")) {
                                    if (lump.matches("E\\d+M\\d+")) {
                                        episodes++;
                                    } else {
                                        maps++;
                                    }
                                }
                            }
                        }
                    }
                }
                final char scheme = episodes > 0 && maps > 0 ? BOTH : episodes > 0 ? EPISODES : maps > 0 ? MAPS : NONE;
                final Kind kind = head[0] == 'I' && palette && episodes + maps > 0 ? Kind.GAME : Kind.MOD;
                return new WadFile(p, name, kind, scheme, episodes + maps, dehacked, complevel, umapinfo, foreign, size);
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
