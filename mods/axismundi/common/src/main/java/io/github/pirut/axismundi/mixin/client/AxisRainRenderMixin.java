package io.github.pirut.axismundi.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.client.AxisClientLook;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Falling rain and splashes are drawn only in the Overworld band. Optional, like Chunks3's rain hook. */
@Mixin(LevelRenderer.class)
abstract class AxisRainRenderMixin {
    @Shadow private ClientLevel level;

    @WrapOperation(method = {"renderSnowAndRain", "tickRain"}, require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation axismundi$rainOnlyInOverworldBand(Biome biome, BlockPos pos, Operation<Biome.Precipitation> original) {
        if (AxisClientLook.active(level) && !AxisBands.hasWeather(pos.getY())) return Biome.Precipitation.NONE;
        return original.call(biome, pos);
    }
}
