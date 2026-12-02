package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.Snapshot;

public final class Swirl {
    private Swirl() {
    }

    public static int phase(Snapshot s) {
        return s.frozen ? 0 : s.leveltime & 255;
    }
}
