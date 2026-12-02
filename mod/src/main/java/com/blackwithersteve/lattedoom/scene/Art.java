package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.WoofNative;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;
import java.util.function.Supplier;

public final class Art {
    public record Texture(int width, int height, byte[] pixels, byte[] mask, byte[] source) {
        public Texture(int width, int height, byte[] pixels, byte[] mask) {
            this(width, height, pixels, mask, null);
        }

        public int sourceAt(int at) {
            return (source != null ? source[at] : pixels[at]) & 0xFF;
        }
    }

    private final WoofNative woof;
    private final Lock lock;
    private final Map<Integer, Texture> walls = new HashMap<>(), flats = new HashMap<>();
    private final Map<Long, Texture> sprites = new HashMap<>();
    private final Map<Integer, byte[]> tranmaps = new HashMap<>(), translations = new HashMap<>();
    private static final Texture MISSING = new Texture(0, 0, null, null);
    private boolean busy;

    public Art(WoofNative woof, Lock engineLock) {
        this.woof = woof;
        this.lock = engineLock;
    }

    public void newFrame() {
        busy = false;
    }

    // a read this frame found the engine busy: a null may not be final
    public boolean busy() {
        return busy;
    }

    public Texture wall(int tex) {
        return cached(walls, tex, () -> readWall(tex));
    }

    private final Map<Integer, Integer> wallVersions = new HashMap<>();

    public boolean refreshWall(int tex) {
        final Texture t = locked(() -> readWall(tex));
        if (t == null) {
            return false;
        }
        walls.put(tex, t);
        wallVersions.merge(tex, 1, Integer::sum);
        return true;
    }

    public int wallVersion(int tex) {
        return wallVersions.getOrDefault(tex, 0);
    }

    public Texture sprite(int lump, int translation) {
        return cached(sprites, (long) translation << 32 | (lump & 0xFFFFFFFFL), () -> {
            final int[] size = woof.patchSize(lump);
            if (size == null || size[0] <= 0 || size[1] <= 0) {
                return MISSING;
            }
            final byte[] px = new byte[size[0] * size[1]], mask = new byte[size[0] * size[1]];
            if (!woof.patchRead(lump, px, mask)) {
                return MISSING;
            }
            final byte[] table = translation == 0 ? null : translations.computeIfAbsent(translation, woof::translationRead);
            final byte[] source = table == null ? null : px.clone();
            if (table != null) {
                for (int i = 0; i < px.length; i++) {
                    px[i] = table[px[i] & 0xFF];
                }
            }
            return new Texture(size[0], size[1], px, mask, source);
        });
    }

    public byte[] tranmap(int id) {
        byte[] t = tranmaps.get(id);
        if (t == null) {
            t = locked(() -> woof.tranmapRead(id));
            if (t != null) {
                tranmaps.put(id, t);
            }
        }
        return t;
    }

    private <T> T locked(Supplier<T> read) {
        if (lock != null) {
            try {
                if (busy || !lock.tryLock(2, TimeUnit.MILLISECONDS)) {
                    busy = true;
                    return null;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        try {
            return read.get();
        } finally {
            if (lock != null) {
                lock.unlock();
            }
        }
    }

    private byte[] playpal;

    public byte[] basePalette() {
        if (playpal == null) {
            final byte[] all = locked(() -> {
                final int num = woof.lumpNum("PLAYPAL");
                return num < 0 ? null : woof.lump(num);
            });
            if (all != null && all.length >= 768) {
                playpal = Arrays.copyOf(all, 768);
            }
        }
        return playpal;
    }

    public Texture flat(int pic) {
        return cached(flats, pic, () -> {
            final byte[] px = woof.flatRead(pic);
            return px == null ? MISSING : new Texture(64, 64, px, null);
        });
    }

    private <K> Texture cached(Map<K, Texture> cache, K key, Supplier<Texture> read) {
        Texture t = cache.get(key);
        if (t == null) {
            t = locked(read);
            if (t == null) {
                return null;
            }
            cache.put(key, t);
        }
        return t == MISSING ? null : t;
    }

    private Texture readWall(int tex) {
        final int[] wh = woof.textureSize(tex);
        if (wh == null || wh[0] <= 0 || wh[1] <= 0) {
            return MISSING;
        }
        final byte[] px = new byte[wh[0] * wh[1]], mask = new byte[wh[0] * wh[1]];
        return woof.textureRead(tex, px, mask) ? new Texture(wh[0], wh[1], px, mask) : MISSING;
    }
}
