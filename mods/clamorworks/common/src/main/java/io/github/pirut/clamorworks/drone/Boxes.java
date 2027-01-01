package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.logistics.Ports;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.FillerBlock;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.ItemPort;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** What drones see of a chest, barrel, furnace, machine or any other block that holds items. */
final class Boxes {
    /** More than fits anywhere: asked for to learn how much room there is. */
    private static final int LOTS = 4096;

    /** The container of a block (of both halves of a double chest, of the machine a filler belongs to), or null. On either side. */
    @Nullable
    static Container at(Level level, BlockPos pos) {
        BlockPos at = BigBlock.resolve(level, pos);
        BlockState state = level.getBlockState(at);
        BlockEntity be = state.hasBlockEntity() ? level.getBlockEntity(at) : null;
        if (be instanceof TowerBlockEntity || !(be instanceof Container c) || c.getContainerSize() == 0) return null;
        if (be instanceof ChestBlockEntity && state.getBlock() instanceof ChestBlock chest) return ChestBlock.getContainer(chest, state, level, at, true);
        return c;
    }

    /**
     * Whether a block is in land that is there now, together with what belongs to it: the other half of a chest, or the machine a filler is
     * part of. Ask before any of the others here: they would load what is missing.
     */
    static boolean there(Level level, BlockPos pos) {
        BlockState state = Chunks.state(level, pos);
        if (state == null) return false;
        if (state.getBlock() instanceof FillerBlock) return Chunks.there(level, FillerBlock.controllerPos(state, pos));
        BlockPos other = otherHalf(level, pos);
        return other == null || Chunks.there(level, other);
    }

    /** The other half of a double chest; null for anything else, and where the land isn't there now. */
    @Nullable
    static BlockPos otherHalf(Level level, BlockPos pos) {
        BlockState state = Chunks.state(level, pos);
        if (state == null || !(state.getBlock() instanceof ChestBlock)) return null;
        return state.getValue(ChestBlock.TYPE) == net.minecraft.world.level.block.state.properties.ChestType.SINGLE ? null
                : pos.relative(ChestBlock.getConnectedDirection(state));
    }

    /**
     * Counts what is in it.
     *
     * @param gives only what may be taken out; otherwise only what it was given (a furnace's ore and fuel, not its ingots)
     * @return how many slots are empty
     */
    static int count(Container c, boolean gives, Map<ItemKey, Integer> out) {
        WorldlyContainer sided = c instanceof WorldlyContainer w ? w : null;
        int free = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (s.isEmpty()) {
                free++;
                continue;
            }
            if (sided != null) {
                boolean takes = sided.canTakeItemThroughFace(i, s, Direction.DOWN);
                if (gives ? !takes : takes && !sided.canPlaceItemThroughFace(i, s, Direction.UP)) continue;
            }
            out.merge(ItemKey.of(s), s.getCount(), Integer::sum);
        }
        return free;
    }

    static int take(Level level, BlockPos pos, ItemKey item, int n) {
        ItemPort port = Ports.at(level, pos);
        int got = 0;
        // A port gives from one slot at a time
        while (port != null && got < n) {
            ItemStack s = port.extract(item::matches, n - got, false);
            if (s.isEmpty()) break;
            got += s.getCount();
        }
        return got;
    }

    static int put(Level level, BlockPos pos, ItemKey item, int n) {
        ItemPort port = Ports.at(level, pos);
        int in = 0;
        while (port != null && in < n) {
            // Machines take a little at a time
            int left = port.insert(item.stack(n - in), 0, 0, false).getCount();
            if (left >= n - in) break;
            in = n - left;
        }
        return in;
    }

    static int room(Level level, BlockPos pos, ItemKey item) {
        ItemPort port = Ports.at(level, pos);
        return port == null ? 0 : LOTS - port.insert(item.stack(LOTS), 0, 0, true).getCount();
    }

    private Boxes() {}
}
