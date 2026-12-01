package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.pirut.axismundi.AxisRules;
import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.LavaFluid;
import org.spongepowered.asm.mixin.Mixin;

/** Sets the fluid Y for the lava rules while lava ticks (spread, drop-off, slope search, next delay). */
@Mixin(FlowingFluid.class)
abstract class AxisFluidTickMixin {
    @WrapMethod(method = "tick")
    private void axismundi$withFluidY(Level level, BlockPos pos, FluidState state, Operation<Void> original) {
        if ((Object) this instanceof LavaFluid && AxisWorlds.isAxisWorld(level)) {
            AxisRules.runWithFluidY(pos.getY(), () -> original.call(level, pos, state));
        } else {
            original.call(level, pos, state);
        }
    }
}
