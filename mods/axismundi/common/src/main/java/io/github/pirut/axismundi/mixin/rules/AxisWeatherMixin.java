package io.github.pirut.axismundi.mixin.rules;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Rain (and so lightning, fire dousing, rain-filled cauldrons) only in the Overworld band. */
@Mixin(Level.class)
abstract class AxisWeatherMixin {
    @ModifyReturnValue(method = "isRainingAt", at = @At("RETURN"))
    private boolean axismundi$rainOnlyInOverworldBand(boolean raining, BlockPos pos) {
        return raining && (!AxisWorlds.isAxisWorld((Level) (Object) this) || AxisBands.hasWeather(pos.getY()));
    }
}
