package com.blackwithersteve.lattedoom.chat;

public final class CheatWatch {
    private record Cheat(String sequence, int params, boolean repeatable) {
    }

    // m_cheat.c cheats_table order, params = -arg, beta_only rows left out
    private static final Cheat[] TABLE = {
        c("idmus", 2), c("idchoppers", 0), c("iddqd", 0), c("buddha", 0), c("idk", 0), c("idkfa", 0), c("idfa", 0),
        c("idspispopd", 0), c("idclip", 0), c("idbehold0", 0), c("idbeholdh", 0), c("idbeholdm", 0), c("idbeholdv", 0),
        c("idbeholds", 0), c("idbeholdi", 0), c("idbeholdr", 0), c("idbeholda", 0), c("idbeholdl", 0), c("idbehold", 0),
        c("idclev", 2), c("idclev", 0), c("idmypos", 0), c("comp", 2), c("comp", 0), c("skill", 1), c("skill", 0),
        c("killem", 0), c("spechits", 0), c("notarget", 0), c("freeze", 0),
        new Cheat("iddt", 0, true), new Cheat("iddst", 0, true), new Cheat("iddkt", 0, true), new Cheat("iddit", 0, true),
        c("hom", 0), c("key", 0), c("keyr", 0), c("keyy", 0), c("keyb", 0), c("keyrc", 0), c("keyyc", 0), c("keybc", 0),
        c("keyrs", 0), c("keyys", 0), c("keybs", 0), c("weap", 0), c("weap", 1), c("ammo", 0), c("ammo", 1), c("tran", 0),
        c("smart", 0), c("pitch", 0), c("mbfran", 0), c("fast", 0), c("ice", 0), c("push", 0), c("nuke", 0), c("rate", 0),
        c("showfps", 0), c("speed", 0),
    };

    private static Cheat c(String sequence, int params) {
        return new Cheat(sequence, params, false);
    }

    private final int[] charsRead = new int[TABLE.length], paramsRead = new int[TABLE.length];

    public void feed(int key) {
        boolean matchedBefore = false;
        for (int i = 0; i < TABLE.length; i++) {
            final Cheat ch = TABLE[i];
            final int len = ch.sequence.length();
            if (charsRead[i] < len) {
                if (key == ch.sequence.charAt(charsRead[i])) {
                    charsRead[i]++;
                } else if (key == ch.sequence.charAt(0)) {
                    charsRead[i] = 1;
                } else {
                    charsRead[i] = 0;
                }
                paramsRead[i] = 0;
            } else if (paramsRead[i] < ch.params) {
                paramsRead[i]++;
            }
            if (charsRead[i] >= len && paramsRead[i] >= ch.params) {
                if (!matchedBefore) {
                    if (paramsRead[i] == 0 && ch.repeatable) {
                        charsRead[i]--;
                    }
                    matchedBefore = true;
                }
                if (!ch.repeatable) {
                    charsRead[i] = paramsRead[i] = 0;
                }
            }
        }
    }

    public boolean continues(int key) {
        for (int i = 0; i < TABLE.length; i++) {
            final Cheat ch = TABLE[i];
            final int len = ch.sequence.length();
            if (charsRead[i] > 0 && charsRead[i] < len && ch.sequence.charAt(charsRead[i]) == key) {
                return true;
            }
            if (charsRead[i] >= len && paramsRead[i] < ch.params) {
                return true;
            }
        }
        return false;
    }

    public void reset() {
        java.util.Arrays.fill(charsRead, 0);
        java.util.Arrays.fill(paramsRead, 0);
    }
}
