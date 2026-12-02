package com.blackwithersteve.lattedoom.wads;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

public final class WadLibrary {
    private static final Map<String, List<String>> KNOWN = Map.of("id1.wad", List.of("id24res.wad", "id1-res.wad"));
    private static final List<String> RESOURCE_WORDS = List.of("res", "resource", "resources", "gfx", "tex", "textures", "mus", "music",
        "snd", "sfx", "sounds");
    private static final List<String> DOOM_ORDER = List.of("doom.wad", "doomu.wad", "udoom.wad", "freedoom1.wad", "doom1.wad");
    private static final List<String> DOOM2_ORDER = List.of("doom2.wad", "doom2f.wad", "freedoom2.wad", "tnt.wad", "plutonia.wad");

    public final List<WadFile> files;
    public final List<Path> folders;

    private WadLibrary(List<WadFile> files, List<Path> folders) {
        this.files = List.copyOf(files);
        this.folders = List.copyOf(folders);
    }

    public static WadLibrary scan(List<Path> folders) {
        final Map<String, WadFile> byName = new LinkedHashMap<>();
        for (Path dir : folders) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> list = Files.list(dir)) {
                list.filter(Files::isRegularFile).sorted().forEach(p -> {
                    final WadFile f = p.getFileName().toString().equalsIgnoreCase("woof.pk3") ? null : WadFile.read(p);
                    if (f != null) {
                        byName.putIfAbsent(f.name().toLowerCase(Locale.ROOT), f);
                    }
                });
            } catch (IOException ignored) {
            }
        }
        final List<WadFile> all = new ArrayList<>(byName.values());
        all.sort(Comparator.comparing((WadFile f) -> f.kind().ordinal()).thenComparing(f -> f.name().toLowerCase(Locale.ROOT)));
        return new WadLibrary(all, folders);
    }

    public List<WadFile> of(WadFile.Kind kind) {
        return files.stream().filter(f -> f.kind() == kind).toList();
    }

    public WadFile find(String wanted) {
        final String w = wanted.toLowerCase(Locale.ROOT);
        for (WadFile f : files) {
            if (f.name().toLowerCase(Locale.ROOT).equals(w)) {
                return f;
            }
        }
        for (WadFile f : files) {
            if (f.stem().equals(w)) {
                return f;
            }
        }
        return null;
    }

    public List<WadFile> brings(WadFile mod) {
        return companions(mod, null);
    }

    public WadFile owner(WadFile f) {
        if (f.kind() != WadFile.Kind.MOD || f.maps() > 0 || f.archive()) {
            return null;
        }
        for (WadFile m : of(WadFile.Kind.MOD)) {
            if (m != f && m.maps() > 0 && companions(m, null).contains(f)) {
                return m;
            }
        }
        return null;
    }

    public List<WadFile> offered() {
        final List<WadFile> out = new ArrayList<>();
        for (WadFile f : files) {
            final boolean loosePatchOfAMod = f.kind() == WadFile.Kind.PATCH
                && of(WadFile.Kind.MOD).stream().anyMatch(m -> m.stem().equals(f.stem()));
            if (f.foreign() == null && owner(f) == null && !loosePatchOfAMod) {
                out.add(f);
            }
        }
        return out;
    }

    public record Plan(WadFile game, List<WadFile> files, List<WadFile> patches, List<String> notes, String problem) {
        public String summary() {
            final StringBuilder s = new StringBuilder();
            for (List<WadFile> part : List.of(files, patches)) {
                for (WadFile f : part) {
                    s.append(s.isEmpty() ? "" : " + ").append(f.name());
                }
            }
            return s.isEmpty() ? game.name() : s + " over " + game.name();
        }
    }

    public Plan plan(List<String> wanted, Path preferred) {
        final List<String> notes = new ArrayList<>();
        WadFile game = null;
        final List<WadFile> mods = new ArrayList<>(), patches = new ArrayList<>();
        for (String name : wanted) {
            final WadFile f = find(name);
            if (f == null) {
                return fail("no such file in the library: " + name);
            }
            if (f.foreign() != null) {
                return fail(f.name() + " is " + f.foreign() + ", which Woof does not run");
            }
            switch (f.kind()) {
                case GAME -> {
                    if (game != null && game != f) {
                        notes.add(game.name() + " gives way to " + f.name() + ": one base game at a time");
                    }
                    game = f;
                }
                case MOD -> add(mods, f);
                case PATCH -> add(patches, f);
            }
        }
        if (game == null && mods.isEmpty() && patches.isEmpty()) {
            return fail("nothing to play");
        }
        if (mods.stream().noneMatch(m -> m.maps() > 0 || m.archive())) {
            final List<WadFile> meant = new ArrayList<>();
            for (WadFile m : mods) {
                final WadFile owner = owner(m);
                if (owner != null) {
                    notes.add(m.name() + " has no levels of its own: it belongs to " + owner.name() + ", which is played");
                }
                add(meant, owner != null ? owner : m);
            }
            mods.clear();
            mods.addAll(meant);
        }
        if (game == null) {
            boolean episodes = false, maps = false;
            for (WadFile m : mods) {
                episodes |= m.scheme() == WadFile.EPISODES || m.scheme() == WadFile.BOTH;
                maps |= m.scheme() == WadFile.MAPS || m.scheme() == WadFile.BOTH;
            }
            game = base(episodes && !maps ? WadFile.EPISODES : maps && !episodes ? WadFile.MAPS : WadFile.NONE, preferred);
            if (game == null) {
                return fail((episodes && !maps ? "DOOM.WAD" : "DOOM2.WAD") + " is not in the library: put it in " + folders.get(0));
            }
        }
        // resources load before their mod, so the mod's lumps win
        final List<WadFile> files = new ArrayList<>();
        for (WadFile m : mods) {
            for (WadFile c : companions(m, notes)) {
                add(files, c);
            }
            for (WadFile part : parts(m, notes)) {
                add(files, part);
            }
        }
        if (!files.isEmpty() && game.name().equalsIgnoreCase("doom1.wad")) {
            return fail("the shareware DOOM1.WAD takes no mods");
        }
        if (!files.isEmpty() && files.stream().noneMatch(f -> f.maps() > 0 || f.archive())) {
            notes.add("no levels in these files: " + game.name() + "'s own are played, with what the files change");
        }
        if (files.stream().noneMatch(WadFile::dehacked)) {
            for (WadFile f : files) {
                for (WadFile p : of(WadFile.Kind.PATCH)) {
                    if (p.stem().equals(f.stem()) && !patches.contains(p)) {
                        patches.add(p);
                        notes.add(p.name() + " goes with " + f.name());
                    }
                }
            }
        }
        return new Plan(game, List.copyOf(files), List.copyOf(patches), List.copyOf(notes), null);
    }

    private static Plan fail(String problem) {
        return new Plan(null, List.of(), List.of(), List.of(), problem);
    }

    private static void add(List<WadFile> to, WadFile f) {
        if (!to.contains(f)) {
            to.add(f);
        }
    }

    private WadFile base(char family, Path preferred) {
        final List<WadFile> games = of(WadFile.Kind.GAME).stream().filter(g -> g.foreign() == null).toList();
        if (family == WadFile.NONE && preferred != null) {
            for (WadFile g : games) {
                if (g.path().equals(preferred) || g.name().equalsIgnoreCase(preferred.getFileName().toString())) {
                    return g;
                }
            }
        }
        final List<List<String>> orders = family == WadFile.EPISODES ? List.of(DOOM_ORDER) : family == WadFile.MAPS ? List.of(DOOM2_ORDER)
            : List.of(DOOM2_ORDER, DOOM_ORDER);
        for (List<String> order : orders) {
            for (String name : order) {
                for (WadFile g : games) {
                    if (g.name().equalsIgnoreCase(name)) {
                        return g;
                    }
                }
            }
        }
        for (WadFile g : games) {
            if (family == WadFile.NONE || g.scheme() == family || g.scheme() == WadFile.BOTH) {
                return g;
            }
        }
        return null;
    }

    private List<WadFile> parts(WadFile mod, List<String> notes) {
        final String stem = mod.stem();
        if (stem.length() >= 2 && Character.isLetter(stem.charAt(stem.length() - 1)) && !mod.archive()) {
            final String root = stem.substring(0, stem.length() - 1);
            final List<WadFile> parts = new ArrayList<>();
            for (WadFile f : of(WadFile.Kind.MOD)) {
                if (!f.archive() && f.stem().length() == stem.length() && f.stem().startsWith(root)
                    && Character.isLetter(f.stem().charAt(root.length()))) {
                    parts.add(f);
                }
            }
            if (parts.size() >= 2) {
                parts.sort(Comparator.comparing(WadFile::stem));
                for (WadFile f : parts) {
                    if (f != mod) {
                        notes.add(f.name() + " is a part of the same mod as " + mod.name());
                    }
                }
                return parts;
            }
        }
        return List.of(mod);
    }

    private final Map<WadFile, List<WadFile>> companionsKept = new java.util.concurrent.ConcurrentHashMap<>();

    private List<WadFile> companions(WadFile mod, List<String> notes) {
        final List<String> known = KNOWN.get(mod.name().toLowerCase(Locale.ROOT));
        if (known != null && notes != null) {
            for (String name : known) {
                if (find(name) == null) {
                    notes.add(name + " is not in the library: " + mod.name() + " needs it");
                }
            }
        }
        final List<WadFile> out = companionsKept.computeIfAbsent(mod, this::findCompanions);
        if (notes != null) {
            for (WadFile c : out) {
                notes.add(c.name() + " goes with " + mod.name());
            }
        }
        return out;
    }

    private List<WadFile> findCompanions(WadFile mod) {
        final List<WadFile> out = new ArrayList<>();
        final List<String> known = KNOWN.get(mod.name().toLowerCase(Locale.ROOT));
        if (known != null) {
            for (String name : known) {
                final WadFile c = find(name);
                if (c != null) {
                    add(out, c);
                }
            }
        }
        final String stem = mod.stem();
        for (WadFile f : of(WadFile.Kind.MOD)) {
            if (f == mod || f.archive()) {
                continue;
            }
            final String other = f.stem();
            if (other.length() > stem.length() + 1 && other.startsWith(stem) && "-_".indexOf(other.charAt(stem.length())) >= 0
                && RESOURCE_WORDS.contains(other.substring(stem.length() + 1)) && f.maps() == 0) {
                add(out, f);
            }
        }
        return List.copyOf(out);
    }
}
