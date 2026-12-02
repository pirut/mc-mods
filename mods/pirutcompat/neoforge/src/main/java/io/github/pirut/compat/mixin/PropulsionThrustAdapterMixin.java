package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.propulsionteam.propulsionsimulated.content.thruster.SimulatedThrustAdapter", remap = false)
public abstract class PropulsionThrustAdapterMixin {
    @WrapOperation(
        method = "isOutsideWorldBuildHeight(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isOutsideBuildHeight(Lnet/minecraft/core/BlockPos;)Z"),
        require = 0
    )
    private static boolean pirutcompat$outsidePos(Level level, BlockPos pos, Operation<Boolean> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.isOutsideBuildHeight(level, pos) : original.call(level, pos);
    }

    @WrapOperation(
        method = "isOutsideWorldBuildHeight(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isOutsideBuildHeight(I)Z"),
        require = 0
    )
    private static boolean pirutcompat$outsideY(Level level, int y, Operation<Boolean> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.isOutsideBuildHeight(level, y) : original.call(level, y);
    }
}
