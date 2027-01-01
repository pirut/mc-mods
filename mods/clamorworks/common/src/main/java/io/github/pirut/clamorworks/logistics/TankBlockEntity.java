package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidNet;
import io.github.pirut.clamorworks.machine.BigBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** A tank's {@link PipeBlockEntity}, which also shows clients what is in it. */
public final class TankBlockEntity extends PipeBlockEntity {
    /** Steps between empty and full that clients hear of. */
    private static final int STEPS = 200;

    @Nullable
    private Fluid shownFluid;
    /** 0..{@link #STEPS}. */
    private int shown;

    // Client: eases to the level it was told
    private float eased = -1;
    private double easedAt;

    public TankBlockEntity(BlockPos pos, BlockState state) {
        super(LogisticsContent.TANK.get(), pos, state);
    }

    @Override
    int capacity() {
        return FluidNet.TANK;
    }

    /** From the grid, now and then. */
    void show(@Nullable Fluid fluid, double level) {
        int now = fluid == null ? 0 : Math.max(1, Mth.ceil(level * STEPS));
        if (now == shown && fluid == shownFluid || this.level == null) return;
        int signal = signal();
        shown = now;
        shownFluid = fluid;
        Sync.send(this);
        if (signal == signal()) return;
        // Comparators may stand against any side of it
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int r = TankBlock.RADIUS;
        for (int y = 0; y < TankBlock.HEIGHT; y++) {
            for (int i = -r; i <= r; i++) {
                for (int side = -r; side <= r; side += 2 * r) {
                    tell(at.setWithOffset(worldPosition, i, y, side));
                    if (Math.abs(i) != r) tell(at.setWithOffset(worldPosition, side, y, i));
                }
            }
        }
    }

    private void tell(BlockPos at) {
        if (BigBlock.resolve(level, at).equals(worldPosition)) level.updateNeighbourForOutputSignal(at, level.getBlockState(at).getBlock());
    }

    int signal() {
        return shown == 0 ? 0 : 1 + 14 * shown / STEPS;
    }

    @Nullable
    public Fluid shownFluid() {
        return shownFluid;
    }

    /** Client: how full to draw it, 0..1, moving smoothly. {@code time} is in ticks. */
    public float shownLevel(double time) {
        float to = shown / (float) STEPS;
        double passed = time - easedAt;
        easedAt = time;
        if (eased < 0 || passed < 0 || passed > 100) eased = to;
        else eased += (to - eased) * (float) (1 - Math.exp(-passed * 0.15));
        return eased;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putByte("shown", (byte) shown);
        if (shownFluid != null) tag.putString("shown_fluid", shownFluid.id());
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("shown")) {
            shown = tag.getByte("shown") & 255;
            shownFluid = Fluid.byId(tag.getString("shown_fluid"));
        } else {
            super.loadAdditional(tag, registries);
        }
    }
}
