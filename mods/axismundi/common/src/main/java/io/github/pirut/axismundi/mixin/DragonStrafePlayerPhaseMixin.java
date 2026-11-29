package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.dragon.AxisDragon;
import javax.annotation.Nullable;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonStrafePlayerPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.phys.Vec3;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Restricts {@link DragonStrafePlayerPhase} tracking to End-band targets and clamps {@code targetLocation}
 * on assignment inside {@code Y = 640..895} (before the {@code doServerTick} reroute distance check)
 * so players leaving the End cannot pull the dragon downward (S2, N1).
 */
@Mixin(DragonStrafePlayerPhase.class)
abstract class DragonStrafePlayerPhaseMixin extends AbstractDragonPhaseInstance {
    @Shadow @Nullable private LivingEntity attackTarget;
    @Shadow @Nullable private Vec3 targetLocation;

    protected DragonStrafePlayerPhaseMixin(EnderDragon dragon) {
        super(dragon);
    }

    @Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
    private void axismundi$rejectOffBandStrafeTarget(LivingEntity target, CallbackInfo ci) {
        if (AxisWorlds.isAxisWorld(this.dragon.level()) && !AxisDragon.isInEndBand(target)) {
            this.attackTarget = null;
            this.targetLocation = null;
            this.dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
            ci.cancel();
        }
    }

    @Redirect(
            method = "setTarget",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;floor(D)I"))
    private int axismundi$clampStrafeNodeY(double y) {
        int floored = Mth.floor(y);
        if (AxisWorlds.isAxisWorld(this.dragon.level())) {
            return Mth.clamp(floored, AxisBands.END_MIN_Y, AxisBands.END_MAX_Y);
        }
        return floored;
    }

    @Inject(method = "doServerTick", at = @At("HEAD"), cancellable = true)
    private void axismundi$abortStrafeWhenTargetLeavesEnd(CallbackInfo ci) {
        if (AxisWorlds.isAxisWorld(this.dragon.level())
                && this.attackTarget != null
                && !AxisDragon.isInEndBand(this.attackTarget)) {
            this.attackTarget = null;
            this.targetLocation = null;
            this.dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
            ci.cancel();
        }
    }

    @Redirect(
            method = {"doServerTick", "navigateToNextPathNode"},
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/entity/boss/enderdragon/phases/DragonStrafePlayerPhase;targetLocation:Lnet/minecraft/world/phys/Vec3;",
                    opcode = Opcodes.PUTFIELD))
    private void axismundi$clampStrafeTargetOnAssign(DragonStrafePlayerPhase self, @Nullable Vec3 value) {
        this.targetLocation = (value != null && AxisWorlds.isAxisWorld(this.dragon.level()))
                ? AxisDragon.clampToEndBand(value)
                : value;
    }
}
