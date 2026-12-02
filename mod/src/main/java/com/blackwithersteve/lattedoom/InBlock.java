package com.blackwithersteve.lattedoom;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

public final class InBlock {
    public static boolean inside(CollisionGetter level, Entity who, EntityDimensions standing, double x, double y, double z) {
        final AABB box = standing.makeBoundingBox(x, y, z).deflate(Shapes.EPSILON);
        return !level.noCollision(who, box);
    }

    private InBlock() {
    }
}
