package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.dragon.AxisDragon;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonHoldingPatternPhase;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Routes {@link DragonHoldingPatternPhase} podium heightmap lookup (S11) and restricts strafe target
 * acquisition to End-band players in {@code axismundi:world} (S2).
 */
@Mixin(DragonHoldingPatternPhase.class)
abstract class DragonHoldingPatternPhaseMixin extends AbstractDragonPhaseInstance {
    protected DragonHoldingPatternPhaseMixin(EnderDragon dragon) {
        super(dragon);
    }

    @Redirect(
            method = "findNewTarget",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos axismundi$holdingPatternHeightmapPos(Level level, Heightmap.Types type, BlockPos pos) {
        return AxisDragon.endHeightmapPos(level, type, pos);
    }

    @Redirect(
            method = "findNewTarget",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getNearestPlayer(Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;DDD)Lnet/minecraft/world/entity/player/Player;"))
    @Nullable
    private Player axismundi$endBandStrafePlayerOnly(
            Level level, TargetingConditions conditions, LivingEntity source, double x, double y, double z) {
        TargetingConditions filtered = AxisWorlds.isAxisWorld(level)
                ? conditions.copy().selector(AxisDragon::isInEndBand)
                : conditions;
        return level.getNearestPlayer(filtered, source, x, y, z);
    }

    @Inject(method = "onCrystalDestroyed", at = @At("HEAD"), cancellable = true)
    private void axismundi$ignoreOffBandCrystalKiller(
            EndCrystal crystal, BlockPos pos, DamageSource dmgSrc, @Nullable Player player, CallbackInfo ci) {
        if (AxisWorlds.isAxisWorld(this.dragon.level()) && (player == null || !AxisDragon.isInEndBand(player))) {
            ci.cancel();
        }
    }
}
