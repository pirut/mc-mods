package io.github.pirut.clamorworks.world;

import net.minecraft.world.level.block.state.BlockState;

/** A block (for a big one: its controller) that pipes open to although it is none of the machines: its block entity uses {@code logistics.FluidGrid}. */
public interface PipeEnd {
    boolean takesPipe(BlockState state);
}
