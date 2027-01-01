package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidNet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** A pipe or tank's place in the {@link FluidGrid}. Saves its own share of what the network holds. */
public class PipeBlockEntity extends BlockEntity {
    /** Null while not in a server level. */
    private FluidGrid.Node node;
    private Fluid fluid;
    private int share;

    public PipeBlockEntity(BlockPos pos, BlockState state) {
        this(LogisticsContent.PIPE.get(), pos, state);
    }

    protected PipeBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    int capacity() {
        return FluidNet.PIPE;
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        join();
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        join();
    }

    private void join() {
        if (!remove && node == null && level instanceof ServerLevel server) node = FluidGrid.of(server).add(this, fluid, share);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (node == null || !(level instanceof ServerLevel server)) return;
        keep();
        FluidGrid.of(server).remove(node);
        node = null;
    }

    private void keep() {
        share = node.share();
        fluid = node.fluid();
    }

    /** A side opened or closed. */
    @SuppressWarnings("deprecation")
    @Override
    public void setBlockState(BlockState state) {
        super.setBlockState(state);
        if (node != null && level instanceof ServerLevel server) FluidGrid.of(server).touch(worldPosition);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (node != null) keep();
        if (fluid != null) tag.putString("fluid", fluid.id());
        if (share > 0) tag.putInt("amount", share);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        fluid = Fluid.byId(tag.getString("fluid"));
        share = fluid == null ? 0 : tag.getInt("amount");
        if (node != null && level instanceof ServerLevel server) {
            FluidGrid grid = FluidGrid.of(server);
            grid.remove(node);
            node = grid.add(this, fluid, share);
        }
    }
}
