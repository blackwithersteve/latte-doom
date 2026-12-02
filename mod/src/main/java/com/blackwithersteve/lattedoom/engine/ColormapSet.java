package com.blackwithersteve.lattedoom.engine;

public final class ColormapSet {
    private int serial;
    private byte[][] maps;

    public byte[][] follow(WoofNative n) {
        final int s = n.get(WoofNative.COLORMAP_SERIAL);
        if (maps == null || s != serial) {
            maps = n.colormaps();
            serial = s;
        }
        return maps;
    }
}
