package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.wads.ReplayStream;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ReplayTape {
    private static final int BODY = 1, SLOT = 2, SWING = 3, USE = 4, BLOCK = 5, FIRST = 6, NOT_USING = 255;
    static final int CROUCH = 1, SPRINT = 2;
    private static final int SET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST,
        EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private ReplayTape() {
    }

    // client thread
    private static WoofEngine recording;
    private static final ItemStack[] held = new ItemStack[SLOTS.length];
    private static int using, swingTime;
    private static boolean swung;
    private static final ByteArrayOutputStream changes = new ByteArrayOutputStream();

    static void record(Minecraft mc) {
        final WoofEngine eng = LatteDoomClient.engine();
        final LocalPlayer p = mc.player;
        if (eng == null || !eng.running() || p == null || mc.level == null || !Voidworld.inside(mc)
            || eng.nativeApi().get(WoofNative.REPLAY_RECORDING) == 0) {
            recording = null;
            changes.reset();
            return;
        }
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final DataOutputStream out = new DataOutputStream(bytes);
        try {
            if (recording != eng) {
                recording = eng;
                Arrays.fill(held, null);
                using = -1;
                swung = false;
                changes.reset();
                scan(mc, eng, (pos, state) -> {
                    out.writeByte(FIRST);
                    out.writeInt(pos.getX());
                    out.writeInt(pos.getY());
                    out.writeInt(pos.getZ());
                    out.writeInt(Block.getId(state));
                });
            }
            out.writeByte(BODY);
            out.writeDouble(p.getX());
            out.writeDouble(p.getY());
            out.writeDouble(p.getZ());
            out.writeFloat(p.yBodyRot);
            out.writeFloat(p.getYHeadRot());
            out.writeFloat(p.getXRot());
            out.writeByte(p.getPose().id());
            out.writeByte((p.isShiftKeyDown() ? CROUCH : 0) | (p.isSprinting() ? SPRINT : 0));
            for (int i = 0; i < SLOTS.length; i++) {
                final ItemStack now = p.getItemBySlot(SLOTS[i]);
                if (held[i] == null || !ItemStack.matches(held[i], now)) {
                    held[i] = now.copy();
                    final byte[] item = item(mc, now);
                    out.writeByte(SLOT);
                    out.writeByte(i);
                    out.writeShort(item.length);
                    out.write(item);
                }
            }
            if (p.swinging && (!swung || p.swingTime < swingTime)) {
                out.writeByte(SWING);
                out.writeByte(p.swingingArm == InteractionHand.OFF_HAND ? 1 : 0);
            }
            swung = p.swinging;
            swingTime = p.swingTime;
            final int use = !p.isUsingItem() ? NOT_USING : p.getUsedItemHand() == InteractionHand.OFF_HAND ? 1 : 0;
            if (use != using) {
                using = use;
                out.writeByte(USE);
                out.writeByte(use);
            }
            changes.writeTo(out);
            changes.reset();
        } catch (IOException e) {
            return;
        }
        eng.nativeApi().replayMc(bytes.toByteArray());
    }

    public static void blockChanged(ClientLevel level, BlockPos pos, BlockState state) {
        if (recording == null || level != Minecraft.getInstance().level || !level.dimension().equals(LevelWorld.KEY)) {
            return;
        }
        final DataOutputStream out = new DataOutputStream(changes);
        try {
            out.writeByte(BLOCK);
            out.writeInt(pos.getX());
            out.writeInt(pos.getY());
            out.writeInt(pos.getZ());
            out.writeInt(Block.getId(state));
        } catch (IOException ignored) {
        }
    }

    private static byte[] item(Minecraft mc, ItemStack stack) {
        final RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), mc.level.registryAccess());
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
        final byte[] out = new byte[buf.readableBytes()];
        buf.readBytes(out);
        return out;
    }

    private static ItemStack stack(Minecraft mc, byte[] bytes) {
        if (bytes == null || bytes.length == 0 || mc.level == null) {
            return ItemStack.EMPTY;
        }
        try {
            return ItemStack.OPTIONAL_STREAM_CODEC.decode(new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(bytes), mc.level.registryAccess()));
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    private interface BlockSink {
        void at(BlockPos pos, BlockState state) throws IOException;
    }

    private static void scan(Minecraft mc, WoofEngine eng, BlockSink sink) throws IOException {
        final ClientLevel level = mc.level;
        final Snapshot snap = eng.snapshot();
        final WoofEngine.Scene scene = eng.scene();
        if (level == null || snap == null || scene == null || scene.level().epoch != snap.epoch) {
            return;
        }
        final LevelData data = scene.level();
        final FreeCamera.Anchor a = FreeCamera.anchorFor(snap);
        double x0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, z0 = Double.MAX_VALUE, z1 = -Double.MAX_VALUE;
        for (int v = 0; v < data.numVertices; v++) {
            final double wx = a.worldX(data.vertexX(v) / 65536.0), wz = a.worldZ(data.vertexY(v) / 65536.0);
            x0 = Math.min(x0, wx);
            x1 = Math.max(x1, wx);
            z0 = Math.min(z0, wz);
            z1 = Math.max(z1, wz);
        }
        final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int cx = (int) Math.floor(x0 / 16) - 1; cx <= (int) Math.floor(x1 / 16) + 1; cx++) {
            for (int cz = (int) Math.floor(z0 / 16) - 1; cz <= (int) Math.floor(z1 / 16) + 1; cz++) {
                if (!(level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) {
                    continue;
                }
                final LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    if (sections[i].hasOnlyAir()) {
                        continue;
                    }
                    final int y0 = level.getSectionYFromSectionIndex(i) * 16;
                    for (int by = 0; by < 16; by++) {
                        for (int bz = 0; bz < 16; bz++) {
                            for (int bx = 0; bx < 16; bx++) {
                                final BlockState state = sections[i].getBlockState(bx, by, bz);
                                if (!state.isAir()) {
                                    sink.at(at.set(cx * 16 + bx, y0 + by, cz * 16 + bz).immutable(), state);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    record Body(int tic, double x, double y, double z, float body, float head, float pitch, int pose, int flags) {
        Pose minecraftPose() {
            return Pose.BY_ID.apply(pose);
        }
    }

    private record Event(int tic, int kind, int a, BlockPos pos, int state, byte[] item) {
    }

    private static final List<Body> bodies = new ArrayList<>();
    private static final List<Event> events = new ArrayList<>();
    private static final Map<BlockPos, Integer> first = new HashMap<>();
    private static final Map<BlockPos, BlockState> original = new HashMap<>();
    private static final ItemStack[] wearing = new ItemStack[SLOTS.length];
    private static int cursor, applied = Integer.MIN_VALUE, useHand = NOT_USING;
    private static boolean primed;

    static void load(byte[] lump) {
        stop(Minecraft.getInstance());
        bodies.clear();
        events.clear();
        first.clear();
        final ReplayStream.Tape t = ReplayStream.tape(lump);
        final ByteBuffer f = ByteBuffer.wrap(t.bytes());
        try {
            while (f.hasRemaining()) {
                final int tic = t.ticAt(f.position()), kind = f.get() & 0xff;
                switch (kind) {
                    case BODY -> bodies.add(new Body(tic, f.getDouble(), f.getDouble(), f.getDouble(), f.getFloat(), f.getFloat(), f.getFloat(),
                        f.get() & 0xff, f.get() & 0xff));
                    case SLOT -> {
                        final int slot = f.get() & 0xff, len = f.getShort() & 0xffff;
                        final byte[] item = new byte[len];
                        f.get(item);
                        events.add(new Event(tic, SLOT, slot, null, 0, item));
                    }
                    case SWING, USE -> events.add(new Event(tic, kind, f.get() & 0xff, null, 0, null));
                    case BLOCK, FIRST -> {
                        final BlockPos pos = new BlockPos(f.getInt(), f.getInt(), f.getInt());
                        final int state = f.getInt();
                        if (kind == FIRST) {
                            first.put(pos, state);
                        } else {
                            events.add(new Event(tic, BLOCK, 0, pos, state, null));
                        }
                    }
                    default -> throw new IllegalStateException("tag " + kind);
                }
            }
        } catch (RuntimeException e) {
            LatteDoomClient.LOG.warn("the replay's Minecraft half ends early: {}", e.toString());
        }
    }

    static boolean present() {
        return !bodies.isEmpty();
    }

    static Body bodyAt(int tic, int frac) {
        if (bodies.isEmpty()) {
            return null;
        }
        int lo = 0, hi = bodies.size() - 1;
        while (lo < hi) {
            final int mid = (lo + hi + 1) >>> 1;
            if (bodies.get(mid).tic() <= tic) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        final Body a = bodies.get(lo);
        if (lo + 1 >= bodies.size() || a.tic() > tic) {
            return a;
        }
        final Body c = bodies.get(lo + 1);
        final double t = Math.max(0, Math.min(1, (tic - a.tic() + frac / 65536.0) / Math.max(1, c.tic() - a.tic())));
        return new Body(tic, a.x() + (c.x() - a.x()) * t, a.y() + (c.y() - a.y()) * t, a.z() + (c.z() - a.z()) * t,
            angle(a.body(), c.body(), t), angle(a.head(), c.head(), t), (float) (a.pitch() + (c.pitch() - a.pitch()) * t), a.pose(), a.flags());
    }

    private static float angle(float from, float to, double t) {
        final double d = ((to - from) % 360 + 540) % 360 - 180;
        return (float) (from + d * t);
    }

    static void play(Minecraft mc, int tic, ReplayView.StandInHandle standIn) {
        if (events.isEmpty() && first.isEmpty() || mc.level == null) {
            return;
        }
        if (!primed) {
            prime(mc);
        }
        if (tic < applied) {
            rewind(mc);
        }
        final boolean step = applied != Integer.MIN_VALUE && tic - applied <= 8;
        while (cursor < events.size() && events.get(cursor).tic() <= tic) {
            final Event e = events.get(cursor++);
            switch (e.kind()) {
                case SLOT -> wearing[e.a()] = stack(mc, e.item());
                case USE -> useHand = e.a();
                case SWING -> {
                    if (step && standIn != null) {
                        standIn.swing(e.a() == 1 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
                    }
                }
                case BLOCK -> set(mc, e.pos(), Block.stateById(e.state()));
                default -> {
                }
            }
        }
        applied = tic;
        if (standIn != null) {
            for (int i = 0; i < SLOTS.length; i++) {
                standIn.wear(SLOTS[i], wearing[i] == null ? ItemStack.EMPTY : wearing[i]);
            }
            standIn.use(useHand == NOT_USING ? -1 : useHand);
        }
    }

    private static void prime(Minecraft mc) {
        primed = true;
        final WoofEngine eng = LatteDoomClient.engine();
        if (eng != null) {
            try {
                scan(mc, eng, (pos, state) -> {
                    if (!first.containsKey(pos)) {
                        set(mc, pos, Blocks.AIR.defaultBlockState());
                    }
                });
            } catch (IOException ignored) {
            }
        }
        for (Map.Entry<BlockPos, Integer> e : first.entrySet()) {
            set(mc, e.getKey(), Block.stateById(e.getValue()));
        }
    }

    private static void rewind(Minecraft mc) {
        for (BlockPos pos : new ArrayList<>(original.keySet())) {
            final Integer was = first.get(pos);
            set(mc, pos, was == null ? Blocks.AIR.defaultBlockState() : Block.stateById(was));
        }
        Arrays.fill(wearing, null);
        useHand = NOT_USING;
        cursor = 0;
        applied = Integer.MIN_VALUE;
    }

    private static void set(Minecraft mc, BlockPos pos, BlockState state) {
        final ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        original.putIfAbsent(pos, level.getBlockState(pos));
        if (level.getBlockState(pos) != state) {
            level.setBlock(pos, state, SET);
        }
    }

    static void stop(Minecraft mc) {
        final ClientLevel level = mc.level;
        if (level != null) {
            for (Map.Entry<BlockPos, BlockState> e : original.entrySet()) {
                if (level.getBlockState(e.getKey()) != e.getValue()) {
                    level.setBlock(e.getKey(), e.getValue(), SET);
                }
            }
        }
        original.clear();
        Arrays.fill(wearing, null);
        useHand = NOT_USING;
        cursor = 0;
        applied = Integer.MIN_VALUE;
        primed = false;
    }
}
