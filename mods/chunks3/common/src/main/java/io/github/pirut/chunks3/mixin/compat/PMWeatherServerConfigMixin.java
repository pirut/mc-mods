package io.github.pirut.chunks3.mixin.compat;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.compat.PMWeatherCompat;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Registers the cubic dimensions with PM Weather and tracks its configured month length. */
@Pseudo
@Mixin(targets = "dev.protomanly.pmweather.config.ServerConfig", remap = false)
abstract class PMWeatherServerConfigMixin {
    @Shadow public static List<ResourceKey<Level>> validDimensions;
    @Shadow public static int monthLength;

    @Inject(method = "onLoad", at = @At("TAIL"), require = 0)
    private static void chunks3$enableEarthDimension(@Coerce Object event, CallbackInfo ci) {
        PMWeatherCompat.setMonthLength(monthLength);
        if (validDimensions == null) return;
        // Cubic dimensions known now; any other is let in as it ticks (see PMWeatherLevelUpdaterMixin).
        List<ResourceKey<Level>> updated = new ArrayList<>(validDimensions);
        for (ResourceKey<Level> cubic : Cubic.dimensions()) if (!updated.contains(cubic)) updated.add(cubic);
        if (updated.size() != validDimensions.size()) validDimensions = updated;
    }
}
