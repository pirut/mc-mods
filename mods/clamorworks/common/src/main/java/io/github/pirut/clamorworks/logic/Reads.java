package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.core.logic.In;
import io.github.pirut.clamorworks.core.logic.Sense;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.core.logic.Signals;
import io.github.pirut.clamorworks.logistics.BeltBlockEntity;
import io.github.pirut.clamorworks.logistics.FluidGrid;
import io.github.pirut.clamorworks.logistics.PipeBlockEntity;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.GeodeBlock;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.SignalPort;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.CauldronBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** What a sensor can tell about the block in front of it. */
final class Reads {
    /** Ticks between two looks at most things, at belts, and at belts whose items are counted one by one. */
    private static final int EVERY = 5, BELT = 2, PASSING = 1;

    /** Fills the pad with what the sensor has to say. Returns the ticks until the next look, or -1 if the land it would have to look at isn't there. */
    static int sense(ServerLevel level, BlockPos at, Direction face, SignalWorld.Knot k, In.Pad pad) {
        pad.clear();
        if (!Chunks.there(level, at)) return -1;
        at = BigBlock.resolve(level, at);
        // The other half of a double chest, and what gives redstone through a block, may lie beyond a chunk's edge
        if (!Chunks.there(level, at, SignalWorld.NEAR)) return -1;
        BlockState state = level.getBlockState(at);
        BlockEntity be = state.hasBlockEntity() ? level.getBlockEntity(at) : null;
        int wait = switch (k.sense.mode()) {
            case ALL -> all(level, at, state, be, pad);
            case FULL -> {
                pad.add(Sig.FULL, full(level, at, state, be));
                yield EVERY;
            }
            case REDSTONE -> {
                pad.add(Sig.REDSTONE, redstone(level, at, state, face));
                yield 1;
            }
            case PASSING -> passing(be, k, pad);
        };
        if (k.sense.as() != null) {
            Signals s = pad.done();
            long sum = 0;
            for (int i = 0; i < s.size(); i++) sum += s.count(i);
            pad.add(k.sense.as(), sum);
        }
        return wait;
    }

    private static int all(ServerLevel level, BlockPos at, BlockState state, BlockEntity be, In.Pad pad) {
        SignalPort port = be instanceof SignalPort p ? p : state.getBlock() instanceof SignalPort.Holder h ? h.signalPort(level, at, state) : null;
        if (port != null) {
            port.writeSignals(pad::add);
            return Math.max(1, port.signalsEvery());
        }
        Container box = box(level, at, state, be);
        if (box != null) {
            items(box, pad);
            return EVERY;
        }
        if (be instanceof PipeBlockEntity) {
            FluidGrid.Held h = FluidGrid.of(level).held(at);
            if (h != null && h.fluid() != null) pad.add(Sig.fluid(h.fluid().name()), h.amount());
            return EVERY;
        }
        if (state.getBlock() instanceof GeodeBlock) {
            pad.add(Sig.NOISE, Math.round(Din.at(level, at)));
            return EVERY;
        }
        if (state.getBlock() instanceof LayeredCauldronBlock) {
            pad.add(Sig.fluid("water"), state.getValue(LayeredCauldronBlock.LEVEL));
            return EVERY;
        }
        if (state.getBlock() instanceof DaylightDetectorBlock) {
            pad.add(Sig.DAYTIME, level.getDayTime() % 24000);
            pad.add(Sig.REDSTONE, state.getValue(DaylightDetectorBlock.POWER));
            return EVERY;
        }
        // A minecart with a chest that stands there; else the redstone of whatever it is
        for (Entity e : level.getEntities((Entity) null, new AABB(at), e -> e instanceof ContainerEntity)) {
            items((Container) e, pad);
            return EVERY;
        }
        pad.add(Sig.REDSTONE, redstone(level, at, state, null));
        return BELT;
    }

    private static Container box(ServerLevel level, BlockPos at, BlockState state, BlockEntity be) {
        if (be instanceof ChestBlockEntity && state.getBlock() instanceof ChestBlock chest) return ChestBlock.getContainer(chest, state, level, at, true);
        return be instanceof Container c ? c : null;
    }

    static void items(Container box, In.Pad pad) {
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack s = box.getItem(i);
            if (!s.isEmpty()) pad.add(ModItems.id(s), s.getCount());
        }
    }

    /** What lies on a belt. */
    static void items(BeltGraph.Cell<ItemStack> cell, SignalPort.Out out) {
        for (int lane = 0; lane < 2; lane++) {
            for (int i = 0; i < cell.count(lane); i++) if (cell.pos(lane, i) < BeltGraph.UNIT) out.item(cell.item(lane, i));
        }
    }

    /** 0..100 */
    private static long full(ServerLevel level, BlockPos at, BlockState state, BlockEntity be) {
        Container box = box(level, at, state, be);
        if (box != null && box.getContainerSize() > 0) {
            double sum = 0;
            int n = box.getContainerSize();
            for (int i = 0; i < n; i++) {
                ItemStack s = box.getItem(i);
                if (!s.isEmpty()) sum += s.getCount() / (double) Math.max(1, Math.min(box.getMaxStackSize(), s.getMaxStackSize()));
            }
            return Math.round(100 * sum / n);
        }
        if (be instanceof BeltBlockEntity belt && belt.cell() != null) {
            return Math.round(100.0 * (belt.cell().count(0) + belt.cell().count(1)) * BeltGraph.SPACING / (2 * belt.cell().length()));
        }
        if (be instanceof PipeBlockEntity) {
            FluidGrid.Held h = FluidGrid.of(level).held(at);
            return h == null ? 0 : 100L * h.amount() / Math.max(1, h.capacity());
        }
        PowerGrid.Stats s = PowerGrid.statsAt(level, at);
        if (s.connected() && s.capacity() > 0) return Math.round(100 * s.stored() / s.capacity());
        if (state.getBlock() instanceof CauldronBlock) return 0;
        return state.hasAnalogOutputSignal() ? Math.round(state.getAnalogOutputSignal(level, at) * 100 / 15.0) : 0;
    }

    /** @param face the side of the block the sensor is on; null for any */
    private static int redstone(ServerLevel level, BlockPos at, BlockState state, Direction face) {
        if (state.getBlock() instanceof RedStoneWireBlock) return state.getValue(RedStoneWireBlock.POWER);
        int s = state.hasAnalogOutputSignal() ? state.getAnalogOutputSignal(level, at) : 0;
        // A block gives redstone to the one on its side d when it is asked for the opposite of d
        if (face != null) return Math.max(s, level.getSignal(at, face.getOpposite()));
        for (Direction d : Direction.values()) s = Math.max(s, level.getSignal(at, d));
        return s;
    }

    private static int passing(BlockEntity be, SignalWorld.Knot k, In.Pad pad) {
        if (!(be instanceof BeltBlockEntity belt) || belt.cell() == null) return EVERY;
        BeltGraph.Cell<ItemStack> cell = belt.cell();
        int a = cell.count(0), n = a + cell.count(1);
        Object[] now = new Object[n], before = k.passed;
        // What lies there at the first look didn't come by
        boolean first = before == null;
        for (int i = 0; i < n; i++) {
            ItemStack s = i < a ? cell.item(0, i) : cell.item(1, i - a);
            now[i] = s;
            boolean known = first;
            if (!first) for (Object o : before) known |= o == s;
            if (!known) pad.add(ModItems.id(s), s.getCount());
        }
        k.passed = now;
        return PASSING;
    }

    private Reads() {}
}
