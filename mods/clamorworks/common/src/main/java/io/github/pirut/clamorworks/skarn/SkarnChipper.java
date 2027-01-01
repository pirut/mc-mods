package io.github.pirut.clamorworks.skarn;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** A small three-legged plinth with a spinning crown of flakes. Quick; cuts everything around it at once. */
public class SkarnChipper extends SkarnEntity {
    public SkarnChipper(EntityType<? extends SkarnChipper> type, Level level) {
        super(type, level);
    }

    @Override
    public SkarnKind kind() {
        return SkarnKind.CHIPPER;
    }

    @Override
    double closeTo() {
        return 0.5;
    }

    /** A short hop at whoever it is after, while the crown winds up. */
    @Override
    protected void strikeTick(int tick) {
        super.strikeTick(tick);
        LivingEntity t = getTarget();
        if (tick != 3 || t == null || strikeBlock() != null || !onGround()) return;
        Vec3 way = t.position().subtract(position());
        double d = Math.max(0.5, Math.sqrt(way.x * way.x + way.z * way.z));
        setDeltaMovement(way.x / d * 0.5, 0.18, way.z / d * 0.5);
        hasImpulse = true;
    }

    @Override
    protected void land(ServerLevel level) {
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(1.3, 0.6, 1.3))) blow(e, 1, 0.25, 0);
        breakBlock(level, strikeBlock(), 1);
        playSound(SoundEvents.STONE_HIT, 0.8f, 1.2f);
    }
}
