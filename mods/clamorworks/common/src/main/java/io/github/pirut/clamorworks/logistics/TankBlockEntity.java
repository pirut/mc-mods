package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidNet;
import io.github.pirut.clamorworks.heat.Drums;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.Packs;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** A tank's {@link PipeBlockEntity}, which also shows clients what is in it. */
public final class TankBlockEntity extends PipeBlockEntity implements ItemPort, Packs {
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

    // ------------------------------------------------------------------ drums

    /** Drums that were filled or emptied for an arm and wait to be taken. */
    private ItemStack drums = ItemStack.EMPTY;

    @Override
    public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
        if (drums.isEmpty() || max <= 0 || !want.test(drums)) return ItemStack.EMPTY;
        int n = Math.min(max, drums.getCount());
        if (simulate) return drums.copyWithCount(n);
        ItemStack out = drums.split(n);
        setChanged();
        return out;
    }

    /** One at a time: an arm brings the next on its next swing. */
    @Override
    public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
        if (stack.isEmpty() || !(level instanceof ServerLevel server)) return stack;
        ItemStack now = Drums.add(server, worldPosition, stack, drums, simulate);
        if (now == null) return stack;
        if (!simulate) {
            drums = now;
            setChanged();
        }
        return stack.getCount() == 1 ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - 1);
    }

    @Override
    public void pack(ItemStack item) {
        packInto(item);
    }

    void dropDrums() {
        if (level != null && !drums.isEmpty()) Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(), drums);
        drums = ItemStack.EMPTY;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!drums.isEmpty()) tag.put("drums", drums.save(registries));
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
            drums = ItemStack.parseOptional(registries, tag.getCompound("drums"));
        }
    }
}
