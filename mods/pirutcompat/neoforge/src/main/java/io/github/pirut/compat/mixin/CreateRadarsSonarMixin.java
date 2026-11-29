package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.happysg.radar.block.radar.behavior.SonarScanningBlockBehavior", remap = false)
public abstract class CreateRadarsSonarMixin {
    @WrapOperation(
        method = "traceSignal(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;isOutsideBuildHeight(I)Z"),
        require = 0
    )
    private boolean pirutcompat$bypassCarrierSectionsOnEarth(ServerLevel level, int y, Operation<Boolean> original) {
        // Force the single-block lookup path on Earth so we never read empty carrier chunk sections.
        return EarthCompat.isEarth(level) || original.call(level, y);
    }

    @WrapOperation(
        method = "traceSignal(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunk;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"),
        require = 0
    )
    private BlockState pirutcompat$readEarthBlockState(LevelChunk chunk, BlockPos pos, Operation<BlockState> original) {
        if (EarthCompat.isEarth(chunk.getLevel())) {
            return chunk.getLevel().getBlockState(pos);
        }
        return original.call(chunk, pos);
    }
}
