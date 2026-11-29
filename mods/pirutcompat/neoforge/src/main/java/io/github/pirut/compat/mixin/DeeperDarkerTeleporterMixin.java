package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.compat.EarthCompat;
import java.util.Optional;
import net.minecraft.BlockUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.kyanite.deeperdarker.world.otherside.OthersideTeleporter", remap = false)
public abstract class DeeperDarkerTeleporterMixin {
    @Inject(
        method = "makePortal(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction$Axis;)Ljava/util/Optional;",
        at = @At("HEAD"),
        require = 0
    )
    private static void pirutcompat$loadEarthCubes(
        ServerLevel level,
        BlockPos pos,
        Direction.Axis axis,
        CallbackInfoReturnable<Optional<BlockUtil.FoundRectangle>> cir
    ) {
        if (EarthCompat.isEarth(level)) {
            EarthCompat.loadAround(level, pos);
        }
    }

    @WrapOperation(
        method = "makePortal(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction$Axis;)Ljava/util/Optional;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getMaxBuildHeight()I"),
        require = 0
    )
    private static int pirutcompat$localMaxY(
        ServerLevel level,
        Operation<Integer> original,
        @Local(argsOnly = true) BlockPos pos
    ) {
        if (!EarthCompat.isEarth(level)) {
            return original.call(level);
        }
        return Math.min(EarthCompat.maxY(level), pos.getY() + 64);
    }

    @WrapOperation(
        method = "makePortal(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction$Axis;)Ljava/util/Optional;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getMinBuildHeight()I"),
        require = 0
    )
    private static int pirutcompat$localMinY(
        ServerLevel level,
        Operation<Integer> original,
        @Local(argsOnly = true) BlockPos pos
    ) {
        if (!EarthCompat.isEarth(level)) {
            return original.call(level);
        }
        return Math.max(EarthCompat.minY(level), pos.getY() - 64);
    }

    @WrapOperation(
        method = "makePortal(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction$Axis;)Ljava/util/Optional;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;atY(I)Lnet/minecraft/core/BlockPos;"),
        require = 0
    )
    private static BlockPos pirutcompat$preserveEarthFallbackY(
        BlockPos instance,
        int clampedY,
        Operation<BlockPos> original,
        @Local(argsOnly = true) ServerLevel level,
        @Local(argsOnly = true) BlockPos pos
    ) {
        if (!EarthCompat.isEarth(level)) {
            return original.call(instance, clampedY);
        }
        int safeY = Mth.clamp(pos.getY(), EarthCompat.minY(level) + 16, EarthCompat.maxY(level) - 32);
        return original.call(instance, safeY);
    }
}
