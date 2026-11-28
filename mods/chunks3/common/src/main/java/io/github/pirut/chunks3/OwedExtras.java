package io.github.pirut.chunks3;

import io.github.pirut.chunks3.gen.CubeExtras;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.SavedTick;

/**
 * When a loaded cube's {@link CubeExtras} reach the world: all at once, when the cube is {@code ready} (its 26 neighbors
 * loaded and its carrier chunk ticking). Post-processing runs first, as vanilla settles a proto chunk before unpacking
 * its ticks; then each tick is scheduled once through the level's own tick lists, with its delay and priority, in the
 * generator's order, block ticks before fluid ticks. Applied extras are cleared, so the cube's save owes nothing more.
 */
final class OwedExtras {
    /** Where the extras go: the level's blocks and tick lists. */
    interface Sink {
        void postProcess(BlockPos pos);
        void blockTick(SavedTick<Block> tick);
        void fluidTick(SavedTick<Fluid> tick);
    }

    private OwedExtras() {}

    /** Applies the extras of the cube at {@code cx, cy, cz} if it is ready; true when anything was applied. */
    static boolean apply(CubeExtras extras, boolean ready, int cx, int cy, int cz, Sink sink) {
        if (!ready || extras.isEmpty()) return false;
        short[] marks = extras.postProcess().toShortArray();
        extras.postProcess().clear();
        for (short mark : marks) sink.postProcess(CubeExtras.unpack(mark, cx, cy, cz));
        for (SavedTick<Block> tick : extras.blockTicks()) sink.blockTick(tick);
        for (SavedTick<Fluid> tick : extras.fluidTicks()) sink.fluidTick(tick);
        extras.blockTicks().clear();
        extras.fluidTicks().clear();
        return true;
    }
}
