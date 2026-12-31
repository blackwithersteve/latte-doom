package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.config.SteveConfig;
import com.blackwithersteve.lattedoom.config.SteveFolder;
import com.blackwithersteve.lattedoom.config.SteveLevel;
import com.blackwithersteve.lattedoom.coop.Seat;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import net.minecraft.client.Minecraft;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.Supplier;

final class SteveConfigs {
    private static final int MOST_TOLD = 12;

    // wads: by name, the last PWAD first, the IWAD last. shared: a shared game's config, null alone
    private record Game(WoofEngine engine, List<String> wads, SteveConfig shared) {
    }

    record Setup(String map, int skill, int card) {
    }

    private static volatile Game game;
    private static volatile Setup setup;
    private static volatile List<String> told = List.of(), shown = List.of();

    private SteveConfigs() {
    }

    private static SteveFolder folder() {
        return new SteveFolder(Launch.dir().resolve("steve"));
    }

    // before the engine's init: a first level is set up inside it
    static void begin(WoofEngine e, Launch launch, Seat seat) {
        folder().unpack();
        final List<String> wads = new ArrayList<>();
        for (int i = launch.pwads.size() - 1; i >= 0; i--) {
            wads.add(SteveFolder.stem(launch.pwads.get(i).getFileName().toString()));
        }
        if (launch.iwad != null) {
            wads.add(SteveFolder.stem(launch.iwad.getFileName().toString()));
        }
        final Game g = new Game(e, wads, seat == null ? null : seat.config().load());
        game = g;
        setup = null;
        SteveSpoils.started = null;
        e.nativeApi().setLevelHook((episode, map, skill, card, commercial) -> level(g, episode, map, skill, card, commercial != 0));
        e.nativeApi().setConfigsHook(picked -> configs(g, picked));
    }

    // inside the engine's init or tick: nothing may leave it
    private static void level(Game g, int episode, int map, int skill, int card, boolean commercial) {
        try {
            final Setup a = new Setup(commercial ? String.format(Locale.ROOT, "MAP%02d", map) : "E" + episode + "M" + map, skill, card);
            final WoofNative n = g.engine().nativeApi();
            final SteveConfig c = read(g, () -> lump(n));
            final SteveLevel lv = c.level(a.map(), a.skill(), c.cardKey(a.card()));
            setup = a;
            SteveSpoils.started = lv;
            SteveSpoils.level = lv;
            // every engine of a shared game must come to the same
            final boolean steve = g.shared() == null ? Steve.on() || LatteDoomClient.steveStart()
                : n.get(WoofNative.HOST_STEVES) != 0 || !g.engine().coopThere() && LatteDoomClient.steveStart();
            n.setLevelRules(lv.engine(steve));
            if (g.shared() == null) {
                tell(c);
            }
        } catch (Throwable t) {
            Latte.LOG.error("Steve's config was not read", t);
        }
    }

    // inside the engine's tick: nothing may leave it
    private static void configs(Game g, int picked) {
        try {
            final WoofNative n = g.engine().nativeApi();
            if (g.shared() != null) {
                n.setConfigs(List.of(g.shared().name), 0);
            } else if (picked < 0) {
                final boolean lump = lump(n) != null;
                final List<String> names = new ArrayList<>(List.of(SteveConfig.DEFAULT));
                names.addAll(folder().names());
                if (lump) {
                    names.add(SteveConfig.LUMP);
                }
                final String now = folder().active(g.wads(), lump);
                int at = 0;
                for (int i = 0; i < names.size(); i++) {
                    at = names.get(i).equalsIgnoreCase(now) ? i : at;
                }
                shown = names;
                n.setConfigs(names, at);
            } else if (picked < shown.size()) {
                folder().pick(g.wads(), shown.get(picked));
            }
        } catch (Throwable t) {
            Latte.LOG.error("Steve's configs were not listed", t);
        }
    }

    // null before the first level
    static Setup setup() {
        return setup;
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
        if (g.shared() != null) {
            return List.of("Steve's config " + g.shared().name + " is this game's, the server's own");
        }
        final SteveConfig c = read(g, () -> text(g.engine().wadLump(SteveConfig.LUMP)));
        SteveSpoils.level = c.level(a.map(), a.skill(), c.cardKey(a.card()));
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
        return bytes == null || bytes.length == 0 || bytes.length > SteveFolder.MOST_BYTES ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    private static SteveConfig read(Game g, Supplier<String> lump) {
        if (g.shared() != null) {
            return g.shared();
        }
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
            : SteveConfig.LUMP.equals(name) ? once.get() : folder().text(name);
        return SteveConfig.load(source, folder().active(g.wads(), once.get() != null), SteveSpoils::itemKnown);
    }
}
