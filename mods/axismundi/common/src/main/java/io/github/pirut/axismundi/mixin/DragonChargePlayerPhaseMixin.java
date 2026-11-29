package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.dragon.AxisDragon;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonChargePlayerPhase;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Keeps {@link DragonChargePlayerPhase} flight targets clamped inside Axis Mundi's End band
 * ({@code Y = 640..895}, S2).
 */
@Mixin(DragonChargePlayerPhase.class)
abstract class DragonChargePlayerPhaseMixin extends AbstractDragonPhaseInstance {
    protected DragonChargePlayerPhaseMixin(EnderDragon dragon) {
        super(dragon);
    }

    @ModifyVariable(method = "setTarget", at = @At("HEAD"), argsOnly = true)
    private Vec3 axismundi$clampChargeTargetToEndBand(Vec3 targetLocation) {
        if (targetLocation != null && AxisWorlds.isAxisWorld(this.dragon.level())) {
            return AxisDragon.clampToEndBand(targetLocation);
        }
        return targetLocation;
    }
}
