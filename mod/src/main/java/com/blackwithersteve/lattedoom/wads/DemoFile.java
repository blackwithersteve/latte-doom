package com.blackwithersteve.lattedoom.wads;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// read as Woof's G_DoPlayDemo reads it, footer lumps PORTNAME and CMDLINE included
public record DemoFile(String name, Path path, WadFile source, String lump, int version, int skill, int episode, int map,
                       String mapName, int players, int tics, String port, List<String> line, byte[] aims, boolean steve) {
    public static final int TICRATE = 35;
    private static final int MARKER = 0x80;
    private static final Set<String> FILE_LISTS = Set.of("-file", "-deh", "-bex", "-merge");
    private static final Set<String> NOT_PASSED = Set.of("-iwad", "-skill", "-warp", "-episode", "-record", "-recordfrom",
        "-recordfromto", "-playdemo", "-timedemo", "-fastdemo", "-loadgame", "-skipsec", "-levelstat");
    private static final Set<String> NOT_FILES = Set.of("woof.pk3", "brghtmps.lmp", "woofhud.lmp");
    private static final Set<String> RULES = Set.of("-complevel", "-cl", "-gameversion", "-pistolstart");

    public boolean builtIn() {
        return lump != null;
    }

    public boolean replay() {
        return aims != null;
    }

    public boolean valid() {
        return version >= 0;
    }

    public String iwad() {
        return after("-iwad").stream().findFirst().orElse(null);
    }

    public List<String> files() {
        return after("-file").stream().filter(f -> !NOT_FILES.contains(f.toLowerCase(Locale.ROOT))).toList();
    }

    public List<String> patches() {
        final List<String> out = new ArrayList<>(after("-deh"));
        out.addAll(after("-bex"));
        return out;
    }

    public List<String> extra() {
        return line == null ? new ArrayList<>() : passed(line);
    }

    public static List<String> passed(List<String> words) {
        return without(words, false);
    }

    public static List<String> forDemo(List<String> words) {
        return without(words, true);
    }

    private static List<String> without(List<String> words, boolean rules) {
        final List<String> out = new ArrayList<>();
        boolean skipping = false;
        for (String w : words) {
            if (w.startsWith("-")) {
                final String flag = w.toLowerCase(Locale.ROOT);
                skipping = FILE_LISTS.contains(flag) || NOT_PASSED.contains(flag) || rules && RULES.contains(flag);
            }
            if (!skipping) {
                out.add(w);
            }
        }
        return out;
    }

    private List<String> after(String flag) {
        final List<String> out = new ArrayList<>();
        if (line == null) {
            return out;
        }
        boolean in = false;
        for (String w : line) {
            if (w.startsWith("-")) {
                in = w.equalsIgnoreCase(flag);
            } else if (in) {
                out.add(w);
            }
        }
        return out;
    }

    public static DemoFile read(Path p) {
        try {
            final String file = p.getFileName().toString();
            final int dot = file.lastIndexOf('.');
            return parse(dot > 0 ? file.substring(0, dot) : file, p, null, null, Files.readAllBytes(p));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static List<DemoFile> builtIn(WadFile game) {
        final List<DemoFile> out = new ArrayList<>();
        final WadLumps w = game == null ? null : WadLumps.open(game.path());
        if (w == null) {
            return out;
        }
        for (int i = 1; i <= 4; i++) {
            final byte[] data = w.read("DEMO" + i);
            if (data != null) {
                final DemoFile d = parse("DEMO" + i, null, game, "DEMO" + i, data);
                if (d.valid()) {
                    out.add(d);
                }
            }
        }
        return out;
    }

    public static DemoFile parse(String name, Path path, WadFile source, String lump, byte[] d) {
        final DemoFile bad = new DemoFile(name, path, source, lump, -1, 0, 0, 0, null, 0, 0, null, null, null, false);
        try {
            final DemoFile f = d.length < 0xd ? null : parse(name, path, source, lump, d, 0);
            return f == null ? bad : f;
        } catch (RuntimeException e) {
            return bad;
        }
    }

    private static DemoFile parse(String name, Path path, WadFile source, String lump, byte[] d, int p) {
        int v = d[p++] & 0xFF;
        String mapName = null;
        if (v == 255) {
            if (!ascii(d, p, 5).equals("PR+UM") || d[p + 6] != 1 || d[p + 7] != 1 || d[p + 8] != 0 || d[p + 9] != 8
                || !ascii(d, p + 10, 8).equals("UMAPINFO")) {
                return null;
            }
            mapName = ascii(d, p + 18, 8).trim();
            p += 26;
            v = d[p++] & 0xFF;
        }
        if (v >= 210 && v < 221) {
            return null;
        }
        final boolean old = v < 200, mbf21 = v >= 221;
        boolean longtics = mbf21 || v == 111;
        int skill, episode, map;
        if (old && v >= 100) {
            skill = d[p] & 0xFF;
            episode = d[p + 1] & 0xFF;
            map = d[p + 2] & 0xFF;
            p += 8;
        } else if (old) {
            skill = v;
            episode = d[p] & 0xFF;
            map = d[p + 1] & 0xFF;
            p += 2;
        } else {
            p += mbf21 ? 6 : 7;
            skill = d[p] & 0xFF;
            episode = d[p + 1] & 0xFF;
            map = d[p + 2] & 0xFF;
            p += 5;
            if (mbf21) {
                p += 20;
                p += 1 + (d[p] & 0xFF);
            } else {
                p += v == 200 ? 256 : 64;
            }
        }
        if (skill > 5 || episode > 9 || map > 99) {
            return null;
        }
        int players = 0;
        for (int i = 0; i < 4; i++) {
            players += d[p + i] != 0 ? 1 : 0;
        }
        p += old ? 4 : 32;
        if (players == 0 || p > d.length) {
            return null;
        }
        // Woof's own count for its progress bar: whole tics up to the marker
        final int size = players * (longtics ? 5 : 4);
        int tics = 0;
        while (p < d.length && (d[p] & 0xFF) != MARKER) {
            p += size;
            tics++;
        }
        String port = null;
        List<String> line = null;
        byte[] aims = null;
        if (p < d.length && p + 13 <= d.length && ascii(d, p + 1, 4).equals("PWAD")) {
            final ByteBuffer b = ByteBuffer.wrap(d, p + 1, d.length - p - 1).slice().order(ByteOrder.LITTLE_ENDIAN);
            final int count = b.getInt(4), table = b.getInt(8);
            for (int i = 0; i < count && table >= 0 && (long) table + 16L * (i + 1) <= b.limit(); i++) {
                final int at = b.getInt(table + 16 * i), len = b.getInt(table + 16 * i + 4);
                final String lname = ascii(d, p + 1 + table + 16 * i + 8, 8).trim();
                if (at < 0 || len < 0 || (long) at + len > b.limit()) {
                    continue;
                }
                final String text = new String(d, p + 1 + at, len, StandardCharsets.UTF_8).trim();
                if (lname.equals("PORTNAME")) {
                    port = text;
                } else if (lname.equals("CMDLINE")) {
                    line = Wish.words(text);
                } else if (lname.equals("LATTE")) {
                    aims = ReplayStream.exact(java.util.Arrays.copyOfRange(d, p + 1 + at, p + 1 + at + len), tics);
                }
            }
        }
        return new DemoFile(name, path, source, lump, v, skill, episode, map, mapName, players, tics, port, line, aims,
            ReplayStream.steve(aims));
    }

    private static String ascii(byte[] d, int at, int n) {
        final StringBuilder s = new StringBuilder();
        for (int i = at; i < at + n && i < d.length; i++) {
            if (d[i] == 0) {
                break;
            }
            s.append((char) (d[i] & 0xFF));
        }
        return s.toString();
    }
}
