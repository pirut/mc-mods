package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.dragon.AxisDragon;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonSittingScanningPhase;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Restricts both {@link DragonSittingScanningPhase} player lookups (the 20-block close scan,
 * preserving vanilla's +/-10 Y predicate, and the 150-block {@code CHARGE_TARGETING} scan)
 * to Axis Mundi's End band so players below {@code Y = 640} cannot provoke sitting attacks or
 * pull the perched dragon downward (S2).
 */
@Mixin(DragonSittingScanningPhase.class)
abstract class DragonSittingScanningPhaseMixin {
    @Redirect(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;selector(Ljava/util/function/Predicate;)Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;"))
    private TargetingConditions axismundi$endBandCloseScanSelector(
            TargetingConditions conditions, Predicate<LivingEntity> vanillaSelector, EnderDragon dragon) {
        return conditions.selector(
                target -> (!AxisWorlds.isAxisWorld(dragon.level()) || AxisDragon.isInEndBand(target))
                        && vanillaSelector.test(target));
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
