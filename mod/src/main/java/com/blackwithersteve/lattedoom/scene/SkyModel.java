package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.Lerp;
import com.blackwithersteve.lattedoom.engine.Snapshot;

public final class SkyModel {
    private static final int SKYSTRETCH_HEIGHT = 228, ANGLETOSKYSHIFT = 22;

    public record Layer(int texture, int height, int mid, int iscale, int turn, int scaleX, boolean fades, int fadeColor, int bottomColor) {
    }

    public static Layer resolve(Snapshot snap, int sky, int layer, int frac) {
        if (sky < 0 || sky >= snap.numSkies || (layer == 1 && snap.skyType(sky) != 2)) {
            return null;
        }
        final int height = snap.skyTextureHeight(sky, layer);
        if (height <= 0) {
            return null;
        }
        final boolean lerps = snap.leveltime > snap.oldleveltime;
        final int dy = lerp(lerps, snap.skyYOld(sky, layer), snap.skyY(sky, layer), frac);
        int turn = lerp(lerps, snap.skyXOld(sky, layer), snap.skyX(sky, layer), frac) << (ANGLETOSKYSHIFT - 16);
        int mid = snap.skyMid(sky, layer) + dy;
        int iscale = (int) ((long) snap.skyIScale * snap.skyScaleY(sky, layer) >> 16);
        final int side = snap.skySide(sky);
        if (side >= 0) {
            turn += lerp(lerps, snap.sideXOffsetOld(side), snap.sideXOffset(side), frac);
            mid += snap.sideYOffset(side);
            if (snap.stretchSky && snap.skyStretchable(sky) && !snap.skyScrollsVertically(sky)) {
                mid = (int) ((long) mid * height / SKYSTRETCH_HEIGHT);
                iscale = (int) ((long) iscale * height / SKYSTRETCH_HEIGHT);
            }
        }
        final boolean fades = layer == 0 && !snap.skyScrollsVertically(sky) && height >= 128;
        if (fades) {
            int diff = mid - (100 << 16);
            if (diff < 0) {
                diff = (diff + (height << 16)) % (height << 16);
                mid = (100 << 16) + diff;
            }
        }
        return new Layer(snap.skyTexture(sky, layer), height, mid, iscale, turn, snap.skyScaleX(sky, layer), fades,
            snap.skyColor(sky, layer), snap.skyBottomColor(sky, layer));
    }

    private static int lerp(boolean lerps, int old, int cur, int frac) {
        return lerps ? Lerp.fixed(old, cur, frac) : cur;
    }

    public static final int FIRE = 1;

    public static boolean refreshFire(Snapshot snap, Art art) {
        boolean all = true;
        for (int k = 0; k < snap.numSkies; k++) {
            if (snap.skyType(k) == FIRE && snap.skyTexture(k, 0) > 0) {
                all &= art.refreshWall(snap.skyTexture(k, 0));
            }
        }
        return all;
    }

    private SkyModel() {
    }
}
