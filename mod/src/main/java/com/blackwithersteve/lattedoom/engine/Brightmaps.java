package com.blackwithersteve.lattedoom.engine;

public record Brightmaps(byte[][] masks, int[] texture, int[] flat) {
    public static final Brightmaps NONE = new Brightmaps(new byte[][]{new byte[256]}, new int[0], new int[0]);

    public int textureId(int tex) {
        return tex >= 0 && tex < texture.length ? texture[tex] : 0;
    }

    public int flatId(int flat) {
        return flat >= 0 && flat < this.flat.length ? this.flat[flat] : 0;
    }
}
