package com.blackwithersteve.lattedoom;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class LevelPlacing {
    private static volatile Rule rule;

    // client and integrated server threads
    interface Rule {
        boolean refuses(Level level, BlockPos pos, BlockState state);
    }

    private LevelPlacing() {
    }

    static void use(Rule r) {
        rule = r;
    }

    public static boolean refused(Level level, BlockPos pos, BlockState state) {
        final Rule r = rule;
        return r != null && level.dimension().equals(LevelWorld.KEY) && r.refuses(level, pos, state);
    }
}
