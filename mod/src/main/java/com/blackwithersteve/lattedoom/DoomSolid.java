package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.scene.LevelSolid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class DoomSolid {
    private record State(FreeCamera.Anchor anchor, LevelSolid solid, WoofEngine engine) {
    }

    // surface: SteveConfig.WALL, FLOOR or CEILING
    public record Face(BlockHitResult hit, Vec3 at, String texture, int surface, long spot, Vec3 middle, Vec3 u, Vec3 v, Vec3 normal) {
    }

    private static final double LIFT = 0.002;
    private static final float DOWN = 70;
    private static volatile Face face;

    // read by the integrated server's thread too
    private static volatile State state;
    private static WoofEngine.Scene builtFor;
    private static LevelSolid solid;

    private static final LevelShots.Doom DOOM = new LevelShots.Doom() {
        @Override
        public LevelShots.Frame frame() {
            final State st = state;
            if (st == null) {
                return null;
            }
            final Snapshot snap = st.engine.snapshot();
            final LevelSolid.Heights h = heights(st, snap);
            return h == null ? null : new LevelShots.Frame(st.anchor, st.solid, h, things(snap));
        }

        @Override
        public void damage(int id, int doomDamage) {
            Minecraft.getInstance().execute(() -> {
                final WoofEngine eng = Woof.engine();
                if (eng != null && eng.running()) {
                    eng.nativeApi().postHostDamage(id, doomDamage);
                }
            });
        }
    };

    static {
        LevelShots.use(DOOM);
    }

    private DoomSolid() {
    }

    static void update() {
        final WoofEngine eng = Woof.engine();
        final FreeCamera.Anchor a = Steve.anchor();
        final WoofEngine.Scene scene = eng == null || !eng.running() ? null : eng.scene();
        if (a == null || scene == null) {
            state = null;
            return;
        }
        if (scene != builtFor) {
            builtFor = scene;
            solid = new LevelSolid(scene.level());
        }
        state = new State(a, solid, eng);
    }

    private static LevelSolid.Heights heights(State st, Snapshot snap) {
        final LevelData level = st.solid.level();
        if (snap == null || snap.numSectors != level.numSectors) {
            return null;
        }
        return new LevelSolid.Heights() {
            @Override
            public double floor(int sector) {
                return snap.sectorFloor(sector) / 65536.0;
            }

            @Override
            public double ceiling(int sector) {
                return snap.sectorCeiling(sector) / 65536.0;
            }

            @Override
            public boolean skyCeiling(int sector) {
                return level.isSkyPic(snap.sectorCeilingPicRaw(sector));
            }
        };
    }

    private static LevelShots.Things things(Snapshot snap) {
        final int body = snap.playerMobj(snap.displayPlayer);
        return new LevelShots.Things() {
            @Override
            public int count() {
                return snap.numMobjs;
            }

            @Override
            public int id(int i) {
                return snap.mobjId(i);
            }

            @Override
            public int type(int i) {
                return snap.mobjType(i);
            }

            @Override
            public int flags(int i) {
                return snap.mobjFlags(i);
            }

            @Override
            public double x(int i) {
                return snap.mobjX(i) / 65536.0;
            }

            @Override
            public double y(int i) {
                return snap.mobjY(i) / 65536.0;
            }

            @Override
            public double z(int i) {
                return snap.mobjZ(i) / 65536.0;
            }

            @Override
            public double radius(int i) {
                return snap.mobjRadius(i) / 65536.0;
            }

            @Override
            public double height(int i) {
                return snap.mobjHeight(i) / 65536.0;
            }

            @Override
            public boolean player(int i) {
                return i == body;
            }
        };
    }

    public static Face face(HitResult target) {
        final Face f = face;
        return f != null && f.hit() == target ? f : null;
    }

    public static void pick(Minecraft mc) {
        final State st = state;
        final LocalPlayer p = mc.player;
        if (st == null || p == null || !Steve.on() || p.isSpectator()) {
            return;
        }
        final Snapshot snap = st.engine.snapshot();
        final LevelSolid.Heights h = heights(st, snap);
        if (h == null) {
            return;
        }
        final FreeCamera.Anchor a = st.anchor;
        final Vec3 eye = p.getEyePosition(), look = p.getViewVector(1);
        final double mx = look.x * FreeCamera.UNITS_PER_BLOCK, my = -look.z * FreeCamera.UNITS_PER_BLOCK;
        final double mz = look.y * FreeCamera.UNITS_PER_BLOCK / FreeCamera.STRETCH, len = Math.sqrt(mx * mx + my * my + mz * mz);
        final LevelSolid.Hit hit = st.solid.ray(h, a.mapX(eye.x), a.mapY(eye.z), a.mapZ(eye.y), mx / len, my / len, mz / len,
            p.blockInteractionRange() * len);
        if (hit == null) {
            return;
        }
        final Vec3 at = new Vec3(a.worldX(hit.x()), a.worldY(hit.z()), a.worldZ(hit.y()));
        final HitResult mine = mc.hitResult;
        if (mine != null && mine.getType() != HitResult.Type.MISS && mine.getLocation().distanceToSqr(eye) <= at.distanceToSqr(eye)) {
            return;
        }
        final Vec3 n = new Vec3(hit.nx(), hit.nz(), -hit.ny());
        final BlockHitResult target = hit.kind() == LevelSolid.FLOOR && p.getXRot() >= DOWN ? LevelWorld.intoFloor(at)
            : new BlockHitResult(at, Direction.getApproximateNearest(n), BlockPos.containing(at.add(n.scale(0.5))), false);
        mc.hitResult = target;
        face = face(st, snap, h, hit, target, at, n);
    }

    private static Face face(State st, Snapshot snap, LevelSolid.Heights h, LevelSolid.Hit hit, BlockHitResult target, Vec3 at, Vec3 n) {
        final LevelData level = st.solid.level();
        if (hit.kind() != LevelSolid.WALL) {
            final int pic = hit.kind() == LevelSolid.FLOOR ? snap.sectorFloorPic(hit.sector()) : snap.sectorCeilingPic(hit.sector());
            final int bx = Mth.floor(at.x), bz = Mth.floor(at.z);
            return face(target, at, pic >= 0 && pic < level.flatNames.length ? level.flatNames[pic] : "", 1 << hit.kind(),
                spot(hit.kind(), hit.sector(), bx, bz), new Vec3(bx + 0.5, at.y + n.y * LIFT, bz + 0.5), new Vec3(0.5, 0, 0),
                new Vec3(0, 0, 0.5), n);
        }
        final int l = hit.line(), front = level.lineFrontSector(l);
        final boolean onFront = front == hit.sector();
        final int side = level.lineSide(l, onFront ? 0 : 1), back = onFront ? level.lineBackSector(l) : front;
        final int tex = back < 0 ? level.sideMid(side) : hit.z() < h.floor(back) ? level.sideBottom(side) : level.sideTop(side);
        final double x1 = level.vertexX(level.lineV1(l)) / 65536.0, y1 = level.vertexY(level.lineV1(l)) / 65536.0;
        final double dx = level.vertexX(level.lineV2(l)) / 65536.0 - x1, dy = level.vertexY(level.lineV2(l)) / 65536.0 - y1;
        final double len = Math.hypot(dx, dy);
        final int cell = Mth.floor(((hit.x() - x1) * dx + (hit.y() - y1) * dy) / len / FreeCamera.UNITS_PER_BLOCK);
        final double along = (cell + 0.5) * FreeCamera.UNITS_PER_BLOCK / len;
        final int row = Mth.floor(at.y);
        final Vec3 middle = new Vec3(st.anchor.worldX(x1 + dx * along), row + 0.5, st.anchor.worldZ(y1 + dy * along)).add(n.scale(LIFT));
        return face(target, at, tex > 0 && tex < level.textureNames.length ? level.textureNames[tex] : "", 1 << LevelSolid.WALL,
            spot(LevelSolid.WALL, l, cell, row), middle, new Vec3(dx / len * 0.5, 0, -dy / len * 0.5), new Vec3(0, 0.5, 0), n);
    }

    private static Face face(BlockHitResult target, Vec3 at, String texture, int surface, long spot, Vec3 middle, Vec3 u, Vec3 v,
                             Vec3 n) {
        return new Face(target, at, texture, surface, spot, middle, u.cross(v).dot(n) < 0 ? u.scale(-1) : u, v, n);
    }

    private static long spot(int kind, int id, int u, int v) {
        return (long) kind << 62 | (long) (id & 0xFFFFF) << 42 | (long) (u & 0x1FFFFF) << 21 | v & 0x1FFFFF;
    }

    public static Vec3 clip(Entity e, Vec3 move) {
        final State st = state;
        if (st == null || e instanceof Player || e instanceof Projectile || e.noPhysics || e.isPassenger()
            || !e.level().dimension().equals(LevelWorld.KEY)) {
            return move;
        }
        final LevelSolid.Heights h = heights(st, st.engine.snapshot());
        if (h == null) {
            return move;
        }
        final FreeCamera.Anchor a = st.anchor;
        final double up = FreeCamera.UNITS_PER_BLOCK / FreeCamera.STRETCH;
        final double[] c = st.solid.clip(h, a.mapX(e.getX()), a.mapY(e.getZ()), a.mapZ(e.getY()), e.getBbHeight() * up,
            move.x * FreeCamera.UNITS_PER_BLOCK, -move.z * FreeCamera.UNITS_PER_BLOCK, move.y * up);
        return new Vec3(c[0] / FreeCamera.UNITS_PER_BLOCK, c[2] / up, -c[1] / FreeCamera.UNITS_PER_BLOCK);
    }
}
