package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.config.SteveConfig;
import com.blackwithersteve.lattedoom.config.SteveLevel;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Stream;

final class SteveConfigs {
    private static final String PICKS = "picks.txt", PAGE = "README.txt";
    private static final int MOST_BYTES = 4 << 20, MOST_TOLD = 12;

    // wads: the game's WADs by name, the last PWAD first, the IWAD last
    private record Game(WoofEngine engine, List<String> wads) {
    }

    private record Setup(String map, int skill, int card) {
    }

    private static volatile Game game;
    private static volatile Setup setup;
    private static volatile SteveLevel started;
    private static volatile List<String> told = List.of(), shown = List.of();
    private static final List<String> CARDS = new ArrayList<>();

    private SteveConfigs() {
    }

    static Path dir() {
        return Launch.dir().resolve("steve");
    }

    // before the engine's init: a first level is set up inside it
    static void begin(WoofEngine e, Launch launch) {
        unpack();
        final List<String> wads = new ArrayList<>();
        for (int i = launch.pwads.size() - 1; i >= 0; i--) {
            wads.add(stem(launch.pwads.get(i)));
        }
        if (launch.iwad != null) {
            wads.add(stem(launch.iwad));
        }
        final Game g = new Game(e, wads);
        synchronized (CARDS) {
            CARDS.clear();
        }
        game = g;
        setup = null;
        started = null;
        e.nativeApi().setLevelHook((episode, map, skill, card, commercial) -> level(g, episode, map, skill, card, commercial != 0));
        e.nativeApi().setConfigsHook(picked -> configs(g, picked));
    }

    private static String stem(Path p) {
        final String name = p.getFileName().toString();
        final int dot = name.lastIndexOf('.');
        return (dot > 0 ? name.substring(0, dot) : name).toLowerCase(Locale.ROOT);
    }

    private static void unpack() {
        try {
            Files.createDirectories(dir());
            for (String name : List.of(SteveConfig.DEFAULT + ".json", PAGE)) {
                try (InputStream in = SteveConfig.class.getResourceAsStream("/lattedoom/steve/" + name)) {
                    final byte[] own = in == null ? null : in.readAllBytes();
                    final Path file = dir().resolve(name);
                    if (own != null && !(Files.isRegularFile(file) && Arrays.equals(Files.readAllBytes(file), own))) {
                        Files.write(file, own);
                    }
                }
            }
        } catch (IOException e) {
            Latte.LOG.warn("Steve's configs: {}", e.toString());
        }
    }

    // inside the engine's init or tick: nothing may leave it
    private static void level(Game g, int episode, int map, int skill, int card, boolean commercial) {
        try {
            final Setup a = new Setup(commercial ? String.format(Locale.ROOT, "MAP%02d", map) : "E" + episode + "M" + map, skill, card);
            final WoofNative n = g.engine().nativeApi();
            final SteveLevel lv = read(g, () -> lump(n)).level(a.map(), a.skill(), cardKey(a.card()));
            setup = a;
            started = lv;
            SteveSpoils.level = lv;
            n.setLevelRules(lv.engine(Steve.on() || LatteDoomClient.steveStart()));
            tell(lv.config);
        } catch (Throwable t) {
            Latte.LOG.error("Steve's config was not read", t);
        }
    }

    // inside the engine's tick: nothing may leave it
    private static void configs(Game g, int picked) {
        try {
            final WoofNative n = g.engine().nativeApi();
            if (picked < 0) {
                final List<String> names = names(() -> lump(n));
                final String now = active(g, () -> lump(n));
                int at = 0;
                for (int i = 0; i < names.size(); i++) {
                    at = names.get(i).equalsIgnoreCase(now) ? i : at;
                }
                shown = names;
                n.setConfigs(names, at);
            } else if (picked < shown.size()) {
                pick(g, shown.get(picked));
            }
        } catch (Throwable t) {
            Latte.LOG.error("Steve's configs were not listed", t);
        }
    }

    // null before the first level
    static SteveLevel started() {
        return started;
    }

    private static void tell(SteveConfig c) {
        final List<String> problems = List.copyOf(c.problems);
        if (problems.equals(told)) {
            return;
        }
        told = problems;
        for (String p : problems) {
            Latte.LOG.warn("Steve's config: {}", p);
        }
        if (!problems.isEmpty()) {
            final String line = "Steve's config " + c.name + ": " + problems.size() + (problems.size() == 1 ? " problem" : " problems")
                + ", /latte config reload names " + (problems.size() == 1 ? "it" : "them");
            Minecraft.getInstance().execute(() -> Latte.chat(line));
        }
    }

    // DOOM's own numbers hold from the next level's start, the rest at once
    static List<String> reload() {
        final Game g = game;
        final Setup a = setup;
        if (g == null || a == null || !g.engine().running()) {
            return List.of("no level of Steve's: /latte start first");
        }
        final SteveConfig c = read(g, () -> text(g.engine().wadLump(SteveConfig.LUMP)));
        SteveSpoils.level = c.level(a.map(), a.skill(), cardKey(a.card()));
        told = List.copyOf(c.problems);
        final List<String> out = new ArrayList<>(List.of("Steve's config " + c.name + ": " + String.join(", ", c.files)));
        for (int i = 0; i < c.problems.size() && i < MOST_TOLD; i++) {
            out.add(c.problems.get(i));
        }
        if (c.problems.size() > MOST_TOLD) {
            out.add("and " + (c.problems.size() - MOST_TOLD) + " more, in the log");
            c.problems.forEach(p -> Latte.LOG.warn("Steve's config: {}", p));
        }
        return out;
    }

    static List<String> look(Minecraft mc) {
        final DoomSolid.Face f = DoomSolid.face(mc.hitResult);
        if (f == null) {
            return List.of("no surface of DOOM's under the crosshair");
        }
        final String texture = f.texture().toUpperCase(Locale.ROOT);
        final String what = (texture.isEmpty() ? "-" : texture) + " "
            + (f.surface() == SteveConfig.WALL ? "wall" : f.surface() == SteveConfig.FLOOR ? "floor" : "ceiling");
        if (texture.isEmpty() || texture.equals("-") || texture.startsWith("F_SKY")) {
            return List.of(what + ": never mined");
        }
        final List<String> rules = SteveSpoils.level.look(texture, f.surface());
        final List<String> out = new ArrayList<>(List.of(what + (rules.isEmpty() ? ": no rule, stone and nothing" : ":")));
        out.addAll(rules);
        return out;
    }

    static List<String> testable() {
        final List<String> out = new ArrayList<>(SteveConfig.MONSTERS);
        out.addAll(SteveConfig.PICKUPS);
        out.addAll(SteveConfig.TREES);
        return out;
    }

    // name: a monster, pickup or tree, else a wall's texture mined with the right tool
    static List<String> test(String name, int times) {
        final SteveLevel lv = SteveSpoils.level;
        final String word = name.toLowerCase(Locale.ROOT), texture = name.toUpperCase(Locale.ROOT);
        final SteveLevel.Monster monster = SteveConfig.stock(word);
        final Random random = new Random();
        final SteveLevel.Rng r = new SteveLevel.Rng() {
            @Override
            public int between(int least, int most) {
                return least + random.nextInt(most - least + 1);
            }

            @Override
            public double unit() {
                return random.nextDouble();
            }
        };
        final Map<String, Integer> got = new LinkedHashMap<>();
        double xp = 0;
        for (int i = 0; i < times; i++) {
            final List<SteveLevel.Drop> drops;
            if (monster != null) {
                final SteveLevel.Kill kill = lv.kill(r, monster, 0);
                xp += kill.xp();
                drops = kill.drops();
            } else {
                drops = SteveConfig.PICKUPS.contains(word) ? lv.pickup(r, word, false) : SteveConfig.TREES.contains(word) ? lv.tree(r, word)
                    : lv.mine(r, texture, SteveConfig.WALL, true, 0);
            }
            if (drops == null) {
                return List.of(texture + ": not mined");
            }
            for (SteveLevel.Drop d : drops) {
                got.merge((d.lootTable() ? "loot table " : "") + (d.item().startsWith("minecraft:") ? d.item().substring(10) : d.item()),
                    d.count(), Integer::sum);
            }
        }
        final List<String> items = new ArrayList<>();
        got.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).forEach(e -> items.add(e.getKey() + " " + e.getValue()));
        final boolean named = monster != null || SteveConfig.PICKUPS.contains(word) || SteveConfig.TREES.contains(word);
        return List.of((named ? word : texture) + " x" + times + (monster == null ? "" : ", " + Math.round(xp) + " xp") + ": "
            + (items.isEmpty() ? "nothing" : String.join(", ", items)));
    }

    private static String lump(WoofNative n) {
        final int num = n.lumpNum(SteveConfig.LUMP);
        return num < 0 ? null : text(n.lump(num));
    }

    private static String text(byte[] bytes) {
        return bytes == null || bytes.length == 0 || bytes.length > MOST_BYTES ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    private static SteveConfig read(Game g, Supplier<String> lump) {
        final String[] kept = new String[1];
        final boolean[] looked = new boolean[1];
        final Supplier<String> once = () -> {
            if (!looked[0]) {
                looked[0] = true;
                kept[0] = lump.get();
            }
            return kept[0];
        };
        final SteveConfig.Source source = name -> SteveConfig.DEFAULT.equalsIgnoreCase(name) ? SteveConfig.shipped()
            : SteveConfig.LUMP.equals(name) ? once.get() : file(name);
        return SteveConfig.load(source, active(g, once), SteveConfigs::itemKnown);
    }

    private static boolean itemKnown(String text) {
        final int at = text.indexOf('[');
        final Identifier id = Identifier.tryParse((at < 0 ? text : text.substring(0, at)).trim());
        return id != null && BuiltInRegistries.ITEM.containsKey(id);
    }

    // by lower case name, in that order; a config is a file of the folder, never a path
    private static Map<String, Path> files() {
        final Map<String, Path> out = new TreeMap<>();
        try (Stream<Path> all = Files.isDirectory(dir()) ? Files.list(dir()) : Stream.empty()) {
            all.filter(Files::isRegularFile).forEach(p -> {
                final String file = p.getFileName().toString();
                final String name = file.length() > 5 && file.toLowerCase(Locale.ROOT).endsWith(".json") ? file.substring(0, file.length() - 5)
                    : null;
                if (name != null && !name.equalsIgnoreCase(SteveConfig.DEFAULT) && !name.equalsIgnoreCase(SteveConfig.LUMP)) {
                    out.putIfAbsent(name.toLowerCase(Locale.ROOT), p);
                }
            });
        } catch (IOException | UncheckedIOException e) {
            Latte.LOG.warn("Steve's configs: {}", e.toString());
        }
        return out;
    }

    private static String file(String name) throws IOException {
        final Path file = files().get(name.toLowerCase(Locale.ROOT));
        return file == null || Files.size(file) > MOST_BYTES ? null : Files.readString(file, StandardCharsets.UTF_8);
    }

    // the pick for this WAD, else the WAD's own file, else its lump, else the default
    private static String active(Game g, Supplier<String> lump) {
        final Map<String, Path> files = files();
        final String pick = g.wads().isEmpty() ? null : picks().get(g.wads().get(0));
        if (pick != null && (pick.equals(SteveConfig.DEFAULT) || (pick.equals(SteveConfig.LUMP) ? lump.get() != null
            : files.containsKey(pick.toLowerCase(Locale.ROOT))))) {
            return pick;
        }
        for (String wad : g.wads()) {
            if (files.containsKey(wad)) {
                return wad;
            }
        }
        return lump.get() != null ? SteveConfig.LUMP : SteveConfig.DEFAULT;
    }

    private static List<String> names(Supplier<String> lump) {
        final List<String> out = new ArrayList<>(List.of(SteveConfig.DEFAULT));
        for (Path p : files().values()) {
            final String file = p.getFileName().toString();
            out.add(file.substring(0, file.length() - 5));
        }
        if (lump.get() != null) {
            out.add(SteveConfig.LUMP);
        }
        return out;
    }

    private static Map<String, String> picks() {
        final Map<String, String> out = new LinkedHashMap<>();
        final Path file = dir().resolve(PICKS);
        if (Files.isRegularFile(file)) {
            try {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    final int tab = line.indexOf('\t');
                    if (tab > 0 && tab < line.length() - 1) {
                        out.put(line.substring(0, tab), line.substring(tab + 1));
                    }
                }
            } catch (IOException e) {
                Latte.LOG.warn("Steve's configs: {}", e.toString());
            }
        }
        return out;
    }

    // holds from the next level's start
    private static void pick(Game g, String name) {
        if (g.wads().isEmpty()) {
            return;
        }
        final Map<String, String> all = picks();
        all.put(g.wads().get(0), name);
        final List<String> lines = new ArrayList<>();
        all.forEach((wad, config) -> lines.add(wad + "\t" + config));
        try {
            Files.createDirectories(dir());
            Files.write(dir().resolve(PICKS), lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            Latte.LOG.warn("Steve's configs: {}", e.toString());
        }
    }

    // a card's number for the engine, this start's alone, 1 on; 0: no room for another
    static int cardId(String key) {
        synchronized (CARDS) {
            int at = CARDS.indexOf(key);
            if (at < 0 && CARDS.size() < WoofNative.CARDS - 1) {
                CARDS.add(key);
                at = CARDS.size() - 1;
            }
            return at + 1;
        }
    }

    private static String cardKey(int id) {
        synchronized (CARDS) {
            return id >= 1 && id <= CARDS.size() ? CARDS.get(id - 1) : null;
        }
    }
}
