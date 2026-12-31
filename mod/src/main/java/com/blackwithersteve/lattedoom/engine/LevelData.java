package com.blackwithersteve.lattedoom.engine;

import java.nio.charset.StandardCharsets;

public final class LevelData {
    public static final int HDR = 32;
    public static final int SUBSECTOR_FLAG = 0x80000000; // NF_SUBSECTOR
    public static final int SKY_FLAT_FLAG = 0x80000000;  // PL_SKYFLAT

    public final int epoch, skyFlat, numTextures;
    public final int numVertices, numLines, numSides, numSectors, numSegs, numSubsectors, numNodes;
    private final int[] d;
    private final int vBase, lBase, sdBase, scBase, sgBase, ssBase, ndBase;
    public final String[] textureNames, flatNames, spriteNames;

    public static final int LINE_STRIDE = 10, SIDE_STRIDE = 8, SECTOR_STRIDE = 20, SEG_STRIDE = 10,
        SUBSECTOR_STRIDE = 3, NODE_STRIDE = 14;

    public LevelData(int[] data, byte[] names) {
        d = data;
        if (d[0] != 0x4C544553) {
            throw new IllegalStateException("static export magic " + Integer.toHexString(d[0]));
        }
        epoch = d[1];
        numVertices = d[2];
        numLines = d[3];
        numSides = d[4];
        numSectors = d[5];
        numSegs = d[6];
        numSubsectors = d[7];
        numNodes = d[8];
        numTextures = d[9];
        skyFlat = d[13];
        vBase = HDR;
        lBase = vBase + numVertices * 2;
        sdBase = lBase + numLines * LINE_STRIDE;
        scBase = sdBase + numSides * SIDE_STRIDE;
        sgBase = scBase + numSectors * SECTOR_STRIDE;
        ssBase = sgBase + numSegs * SEG_STRIDE;
        ndBase = ssBase + numSubsectors * SUBSECTOR_STRIDE;
        textureNames = new String[numTextures];
        for (int i = 0; i < numTextures; i++) {
            textureNames[i] = name(names, i * 8, 8);
        }
        flatNames = new String[d[10]];
        for (int i = 0; i < flatNames.length; i++) {
            flatNames[i] = name(names, numTextures * 8 + i * 8, 8);
        }
        spriteNames = new String[d[12]];
        for (int i = 0; i < spriteNames.length; i++) {
            spriteNames[i] = name(names, numTextures * 8 + flatNames.length * 8 + i * 4, 4);
        }
    }

    public int[] bare() {
        final int[] all = d.clone();
        all[9] = all[10] = all[12] = 0;
        return all;
    }

    private static String name(byte[] b, int at, int most) {
        int n = 0;
        while (n < most && at + n < b.length && b[at + n] != 0) {
            n++;
        }
        return new String(b, at, n, StandardCharsets.US_ASCII).toUpperCase();
    }

    public int vertexX(int i) { return d[vBase + i * 2]; }
    public int vertexY(int i) { return d[vBase + i * 2 + 1]; }

    public int lineV1(int i) { return d[lBase + i * LINE_STRIDE]; }
    public int lineV2(int i) { return d[lBase + i * LINE_STRIDE + 1]; }
    public int lineFlags(int i) { return d[lBase + i * LINE_STRIDE + 2]; }
    public int lineSide(int i, int which) { return d[lBase + i * LINE_STRIDE + 5 + which]; }
    public int lineFrontSector(int i) { return d[lBase + i * LINE_STRIDE + 7]; }
    public int lineBackSector(int i) { return d[lBase + i * LINE_STRIDE + 8]; }
    public int lineTranmap(int i) { return d[lBase + i * LINE_STRIDE + 9]; }

    public int sideTop(int i) { return d[sdBase + i * SIDE_STRIDE + 1]; }
    public int sideBottom(int i) { return d[sdBase + i * SIDE_STRIDE + 2]; }
    public int sideMid(int i) { return d[sdBase + i * SIDE_STRIDE + 3]; }
    public int sideTint(int i) { return d[sdBase + i * SIDE_STRIDE + 6]; }

    public int sectorHeightSec(int i) { return d[scBase + i * SECTOR_STRIDE + 5]; }
    public int sectorFloorLightSec(int i) { return d[scBase + i * SECTOR_STRIDE + 6]; }
    public int sectorCeilingLightSec(int i) { return d[scBase + i * SECTOR_STRIDE + 7]; }
    public int sectorColormap(int i) { return d[scBase + i * SECTOR_STRIDE + 8]; }
    public int sectorBottomMap(int i) { return d[scBase + i * SECTOR_STRIDE + 9]; }
    public int sectorMidMap(int i) { return d[scBase + i * SECTOR_STRIDE + 10]; }
    public int sectorTopMap(int i) { return d[scBase + i * SECTOR_STRIDE + 11]; }
    public int sectorFloorSky(int i) { return d[scBase + i * SECTOR_STRIDE + 15]; }
    public int sectorCeilingSky(int i) { return d[scBase + i * SECTOR_STRIDE + 16]; }

    public int segV1(int i) { return d[sgBase + i * SEG_STRIDE]; }
    public int segV2(int i) { return d[sgBase + i * SEG_STRIDE + 1]; }
    public int segOffset(int i) { return d[sgBase + i * SEG_STRIDE + 2]; }
    public int segSide(int i) { return d[sgBase + i * SEG_STRIDE + 4]; }
    public int segLine(int i) { return d[sgBase + i * SEG_STRIDE + 5]; }
    public int segFrontSector(int i) { return d[sgBase + i * SEG_STRIDE + 6]; }
    public int segBackSector(int i) { return d[sgBase + i * SEG_STRIDE + 7]; }
    public int segRenderAngle(int i) { return d[sgBase + i * SEG_STRIDE + 8]; }
    public int segFakeContrast(int i) { return d[sgBase + i * SEG_STRIDE + 9]; }

    public int subsectorSector(int i) { return d[ssBase + i * SUBSECTOR_STRIDE]; }
    public int subsectorNumLines(int i) { return d[ssBase + i * SUBSECTOR_STRIDE + 1]; }
    public int subsectorFirstLine(int i) { return d[ssBase + i * SUBSECTOR_STRIDE + 2]; }

    public int nodeX(int i) { return d[ndBase + i * NODE_STRIDE]; }
    public int nodeY(int i) { return d[ndBase + i * NODE_STRIDE + 1]; }
    public int nodeDx(int i) { return d[ndBase + i * NODE_STRIDE + 2]; }
    public int nodeDy(int i) { return d[ndBase + i * NODE_STRIDE + 3]; }
    public int nodeBBox(int i, int child, int side) { return d[ndBase + i * NODE_STRIDE + 4 + child * 4 + side]; }
    public int nodeChild(int i, int child) { return d[ndBase + i * NODE_STRIDE + 12 + child]; }

    public boolean isSkyPic(int pic) {
        return pic == skyFlat || (pic & SKY_FLAT_FLAG) != 0;
    }
}
