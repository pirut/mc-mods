package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.InPlace;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Swimming up. A swimmer looking up rises only while there is water nine tenths of a block over their feet, so that
 * they do not leap out of it: for a small swimmer that was the block of the normal world over the sea, which is air,
 * so they could not swim up at all anywhere in the top block of a sea. Nine tenths of their own block.
 */
@Mixin(Player.class)
abstract class PlayerSwimMixin {
    @Redirect(method = "travel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState microcosm$waterOverTheirOwnHead(Level level, BlockPos asked) {
        Player self = (Player) (Object) this;
        float size = self.getScale();
        if (size > InPlace.WALKS || !self.isSwimming()) return level.getBlockState(asked);
        double y = self.getY() + 0.9 * size;
        BlockPos at = BlockPos.containing(self.getX(), y, self.getZ());
        BlockState state = level.getBlockState(at);
        FluidState fluid = state.getFluidState();
        return !fluid.isEmpty() && y < at.getY() + fluid.getHeight(level, at) ? state : Blocks.AIR.defaultBlockState();
    }
}
