package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.world.SignalPort;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** A power pole. Keeps the wires that end here; both ends of a wire know about it. */
public final class PostBlockEntity extends BlockEntity implements SignalPort {
    /** The other ends, as offsets from here ({@link BlockPos#asLong}), so a copied or moved group keeps its wires. */
    private final LongArrayList wires = new LongArrayList();
    /** Just placed: the grid will string its wires on the next tick. */
    boolean fresh = true;
    /** Set by the grid. */
    PowerGrid.Net net;
    java.util.List<BlockEntity> supplied = java.util.List.of();
    boolean rescan = true;
    /** By its condition: a pole on a signal cable is a switch. */
    private boolean open = true;

    public PostBlockEntity(BlockPos pos, BlockState state) {
        super(LogisticsContent.POST.get(), pos, state);
    }

    public PostKind kind() {
        return getBlockState().getBlock() instanceof PostBlock post ? post.kind : PostKind.LINE;
    }

    public int wireCount() {
        return wires.size();
    }

    /** The far end of wire {@code i}. */
    public BlockPos wire(int i) {
        long w = wires.getLong(i);
        return worldPosition.offset(BlockPos.getX(w), BlockPos.getY(w), BlockPos.getZ(w));
    }

    boolean wiredTo(BlockPos other) {
        return wires.contains(offset(other));
    }

    void addWire(BlockPos other) {
        long w = offset(other);
        if (wires.contains(w)) return;
        wires.add(w);
        changed();
    }

    void removeWire(BlockPos other) {
        if (wires.rem(offset(other))) changed();
    }

    private long offset(BlockPos other) {
        return BlockPos.asLong(other.getX() - worldPosition.getX(), other.getY() - worldPosition.getY(), other.getZ() - worldPosition.getZ());
    }

    private void changed() {
        setChanged();
        Sync.send(this);
    }

    // ------------------------------------------------------------------ signal cables

    /** Whether power goes along its wires. */
    boolean conducts() {
        return open;
    }

    @Override
    public boolean takesCondition() {
        return true;
    }

    @Override
    public void conditionChanged(boolean met) {
        if (open == met) return;
        open = met;
        if (level instanceof ServerLevel server) PowerGrid.of(server).switched();
    }

    @Override
    public int signalsEvery() {
        return 10;
    }

    @Override
    public void writeSignals(Out out) {
        PowerGrid.Stats s = PowerGrid.statsAt(level, worldPosition);
        out.add(Sig.POWER_MADE, Math.round(s.supply()));
        out.add(Sig.POWER_WANTED, Math.round(s.demand()));
        out.add(Sig.POWER_STORED, Math.round(s.stored()));
        out.add(Sig.POWER_ROOM, Math.round(s.capacity()));
        out.add(Sig.POWER_GOT, Math.round(s.satisfaction() * 100));
    }

    /** Broken, not just unloaded: the wires come down at both ends. */
    void cut() {
        if (level instanceof ServerLevel server) PowerGrid.of(server).cut(this);
    }

    // ------------------------------------------------------------------ coming and going

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (!remove && level instanceof ServerLevel server) PowerGrid.of(server).add(this);
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        if (level instanceof ServerLevel server) PowerGrid.of(server).add(this);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level instanceof ServerLevel server) PowerGrid.of(server).remove(this);
    }

    // ------------------------------------------------------------------ saving

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!fresh) tag.putLongArray("wires", wires.toLongArray());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (!tag.contains("wires")) return;
        fresh = false;
        wires.clear();
        for (long w : tag.getLongArray("wires")) wires.add(w);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
