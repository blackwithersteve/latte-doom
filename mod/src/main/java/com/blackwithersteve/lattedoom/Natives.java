package com.blackwithersteve.lattedoom;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public final class Natives {
    public static final String PLATFORM = "win-x64";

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
                // compare contents: a rebuilt DLL can keep its size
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
            s.filter(p -> p.getFileName().toString().endsWith(".dll") && !p.getFileName().toString().startsWith("latte_doom"))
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
            throw new IOException("runtime DLLs would not load: " + pending + (last != null ? " (" + last.getMessage() + ")" : ""));
        }
    }

    // Windows maps a DLL once per path: each engine life loads its own copy
    public static Path freshLibrary(Path dir, int life) throws IOException {
        final Path src = dir.resolve("latte_doom.dll");
        final Path copy = dir.resolve("latte_doom-" + life + ".dll");
        Files.copy(src, copy, StandardCopyOption.REPLACE_EXISTING);
        return copy;
    }

    public static void sweep(Path dir) {
        try (var s = Files.list(dir)) {
            s.filter(p -> p.getFileName().toString().matches("latte_doom-\\d+\\.dll")).forEach(p -> {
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
