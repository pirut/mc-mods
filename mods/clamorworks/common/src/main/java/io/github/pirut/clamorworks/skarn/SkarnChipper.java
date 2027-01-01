package io.github.pirut.clamorworks.skarn;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;

/** The small one, and nearly all of them. A bite is little; the bites of everyone who reaches you come down together. */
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
        return 0.3;
    }

    /** A short hop at whoever it is after. */
    @Override
    void strikeTick(int tick) {
        super.strikeTick(tick);
        if (tick != 3 || foe == null || strikeBlock() != null) return;
        double dx = foe.getX() - getX(), dz = foe.getZ() - getZ(), d = Math.max(0.5, Math.sqrt(dx * dx + dz * dz));
        kickX += (float) (dx / d * 0.28);
        kickZ += (float) (dz / d * 0.28);
        fall = -0.16f;
    }

    @Override
    void land(ServerLevel level) {
        if (strikeCraft() != null) {
            if (gap(getBoundingBox(), strikeCraft().getBoundingBox()) <= kind().reach + 0.3) wreck(level, strikeCraft(), 1);
            if (random.nextInt(4) == 0) voice().land().from(this, 1, getVoicePitch());
        } else if (strikeBlock() != null) {
            breakBlock(level, strikeBlock(), 1);
            if (random.nextInt(4) == 0) voice().land().from(this, 1, getVoicePitch());
        } else if (foe != null && gap(getBoundingBox(), foe.getBoundingBox()) <= kind().reach + 0.4) {
            world(level).swarm().bite(foe, (float) getAttributeValue(Attributes.ATTACK_DAMAGE), this);
        }
    }
}
