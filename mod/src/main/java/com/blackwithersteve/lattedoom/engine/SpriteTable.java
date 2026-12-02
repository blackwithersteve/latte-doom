package com.blackwithersteve.lattedoom.engine;

public final class SpriteTable {
    private static final int FRAME_RECORD = 17;
    public final int numSprites, numLumps, firstLump;
    private final int[] d;
    private final int frameBase, lumpBase;

    public SpriteTable(int[] data) {
        d = data;
        if (d[0] != 0x4C545350) {
            throw new IllegalStateException("sprite export magic " + Integer.toHexString(d[0]));
        }
        numSprites = d[1];
        numLumps = d[2];
        firstLump = d[3];
        frameBase = 4 + numSprites * 2;
        int frames = 0;
        for (int i = 0; i < numSprites; i++) {
            frames += d[4 + i * 2];
        }
        lumpBase = frameBase + frames * FRAME_RECORD;
    }

    public int frames(int sprite) {
        return sprite < 0 || sprite >= numSprites ? 0 : d[4 + sprite * 2];
    }

    private int record(int sprite, int frame) {
        return frameBase + (d[4 + sprite * 2 + 1] + frame) * FRAME_RECORD;
    }

    public boolean rotates(int sprite, int frame) {
        return d[record(sprite, frame)] != 0;
    }

    public int lump(int sprite, int frame, int rotation) {
        return d[record(sprite, frame) + 1 + rotation];
    }

    public boolean flipped(int sprite, int frame, int rotation) {
        return d[record(sprite, frame) + 9 + rotation] != 0;
    }

    public int width(int lump) { return d[lumpBase + lump * 3]; }
    public int leftOffset(int lump) { return d[lumpBase + lump * 3 + 1]; }
    public int topOffset(int lump) { return d[lumpBase + lump * 3 + 2]; }
}
