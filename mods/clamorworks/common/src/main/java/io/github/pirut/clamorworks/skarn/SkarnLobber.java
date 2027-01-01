package io.github.pirut.clamorworks.skarn;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Keeps its distance and throws stones over walls. */
public class SkarnLobber extends SkarnEntity {
    public SkarnLobber(EntityType<? extends SkarnLobber> type, Level level) {
        super(type, level);
    }

    @Override
    public SkarnKind kind() {
        return SkarnKind.LOBBER;
    }

    @Override
    double closeTo() {
        return 13;
    }

    @Override
    void land(ServerLevel level) {
        Vec3 aim = aim();
        if (aim == null) return;
        // Leads a moving target by half of what it would need: fair to those who change direction
        if (strikeBlock() == null && foe != null) aim = aim.add(foe.getDeltaMovement().multiply(9, 0, 9));
        SkarnShot shot = new SkarnShot(level, this, grade(), (float) getAttributeValue(Attributes.ATTACK_DAMAGE), kind().blockDamage(grade()));
        // Where the art lets go of the stone
        Vec3 ahead = Vec3.directionFromRotation(0, getYRot());
        shot.setPos(getX() + ahead.x * 1.1, getY() + 1.4, getZ() + ahead.z * 1.1);
        shot.lob(aim);
        level.addFreshEntity(shot);
        playSound(SoundEvents.DEEPSLATE_PLACE, 1.2f, 0.7f);
    }
}
