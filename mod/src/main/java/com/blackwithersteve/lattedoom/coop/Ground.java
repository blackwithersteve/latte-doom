package com.blackwithersteve.lattedoom.coop;

import com.blackwithersteve.lattedoom.LevelShots;
import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.scene.LevelSolid;
import net.minecraft.network.FriendlyByteBuf;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.BitSet;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

// a shared game's level as one player's client tells it: the server runs no DOOM
public final class Ground implements LevelSolid.Heights, LevelShots.Things {
    public static final int THING = 8, HEIGHT = 3, MOST_THINGS = 1024;
    private static final int MOST_INTS = 16 << 20;

    private final LevelSolid solid;
    // by sector: floor, ceiling, whether it is sky
    private final int[] heights;
    // each its id, type, flags, x, y, z, radius and height
    private int[] things = new int[0];

    private Ground(LevelData level) {
        solid = new LevelSolid(level);
        heights = new int[level.numSectors * HEIGHT];
    }

    LevelSolid solid() {
        return solid;
    }

    // level: null when the server has it
    public static void write(FriendlyByteBuf b, LevelData level, int[] moved, int[] things) {
        b.writeBoolean(level != null);
        if (level != null) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final int[] bare = level.bare();
            try (DataOutputStream to = new DataOutputStream(new DeflaterOutputStream(out))) {
                for (int v : bare) {
                    to.writeInt(v);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            b.writeVarInt(bare.length).writeByteArray(out.toByteArray());
        }
        // by four: which sector, then its heights
        b.writeVarIntArray(moved);
        b.writeVarInt(things.length / THING);
        for (int i = 0; i < things.length; i += THING) {
            b.writeVarInt(things[i]).writeVarInt(things[i + 1]).writeInt(things[i + 2]);
            for (int k = 3; k < THING; k++) {
                b.writeShort(things[i + k] >> 16);
            }
        }
    }

    static Ground read(FriendlyByteBuf b, Ground before) {
        Ground g = before;
        if (b.readBoolean()) {
            final int n = b.readVarInt();
            if (n < LevelData.HDR || n > MOST_INTS) {
                throw new IllegalArgumentException("a level of " + n);
            }
            try (InflaterInputStream in = new InflaterInputStream(new ByteArrayInputStream(b.readByteArray()))) {
                final int[] d = new int[n];
                ByteBuffer.wrap(in.readNBytes(n * 4)).asIntBuffer().get(d);
                final LevelData level = new LevelData(d, new byte[0]);
                right(level, n);
                g = new Ground(level);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        if (g == null) {
            return null;
        }
        final int[] moved = b.readVarIntArray();
        for (int i = 0; i + HEIGHT < moved.length; i += HEIGHT + 1) {
            System.arraycopy(moved, i + 1, g.heights, moved[i] * HEIGHT, HEIGHT);
        }
        final int n = b.readVarInt();
        if (n < 0 || n > MOST_THINGS) {
            throw new IllegalArgumentException(n + " things");
        }
        final int[] things = new int[n * THING];
        for (int i = 0; i < things.length; i += THING) {
            things[i] = b.readVarInt();
            things[i + 1] = b.readVarInt();
            things[i + 2] = b.readInt();
            for (int k = 3; k < THING; k++) {
                things[i + k] = b.readShort() << 16;
            }
        }
        g.things = things;
        return g;
    }

    // it comes from a client: nothing in it may point out of it or round in a circle
    private static void right(LevelData l, int length) {
        final int[] counts = {l.numVertices, l.numLines, l.numSides, l.numSectors, l.numSegs, l.numSubsectors, l.numNodes};
        final int[] strides = {2, LevelData.LINE_STRIDE, LevelData.SIDE_STRIDE, LevelData.SECTOR_STRIDE, LevelData.SEG_STRIDE,
            LevelData.SUBSECTOR_STRIDE, LevelData.NODE_STRIDE};
        long all = LevelData.HDR;
        for (int i = 0; i < counts.length; i++) {
            within(counts[i], 0, length);
            all += (long) counts[i] * strides[i];
        }
        within(l.numSubsectors, 1, length);
        within((int) Math.min(all, Integer.MAX_VALUE), 0, length + 1);
        for (int i = 0; i < l.numLines; i++) {
            within(l.lineV1(i), 0, l.numVertices);
            within(l.lineV2(i), 0, l.numVertices);
            within(l.lineFrontSector(i), -1, l.numSectors);
            within(l.lineBackSector(i), -1, l.numSectors);
        }
        for (int i = 0; i < l.numSegs; i++) {
            within(l.segV1(i), 0, l.numVertices);
            within(l.segV2(i), 0, l.numVertices);
        }
        for (int i = 0; i < l.numSubsectors; i++) {
            within(l.subsectorSector(i), -1, l.numSectors);
            within(l.subsectorNumLines(i), 0, l.numSegs + 1);
            within(l.subsectorFirstLine(i), 0, l.numSegs - l.subsectorNumLines(i) + 1);
        }
        final BitSet been = new BitSet();
        final int[] open = new int[l.numNodes + 1];
        int n = l.numNodes == 0 ? 0 : 1;
        open[0] = l.numNodes - 1;
        while (n > 0) {
            final int at = open[--n];
            for (int side = 0; side < 2; side++) {
                final int to = l.nodeChild(at, side);
                if (to == -1) {
                    continue;
                }
                if ((to & LevelData.SUBSECTOR_FLAG) != 0) {
                    within(to & ~LevelData.SUBSECTOR_FLAG, 0, l.numSubsectors);
                    continue;
                }
                within(to, 0, l.numNodes);
                if (been.get(to) || to == l.numNodes - 1) {
                    throw new IllegalArgumentException("a level's nodes go round");
                }
                been.set(to);
                open[n++] = to;
            }
        }
    }

    private static void within(int v, int from, int to) {
        if (v < from || v >= to) {
            throw new IllegalArgumentException("a level with " + v + " of " + to);
        }
    }

    @Override
    public double floor(int sector) {
        return heights[sector * HEIGHT] / 65536.0;
    }

    @Override
    public double ceiling(int sector) {
        return heights[sector * HEIGHT + 1] / 65536.0;
    }

    @Override
    public boolean skyCeiling(int sector) {
        return heights[sector * HEIGHT + 2] != 0;
    }

    @Override
    public int count() {
        return things.length / THING;
    }

    @Override
    public int id(int i) {
        return things[i * THING];
    }

    @Override
    public int type(int i) {
        return things[i * THING + 1];
    }

    @Override
    public int flags(int i) {
        return things[i * THING + 2];
    }

    @Override
    public double x(int i) {
        return things[i * THING + 3] / 65536.0;
    }

    @Override
    public double y(int i) {
        return things[i * THING + 4] / 65536.0;
    }

    @Override
    public double z(int i) {
        return things[i * THING + 5] / 65536.0;
    }

    @Override
    public double radius(int i) {
        return things[i * THING + 6] / 65536.0;
    }

    @Override
    public double height(int i) {
        return things[i * THING + 7] / 65536.0;
    }

    // the players' bodies are not told
    @Override
    public boolean player(int i) {
        return false;
    }
}
