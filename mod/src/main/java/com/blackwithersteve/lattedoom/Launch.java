package com.blackwithersteve.lattedoom;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class Launch {
    public final Path baseDir;
    public final Path iwad;
    public final List<Path> pwads = new ArrayList<>();
    public final List<Path> dehs = new ArrayList<>();
    public final List<String> extra = new ArrayList<>();
    public Boolean view;
    public int maxPitch = 85;

    private Launch(Path baseDir, Path iwad) {
        this.baseDir = baseDir;
        this.iwad = iwad;
    }

    static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("latte-doom");
    }

    public static Launch read() throws IOException {
        final Path base = dir();
        Files.createDirectories(base);
        final Path file = base.resolve("launch.txt");
        if (!Files.exists(file)) {
            Files.writeString(file, """
                # latte-doom launch settings, one per line
                # iwad=C:/path/to/DOOM2.WAD      (searched in config/latte-doom when absent)
                # file=C:/path/to/id1.wad        (repeat for more PWADs; DEHACKED inside WADs loads on its own)
                # args=-skill 4 -warp 1          (any Woof command line arguments)
                # view=ours                      (who draws the 3D view at start, over the HARDWARE tab's Renderer: ours or woof)
                # maxpitch=85                    (how far free look reaches up and down, 30 to 85 degrees)
                # quiet=true                     (the mod prints nothing in chat; its lines go to the log)
                # showfps_scale=1                (the frame meter's size, 0.25 to 2; the console's showfps_scale sets it)
                """);
        }
        Path iwad = null;
        final List<Path> pwads = new ArrayList<>();
        final List<String> extra = new ArrayList<>();
        Boolean view = null;
        int maxPitch = 85;
        for (String raw : Files.readAllLines(file)) {
            final String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            final int eq = line.indexOf('=');
            if (eq < 0) {
                continue;
            }
            final String key = line.substring(0, eq).trim().toLowerCase();
            final String value = line.substring(eq + 1).trim();
            switch (key) {
                case "iwad" -> iwad = Path.of(value);
                case "file", "pwad" -> pwads.add(Path.of(value));
                case "view" -> view = !value.equalsIgnoreCase("woof");
                case "maxpitch" -> {
                    try {
                        maxPitch = Math.max(30, Math.min(85, Integer.parseInt(value)));
                    } catch (NumberFormatException e) {
                        maxPitch = 85;
                    }
                }
                case "args" -> extra.addAll(words(value));
            }
        }
        if (iwad == null) {
            for (String name : List.of("DOOM2.WAD", "doom2.wad", "DOOM.WAD", "doom.wad", "freedoom2.wad", "freedoom1.wad")) {
                final Path p = base.resolve(name);
                if (Files.exists(p)) {
                    iwad = p;
                    break;
                }
            }
        }
        final Launch l = new Launch(base, iwad);
        l.pwads.addAll(pwads);
        l.extra.addAll(extra);
        l.view = view;
        l.maxPitch = maxPitch;
        return l;
    }

    static List<String> words(String text) {
        return Arrays.stream(text.split("\\s+")).filter(a -> !a.isBlank()).toList();
    }

    private static volatile long quietStamp = Long.MIN_VALUE;
    private static volatile boolean quiet;

    public static boolean quiet() {
        final Path file = dir().resolve("launch.txt");
        try {
            final long stamp = Files.exists(file) ? Files.getLastModifiedTime(file).toMillis() : -1;
            if (stamp != quietStamp) {
                boolean q = false;
                if (stamp >= 0) {
                    for (String raw : Files.readAllLines(file)) {
                        final String line = raw.trim().toLowerCase();
                        if (line.startsWith("quiet=")) {
                            q = line.substring(6).trim().equals("true");
                        }
                    }
                }
                quiet = q;
                quietStamp = stamp;
            }
        } catch (IOException | RuntimeException e) {
        }
        return quiet;
    }

    public static double meterScale() {
        final Path file = dir().resolve("launch.txt");
        try {
            if (Files.exists(file)) {
                for (String raw : Files.readAllLines(file)) {
                    final String line = raw.trim().toLowerCase();
                    if (line.startsWith("showfps_scale=")) {
                        final double v = Double.parseDouble(line.substring(14).trim());
                        return v >= METER_SMALLEST && v <= METER_LARGEST ? v : 1;
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
        }
        return 1;
    }

    public static void saveMeterScale(double scale) {
        final Path file = dir().resolve("launch.txt");
        try {
            final List<String> lines = Files.exists(file) ? new ArrayList<>(Files.readAllLines(file)) : new ArrayList<>();
            final String entry = "showfps_scale=" + scale;
            boolean found = false;
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).trim().toLowerCase().startsWith("showfps_scale=")) {
                    lines.set(i, entry);
                    found = true;
                }
            }
            if (!found) {
                lines.add(entry);
            }
            Files.createDirectories(file.getParent());
            final Path next = file.resolveSibling("launch.txt.new");
            Files.write(next, lines);
            Files.move(next, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
        }
    }

    public Launch with(Path game, List<Path> files, List<Path> patches) {
        final Launch l = new Launch(baseDir, game);
        l.pwads.addAll(files);
        l.dehs.addAll(patches);
        l.extra.addAll(extra);
        l.view = view;
        l.maxPitch = maxPitch;
        return l;
    }

    static final List<String> COMPLEVELS = List.of("vanilla", "boom", "mbf", "mbf21");
    static final double METER_SMALLEST = 0.25, METER_LARGEST = 2;

    public String defaultComplevel() {
        return COMPLEVELS.get(Math.max(0, Math.min(3, cfg("default_complevel", 3))));
    }

    public boolean demoRecordingLatte() {
        return cfg("demo_recording", 1) != 0;
    }

    private int cfg(String key, int fallback) {
        try {
            for (String raw : Files.readAllLines(baseDir.resolve("woof.cfg"))) {
                final String[] w = raw.trim().split("\\s+");
                if (w.length == 2 && w[0].equals(key)) {
                    return Integer.parseInt(w[1]);
                }
            }
        } catch (IOException | RuntimeException ignored) {
        }
        return fallback;
    }

    public Launch withExtra(List<String> words) {
        final Launch l = with(iwad, pwads, dehs);
        l.extra.clear();
        l.extra.addAll(words);
        return l;
    }

    public List<String> args(List<String> more) {
        final List<String> a = new ArrayList<>(List.of("latte-doom"));
        if (iwad != null) {
            a.add("-iwad");
            a.add(iwad.toString());
        }
        if (!pwads.isEmpty()) {
            a.add("-file");
            for (Path p : pwads) {
                a.add(p.toString());
            }
        }
        if (!dehs.isEmpty()) {
            a.add("-deh");
            for (Path p : dehs) {
                a.add(p.toString());
            }
        }
        a.addAll(extra);
        a.addAll(more);
        return a;
    }
}
