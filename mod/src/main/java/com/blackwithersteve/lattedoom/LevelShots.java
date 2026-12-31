package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.coop.Games;
import com.blackwithersteve.lattedoom.mixin.TridentAccess;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.scene.LevelSolid;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

public final class LevelShots {
    static final int SOLID = 0x2, SHOOTABLE = 0x4; // DOOM's MF_SOLID, MF_SHOOTABLE
    private static final Map<Entity, IntOpenHashSet> HIT = Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile Doom doom;

    // called from any thread
    public interface Doom {
        Frame frame();

        void damage(int id, int doomDamage);
    }

    public record Frame(FreeCamera.Anchor anchor, LevelSolid solid, LevelSolid.Heights heights, Things things) {
    }

    public interface Things {
        int count();

        int id(int i);

        int type(int i);

        int flags(int i);

        double x(int i);

        double y(int i);

        double z(int i);

        double radius(int i);

        double height(int i);

        boolean player(int i);
    }

    private LevelShots() {
    }

    public static void use(Doom d) {
        doom = d;
    }

    public static BlockHitResult face(Entity shot, Vec3 from, Vec3 to, BlockHitResult mine) {
        final Frame f = frame(shot);
        final BlockHitResult face = f == null ? null : firstFace(f, from, to);
        return face != null && (mine.getType() == HitResult.Type.MISS || nearer(from, face, mine)) ? face : mine;
    }

    public static Collection<EntityHitResult> withMonsters(Projectile shot, Vec3 from, Vec3 to, Collection<EntityHitResult> mine) {
        final Frame f = frame(shot);
        if (f == null || !hits(shot)) {
            return mine;
        }
        final List<EntityHitResult> all = new ArrayList<>(mine);
        all.addAll(monsters(f, shot, from, to));
        return all;
    }

    public static HitResult nearest(Projectile shot, HitResult mine) {
        final Frame f = frame(shot);
        if (f == null) {
            return mine;
        }
        final Vec3 from = shot.position(), to = from.add(shot.getDeltaMovement());
        HitResult best = mine.getType() == HitResult.Type.MISS ? null : mine;
        final BlockHitResult face = firstFace(f, from, to);
        if (face != null && (best == null || nearer(from, face, best))) {
            best = face;
        }
        for (EntityHitResult m : hits(shot) ? monsters(f, shot, from, to) : List.<EntityHitResult>of()) {
            if (best == null || nearer(from, m, best)) {
                best = m;
            }
        }
        return best == null ? mine : best;
    }

    private static Frame frame(Entity shot) {
        return shot instanceof ThrownEnderpearl || !shot.level().dimension().equals(LevelWorld.KEY) ? null : frame(shot.level(), shot.getX());
    }

    static Frame frame(Level level, double x) {
        final int place = Games.place(x);
        if (place != 0 && level instanceof ServerLevel) {
            return Games.frame(place);
        }
        final Doom d = doom;
        final Frame f = d == null ? null : d.frame();
        return f != null && Games.place(f.anchor().ax()) == place ? f : null;
    }

    public static Vec3 clip(Entity e, Vec3 move) {
        if (e instanceof Player || e instanceof Projectile || e.noPhysics || e.isPassenger() || !e.level().dimension().equals(LevelWorld.KEY)) {
            return move;
        }
        final Frame f = frame(e.level(), e.getX());
        if (f == null) {
            // not told yet: it hangs until then
            return e.level() instanceof ServerLevel && Games.place(e.getX()) != 0 ? Vec3.ZERO : move;
        }
        final FreeCamera.Anchor a = f.anchor();
        final double up = FreeCamera.UNITS_PER_BLOCK / FreeCamera.STRETCH;
        final double down = move.y * up;
        final double[] c = f.solid().clip(f.heights(), a.mapX(e.getX()), a.mapY(e.getZ()), a.mapZ(e.getY()), e.getBbHeight() * up,
            move.x * FreeCamera.UNITS_PER_BLOCK, -move.z * FreeCamera.UNITS_PER_BLOCK, down);
        // exact when nothing stops it: Minecraft takes a hair less for a landing
        return new Vec3(c[0] / FreeCamera.UNITS_PER_BLOCK, c[2] == down ? move.y : c[2] / up, -c[1] / FreeCamera.UNITS_PER_BLOCK);
    }

    private static boolean hits(Projectile shot) {
        return shot.getOwner() instanceof Player && !(shot instanceof TridentAccess t && t.lattedoom$dealtDamage());
    }

    private static BlockHitResult firstFace(Frame f, Vec3 from, Vec3 to) {
        final FreeCamera.Anchor a = f.anchor();
        final double up = FreeCamera.UNITS_PER_BLOCK / FreeCamera.STRETCH;
        final double mx = (to.x - from.x) * FreeCamera.UNITS_PER_BLOCK, my = -(to.z - from.z) * FreeCamera.UNITS_PER_BLOCK;
        final double mz = (to.y - from.y) * up, len = Math.sqrt(mx * mx + my * my + mz * mz);
        BlockHitResult best = null;
        if (len > 0) {
            final LevelSolid.Hit hit = f.solid().ray(f.heights(), a.mapX(from.x), a.mapY(from.z), a.mapZ(from.y), mx / len, my / len,
                mz / len, len);
            if (hit != null) {
                best = face(from.lerp(to, hit.distance() / len), Direction.getApproximateNearest(hit.nx(), hit.nz(), -hit.ny()));
            }
        }
        final Things th = f.things();
        for (int i = 0; i < th.count(); i++) {
            if ((th.flags(i) & (SOLID | SHOOTABLE)) == SOLID && !th.player(i)) {
                final BlockHitResult h = AABB.clip(List.of(box(a, th, i, 0)), from, to, BlockPos.ZERO);
                if (h != null && (best == null || nearer(from, h, best))) {
                    best = face(h.getLocation(), h.getDirection());
                }
            }
        }
        return best;
    }

    private static BlockHitResult face(Vec3 at, Direction side) {
        return new BlockHitResult(at, side, BlockPos.containing(at.x - side.getStepX() * 1e-3, at.y - side.getStepY() * 1e-3,
            at.z - side.getStepZ() * 1e-3), false);
    }

    private static List<EntityHitResult> monsters(Frame f, Projectile shot, Vec3 from, Vec3 to) {
        final double margin = ProjectileUtil.computeMargin(shot);
        final IntOpenHashSet done = HIT.get(shot);
        final List<EntityHitResult> out = new ArrayList<>();
        final Things th = f.things();
        for (int i = 0; i < th.count(); i++) {
            if ((th.flags(i) & SHOOTABLE) == 0 || th.player(i) || done != null && done.contains(th.id(i))) {
                continue;
            }
            final AABB box = box(f.anchor(), th, i, margin);
            final Optional<Vec3> at = box.contains(from) ? Optional.of(from) : box.clip(from, to);
            if (at.isPresent()) {
                out.add(new EntityHitResult(standIn(f.anchor(), shot, th, i), at.get()));
            }
        }
        return out;
    }

    private static LivingEntity standIn(FreeCamera.Anchor a, Projectile shot, Things th, int i) {
        final int id = th.id(i);
        return SteveStrike.standIn(shot.level(), SteveStrike.kind(th.type(i)), a.worldX(th.x(i)), a.worldY(th.z(i)), a.worldZ(th.y(i)),
            (server, amount) -> {
                HIT.computeIfAbsent(shot, s -> new IntOpenHashSet()).add(id);
                final Doom d = doom;
                final int damage = SteveStrike.doom(shot.getOwner() instanceof Player p ? p : null, amount);
                if (server && !Games.shot(shot, id, damage) && d != null) {
                    d.damage(id, damage);
                }
            });
    }

    private static AABB box(FreeCamera.Anchor a, Things th, int i, double margin) {
        final double r = th.radius(i) / FreeCamera.UNITS_PER_BLOCK + margin;
        final double x = a.worldX(th.x(i)), z = a.worldZ(th.y(i));
        return new AABB(x - r, a.worldY(th.z(i)) - margin, z - r, x + r, a.worldY(th.z(i) + th.height(i)) + margin, z + r);
    }

    private static boolean nearer(Vec3 from, HitResult a, HitResult b) {
        return a.getLocation().distanceToSqr(from) < b.getLocation().distanceToSqr(from);
    }
}
