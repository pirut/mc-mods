package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.propulsionteam.propulsionsimulated.assemblerstick.interaction.AssemblerStickInteractionHandler", remap = false)
public abstract class PropulsionAssemblerStickMixin {
    @WrapOperation(
        method = "validateDisassembly",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getMaxBuildHeight()I"),
        require = 0
    )
    private static int pirutcompat$maxBuildHeight(ServerLevel level, Operation<Integer> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.maxY(level) : original.call(level);
    }

    @WrapOperation(
        method = "validateDisassembly",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getMinBuildHeight()I"),
        require = 0
    )
    private static int pirutcompat$minBuildHeight(ServerLevel level, Operation<Integer> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.minY(level) : original.call(level);
    }

    @WrapOperation(
        method = "validateDisassembly",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunk;getSectionIndexFromSectionY(I)I"),
        require = 0
    )
    private static int pirutcompat$sectionIndex(
        LevelChunk chunk,
        int sectionY,
        Operation<Integer> original,
        @Local(argsOnly = true) ServerLevel level
    ) {
        if (!EarthCompat.isEarth(level)) {
            return original.call(chunk, sectionY);
        }
        BlockPos probe = new BlockPos(chunk.getPos().getMinBlockX(), sectionY << 4, chunk.getPos().getMinBlockZ());
        LevelChunkSection sec = EarthCompat.cubeSectionAt(level, probe);
        return (sec != null && !sec.hasOnlyAir()) ? 0 : -1;
    }

    @WrapOperation(
        method = "validateDisassembly",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;hasOnlyAir()Z"),
        require = 0
    )
    private static boolean pirutcompat$hasOnlyAir(
        LevelChunkSection section,
        Operation<Boolean> original,
        @Local(argsOnly = true) ServerLevel level
    ) {
        if (!EarthCompat.isEarth(level)) {
            return original.call(section);
        }
        return false;
    }
}
