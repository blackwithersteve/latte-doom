package com.blackwithersteve.lattedoom.picker;

import com.blackwithersteve.lattedoom.wads.DemoFile;
import com.blackwithersteve.lattedoom.wads.WadFile;
import com.blackwithersteve.lattedoom.wads.WadLibrary;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class Demos {
    public static final int LIST = 0, BACK = 1, FOLDER = 2, WATCH = 3;
    static final int[][] BUTTON_X = {null, {6, 92}, {186, 248}, {252, 314}};
    static final int LIST_X0 = 6, LIST_X1 = 206;

    public record Entry(DemoFile demo, WadFile game, List<WadFile> files, List<WadFile> patches, List<String> missing, boolean picked,
                        boolean blocked) {
        public boolean watchable() {
            return demo.valid() && !demo.steve() && game != null && missing.isEmpty() && !blocked;
        }

        public String key() {
            return demo.path() != null ? demo.path().toString() : demo.source().path() + "|" + demo.lump();
        }

        public List<String> args() {
            final List<String> a = new ArrayList<>(List.of("-playdemo", demo.path() != null ? demo.path().toString() : demo.lump()));
            a.addAll(demo.extra());
            return a;
        }
    }

    public final List<Entry> entries;
    private int column = LIST, row, top;
    private boolean back, folder;
    private Entry watch;

    Demos(List<Entry> entries, String select) {
        this.entries = List.copyOf(entries);
        for (int i = 0; i < this.entries.size(); i++) {
            if (this.entries.get(i).key().equals(select)) {
                row = i;
            }
        }
        if (this.entries.isEmpty()) {
            column = FOLDER;
        }
        show();
    }

    public static List<DemoFile> scan(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> list = Files.list(dir)) {
            return list.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".lmp"))
                .sorted(Comparator.comparingLong(Demos::modified).reversed().thenComparing(p -> p.getFileName().toString()))
                .map(DemoFile::read).filter(d -> d != null).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    public static List<Path> add(Path dir, List<Path> dropped) {
        final List<Path> out = new ArrayList<>();
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            return out;
        }
        for (Path p : dropped) {
            final String n = p.getFileName() == null ? "" : p.getFileName().toString();
            try {
                if (n.toLowerCase(Locale.ROOT).endsWith(".lmp")) {
                    keep(dir, n, Files.readAllBytes(p), out);
                } else if (n.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    try (ZipInputStream z = new ZipInputStream(Files.newInputStream(p))) {
                        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
                            final String base = e.getName().substring(e.getName().replace('\\', '/').lastIndexOf('/') + 1);
                            if (!e.isDirectory() && base.toLowerCase(Locale.ROOT).endsWith(".lmp")) {
                                keep(dir, base, z.readAllBytes(), out);
                            }
                        }
                    }
                }
            } catch (IOException | RuntimeException ignored) {
            }
        }
        return out;
    }

    private static void keep(Path dir, String name, byte[] data, List<Path> out) throws IOException {
        final String stem = name.substring(0, name.length() - 4);
        Path to = dir.resolve(name);
        for (int i = 2; Files.exists(to); i++) {
            if (Arrays.equals(Files.readAllBytes(to), data)) {
                out.add(to);
                return;
            }
            to = dir.resolve(stem + "-" + i + ".lmp");
        }
        Files.write(to, data);
        out.add(to);
    }

    public static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    public static Entry resolve(DemoFile d, WadLibrary lib, Picker picker) {
        if (d.builtIn() && (d.source().kind() == WadFile.Kind.GAME || picker.plan() == null)) {
            return new Entry(d, d.source(), List.of(), List.of(), List.of(), false, false);
        }
        if (d.builtIn()) {
            final WadLibrary.Plan plan = picker.plan();
            return new Entry(d, plan.game(), plan.files(), plan.patches(), List.of(), false, false);
        }
        if (d.line() == null || d.iwad() == null) {
            final WadLibrary.Plan plan = picker.plan();
            if (!picker.playable() || plan == null) {
                return new Entry(d, picker.game(), picker.chosen(), List.of(), List.of(), true, true);
            }
            return new Entry(d, plan.game(), plan.files(), plan.patches(), List.of(), true, false);
        }
        final List<String> missing = new ArrayList<>();
        WadFile game = lib.find(d.iwad());
        if (game == null || game.kind() != WadFile.Kind.GAME || game.foreign() != null) {
            missing.add(d.iwad());
            game = null;
        }
        final List<WadFile> files = new ArrayList<>(), patches = new ArrayList<>();
        for (String name : d.files()) {
            final WadFile f = lib.find(name);
            if (f == null) {
                missing.add(name);
            } else {
                files.add(f);
            }
        }
        for (String name : d.patches()) {
            final WadFile f = lib.find(name);
            if (f == null) {
                missing.add(name);
            } else {
                patches.add(f);
            }
        }
        return new Entry(d, game, files, patches, missing, false, false);
    }

    public int column() {
        return column;
    }

    public int row() {
        return row;
    }

    public int top() {
        return top;
    }

    public Entry selected() {
        return row < entries.size() ? entries.get(row) : null;
    }

    boolean takeBack() {
        final boolean b = back;
        back = false;
        return b;
    }

    boolean takeFolder() {
        final boolean f = folder;
        folder = false;
        return f;
    }

    Entry takeWatch() {
        final Entry w = watch;
        watch = null;
        return w;
    }

    void key(Picker.Key k) {
        switch (k) {
            case UP -> {
                if (column != LIST) {
                    toList(entries.size() - 1);
                } else if (row == 0) {
                    column = WATCH;
                } else {
                    row--;
                    show();
                }
            }
            case DOWN -> {
                if (column != LIST) {
                    toList(0);
                } else if (row + 1 >= entries.size()) {
                    column = WATCH;
                } else {
                    row++;
                    show();
                }
            }
            case LEFT -> {
                if (column > BACK) {
                    column--;
                }
            }
            case RIGHT -> {
                if (column != LIST && column < WATCH) {
                    column++;
                }
            }
            case ENTER -> activate();
        }
    }

    private void toList(int r) {
        if (!entries.isEmpty()) {
            column = LIST;
            row = Math.max(0, Math.min(r, entries.size() - 1));
            show();
        }
    }

    private void activate() {
        switch (column) {
            case BACK -> back = true;
            case FOLDER -> folder = true;
            default -> {
                final Entry e = selected();
                if (e != null && e.watchable()) {
                    watch = e;
                }
            }
        }
    }

    private int[] itemAt(double fx, double fy) {
        if (fx >= LIST_X0 && fx < LIST_X1 && fy >= 86 && fy < 86 + 10 * Picker.ROWS) {
            final int r = top + (int) ((fy - 86) / 10);
            return r < entries.size() ? new int[]{LIST, r} : null;
        }
        for (int b = BACK; b <= WATCH; b++) {
            if (fx >= BUTTON_X[b][0] && fx < BUTTON_X[b][1] && fy >= Picker.PLAY_Y0 && fy < Picker.PLAY_Y1) {
                return new int[]{b, 0};
            }
        }
        return null;
    }

    boolean hover(double fx, double fy) {
        final int[] at = itemAt(fx, fy);
        if (at == null) {
            return false;
        }
        column = at[0];
        if (at[0] == LIST) {
            row = at[1];
        }
        return true;
    }

    boolean click(double fx, double fy, boolean twice) {
        final int[] at = itemAt(fx, fy);
        if (at == null) {
            return false;
        }
        final boolean again = at[0] == LIST && column == LIST && row == at[1] && twice;
        hover(fx, fy);
        if (at[0] != LIST || again) {
            activate();
        }
        return true;
    }

    boolean scroll(double fx, double fy, double amount) {
        if (fx >= LIST_X0 && fx < LIST_X1 && fy >= PickerFrame.TOP && fy < PickerFrame.BOTTOM) {
            final int most = Math.max(0, entries.size() - Picker.ROWS);
            top = Math.max(0, Math.min(most, top - (int) Math.signum(amount)));
            row = Math.max(top, Math.min(top + Picker.ROWS - 1, row));
            return true;
        }
        return false;
    }

    private void show() {
        if (row < top) {
            top = row;
        } else if (row >= top + Picker.ROWS) {
            top = row - Picker.ROWS + 1;
        }
    }

    static String length(int tics) {
        final int s = tics / DemoFile.TICRATE;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
            : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    static final String[] SKILLS = {"ITYTD", "HNTR", "HMP", "UV", "NM"};

    static String map(Entry e) {
        final DemoFile d = e.demo();
        if (d.mapName() != null && !d.mapName().isEmpty()) {
            return d.mapName().toUpperCase(Locale.ROOT);
        }
        final boolean episodes = e.game() != null && !e.picked() ? e.game().scheme() == WadFile.EPISODES
            : d.map() <= 9 && (e.game() != null ? e.game().scheme() == WadFile.EPISODES : d.episode() > 1 || doomOne(d.iwad()));
        return episodes ? "E" + d.episode() + "M" + d.map() : String.format(Locale.ROOT, "MAP%02d", d.map());
    }

    private static boolean doomOne(String iwad) {
        return iwad != null && List.of("doom.wad", "doomu.wad", "udoom.wad", "doom1.wad", "freedoom1.wad", "chex.wad")
            .contains(iwad.toLowerCase(Locale.ROOT));
    }

    static String port(DemoFile d) {
        if (d.replay()) {
            return "LATTE";
        }
        if (d.port() != null && !d.port().isBlank()) {
            final String[] words = d.port().trim().split("\\s+");
            String name = words[0].toUpperCase(Locale.ROOT);
            if (name.endsWith("-DOOM")) {
                name = name.substring(0, name.length() - 5);
            }
            for (String w : words) {
                if (!w.isEmpty() && Character.isDigit(w.charAt(0))) {
                    final String[] v = w.split("\\.");
                    return name + " " + (v[0].equals("0") && v.length > 1 ? "0." + v[1] : v[0]);
                }
            }
            return name;
        }
        return switch (d.version()) {
            case 109 -> "DOOM 1.9";
            case 111 -> "LONGTICS";
            case 200, 201, 202 -> "BOOM";
            case 203 -> "MBF";
            case 221 -> "MBF21";
            default -> d.version() < 100 ? "DOOM 1.2" : d.version() < 109 ? "DOOM 1." + (d.version() - 100) : "V" + d.version();
        };
    }

    static List<WadFile> mods(Entry e) {
        final List<WadFile> levels = e.files().stream().filter(f -> f.maps() > 0 || f.archive()).toList();
        return levels.isEmpty() ? e.files() : levels;
    }

    static String display(String fileName) {
        final int dot = fileName.lastIndexOf('.');
        return (dot > 0 ? fileName.substring(0, dot) : fileName).toUpperCase(Locale.ROOT);
    }

    public static String name(Entry e) {
        final DemoFile d = e.demo();
        return d.builtIn() ? Picker.display(d.source()) + " " + d.lump() : d.name().toUpperCase(Locale.ROOT);
    }
}
