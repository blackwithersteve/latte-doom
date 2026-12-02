package com.blackwithersteve.lattedoom.scene;

import java.util.HashMap;
import java.util.Map;

public final class LightTable {
    public record Light(float r, float g, float b, float reach, float up, int frames) {
        boolean lights(int frame) {
            return frames == 0 || (frames >> frame & 1) != 0;
        }
    }

    private static final Map<String, Light> THINGS = new HashMap<>();

    private static void put(String sprites, float r, float g, float b, float reach, float up, int frames) {
        for (String s : sprites.split(" ")) {
            THINGS.put(s, new Light(r, g, b, reach, up, frames));
        }
    }

    private static int frames(String letters) {
        int m = 0;
        for (char c : letters.toCharArray()) {
            m |= 1 << (c - 'A');
        }
        return m;
    }

    static {
        put("MISL", 1f, 0.6f, 0.25f, 96, 0.5f, frames("A"));
        put("PLSS", 0.45f, 0.55f, 1f, 80, 0.5f, 0);
        put("PLSE", 0.45f, 0.55f, 1f, 112, 0.5f, 0);
        put("BFS1", 0.45f, 1f, 0.45f, 160, 0.5f, 0);
        put("BFE1", 0.45f, 1f, 0.45f, 200, 0.5f, 0);
        put("BFE2", 0.45f, 1f, 0.45f, 96, 0.5f, 0);
        put("BAL1", 1f, 0.55f, 0.25f, 72, 0.5f, 0);
        put("BAL2", 0.95f, 0.35f, 0.9f, 72, 0.5f, 0);
        put("BAL7", 0.45f, 1f, 0.35f, 80, 0.5f, 0);
        put("MANF", 1f, 0.6f, 0.25f, 88, 0.5f, 0);
        put("APLS", 0.65f, 1f, 0.35f, 64, 0.5f, 0);
        put("APBX", 0.65f, 1f, 0.35f, 88, 0.5f, 0);
        put("FATB", 1f, 0.55f, 0.25f, 64, 0.5f, 0);
        put("FBXP", 1f, 0.6f, 0.3f, 112, 0.5f, 0);
        put("BEXP", 1f, 0.65f, 0.3f, 160, 0.4f, frames("CDE"));
        put("TFOG IFOG", 0.4f, 1f, 0.5f, 96, 0.5f, 0);
        put("SKUL", 1f, 0.6f, 0.3f, 72, 0.5f, 0);
        put("FIRE", 1f, 0.75f, 0.3f, 112, 0.4f, 0);
        put("CAND POL3", 1f, 0.8f, 0.45f, 56, 0.8f, 0);
        put("CBRA", 1f, 0.8f, 0.45f, 80, 0.9f, 0);
        put("COLU", 1f, 0.95f, 0.8f, 96, 0.9f, 0);
        put("TLMP", 0.85f, 0.9f, 1f, 112, 0.9f, 0);
        put("TLP2", 0.85f, 0.9f, 1f, 96, 0.9f, 0);
        put("TRED", 1f, 0.35f, 0.2f, 96, 0.85f, 0);
        put("SMRT", 1f, 0.35f, 0.2f, 72, 0.8f, 0);
        put("TGRN", 0.35f, 1f, 0.35f, 96, 0.85f, 0);
        put("SMGT", 0.35f, 1f, 0.35f, 72, 0.8f, 0);
        put("TBLU", 0.35f, 0.45f, 1f, 96, 0.85f, 0);
        put("SMBT", 0.35f, 0.45f, 1f, 72, 0.8f, 0);
        put("FCAN", 1f, 0.6f, 0.25f, 96, 0.8f, 0);
        put("CEYE", 0.4f, 1f, 0.4f, 56, 0.7f, 0);
        put("FSKU", 1f, 0.55f, 0.25f, 56, 0.5f, 0);
        put("BAR1", 0.4f, 1f, 0.4f, 32, 0.6f, 0);
        put("SOUL", 0.35f, 0.5f, 1f, 72, 0.5f, 0);
        put("MEGA", 1f, 0.9f, 0.6f, 72, 0.5f, 0);
        put("PINV", 0.4f, 1f, 0.4f, 64, 0.5f, 0);
        put("ARM1 BON2", 0.35f, 1f, 0.35f, 28, 0.4f, 0);
        put("ARM2", 0.35f, 0.45f, 1f, 28, 0.4f, 0);
        put("BON1", 0.4f, 0.5f, 1f, 20, 0.4f, 0);
        put("BKEY BSKU", 0.35f, 0.45f, 1f, 28, 0.5f, 0);
        put("RKEY RSKU", 1f, 0.3f, 0.25f, 28, 0.5f, 0);
        put("YKEY YSKU", 1f, 0.9f, 0.3f, 28, 0.5f, 0);
    }

    private LightTable() {
    }

    public static Light thing(String sprite) {
        return THINGS.get(sprite);
    }

    public static float[] block(String name) {
        final boolean lamp = name.contains("glowstone") || name.contains("lantern") || name.contains("redstone_lamp")
            || name.contains("shroomlight") || name.contains("froglight") || name.contains("beacon");
        final float reach = lamp ? 3 : name.contains("torch") && !name.contains("redstone") ? 2 : 1, bright = lamp ? 1.2f : 1;
        final float[] c = blockColour(name);
        return new float[]{c[0] * bright, c[1] * bright, c[2] * bright, reach};
    }

    private static float[] blockColour(String name) {
        if (name.contains("soul")) {
            return new float[]{0.35f, 0.8f, 1f};
        }
        if (name.contains("redstone")) {
            return new float[]{1f, 0.3f, 0.2f};
        }
        if (name.contains("lava") || name.contains("magma")) {
            return new float[]{1f, 0.45f, 0.15f};
        }
        if (name.contains("sea_lantern") || name.contains("end_rod") || name.contains("beacon")) {
            return new float[]{0.8f, 0.9f, 1f};
        }
        if (name.contains("amethyst") || name.contains("crying") || name.contains("respawn")) {
            return new float[]{0.7f, 0.4f, 1f};
        }
        if (name.contains("verdant") || name.contains("lichen") || name.contains("pickle")) {
            return new float[]{0.55f, 1f, 0.6f};
        }
        if (name.contains("pearlescent")) {
            return new float[]{1f, 0.7f, 0.9f};
        }
        if (name.contains("shroom") || name.contains("jack") || name.contains("fire")) {
            return new float[]{1f, 0.6f, 0.3f};
        }
        return new float[]{1f, 0.85f, 0.6f};
    }
}
