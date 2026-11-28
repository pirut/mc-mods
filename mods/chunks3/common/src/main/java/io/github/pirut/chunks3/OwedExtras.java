package io.github.pirut.chunks3;

import io.github.pirut.chunks3.gen.CubeExtras;
import it.unimi.dsi.fastutil.shorts.ShortArrayList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.TickPriority;

/**
 * What one loaded cube still owes the world from its generator ({@link CubeExtras}). The scheduled ticks stay with the
 * cube, saved with it, until they run: they never go into the carrier chunk's tick lists, which could fire them while
 * the cube is unloaded (where vanilla would read air and drop them) or lose them in a carrier that is not saved. As in
 * vanilla, a tick's delay runs only while its cube is loaded and is saved as what remains. Nothing runs until the cube
 * is {@code ready}: its 26 neighbors are loaded and its carrier chunk ticks blocks. Then post-processing runs first, as
 * vanilla settles a proto chunk before unpacking its ticks, and ticks that are due run in order, block ticks before
 * fluid ticks. Server thread only.
 */
final class OwedExtras {
    /** Where owed work runs: the level's blocks. */
    interface Sink {
        void postProcess(BlockPos pos);
        /** As vanilla's {@code ServerLevel.tickBlock}: ticks the block there if it is still that block. */
        void blockTick(BlockPos pos, Block block);
        /** As vanilla's {@code ServerLevel.tickFluid}. */
        void fluidTick(BlockPos pos, Fluid fluid);
    }

    private record Due<T>(T type, BlockPos pos, long at, TickPriority priority, int order) {}
    private static final Comparator<Due<?>> ORDER = Comparator.<Due<?>>comparingLong(Due::at).thenComparing(Due::priority).thenComparingInt(Due::order);

    private final List<Due<Block>> blockTicks = new ArrayList<>();
    private final List<Due<Fluid>> fluidTicks = new ArrayList<>();
    private final ShortArrayList postProcess = new ShortArrayList();

    /** The extras of a cube adopted at {@code gameTime}: each tick falls due its delay from now. */
    OwedExtras(CubeExtras extras, long gameTime) {
        int order = 0;
        for (SavedTick<Block> tick : extras.blockTicks()) blockTicks.add(new Due<>(tick.type(), tick.pos(), gameTime + tick.delay(), tick.priority(), order++));
        for (SavedTick<Fluid> tick : extras.fluidTicks()) fluidTicks.add(new Due<>(tick.type(), tick.pos(), gameTime + tick.delay(), tick.priority(), order++));
        blockTicks.sort(ORDER);
        fluidTicks.sort(ORDER);
        postProcess.addAll(extras.postProcess());
    }

    boolean isEmpty() { return blockTicks.isEmpty() && fluidTicks.isEmpty() && postProcess.isEmpty(); }

    /** What is still owed at {@code gameTime}, to save with the cube: each tick with the delay that remains. */
    CubeExtras save(long gameTime) {
        CubeExtras extras = new CubeExtras();
        for (Due<Block> tick : blockTicks) extras.blockTicks().add(new SavedTick<>(tick.type, tick.pos, (int) Math.max(0, tick.at - gameTime), tick.priority));
        for (Due<Fluid> tick : fluidTicks) extras.fluidTicks().add(new SavedTick<>(tick.type, tick.pos, (int) Math.max(0, tick.at - gameTime), tick.priority));
        extras.postProcess().addAll(postProcess);
        return extras;
    }

    /**
     * Runs what is owed and can run now, at {@code gameTime}, for the cube at {@code cx, cy, cz}: nothing unless
     * {@code ready}. True when anything ran (the cube's save then changes).
     */
    boolean run(long gameTime, boolean ready, int cx, int cy, int cz, Sink sink) {
        if (!ready) return false;
        boolean ran = false;
        if (!postProcess.isEmpty()) {
            short[] marks = postProcess.toShortArray();
            postProcess.clear();
            for (short mark : marks) sink.postProcess(CubeExtras.unpack(mark, cx, cy, cz));
            ran = true;
        }
        while (!blockTicks.isEmpty() && blockTicks.get(0).at <= gameTime) {
            Due<Block> tick = blockTicks.remove(0);
            sink.blockTick(tick.pos, tick.type);
            ran = true;
        }
        while (!fluidTicks.isEmpty() && fluidTicks.get(0).at <= gameTime) {
            Due<Fluid> tick = fluidTicks.remove(0);
            sink.fluidTick(tick.pos, tick.type);
            ran = true;
        }
        return ran;
    }
}
