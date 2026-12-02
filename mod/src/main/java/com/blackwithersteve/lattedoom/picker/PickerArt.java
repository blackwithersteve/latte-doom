package com.blackwithersteve.lattedoom.picker;

import com.blackwithersteve.lattedoom.wads.WadLumps;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class PickerArt {
    public static final String LOGO = "M_DOOM", FLAT = "FLOOR4_6";
    private static final Map<String, PickerArt> KEPT = new ConcurrentHashMap<>();

    public final int[] palette = new int[256];
    public final Map<Integer, DoomPatch> glyphs = new HashMap<>();
    public final DoomPatch logo;
    public final DoomPatch[] skull = new DoomPatch[2];
    public final byte[] flat;
    private final Path wad;
    private final Map<String, Object> more = new ConcurrentHashMap<>();

    private PickerArt(Path wad, DoomPatch logo, byte[] flat) {
        this.wad = wad;
        this.logo = logo;
        this.flat = flat;
    }

    // a sprite frame stored with its mirror (VILEA1 as VILEA1D1) is found by its name's start
    public DoomPatch patch(String name) {
        final Object got = more.computeIfAbsent("P" + name, k -> {
            final WadLumps w = WadLumps.open(wad);
            if (w == null) {
                return Boolean.FALSE;
            }
            int at = w.find(name);
            for (int i = 0; at < 0 && i < w.count(); i++) {
                at = w.name(i).startsWith(name) ? i : -1;
            }
            final DoomPatch d = at < 0 ? null : DoomPatch.decode(w.read(at));
            return d == null ? Boolean.FALSE : d;
        });
        return got instanceof DoomPatch d ? d : null;
    }

    public byte[] flat(String name) {
        final Object got = more.computeIfAbsent("F" + name, k -> {
            final WadLumps w = WadLumps.open(wad);
            final byte[] f = w == null ? null : w.read(name);
            return f == null || f.length < 4096 ? Boolean.FALSE : f;
        });
        return got instanceof byte[] f ? f : flat;
    }

    public static PickerArt of(Path wad) {
        String key;
        try {
            key = wad.toAbsolutePath() + "|" + Files.size(wad) + "|" + Files.getLastModifiedTime(wad).toMillis();
        } catch (IOException e) {
            return null;
        }
        final PickerArt kept = KEPT.get(key);
        if (kept != null) {
            return kept;
        }
        final PickerArt art = load(wad);
        if (art != null) {
            KEPT.put(key, art);
        }
        return art;
    }

    private static PickerArt load(Path wad) {
        final WadLumps w = WadLumps.open(wad);
        if (w == null) {
            return null;
        }
        final byte[] pal = w.read("PLAYPAL");
        byte[] flat = w.read(FLAT);
        if (flat == null || flat.length < 4096) {
            flat = firstFlat(w);
        }
        final DoomPatch logo = DoomPatch.decode(w.read(LOGO));
        final DoomPatch s1 = DoomPatch.decode(w.read("M_SKULL1")), s2 = DoomPatch.decode(w.read("M_SKULL2"));
        if (pal == null || pal.length < 768 || flat == null || s1 == null || s2 == null) {
            return null;
        }
        final PickerArt art = new PickerArt(wad, logo, flat);
        for (int i = 0; i < 256; i++) {
            art.palette[i] = (pal[i * 3] & 0xFF) << 16 | (pal[i * 3 + 1] & 0xFF) << 8 | (pal[i * 3 + 2] & 0xFF);
        }
        art.skull[0] = s1;
        art.skull[1] = s2;
        for (int i = 0; i < w.count(); i++) {
            final String n = w.name(i);
            if (n.length() == 8 && n.startsWith("STCFN") && Character.isDigit(n.charAt(5)) && Character.isDigit(n.charAt(6))
                && Character.isDigit(n.charAt(7))) {
                final DoomPatch g = DoomPatch.decode(w.read(i));
                if (g != null) {
                    art.glyphs.put(Integer.parseInt(n.substring(5)), g);
                }
            }
        }
        return art.glyphs.containsKey((int) 'A') ? art : null;
    }

    private static byte[] firstFlat(WadLumps w) {
        boolean in = false;
        for (int i = 0; i < w.count(); i++) {
            final String n = w.name(i);
            if (n.equals("F_START") || n.equals("FF_START")) {
                in = true;
            } else if (n.equals("F_END") || n.equals("FF_END")) {
                in = false;
            } else if (in && !n.endsWith("_START") && !n.endsWith("_END")) {
                final byte[] f = w.read(i);
                if (f != null && f.length >= 4096) {
                    return f;
                }
            }
        }
        return null;
    }
}
