package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.coop.Games;
import com.blackwithersteve.lattedoom.scene.BlockBoxes;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class LevelPlacing {
    private static final int MONSTER = LevelShots.SOLID | LevelShots.SHOOTABLE;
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
        if (!level.dimension().equals(LevelWorld.KEY)) {
            return false;
        }
        final int place = Games.place(pos.getX());
        if (place != 0 && level instanceof ServerLevel) {
            final LevelShots.Frame f = Games.frame(place);
            return f != null && inMonster(f.anchor(), f.things(), level, pos, state);
        }
        final Rule r = rule;
        return r != null && r.refuses(level, pos, state);
    }

    static boolean inMonster(FreeCamera.Anchor a, LevelShots.Things th, Level level, BlockPos pos, BlockState state) {
        final int[] b = LevelBlocks.boxes(a, level, pos, state);
        for (int i = 0; i < th.count(); i++) {
            if (th.player(i) || (th.flags(i) & MONSTER) != MONSTER) {
                continue;
            }
            // as latte_blocks.c Radius
            final double r = th.radius(i) * 3 / 5, x = th.x(i), y = th.y(i), z = th.z(i), top = z + th.height(i) * 6 / 7;
            for (int k = 0; k < b.length; k += BlockBoxes.INTS) {
                if (b[k] / 65536.0 < x + r && b[k + 2] / 65536.0 > x - r && b[k + 1] / 65536.0 < y + r && b[k + 3] / 65536.0 > y - r
                    && b[k + 4] / 65536.0 < top && b[k + 5] / 65536.0 > z) {
                    return true;
                }
            }
        }
        return false;
    }
}
