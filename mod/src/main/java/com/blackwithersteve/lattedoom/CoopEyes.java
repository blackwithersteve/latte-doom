package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.coop.Ground;
import com.blackwithersteve.lattedoom.coop.Net;
import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.Arrays;

// the client the server asked tells it the level, each tick what is new
final class CoopEyes {
    // a Steve's shots meet nothing further off
    private static final int NEAR = 64 * (int) FreeCamera.UNITS_PER_BLOCK;

    static boolean asked;
    private static LevelData told;
    private static int[] heights, things;

    static void close() {
        asked = false;
        told = null;
    }

    static void tick(LevelData level, Snapshot s) {
        if (!asked || s.numSectors != level.numSectors) {
            return;
        }
        final boolean fresh = level != told;
        if (fresh) {
            told = level;
            heights = new int[s.numSectors * Ground.HEIGHT];
            Arrays.fill(heights, Integer.MIN_VALUE);
            things = null;
        }
        final IntArrayList moved = new IntArrayList();
        for (int i = 0; i < s.numSectors; i++) {
            final int at = i * Ground.HEIGHT, floor = s.sectorFloor(i), ceiling = s.sectorCeiling(i);
            final int sky = level.isSkyPic(s.sectorCeilingPicRaw(i)) ? 1 : 0;
            if (heights[at] != floor || heights[at + 1] != ceiling || heights[at + 2] != sky) {
                moved.add(i);
                moved.add(heights[at] = floor);
                moved.add(heights[at + 1] = ceiling);
                moved.add(heights[at + 2] = sky);
            }
        }
        final int[] near = near(s);
        if (fresh || !moved.isEmpty() || !Arrays.equals(near, things)) {
            things = near;
            Coop.say(Net.GROUND, b -> Ground.write(b, fresh ? level : null, moved.toIntArray(), near));
        }
    }

    private static int[] near(Snapshot s) {
        final IntArrayList all = new IntArrayList();
        for (int i = 0; i < s.numMobjs && all.size() < Ground.MOST_THINGS * Ground.THING; i++) {
            if ((s.mobjFlags(i) & (LevelShots.SOLID | LevelShots.SHOOTABLE)) != 0 && !s.isPlayer(i) && nearSteve(s, i)) {
                for (int v : new int[]{s.mobjId(i), s.mobjType(i), s.mobjFlags(i), s.mobjX(i), s.mobjY(i), s.mobjZ(i), s.mobjRadius(i),
                    s.mobjHeight(i)}) {
                    all.add(v);
                }
            }
        }
        for (int i = 3; i < all.size(); i += i % Ground.THING == Ground.THING - 1 ? 4 : 1) {
            all.set(i, all.getInt(i) & 0xFFFF0000);
        }
        return all.toIntArray();
    }

    private static boolean nearSteve(Snapshot s, int i) {
        for (int p = 0; p < Snapshot.MAXPLAYERS; p++) {
            final int m = s.playerMobj(p);
            if (m >= 0 && m < s.numMobjs && s.playerSteve(p) && Math.abs((s.mobjX(i) >> 16) - (s.mobjX(m) >> 16)) < NEAR
                && Math.abs((s.mobjY(i) >> 16) - (s.mobjY(m) >> 16)) < NEAR) {
                return true;
            }
        }
        return false;
    }

    private CoopEyes() {
    }
}
