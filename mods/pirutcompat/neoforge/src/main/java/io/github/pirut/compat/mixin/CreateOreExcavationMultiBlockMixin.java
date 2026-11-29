package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * MultiBlockItem.canPlace checks every part position against the build height before placeBlock writes any of
 * them. On Earth this uses the cubic bounds instead of the carrier's, and on the server also treats a part in an
 * unloaded cube as out of bounds: its VOID_AIR would pass as replaceable, Earth would then reject the write, and
 * the item would be used up with only part of the machine placed.
 */
@Pseudo
@Mixin(targets = "com.tom.createores.item.MultiBlockItem", remap = false)
public abstract class CreateOreExcavationMultiBlockMixin {
    @WrapOperation(
        method = "canPlace(Lnet/minecraft/world/item/context/BlockPlaceContext;Lnet/minecraft/world/level/block/state/BlockState;)Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isOutsideBuildHeight(Lnet/minecraft/core/BlockPos;)Z"),
        require = 0
    )
    private boolean pirutcompat$earthBuildHeight(Level level, BlockPos pos, Operation<Boolean> original) {
        if (!EarthCompat.isEarth(level)) {
            return original.call(level, pos);
        }
        if (EarthCompat.isOutsideBuildHeight(level, pos)) {
            return true;
        }
        return level instanceof ServerLevel && !EarthCompat.isLoaded(level, pos);
    }
}
