package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Furnaces;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.EntityPorts;
import io.github.pirut.clamorworks.world.ItemPort;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.WorldlyContainerHolder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import org.jetbrains.annotations.Nullable;

/** Finds what an arm (or a machine's output) can put items into or take them from at a position. */
public final class Ports {
    /** Any side. See {@link #at(Level, BlockPos, Direction)}. */
    @Nullable
    public static ItemPort at(Level level, BlockPos pos) {
        return at(level, pos, null);
    }

    /**
     * Belts, machines and turrets (through any block of their footprint), and vanilla-style containers. Null if there is
     * nothing of the kind, or the chunk isn't loaded.
     *
     * @param side the face of that block which is being reached through; only sided containers care. Null = whatever works.
     */
    @Nullable
    public static ItemPort at(Level level, BlockPos pos, @Nullable Direction side) {
        if (!Chunks.there(level, pos)) return null;
        BlockPos at = BigBlock.resolve(level, pos);
        BlockState state = Chunks.state(level, at);
        if (state == null) return null;
        BlockEntity be = state.hasBlockEntity() ? Chunks.entity(level, at) : null;
        if (be instanceof ItemPort port) return port;
        if (be instanceof AbstractFurnaceBlockEntity furnace) return Furnaces.port(furnace);
        if (state.getBlock() instanceof WorldlyContainerHolder holder) {
            WorldlyContainer c = holder.getContainer(state, level, at);
            return c == null ? null : new ContainerPort(c, side);
        }
        // No block entity: perhaps a train car stands there
        if (!(be instanceof Container c)) return be == null ? EntityPorts.at(level, pos) : null;
        if (be instanceof ChestBlockEntity && state.getBlock() instanceof ChestBlock chest) {
            // Not before its other half is there
            if (state.getValue(ChestBlock.TYPE) != ChestType.SINGLE && !Chunks.there(level, at.relative(ChestBlock.getConnectedDirection(state)))) return null;
            c = ChestBlock.getContainer(chest, state, level, at, true);
            if (c == null) return null;
        }
        return new ContainerPort(c, side);
    }

    /** A chest, barrel, hopper or another mod's container, seen as an {@link ItemPort}. */
    private record ContainerPort(Container box, @Nullable Direction side) implements ItemPort {
        @Override
        public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
            if (max <= 0) return ItemStack.EMPTY;
            if (!(box instanceof WorldlyContainer sided)) return extractFrom(null, null, want, max, simulate);
            if (side != null) {
                ItemStack got = extractFrom(sided, side, want, max, simulate);
                if (!got.isEmpty()) return got;
            }
            // Furnaces give their results away underneath, which an arm standing beside one couldn't reach otherwise
            return side == Direction.DOWN ? ItemStack.EMPTY : extractFrom(sided, Direction.DOWN, want, max, simulate);
        }

        private ItemStack extractFrom(@Nullable WorldlyContainer sided, @Nullable Direction face, Predicate<ItemStack> want, int max, boolean simulate) {
            int[] slots = sided == null ? null : sided.getSlotsForFace(face);
            int n = slots == null ? box.getContainerSize() : slots.length;
            for (int i = 0; i < n; i++) {
                int slot = slots == null ? i : slots[i];
                ItemStack have = box.getItem(slot);
                if (have.isEmpty() || !want.test(have) || sided != null && !sided.canTakeItemThroughFace(slot, have, face)) continue;
                int count = Math.min(max, have.getCount());
                if (simulate) return have.copyWithCount(count);
                ItemStack got = box.removeItem(slot, count);
                box.setChanged();
                return got;
            }
            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
            if (stack.isEmpty()) return stack;
            if (!(box instanceof WorldlyContainer sided)) return insertInto(null, null, stack, simulate);
            // The side it is reached from if that takes this kind of item at all (fuel), the top if not (ore)
            return insertInto(sided, side != null && takes(sided, side, stack) ? side : Direction.UP, stack, simulate);
        }

        private static boolean takes(WorldlyContainer sided, Direction face, ItemStack stack) {
            for (int slot : sided.getSlotsForFace(face)) {
                if (sided.canPlaceItem(slot, stack) && sided.canPlaceItemThroughFace(slot, stack, face)) return true;
            }
            return false;
        }

        private ItemStack insertInto(@Nullable WorldlyContainer sided, @Nullable Direction face, ItemStack stack, boolean simulate) {
            int[] slots = sided == null ? null : sided.getSlotsForFace(face);
            int n = slots == null ? box.getContainerSize() : slots.length;
            int left = stack.getCount();
            boolean changed = false;
            // Top up started stacks before using empty slots
            for (int pass = 0; pass < 2 && left > 0; pass++) {
                for (int i = 0; i < n && left > 0; i++) {
                    int slot = slots == null ? i : slots[i];
                    ItemStack have = box.getItem(slot);
                    if (have.isEmpty() != (pass == 1)) continue;
                    if (!box.canPlaceItem(slot, stack) || sided != null && !sided.canPlaceItemThroughFace(slot, stack, face)) continue;
                    if (pass == 0 && !ItemStack.isSameItemSameComponents(have, stack)) continue;
                    int room = Math.min(box.getMaxStackSize(), stack.getMaxStackSize()) - have.getCount();
                    int count = Math.min(room, left);
                    if (count <= 0) continue;
                    left -= count;
                    if (simulate) continue;
                    if (pass == 0) have.grow(count);
                    else box.setItem(slot, stack.copyWithCount(count));
                    changed = true;
                }
            }
            if (changed) box.setChanged();
            return left == stack.getCount() ? stack : left == 0 ? ItemStack.EMPTY : stack.copyWithCount(left);
        }
    }

    private Ports() {}
}
