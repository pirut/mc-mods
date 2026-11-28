package io.github.pirut.chunks3;

import io.github.pirut.chunks3.gen.CubeExtras;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.SavedTick;

/**
 * When a fresh cube's {@link CubeExtras} reach the world: scheduled ticks once the carrier chunk that holds them is
 * loaded, post-processing once the 26 cubes around are loaded too, each part once. What is applied is taken out of
 * the extras, so whatever is saved afterwards owes only the rest.
 */
final class OwedExtras {
    /** Where applied extras go: the level's tick lists and its blocks. */
    interface Sink {
        void blockTick(SavedTick<Block> tick);
        void fluidTick(SavedTick<Fluid> tick);
        void postProcess(BlockPos pos);
    }

    private OwedExtras() {}

    /** Applies what can be applied now to the cube at {@code cx, cy, cz}; true when anything was. */
    static boolean apply(CubeExtras extras, int cx, int cy, int cz, boolean containerLoaded, BooleanSupplier neighborsLoaded, Sink sink) {
        if (!containerLoaded) return false;
        boolean applied = false;
        if (!extras.blockTicks().isEmpty() || !extras.fluidTicks().isEmpty()) {
            for (SavedTick<Block> tick : extras.blockTicks()) sink.blockTick(tick);
            for (SavedTick<Fluid> tick : extras.fluidTicks()) sink.fluidTick(tick);
            extras.blockTicks().clear();
            extras.fluidTicks().clear();
            applied = true;
        }
        if (!extras.postProcess().isEmpty() && neighborsLoaded.getAsBoolean()) {
            short[] marks = extras.postProcess().toShortArray();
            extras.postProcess().clear();
            for (short mark : marks) sink.postProcess(CubeExtras.unpack(mark, cx, cy, cz));
            applied = true;
        }
        return applied;
    }
}
