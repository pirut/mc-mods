package io.github.pirut.clamorworks.access;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.core.access.Cables;
import io.github.pirut.clamorworks.core.access.Exchange;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.logistics.FluidGrid;
import io.github.pirut.clamorworks.logistics.PipeBlockEntity;
import io.github.pirut.clamorworks.logistics.Ports;
import io.github.pirut.clamorworks.logistics.PostBlockEntity;
import io.github.pirut.clamorworks.logistics.TankBlockEntity;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.FillerBlock;
import io.github.pirut.clamorworks.rail.StationAccess;
import io.github.pirut.clamorworks.rail.StationPostBlock;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.FluidPort;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.PowerNode;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * What pipes and cables of other mods find at our blocks, the same on both loaders, which only put it in their own terms. Items go by the
 * rules of our arms ({@link ItemPort}), fluids by those of our pipes, power through poles and batteries.
 *
 * <p>Each of these looks the block up anew whenever it is used, so one that is kept for long is never out of date: trains come and go, and
 * machines are replaced. Only whether there is anything at all may be remembered by others: {@link Platform#accessChanged} tells them.
 */
public final class Access {
    /** Kinds of things that can be had at one place at once; more are only seen when some of these are gone. */
    public static final int KINDS = 9;
    private static final String POWER = "power";

    /** All our blocks that could have any of this. */
    public static Block[] blocks() {
        List<Block> out = new ArrayList<>();
        for (Reg<?> r : Reg.in(Registries.BLOCK)) if (r.get() instanceof Block b && !(b instanceof BaseRailBlock)) out.add(b);
        return out.toArray(new Block[0]);
    }

    @Nullable
    private static BlockEntity entity(Level level, BlockPos pos) {
        if (!Chunks.there(level, pos)) return null;
        BlockPos at = BigBlock.resolve(level, pos);
        if (!at.equals(pos) && level instanceof ServerLevel server && !Chunks.there(level, at)) LATE.computeIfAbsent(server, l -> new HashMap<>()).put(pos.immutable(), at);
        return Chunks.entity(level, at);
    }

    // ------------------------------------------------------------------ machines on the edge of the land that is there

    /** Parts of machines that were asked for while the land with the machine's middle wasn't there, and that middle. */
    private static final Map<ServerLevel, Map<BlockPos, BlockPos>> LATE = new HashMap<>();

    public static void init() {
        ServerEvents.onTick(server -> LATE.forEach(Access::late));
        ServerEvents.onStopped(server -> LATE.clear());
    }

    /** Whoever asked too early is told when there is something to be had. */
    private static void late(ServerLevel level, Map<BlockPos, BlockPos> parts) {
        List<BlockPos> come = new ArrayList<>();
        parts.entrySet().removeIf(e -> {
            boolean there = Chunks.there(level, e.getValue());
            if (there) come.add(e.getKey());
            return there || !Chunks.there(level, e.getKey());
        });
        // Not while going through them: they may ask again at once
        for (BlockPos p : come) Platform.get().accessChanged(level, p);
    }

    // ------------------------------------------------------------------ items

    /** Null if nothing could ever be had or put there. */
    @Nullable
    public static Items items(Level level, BlockPos pos, BlockState state, @Nullable Direction side) {
        if (state.getBlock() instanceof StationPostBlock) return new Items(level, pos.immutable(), side);
        BlockEntity be = state.hasBlockEntity() || state.getBlock() instanceof FillerBlock ? entity(level, pos) : null;
        // Drums change what is in a tank: that is for our arms, or the same oil could be promised as oil and in a drum
        return !(be instanceof TankBlockEntity) && (be instanceof ItemPort || be instanceof Container) ? new Items(level, pos.immutable(), side) : null;
    }

    public record Items(Level level, BlockPos pos, @Nullable Direction side) implements Exchange.Port<ItemStack> {
        @Nullable
        private ItemPort port() {
            if (level instanceof ServerLevel server && Chunks.there(level, pos) && level.getBlockState(pos).getBlock() instanceof StationPostBlock) return StationAccess.items(server, pos);
            return Ports.at(level, pos, side);
        }

        /** What holds the things: the same for all sides of one machine. Null if nothing does now. */
        @Nullable
        public Object holder() {
            if (level instanceof ServerLevel server && Chunks.there(level, pos) && level.getBlockState(pos).getBlock() instanceof StationPostBlock) return StationAccess.train(server, pos);
            return entity(level, pos);
        }

        /** Counts as coming from the side it is reached from: belts have a near lane and a far one. */
        @Override
        public int put(ItemStack kind, int n, boolean simulate) {
            ItemPort p = port();
            int most = Math.min(n, kind.getMaxStackSize());
            if (p == null || most <= 0) return 0;
            int x = side == null ? 0 : -side.getStepX(), z = side == null ? 0 : -side.getStepZ();
            return most - p.insert(kind.copyWithCount(most), x, z, simulate).getCount();
        }

        @Override
        public int take(ItemStack kind, int n, boolean simulate) {
            ItemPort p = port();
            return p == null || n <= 0 ? 0 : p.extract(s -> ItemStack.isSameItemSameComponents(s, kind), n, simulate).getCount();
        }

        /** One stack of each kind that could be taken now. */
        public List<ItemStack> offers() {
            return offers(KINDS);
        }

        /** The first {@code most} of them. */
        public List<ItemStack> offers(int most) {
            ItemPort p = port();
            if (p == null) return List.of();
            List<ItemStack> out = new ArrayList<>();
            while (out.size() < Math.min(most, KINDS)) {
                ItemStack next = p.extract(s -> {
                    for (ItemStack o : out) if (ItemStack.isSameItemSameComponents(s, o)) return false;
                    return true;
                }, 64, true);
                if (next.isEmpty()) break;
                out.add(next.copy());
            }
            return out;
        }
    }

    // ------------------------------------------------------------------ fluids

    @Nullable
    public static Fluids fluids(Level level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof StationPostBlock) return new Fluids(level, pos.immutable());
        BlockEntity be = state.hasBlockEntity() || state.getBlock() instanceof FillerBlock ? entity(level, pos) : null;
        return be instanceof PipeBlockEntity || be instanceof FluidPort p && !p.contents().isEmpty() ? new Fluids(level, pos.immutable()) : null;
    }

    public record Fluids(Level level, BlockPos pos) implements Exchange.Port<Fluid> {
        @Nullable
        private FluidPort port() {
            if (!(level instanceof ServerLevel server) || !Chunks.there(level, pos)) return null;
            if (level.getBlockState(pos).getBlock() instanceof StationPostBlock) return StationAccess.fluids(server, pos);
            BlockEntity be = entity(level, pos);
            return be instanceof FluidPort p ? p : be instanceof PipeBlockEntity ? new Piped(FluidGrid.of(server), be.getBlockPos()) : null;
        }

        /** What holds the fluid: a machine, a train, or a whole network of pipes, whichever of them is asked. */
        @Nullable
        public Object holder() {
            if (!(level instanceof ServerLevel server) || !Chunks.there(level, pos)) return null;
            if (level.getBlockState(pos).getBlock() instanceof StationPostBlock) return StationAccess.train(server, pos);
            BlockEntity be = entity(level, pos);
            return be instanceof PipeBlockEntity ? FluidGrid.of(server).network(be.getBlockPos()) : be;
        }

        public List<FluidPort.Content> contents() {
            FluidPort p = port();
            return p == null ? List.of() : p.contents();
        }

        @Override
        public int put(Fluid f, int n, boolean simulate) {
            FluidPort p = port();
            return p == null || n <= 0 ? 0 : p.fill(f, n, simulate);
        }

        @Override
        public int take(Fluid f, int n, boolean simulate) {
            FluidPort p = port();
            return p == null || n <= 0 ? 0 : p.drain(f, n, simulate);
        }
    }

    /** A pipe or a tank. */
    private record Piped(FluidGrid grid, BlockPos pos) implements FluidPort {
        @Override
        public List<Content> contents() {
            FluidGrid.Held h = grid.held(pos);
            return h == null ? List.of() : List.of(new Content(h.fluid(), h.amount(), h.capacity()));
        }

        @Override
        public int fill(Fluid f, int n, boolean simulate) {
            int can = Math.min(n, grid.room(pos, f));
            return simulate || can <= 0 ? Math.max(0, can) : grid.push(pos, f, can);
        }

        @Override
        public int drain(Fluid f, int n, boolean simulate) {
            FluidGrid.Held h = grid.held(pos);
            int can = h == null || h.fluid() != f ? 0 : Math.min(n, h.amount());
            return simulate || can <= 0 ? Math.max(0, can) : grid.pull(pos, f, can);
        }
    }

    // ------------------------------------------------------------------ power

    /** At a pole, or at what stores power. Machines get theirs from poles. */
    @Nullable
    public static Power power(Level level, BlockPos pos, BlockState state) {
        BlockEntity be = state.hasBlockEntity() || state.getBlock() instanceof FillerBlock ? entity(level, pos) : null;
        return be instanceof PostBlockEntity || be instanceof PowerNode n && n.capacity() > 0 ? new Power(level, pos.immutable()) : null;
    }

    /** Amounts are the energy of other mods' cables. */
    public record Power(Level level, BlockPos pos) implements Exchange.Port<String> {
        @Nullable
        public Object holder() {
            return entity(level, pos);
        }

        public int put(int n, boolean simulate) {
            return Exchange.put(this, POWER, n, simulate);
        }

        public int take(int n, boolean simulate) {
            return Exchange.take(this, POWER, n, simulate);
        }

        public static String kind() {
            return POWER;
        }

        @Override
        public int put(String kind, int n, boolean simulate) {
            Object be = level.isClientSide ? null : holder();
            if (be instanceof PostBlockEntity post) return post.plug().put(kind, n, simulate);
            if (!(be instanceof PowerNode node)) return 0;
            int can = Math.min(n, Cables.theirs(node.capacity() - node.stored()));
            if (!simulate && can > 0) node.addStored(Cables.ours(can));
            return Math.max(0, can);
        }

        @Override
        public int take(String kind, int n, boolean simulate) {
            Object be = level.isClientSide ? null : holder();
            if (be instanceof PostBlockEntity post) return post.plug().take(kind, n, simulate);
            if (!(be instanceof PowerNode node)) return 0;
            int can = Math.min(n, Cables.theirs(node.stored()));
            if (!simulate && can > 0) node.addStored(-Cables.ours(can));
            return Math.max(0, can);
        }

        public int stored() {
            Object be = holder();
            return be instanceof PostBlockEntity post ? post.plug().waiting() : be instanceof PowerNode node ? Cables.theirs(node.stored()) : 0;
        }

        public int capacity() {
            Object be = holder();
            return be instanceof PostBlockEntity post ? post.plug().room() : be instanceof PowerNode node ? Cables.theirs(node.capacity()) : 0;
        }
    }

    /** A machine has broken its word to a pipe. It never should: this is for the log, so that somebody hears of it. */
    public static void broken(Level level, @Nullable BlockPos pos, Object kind, int missing) {
        Clamorworks.LOG.error("{} of {} given to a pipe at {} in {} that were not there", missing, kind, pos, level.dimension().location());
    }

    private Access() {}
}
