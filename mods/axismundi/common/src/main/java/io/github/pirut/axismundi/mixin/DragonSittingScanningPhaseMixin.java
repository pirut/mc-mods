package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.dragon.AxisDragon;
import javax.annotation.Nullable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonSittingPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonSittingScanningPhase;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Restricts {@link DragonSittingScanningPhase}'s 150-block charge acquisition scan to End-band players
 * in {@code axismundi:world} so gliders below Y=640 cannot pull a perched dragon into the transition (S2).
 */
@Mixin(DragonSittingScanningPhase.class)
abstract class DragonSittingScanningPhaseMixin extends AbstractDragonSittingPhase {
    protected DragonSittingScanningPhaseMixin(EnderDragon dragon) {
        super(dragon);
    }

    @Redirect(
            method = "doServerTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getNearestPlayer(Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;DDD)Lnet/minecraft/world/entity/player/Player;",
                    ordinal = 1))
    @Nullable
    private Player axismundi$endBandChargePlayerOnly(
            Level level, TargetingConditions conditions, LivingEntity source, double x, double y, double z) {
        TargetingConditions filtered = AxisWorlds.isAxisWorld(level)
                ? conditions.copy().selector(AxisDragon::isInEndBand)
                : conditions;
        return level.getNearestPlayer(filtered, source, x, y, z);
    }
}
