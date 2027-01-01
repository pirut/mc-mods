package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.logistics.PipeBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** A pipe tunnel's end is a pipe like any other to the fluids. */
public final class PipeDiveBlockEntity extends PipeBlockEntity {
    public PipeDiveBlockEntity(BlockPos pos, BlockState state) {
        super(HeatContent.PIPE_DIVE_ENTITY.get(), pos, state);
    }
}
