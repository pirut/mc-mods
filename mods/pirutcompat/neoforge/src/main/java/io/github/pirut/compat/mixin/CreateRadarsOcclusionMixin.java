package io.github.pirut.compat.mixin;

import io.github.pirut.compat.EarthCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.happysg.radar.block.radar.behavior.RadarOcclusion$SolidBlockCounter", remap = false)
public abstract class CreateRadarsOcclusionMixin {
    @Inject(
        method = "isAllAirSection(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void pirutcompat$earthAirSection(Level level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (!EarthCompat.isEarthCubeColumn(level, pos.getX(), pos.getZ())) {
            return;
        }
        if (EarthCompat.isOutsideBuildHeight(level, pos)) {
            cir.setReturnValue(true);
            return;
        }
        LevelChunkSection section = EarthCompat.cubeSectionAt(level, pos);
        cir.setReturnValue(section != null && section.hasOnlyAir());
    }
}
