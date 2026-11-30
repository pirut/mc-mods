package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonSittingPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonSittingFlamingPhase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Prevents the dragon breath cloud ground-scan in {@link DragonSittingFlamingPhase} from descending
 * below {@link AxisBands#END_MIN_Y} (640) into the Upper Transition or Overworld when breathing over air.
 */
@Mixin(DragonSittingFlamingPhase.class)
abstract class DragonSittingFlamingPhaseMixin extends AbstractDragonSittingPhase {
    protected DragonSittingFlamingPhaseMixin(EnderDragon dragon) {
        super(dragon);
    }

    @ModifyConstant(method = "doServerTick", constant = @Constant(doubleValue = 0.0, ordinal = 1))
    private double axismundi$breathFloorY(double vanillaFloor) {
        return AxisWorlds.isAxisWorld(this.dragon.level()) ? (double) AxisBands.END_MIN_Y : vanillaFloor;
    }
}
