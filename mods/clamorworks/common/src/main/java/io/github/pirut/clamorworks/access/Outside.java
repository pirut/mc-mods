package io.github.pirut.clamorworks.access;

import io.github.pirut.clamorworks.core.Fluid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/**
 * Uses blocks the way a pipe or cable of another mod does: through what the loader offers every mod, and nothing of ours. Only the demo's
 * test asks for this, to see our blocks from there.
 */
public interface Outside {
    /** Offers a stack at a side of a block; returns what didn't go in. */
    ItemStack put(ServerLevel level, BlockPos pos, Direction side, ItemStack stack, boolean simulate);

    /** Takes up to {@code max} of the first thing that can be had. */
    ItemStack take(ServerLevel level, BlockPos pos, Direction side, int max, boolean simulate);

    /** In our units; returns how much went in. */
    int fill(ServerLevel level, BlockPos pos, Direction side, Fluid f, int units, boolean simulate);

    int drain(ServerLevel level, BlockPos pos, Direction side, Fluid f, int units, boolean simulate);

    /** Whether there is any energy to speak of: on one loader that takes a mod of its own. */
    boolean energy();

    /** In their units; returns how much went in. */
    int charge(ServerLevel level, BlockPos pos, Direction side, int amount, boolean simulate);

    int discharge(ServerLevel level, BlockPos pos, Direction side, int amount, boolean simulate);

    /**
     * A place as pipes see it that stood there first: asked now, and again whenever they want to know, but by way of what the loader lets them
     * remember.
     */
    Watch watch(ServerLevel level, BlockPos pos, Direction side);

    interface Watch {
        boolean items();

        boolean fluids();

        boolean power();
    }

    final class Holder {
        public static Outside instance;

        private Holder() {}
    }
}
