package com.blackwithersteve.lattedoom.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
import java.util.TreeMap;
import java.util.stream.Stream;

// config/latte-doom/steve: the configs by name, and which one a game takes
public record SteveFolder(Path dir) {
    public static final int MOST_BYTES = 4 << 20;
    private static final Logger LOG = LoggerFactory.getLogger("latte-doom");
    private static final String PICKS = "picks.txt", PAGE = "README.txt";

    public static String stem(String file) {
        final int dot = file.lastIndexOf('.');
        return (dot > 0 ? file.substring(0, dot) : file).toLowerCase(Locale.ROOT);
    }

    public void unpack() {
        try {
            Files.createDirectories(dir);
            for (String name : List.of(SteveConfig.DEFAULT + ".json", PAGE)) {
                try (InputStream in = SteveConfig.class.getResourceAsStream("/lattedoom/steve/" + name)) {
                    final byte[] own = in == null ? null : in.readAllBytes();
                    final Path file = dir.resolve(name);
                    if (own != null && !(Files.isRegularFile(file) && Arrays.equals(Files.readAllBytes(file), own))) {
                        Files.write(file, own);
                    }
                }
            }
        } catch (IOException e) {
            LOG.warn("Steve's configs: {}", e.toString());
        }
    }

    // by lower case name; a config is a file of the folder, never a path
    private Map<String, Path> files() {
        final Map<String, Path> out = new TreeMap<>();
        try (Stream<Path> all = Files.isDirectory(dir) ? Files.list(dir) : Stream.empty()) {
            all.filter(Files::isRegularFile).forEach(p -> {
                final String file = p.getFileName().toString();
                final String name = file.length() > 5 && file.toLowerCase(Locale.ROOT).endsWith(".json") ? file.substring(0, file.length() - 5)
                    : null;
                if (name != null && !name.equalsIgnoreCase(SteveConfig.DEFAULT) && !name.equalsIgnoreCase(SteveConfig.LUMP)) {
                    out.putIfAbsent(name.toLowerCase(Locale.ROOT), p);
                }
            });
        } catch (IOException | UncheckedIOException e) {
            LOG.warn("Steve's configs: {}", e.toString());
        }
        return out;
    }

    public List<String> names() {
        final List<String> out = new ArrayList<>();
        for (Path p : files().values()) {
            final String file = p.getFileName().toString();
            out.add(file.substring(0, file.length() - 5));
        }
        return out;
    }

    // null: no config of that name
    public String text(String name) throws IOException {
        final Path file = files().get(name.toLowerCase(Locale.ROOT));
        return file == null || Files.size(file) > MOST_BYTES ? null : Files.readString(file, StandardCharsets.UTF_8);
    }

    // the pick for the first WAD, a file named like one, the WAD's lump, the default
    public String active(List<String> wads, boolean lump) {
        final Map<String, Path> files = files();
        final String pick = wads.isEmpty() ? null : picks().get(wads.get(0));
        if (pick != null && (pick.equals(SteveConfig.DEFAULT) || (pick.equals(SteveConfig.LUMP) ? lump
            : files.containsKey(pick.toLowerCase(Locale.ROOT))))) {
            return pick;
        }
        for (String wad : wads) {
            if (files.containsKey(wad)) {
                return wad;
            }
        }
        return lump ? SteveConfig.LUMP : SteveConfig.DEFAULT;
    }

    private Map<String, String> picks() {
        final Map<String, String> out = new LinkedHashMap<>();
        final Path file = dir.resolve(PICKS);
        if (Files.isRegularFile(file)) {
            try {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    final int tab = line.indexOf('\t');
                    if (tab > 0 && tab < line.length() - 1) {
                        out.put(line.substring(0, tab), line.substring(tab + 1));
                    }
                }
            } catch (IOException e) {
                LOG.warn("Steve's configs: {}", e.toString());
            }
        }
        return out;
    }

    // holds from the next level's start
    public void pick(List<String> wads, String name) {
        if (wads.isEmpty()) {
            return;
        }
        final Map<String, String> all = picks();
        all.put(wads.get(0), name);
        final List<String> lines = new ArrayList<>();
        all.forEach((wad, config) -> lines.add(wad + "\t" + config));
        try {
            Files.createDirectories(dir);
            Files.write(dir.resolve(PICKS), lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn("Steve's configs: {}", e.toString());
        }
    }
}
