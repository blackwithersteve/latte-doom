package com.blackwithersteve.lattedoom;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public final class Natives {
    private static final String OS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    private static final String ARCH = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
    public static final boolean WINDOWS = OS.startsWith("windows");
    public static final String PLATFORM = (WINDOWS ? "win" : OS.startsWith("mac") ? "mac" : "linux") + "-"
        + (ARCH.equals("amd64") || ARCH.equals("x86_64") ? "x64" : ARCH.equals("aarch64") ? "arm64" : ARCH);
    public static final String EXT = WINDOWS ? ".dll" : OS.startsWith("mac") ? ".dylib" : ".so";
    public static final String LIBRARY = "latte_doom" + EXT;

    public static Path unpack() throws IOException {
        final Path dir = FabricLoader.getInstance().getGameDir().resolve("latte-doom").resolve("natives").resolve(PLATFORM);
        Files.createDirectories(dir);
        final List<String> files;
        try (InputStream in = Natives.class.getResourceAsStream("/natives/" + PLATFORM + "/files.txt")) {
            if (in == null) {
                throw new IOException("the jar carries no natives for " + PLATFORM);
            }
            files = new String(in.readAllBytes()).lines().map(String::trim).filter(s -> !s.isEmpty()).toList();
        }
        for (String f : files) {
            final Path out = dir.resolve(f);
            try (InputStream in = Natives.class.getResourceAsStream("/natives/" + PLATFORM + "/" + f)) {
                if (in == null) {
                    throw new IOException("missing native resource " + f);
                }
                final byte[] bytes = in.readAllBytes();
                // compare contents: a rebuilt library can keep its size
                if (Files.exists(out) && java.util.Arrays.equals(Files.readAllBytes(out), bytes)) {
                    continue;
                }
                final Path tmp = dir.resolve(f + ".new");
                Files.write(tmp, bytes);
                try {
                    Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException locked) {
                    Files.deleteIfExists(tmp);
                }
            }
        }
        return dir;
    }

    public static void preload(Path dir) throws IOException {
        final List<Path> pending = new ArrayList<>();
        try (var s = Files.list(dir)) {
            s.filter(p -> p.getFileName().toString().endsWith(EXT) && !p.getFileName().toString().startsWith("latte_doom"))
                .forEach(pending::add);
        }
        UnsatisfiedLinkError last = null;
        for (int pass = 0; pass < 8 && !pending.isEmpty(); pass++) {
            final List<Path> failed = new ArrayList<>();
            for (Path p : pending) {
                try {
                    System.load(p.toAbsolutePath().toString());
                } catch (UnsatisfiedLinkError e) {
                    last = e;
                    failed.add(p);
                }
            }
            if (failed.size() == pending.size()) {
                break;
            }
            pending.clear();
            pending.addAll(failed);
        }
        if (!pending.isEmpty()) {
            throw new IOException("runtime libraries would not load: " + pending + (last != null ? " (" + last.getMessage() + ")" : ""));
        }
    }

    // a library maps once per file: each engine life loads its own copy
    public static Path freshLibrary(Path dir, int life) throws IOException {
        final Path src = dir.resolve(LIBRARY);
        final Path copy = dir.resolve("latte_doom-" + life + EXT);
        Files.copy(src, copy, StandardCopyOption.REPLACE_EXISTING);
        return copy;
    }

    public static void sweep(Path dir) {
        final Pattern copies = Pattern.compile("latte_doom-\\d+" + Pattern.quote(EXT));
        try (var s = Files.list(dir)) {
            s.filter(p -> copies.matcher(p.getFileName().toString()).matches()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    private Natives() {
    }
}
