package com.blackwithersteve.lattedoom.scene;

import java.util.Locale;

public final class Glow {
    private static final String LIGHT_FLATS = "TLITE6_[1456]|CEIL1_[23]|CEIL3_[46]|FLAT2|FLAT17|FLOOR1_7|GRNLITE1|GATE[1-4]";

    private Glow() {
    }

    public static float flat(String name) {
        final String n = name.toUpperCase(Locale.ROOT);
        if (n.matches("NUKAGE[1-3]") || n.matches(LIGHT_FLATS)) {
            return 0.5f;
        }
        if (n.matches("LAVA[1-4]|RROCK0[5-8]|SLIME(09|1[0-2])")) {
            return 0.6f;
        }
        if (n.matches("BLOOD[1-3]")) {
            return 0.25f;
        }
        return 0;
    }

    public static float flatLight(String name) {
        final float glow = flat(name);
        return name.toUpperCase(Locale.ROOT).matches(LIGHT_FLATS) ? glow / 2 : glow;
    }

    public static float wall(String name) {
        final String n = name.toUpperCase(Locale.ROOT);
        if (n.matches("FIREWAL[ABL]|FIRELAV[23A]|FIRELAVA|FIREMAG[1-3]|FIREBLU[12]")
            || n.matches("LITE[2-5]|LITE96|LITEBLU[1-4]|LITEMET|LITERED|LITESTON|TEKLITE2?")) {
            return 0.5f;
        }
        if (n.matches("[BS]FALL[1-4]")) {
            return 0.3f;
        }
        if (n.matches("COMPSTA[12]|COMPUTE[1-3]")) {
            return 0.2f;
        }
        return 0;
    }
}
