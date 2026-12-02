package io.github.pirut.axismundi.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.pirut.axismundi.AxisAtmosphere;
import io.github.pirut.axismundi.client.AxisClientLook;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The client's rain and thunder fade out as the camera leaves the Overworld band, so the grey rain sky, rain
 * sounds and falling rain stop above and below it. The server's weather is untouched.
 */
@Mixin(Level.class)
abstract class AxisClientWeatherMixin {
    @ModifyReturnValue(method = {"getRainLevel", "getThunderLevel"}, require = 2, at = @At("RETURN"))
    private float axismundi$weatherByBand(float level) {
        if (level <= 0.0F || !AxisClientLook.active((Level) (Object) this)) return level;
        return level * AxisAtmosphere.weatherScale(AxisClientLook.cameraY());
    }
}
