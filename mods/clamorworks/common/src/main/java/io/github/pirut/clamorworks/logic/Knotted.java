package io.github.pirut.clamorworks.logic;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** A block made for cables: sensor, calculator, comparer, constant board. */
public interface Knotted {
    KnotKind kind();

    /** Which side of it ({@link io.github.pirut.clamorworks.core.logic.SignalGraph#IN} or OUT) a click is on. */
    int side(BlockState state, BlockPos pos, Vec3 hit);

    /** Where a cable ends on it, in pixels from the block's corner. */
    int[] stud(BlockState state, int side, int color);
}
