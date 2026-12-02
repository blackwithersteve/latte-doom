package com.blackwithersteve.lattedoom.scene;

import java.util.UUID;

public final class BodyPuppet {
    // client ticks the mark outlives the drive: the server may handle the last spots after a switch
    public static final int LINGER = 10;
    // integrated server ticks too: a server stalled by a save handles them later still
    static final int SERVER_TICKS = 2;
    private static volatile UUID body;
    // client thread
    private static int linger, stoppedAt;

    public static void tick(UUID id, boolean drives, int serverTick) {
        if (drives && id != null) {
            body = id;
            linger = LINGER;
            stoppedAt = Integer.MIN_VALUE;
            return;
        }
        if (body == null) {
            return;
        }
        if (stoppedAt == Integer.MIN_VALUE) {
            stoppedAt = serverTick;
        }
        if (linger > 0) {
            linger--;
        } else if (serverTick < 0 || serverTick < stoppedAt || serverTick - stoppedAt > SERVER_TICKS) {
            body = null;
        }
    }

    public static boolean puppet(UUID id) {
        final UUID b = body;
        return b != null && b.equals(id);
    }

    private BodyPuppet() {
    }
}
