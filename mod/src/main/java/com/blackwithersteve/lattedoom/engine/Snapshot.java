package com.blackwithersteve.lattedoom.engine;

// field order and strides mirror engine/latte/latte_export.c
public final class Snapshot {
    public static final int HDR = 39;
    public static final int SECTOR_STRIDE = 25, SIDE_STRIDE = 16, MOBJ_STRIDE = 32, PLAYER_STRIDE = 32, SKY_STRIDE = 24;
    public static final int MAXPLAYERS = 4;
    public static final int GS_LEVEL = 0;
    // latte_api.h LATTE_PIC_SWIRL
    public static final int SWIRL = 0x40000000;

    private final int[] d;
    public final int epoch, gametic, leveltime, oldleveltime, gamestate;
    public final boolean menuActive, automapActive, demoPlayback, demoRecording;
    public final int displayPlayer;
    public final int numSectors, numSides, numMobjs;
    public final int viewWindowX, viewWindowY, viewWidth, viewHeight, videoWidth, videoHeight;
    public final int projection, extraBrightness;
    public final int numSkies, skyIScale, fuzzStyle, skySlope;
    public final boolean stretchSky, linearSky, skyKeepsColormap, frozen;
    public final boolean thingsLitByPlanes, nearbyThings, brightmapsOn, uncapped;
    public final int viewColormap;
    private final int secBase, sideBase, mobjBase, playerBase, skyBase;

    public static boolean swirls(int pic) {
        return pic >= 0 && (pic & SWIRL) != 0;
    }

    public static int flatOf(int pic) {
        return pic >= 0 ? pic & ~SWIRL : pic;
    }

    public Snapshot(int[] data) {
        d = data;
        if (d[0] != 0x4C544544) {
            throw new IllegalStateException("dynamic export magic " + Integer.toHexString(d[0]));
        }
        epoch = d[1];
        gametic = d[2];
        leveltime = d[3];
        oldleveltime = d[4];
        gamestate = d[5];
        menuActive = d[7] != 0;
        automapActive = d[8] != 0;
        demoPlayback = (d[9] & 1) != 0;
        demoRecording = (d[9] & 2) != 0;
        displayPlayer = d[10];
        numSectors = d[12];
        numSides = d[13];
        numMobjs = d[14];
        viewWindowX = d[17];
        viewWindowY = d[18];
        viewWidth = d[19];
        viewHeight = d[20];
        videoWidth = d[21];
        videoHeight = d[22];
        projection = d[23];
        extraBrightness = d[24];
        numSkies = d[25];
        skyIScale = d[26];
        stretchSky = (d[27] & 1) != 0;
        linearSky = (d[27] & 2) != 0;
        skyKeepsColormap = (d[27] & 4) != 0;
        fuzzStyle = (d[27] >> 3) & 3;
        frozen = (d[27] & 32) != 0;
        skySlope = d[32];
        thingsLitByPlanes = (d[28] & 1) != 0;
        nearbyThings = (d[28] & 2) != 0;
        brightmapsOn = (d[28] & 4) != 0;
        uncapped = (d[28] & 8) != 0;
        viewColormap = d[29];
        secBase = HDR;
        sideBase = secBase + numSectors * SECTOR_STRIDE;
        mobjBase = sideBase + numSides * SIDE_STRIDE;
        playerBase = mobjBase + numMobjs * MOBJ_STRIDE;
        skyBase = playerBase + MAXPLAYERS * PLAYER_STRIDE;
    }

    public boolean levelInterpolates() {
        return leveltime > 1 && leveltime > oldleveltime;
    }

    public int sectorFloor(int i) { return d[secBase + i * SECTOR_STRIDE]; }
    public int sectorCeiling(int i) { return d[secBase + i * SECTOR_STRIDE + 1]; }
    public int sectorFloorOld(int i) { return d[secBase + i * SECTOR_STRIDE + 2]; }
    public int sectorCeilingOld(int i) { return d[secBase + i * SECTOR_STRIDE + 3]; }
    public boolean sectorFloorLerps(int i) { return d[secBase + i * SECTOR_STRIDE + 4] != 0; }
    public boolean sectorCeilingLerps(int i) { return d[secBase + i * SECTOR_STRIDE + 5] != 0; }
    public int sectorLight(int i) { return d[secBase + i * SECTOR_STRIDE + 6]; }
    public int sectorFloorPicRaw(int i) { return d[secBase + i * SECTOR_STRIDE + 7]; }
    public int sectorFloorPic(int i) { return d[secBase + i * SECTOR_STRIDE + 8]; }
    public int sectorCeilingPicRaw(int i) { return d[secBase + i * SECTOR_STRIDE + 9]; }
    public int sectorCeilingPic(int i) { return d[secBase + i * SECTOR_STRIDE + 10]; }
    public int sectorFloorXOffs(int i) { return d[secBase + i * SECTOR_STRIDE + 11]; }
    public int sectorFloorYOffs(int i) { return d[secBase + i * SECTOR_STRIDE + 12]; }
    public int sectorFloorXOffsOld(int i) { return d[secBase + i * SECTOR_STRIDE + 13]; }
    public int sectorFloorYOffsOld(int i) { return d[secBase + i * SECTOR_STRIDE + 14]; }
    public boolean sectorFloorOffsLerp(int i) { return d[secBase + i * SECTOR_STRIDE + 15] != 0; }
    public int sectorCeilingXOffs(int i) { return d[secBase + i * SECTOR_STRIDE + 16]; }
    public int sectorCeilingYOffs(int i) { return d[secBase + i * SECTOR_STRIDE + 17]; }
    public int sectorCeilingXOffsOld(int i) { return d[secBase + i * SECTOR_STRIDE + 18]; }
    public int sectorCeilingYOffsOld(int i) { return d[secBase + i * SECTOR_STRIDE + 19]; }
    public boolean sectorCeilingOffsLerp(int i) { return d[secBase + i * SECTOR_STRIDE + 20] != 0; }
    public int sectorFloorRotation(int i) { return d[secBase + i * SECTOR_STRIDE + 21]; }
    public int sectorCeilingRotation(int i) { return d[secBase + i * SECTOR_STRIDE + 22]; }
    public int sectorSpecial(int i) { return d[secBase + i * SECTOR_STRIDE + 23]; }
    public int sectorTint(int i) { return d[secBase + i * SECTOR_STRIDE + 24]; }

    public int sectorFloorAt(int i, int frac) {
        return sectorFloorLerps(i) ? Lerp.fixed(sectorFloorOld(i), sectorFloor(i), frac) : sectorFloor(i);
    }

    public int sectorCeilingAt(int i, int frac) {
        return sectorCeilingLerps(i) ? Lerp.fixed(sectorCeilingOld(i), sectorCeiling(i), frac) : sectorCeiling(i);
    }

    public int sideXOffset(int i) { return d[sideBase + i * SIDE_STRIDE]; }
    public int sideYOffset(int i) { return d[sideBase + i * SIDE_STRIDE + 1]; }
    public int sideXOffsetOld(int i) { return d[sideBase + i * SIDE_STRIDE + 2]; }
    public int sideYOffsetOld(int i) { return d[sideBase + i * SIDE_STRIDE + 3]; }
    public boolean sideOffsetsLerp(int i) { return d[sideBase + i * SIDE_STRIDE + 4] != 0; }
    public int sideTop(int i) { return d[sideBase + i * SIDE_STRIDE + 5]; }
    public int sideBottom(int i) { return d[sideBase + i * SIDE_STRIDE + 6]; }
    public int sideMid(int i) { return d[sideBase + i * SIDE_STRIDE + 7]; }
    public int sideOffsetXTop(int i) { return d[sideBase + i * SIDE_STRIDE + 8]; }
    public int sideOffsetYTop(int i) { return d[sideBase + i * SIDE_STRIDE + 9]; }
    public int sideOffsetXMid(int i) { return d[sideBase + i * SIDE_STRIDE + 10]; }
    public int sideOffsetYMid(int i) { return d[sideBase + i * SIDE_STRIDE + 11]; }
    public int sideOffsetXBottom(int i) { return d[sideBase + i * SIDE_STRIDE + 12]; }
    public int sideOffsetYBottom(int i) { return d[sideBase + i * SIDE_STRIDE + 13]; }
    public int sideLight(int i) { return d[sideBase + i * SIDE_STRIDE + 14]; }

    public int sideXOffsetAt(int i, int frac) {
        return sideOffsetsLerp(i) ? Lerp.fixed(sideXOffsetOld(i), sideXOffset(i), frac) : sideXOffset(i);
    }

    public int sideYOffsetAt(int i, int frac) {
        return sideOffsetsLerp(i) ? Lerp.fixed(sideYOffsetOld(i), sideYOffset(i), frac) : sideYOffset(i);
    }

    public int mobjX(int i) { return d[mobjBase + i * MOBJ_STRIDE]; }
    public int mobjY(int i) { return d[mobjBase + i * MOBJ_STRIDE + 1]; }
    public int mobjZ(int i) { return d[mobjBase + i * MOBJ_STRIDE + 2]; }
    public int mobjAngle(int i) { return d[mobjBase + i * MOBJ_STRIDE + 3]; }
    public int mobjXOld(int i) { return d[mobjBase + i * MOBJ_STRIDE + 4]; }
    public int mobjYOld(int i) { return d[mobjBase + i * MOBJ_STRIDE + 5]; }
    public int mobjZOld(int i) { return d[mobjBase + i * MOBJ_STRIDE + 6]; }
    public int mobjAngleOld(int i) { return d[mobjBase + i * MOBJ_STRIDE + 7]; }
    public boolean mobjInterp(int i) { return d[mobjBase + i * MOBJ_STRIDE + 8] != 0; }
    public int mobjSprite(int i) { return d[mobjBase + i * MOBJ_STRIDE + 9]; }
    public int mobjFrame(int i) { return d[mobjBase + i * MOBJ_STRIDE + 10]; }
    public int mobjFlags(int i) { return d[mobjBase + i * MOBJ_STRIDE + 11]; }
    public int mobjSector(int i) { return d[mobjBase + i * MOBJ_STRIDE + 14]; }
    public int mobjRadius(int i) { return d[mobjBase + i * MOBJ_STRIDE + 15]; }
    public int mobjHeight(int i) { return d[mobjBase + i * MOBJ_STRIDE + 16]; }
    public int mobjType(int i) { return d[mobjBase + i * MOBJ_STRIDE + 17]; }
    public int mobjPlayer(int i) { return d[mobjBase + i * MOBJ_STRIDE + 18]; }
    public int mobjTranmap(int i) { return d[mobjBase + i * MOBJ_STRIDE + 19]; }
    public int mobjTint(int i) { return d[mobjBase + i * MOBJ_STRIDE + 20]; }
    public int mobjFloorZ(int i) { return d[mobjBase + i * MOBJ_STRIDE + 22]; }
    public boolean mobjMirrored(int i) { return d[mobjBase + i * MOBJ_STRIDE + 24] != 0; }
    public int mobjTranslation(int i) { return d[mobjBase + i * MOBJ_STRIDE + 25]; }
    public int mobjReach(int i, int k) { return d[mobjBase + i * MOBJ_STRIDE + 26 + k]; }
    public int mobjBright(int i) { return d[mobjBase + i * MOBJ_STRIDE + 30]; }
    public int mobjId(int i) { return d[mobjBase + i * MOBJ_STRIDE + 31]; }

    public boolean mobjLerps(int i) {
        return mobjInterp(i) && leveltime > oldleveltime;
    }

    public int mobjXAt(int i, int frac) { return mobjLerps(i) ? Lerp.fixed(mobjXOld(i), mobjX(i), frac) : mobjX(i); }
    public int mobjYAt(int i, int frac) { return mobjLerps(i) ? Lerp.fixed(mobjYOld(i), mobjY(i), frac) : mobjY(i); }
    public int mobjZAt(int i, int frac) { return mobjLerps(i) ? Lerp.fixed(mobjZOld(i), mobjZ(i), frac) : mobjZ(i); }
    public int mobjAngleAt(int i, int frac) {
        return mobjLerps(i) ? Lerp.angle(mobjAngleOld(i), mobjAngle(i), frac) : mobjAngle(i);
    }

    public int skyType(int s) { return d[skyBase + s * SKY_STRIDE]; }
    public int skySide(int s) { return d[skyBase + s * SKY_STRIDE + 1]; }
    public boolean skyStretchable(int s) { return d[skyBase + s * SKY_STRIDE + 2] != 0; }
    public boolean skyScrollsVertically(int s) { return d[skyBase + s * SKY_STRIDE + 3] != 0; }
    public int skyTexture(int s, int layer) { return d[skyBase + s * SKY_STRIDE + 4 + layer * 8]; }
    public int skyMid(int s, int layer) { return d[skyBase + s * SKY_STRIDE + 5 + layer * 8]; }
    public int skyScaleX(int s, int layer) { return d[skyBase + s * SKY_STRIDE + 6 + layer * 8]; }
    public int skyScaleY(int s, int layer) { return d[skyBase + s * SKY_STRIDE + 7 + layer * 8]; }
    public int skyX(int s, int layer) { return d[skyBase + s * SKY_STRIDE + 8 + layer * 8]; }
    public int skyY(int s, int layer) { return d[skyBase + s * SKY_STRIDE + 9 + layer * 8]; }
    public int skyXOld(int s, int layer) { return d[skyBase + s * SKY_STRIDE + 10 + layer * 8]; }
    public int skyYOld(int s, int layer) { return d[skyBase + s * SKY_STRIDE + 11 + layer * 8]; }
    public int skyTextureHeight(int s, int layer) { return d[skyBase + s * SKY_STRIDE + 20 + layer * 2]; }
    public int skyColor(int s, int layer) { return d[skyBase + s * SKY_STRIDE + 21 + layer * 2] & 0xFF; }
    public int skyBottomColor(int s, int layer) { return d[skyBase + s * SKY_STRIDE + 21 + layer * 2] >> 8 & 0xFF; }

    public boolean playerSteve(int p) { return (d[playerBase + p * PLAYER_STRIDE] & 2) != 0; }
    public int playerMobj(int p) { return d[playerBase + p * PLAYER_STRIDE + 1]; }
    public boolean isPlayer(int mobj) {
        for (int p = 0; p < MAXPLAYERS; p++) {
            if (playerMobj(p) == mobj) {
                return true;
            }
        }
        return false;
    }

    public int playerViewZ(int p) { return d[playerBase + p * PLAYER_STRIDE + 2]; }
    public int playerViewZOld(int p) { return d[playerBase + p * PLAYER_STRIDE + 3]; }
    public int playerPitch(int p) { return d[playerBase + p * PLAYER_STRIDE + 4]; }
    public int playerPitchOld(int p) { return d[playerBase + p * PLAYER_STRIDE + 5]; }
    public int playerRecoilPitch(int p) { return d[playerBase + p * PLAYER_STRIDE + 6]; }
    public int playerRecoilPitchOld(int p) { return d[playerBase + p * PLAYER_STRIDE + 7]; }
    public int playerFixedColormap(int p) { return d[playerBase + p * PLAYER_STRIDE + 8]; }
    public int playerExtraLight(int p) { return d[playerBase + p * PLAYER_STRIDE + 9]; }
    public int playerHealth(int p) { return d[playerBase + p * PLAYER_STRIDE + 10]; }
    public int playerArmor(int p) { return d[playerBase + p * PLAYER_STRIDE + 11]; }
    public int playerState(int p) { return d[playerBase + p * PLAYER_STRIDE + 14]; }
    public int playerDamageCount(int p) { return d[playerBase + p * PLAYER_STRIDE + 15]; }
    public int playerBonusCount(int p) { return d[playerBase + p * PLAYER_STRIDE + 16]; }
    public int playerArmorType(int p) { return d[playerBase + p * PLAYER_STRIDE + 31] >>> 24 & 3; }
    public int playerKeys(int p) { return d[playerBase + p * PLAYER_STRIDE + 31] >>> 26; }

    public boolean handLeads() {
        return d[33] != 0;
    }

    // hand: WoofNative.LOOK_ANGLE and LOOK_PITCH, turns the game has not run yet among them
    public int[] viewAt(int player, int frac, int[] hand) {
        final int[] v = viewAt(player, frac);
        if (hand == null || !handLeads()) {
            return v;
        }
        final int mo = playerMobj(player);
        final boolean lerp = levelInterpolates() && mobjInterp(mo);
        final int angle = mobjAngle(mo) - d[35];
        v[3] = (lerp ? Lerp.angle(mobjAngleOld(mo) - d[34], angle, frac) : angle) + hand[0];
        if ((d[33] & 2) != 0) {
            final int pitch = playerPitch(player) - d[37], recoil = playerRecoilPitch(player);
            v[4] = Math.clamp((lerp ? Lerp.fixed(playerPitchOld(player) - d[36], pitch, frac) : pitch) + hand[1], -d[38], d[38])
                + (lerp ? Lerp.fixed(playerRecoilPitchOld(player), recoil, frac) : recoil);
        }
        return v;
    }

    public int[] viewAt(int player, int frac) {
        final int mo = playerMobj(player);
        if (mo < 0) {
            return new int[5];
        }
        if (levelInterpolates() && mobjInterp(mo)) {
            final int pitch = Lerp.fixed(playerPitchOld(player), playerPitch(player), frac)
                + Lerp.fixed(playerRecoilPitchOld(player), playerRecoilPitch(player), frac);
            return new int[]{
                Lerp.fixed(mobjXOld(mo), mobjX(mo), frac),
                Lerp.fixed(mobjYOld(mo), mobjY(mo), frac),
                Lerp.fixed(playerViewZOld(player), playerViewZ(player), frac),
                Lerp.angle(mobjAngleOld(mo), mobjAngle(mo), frac),
                pitch};
        }
        return new int[]{mobjX(mo), mobjY(mo), playerViewZ(player), mobjAngle(mo),
            playerPitch(player) + playerRecoilPitch(player)};
    }
}
