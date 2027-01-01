package io.github.pirut.clamorworks.skarn;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** What a spire throws: a long shard, flat and fast, that goes for one target instead of a circle. */
public class SpireShard extends SkarnShot {
    /** Blocks a tick, about. */
    static final double SPEED = 1.5;

    public SpireShard(EntityType<? extends SpireShard> type, Level level) {
        super(type, level);
    }

    SpireShard(Level level, LivingEntity owner, int grade, float damage, float blockDamage) {
        super(SkarnContent.SPIRE_SHARD.get(), level, owner, grade, damage, blockDamage);
    }

    /** Sets it on its way to a point. */
    void hurl(Vec3 to) {
        fly(to, Math.max(2, to.distanceTo(position()) / SPEED));
    }

    @Override
    protected double getDefaultGravity() {
        return 0.02;
    }

    @Override
    protected double radius() {
        return 1.1;
    }

    /** Nothing round it. */
    @Override
    protected float splinters() {
        return 0;
    }
}
