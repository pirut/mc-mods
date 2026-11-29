package io.github.pirut.axismundi.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.client.AxisClientLook;
import net.minecraft.client.Minecraft;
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

    /**
     * The floored camera Y that sets each rain column's range (camera Y plus and minus 5 or 10), but not its
     * vertex positions: clamped so every rain quad stays inside the Overworld band, top and bottom.
     */
    @ModifyExpressionValue(method = "renderSnowAndRain", require = 0, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/util/Mth;floor(D)I"))
    private int axismundi$clipRainRange(int cameraY) {
        if (!AxisClientLook.active(level)) return cameraY;
        int reach = Minecraft.useFancyGraphics() ? 10 : 5;
        return Math.max(AxisBands.OVERWORLD_MIN_Y + reach, Math.min(AxisBands.OVERWORLD_MAX_Y + 1 - reach, cameraY));
    }

    @WrapOperation(method = {"renderSnowAndRain", "tickRain"}, require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation axismundi$rainOnlyInOverworldBand(Biome biome, BlockPos pos, Operation<Biome.Precipitation> original) {
        if (AxisClientLook.active(level) && !AxisBands.hasWeather(pos.getY())) return Biome.Precipitation.NONE;
        return original.call(biome, pos);
    }
}
