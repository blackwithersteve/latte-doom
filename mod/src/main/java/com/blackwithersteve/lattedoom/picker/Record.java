package com.blackwithersteve.lattedoom.picker;

import com.blackwithersteve.lattedoom.wads.WadFile;
import com.blackwithersteve.lattedoom.wads.WadLibrary;
import com.blackwithersteve.lattedoom.wads.WadLumps;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

public final class Record {
    public static final int SKILL = 0, MAP = 1, MODE = 2, BACK = 3, START = 4;
    public static final String[] SKILLS = {"I'M TOO YOUNG TO DIE", "HEY, NOT TOO ROUGH", "HURT ME PLENTY", "ULTRA-VIOLENCE", "NIGHTMARE!"};
    static final int X0 = 24, Y0 = 74, X1 = 296, Y1 = 182, LABEL_X = 56, LESS_X = 112, MORE_X1 = 288, VALUE_X0 = 120, VALUE_X1 = 280;
    static final int TITLE_Y = 80, SET_Y = 92, SAVED_Y = 146;
    static final int[] ROW_Y = {108, 120, 132};
    static final int[][] BUTTON_X = {null, null, null, {34, 114}, {206, 286}};
    static final int BUTTON_Y = 160;
    private static final Pattern MAP_NAME = Pattern.compile("MAP(\\d\\d)|E(\\d)M(\\d)");
    private static final List<String> COMPLEVELS = List.of("vanilla", "boom", "mbf", "mbf21", "id24");
    private static int lastSkill = 3;

    public final WadLibrary.Plan plan;
    public final String title;
    public final List<String> maps;
    public final String refusal;
    public final String complevel;
    private final Path dir;
    private final String stem;
    private int focus = SKILL, skill = lastSkill, map;
    private String name;
    private boolean back, start, latte;

    Record(WadLibrary.Plan plan, Path dir, boolean latte) {
        this.plan = plan;
        this.dir = dir;
        this.latte = latte;
        final List<WadFile> mods = levels(plan.files());
        stem = mods.isEmpty() ? Picker.display(plan.game()) : Picker.display(mods.get(0));
        title = mods.isEmpty() ? Picker.display(plan.game())
            : Picker.display(mods.get(0)) + (mods.size() > 1 ? " +" + (mods.size() - 1) : "") + " OVER " + Picker.display(plan.game());
        maps = maps(plan);
        complevel = Stream.concat(Stream.of(plan.game()), plan.files().stream()).map(WadFile::complevel).filter(c -> c != null && COMPLEVELS.contains(c))
            .reduce((a, b) -> b).orElse(null);
        refusal = "id24".equals(complevel) ? "WOOF CANNOT RECORD ID24 YET" : maps.isEmpty() ? "NO LEVEL TO RECORD" : null;
        rename();
    }

    static List<WadFile> levels(List<WadFile> files) {
        return files.stream().filter(f -> f.maps() > 0 || f.archive()).toList();
    }

    static List<String> maps(WadLibrary.Plan plan) {
        final List<String> out = new ArrayList<>();
        for (WadFile f : levels(plan.files())) {
            for (String m : maps(f)) {
                if (!out.contains(m)) {
                    out.add(m);
                }
            }
        }
        if (out.isEmpty()) {
            out.addAll(maps(plan.game()));
        }
        out.sort(Comparator.comparingInt(Record::order));
        return List.copyOf(out);
    }

    private static int order(String m) {
        final Matcher x = MAP_NAME.matcher(m);
        return !x.matches() ? Integer.MAX_VALUE : x.group(1) != null ? Integer.parseInt(x.group(1))
            : Integer.parseInt(x.group(2)) * 10 + Integer.parseInt(x.group(3));
    }

    private static List<String> maps(WadFile f) {
        final List<String> out = new ArrayList<>();
        if (f.archive()) {
            try (ZipFile z = new ZipFile(f.path().toFile())) {
                z.stream().map(e -> e.getName().replace('\\', '/')).filter(n -> n.toLowerCase(Locale.ROOT).startsWith("maps/"))
                    .map(n -> n.substring(5).toUpperCase(Locale.ROOT)).filter(n -> n.endsWith(".WAD"))
                    .map(n -> n.substring(0, n.length() - 4)).filter(n -> MAP_NAME.matcher(n).matches()).forEach(out::add);
            } catch (IOException | RuntimeException ignored) {
            }
            return out;
        }
        final WadLumps w = WadLumps.open(f.path());
        if (w == null) {
            return out;
        }
        for (int i = 0; i + 1 < w.count(); i++) {
            final String next = w.name(i + 1);
            if ((next.equals("THINGS") || next.equals("TEXTMAP")) && MAP_NAME.matcher(w.name(i)).matches()) {
                out.add(w.name(i));
            }
        }
        return out;
    }

    public int focus() {
        return focus;
    }

    public int skill() {
        return skill;
    }

    public boolean latte() {
        return latte;
    }

    public String map() {
        return maps.isEmpty() ? "" : maps.get(map);
    }

    public String name() {
        return name;
    }

    private void rename() {
        final String prefix = (stem + "_" + map() + "_").toUpperCase(Locale.ROOT);
        int most = 0;
        if (Files.isDirectory(dir)) {
            try (Stream<Path> list = Files.list(dir)) {
                for (Path p : list.toList()) {
                    final String n = p.getFileName().toString().toUpperCase(Locale.ROOT);
                    if (n.startsWith(prefix) && n.endsWith(".LMP")) {
                        try {
                            most = Math.max(most, Integer.parseInt(n.substring(prefix.length(), n.length() - 4)));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            } catch (IOException ignored) {
            }
        }
        name = prefix + (most + 1);
    }

    public Path path() {
        return dir.resolve(name() + ".lmp");
    }

    // Woof records only with a skill and a map named (CheckDemoParams); a Latte replay adds -tas
    public List<String> args(String fallback) {
        final List<String> a = new ArrayList<>(List.of("-record", path().toString(), "-complevel", complevel != null ? complevel : fallback,
            "-skill", Integer.toString(skill + 1)));
        if (latte) {
            a.add("-tas");
        }
        a.add("-warp");
        final Matcher x = MAP_NAME.matcher(map());
        if (x.matches() && x.group(1) != null) {
            a.add(Integer.toString(Integer.parseInt(x.group(1))));
        } else if (x.matches()) {
            a.add(x.group(2));
            a.add(x.group(3));
        }
        return a;
    }

    boolean takeBack() {
        final boolean b = back;
        back = false;
        return b;
    }

    boolean takeStart() {
        final boolean s = start;
        start = false;
        if (s) {
            lastSkill = skill;
        }
        return s;
    }

    void key(Picker.Key k) {
        switch (k) {
            case UP -> focus = focus == SKILL ? START : focus == MAP ? SKILL : focus == MODE ? MAP : MODE;
            case DOWN -> focus = focus == SKILL ? MAP : focus == MAP ? MODE : focus == MODE ? START : SKILL;
            case LEFT, RIGHT -> {
                final int step = k == Picker.Key.LEFT ? -1 : 1;
                if (focus == SKILL) {
                    skill = Math.floorMod(skill + step, SKILLS.length);
                } else if (focus == MAP) {
                    map = maps.isEmpty() ? 0 : Math.floorMod(map + step, maps.size());
                    rename();
                } else if (focus == MODE) {
                    latte = !latte;
                } else {
                    focus = k == Picker.Key.LEFT ? BACK : START;
                }
            }
            case ENTER -> {
                if (focus == BACK) {
                    back = true;
                } else if (refusal == null) {
                    start = true;
                }
            }
        }
    }

    boolean hover(double fx, double fy) {
        for (int r = SKILL; r <= MODE; r++) {
            if (fx >= X0 && fx < X1 && fy >= ROW_Y[r] - 2 && fy < ROW_Y[r] + 10) {
                focus = r;
                return true;
            }
        }
        for (int b = BACK; b <= START; b++) {
            if (fx >= BUTTON_X[b][0] && fx < BUTTON_X[b][1] && fy >= BUTTON_Y && fy < BUTTON_Y + 15) {
                focus = b;
                return true;
            }
        }
        return false;
    }

    boolean click(double fx, double fy) {
        if (!hover(fx, fy)) {
            return false;
        }
        if (focus <= MODE) {
            key(fx < (VALUE_X0 + VALUE_X1) / 2.0 ? Picker.Key.LEFT : Picker.Key.RIGHT);
        } else {
            key(Picker.Key.ENTER);
        }
        return true;
    }

    boolean scroll(double fx, double fy, double amount) {
        if (!hover(fx, fy) || focus > MODE) {
            return false;
        }
        key(amount > 0 ? Picker.Key.LEFT : Picker.Key.RIGHT);
        return true;
    }
}
