package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.core.heat.Exchange;
import io.github.pirut.clamorworks.core.heat.HeatNet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** A heat pipe's place in the {@link HeatGrid}. Saves how hot it is. */
public final class HeatPipeBlockEntity extends BlockEntity {
    /** Null while not in a server level. */
    private HeatNet.Node<BlockPos> node;
    private double temp = HeatNet.AIR;
    /** The temperature its chunk was last marked for saving at. */
    double marked = HeatNet.AIR;

    public HeatPipeBlockEntity(BlockPos pos, BlockState state) {
        super(HeatContent.HEAT_PIPE_ENTITY.get(), pos, state);
    }

    double temp() {
        return node == null ? temp : node.temp();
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
        if (!remove && node == null && level instanceof ServerLevel server) node = HeatGrid.of(server).add(this, Exchange.PIPE_MASS, temp);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (node == null || !(level instanceof ServerLevel server)) return;
        temp = node.temp();
        HeatGrid.of(server).remove(node);
        node = null;
    }

    /** A side opened or closed. Glowing up or down is no reason to look round again. */
    @SuppressWarnings("deprecation")
    @Override
    public void setBlockState(BlockState state) {
        BlockState old = getBlockState();
        super.setBlockState(state);
        if (node == null || !(level instanceof ServerLevel server)) return;
        if (!old.setValue(HeatPipeBlock.GLOW, 0).equals(state.setValue(HeatPipeBlock.GLOW, 0))) HeatGrid.of(server).touch(worldPosition);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("temp", temp());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        double t = tag.contains("temp") ? tag.getDouble("temp") : HeatNet.AIR;
        temp = marked = Double.isNaN(t) ? HeatNet.AIR : Math.max(0, Math.min(5000, t));
        if (node != null && level instanceof ServerLevel server) {
            HeatGrid.of(server).remove(node);
            node = null;
            join();
        }
    }
}
