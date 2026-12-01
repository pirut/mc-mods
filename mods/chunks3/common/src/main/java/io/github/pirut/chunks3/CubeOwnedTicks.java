package io.github.pirut.chunks3;

import io.github.pirut.chunks3.gen.CubeExtras;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongPredicate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.ticks.SavedTick;

/**
 * Cube-owned, neighbor-gated scheduler and executor for generation-captured structure block and
 * fluid ticks: owns per-cube mutable queues (decrementing remaining delay only while the cube +
 * all in-range 6 face neighbors are resident and its carrier chunk ticks) and executes due ticks
 * across all ready cubes in stable ascending {@link net.minecraft.world.ticks.TickPriority} order
 * with O(1) node unlinking and strict queue/node reference identity so structure fluids and
 * redstone never run against {@link CubeWorld#UNLOADED}, replacement queues are never consumed
 * by stale pass entries, and remaining delays survive unload/reload. Tracks residency changes so
 * edge-of-volume cubes with missing neighbors are not re-scanned every tick.
 */
final class CubeOwnedTicks {
    record PendingTicks(List<CubeCodec.PendingTick<Block>> blocks, List<CubeCodec.PendingTick<Fluid>> fluids) {
        static final PendingTicks EMPTY = new PendingTicks(List.of(), List.of());

        PendingTicks {
            blocks = List.copyOf(blocks);
            fluids = List.copyOf(fluids);
        }

        static PendingTicks take(CubeExtras source) {
            var ticks = new PendingTicks(source.blockTicks().stream().map(PendingTicks::pending).toList(),
                    source.fluidTicks().stream().map(PendingTicks::pending).toList());
            source.blockTicks().clear();
            source.fluidTicks().clear();
            return ticks;
        }

        private static <T> CubeCodec.PendingTick<T> pending(SavedTick<T> tick) {
            return new CubeCodec.PendingTick<>(tick.pos(), tick.type(), tick.delay(), tick.priority());
        }

        void copyTo(CubeExtras target) {
            for (var tick : blocks) target.blockTicks().add(tick.saved());
            for (var tick : fluids) target.fluidTicks().add(tick.saved());
        }

        boolean isEmpty() { return blocks.isEmpty() && fluids.isEmpty(); }
    }

    private static final class TickNode<T> {
        CubeCodec.PendingTick<T> tick;
        TickNode<T> prev;
        TickNode<T> next;
        boolean active = true;

        TickNode(CubeCodec.PendingTick<T> tick) {
            this.tick = tick;
        }
    }

    private static final class TickList<T> {
        private TickNode<T> head;
        private TickNode<T> tail;
        private int size;

        TickList(List<CubeCodec.PendingTick<T>> ticks) {
            for (int i = 0; i < ticks.size(); i++) {
                append(ticks.get(i));
            }
        }

        private void append(CubeCodec.PendingTick<T> tick) {
            TickNode<T> node = new TickNode<>(tick);
            if (tail == null) {
                head = tail = node;
            } else {
                node.prev = tail;
                tail.next = node;
                tail = node;
            }
            size++;
        }

        boolean isEmpty() { return size == 0; }

        void unlink(TickNode<T> node) {
            if (!node.active) return;
            node.active = false;
            if (node.prev != null) node.prev.next = node.next;
            else head = node.next;
            if (node.next != null) node.next.prev = node.prev;
            else tail = node.prev;
            node.prev = null;
            node.next = null;
            size--;
        }

        List<CubeCodec.PendingTick<T>> snapshot() {
            if (size == 0) return List.of();
            List<CubeCodec.PendingTick<T>> out = new ArrayList<>(size);
            for (TickNode<T> node = head; node != null; node = node.next) {
                out.add(node.tick);
            }
            return out;
        }
    }

    private static final class CubeQueue {
        final TickList<Block> blocks;
        final TickList<Fluid> fluids;
        @Nullable private PendingTicks cachedSnapshot;

        CubeQueue(PendingTicks ticks) {
            this.blocks = new TickList<>(ticks.blocks());
            this.fluids = new TickList<>(ticks.fluids());
            this.cachedSnapshot = ticks;
        }

        boolean isEmpty() { return blocks.isEmpty() && fluids.isEmpty(); }

        void invalidateSnapshot() { cachedSnapshot = null; }

        PendingTicks snapshot() {
            PendingTicks snap = cachedSnapshot;
            if (snap == null) {
                snap = isEmpty()
                        ? PendingTicks.EMPTY
                        : new PendingTicks(blocks.snapshot(), fluids.snapshot());
                cachedSnapshot = snap;
            }
            return snap;
        }
    }

    private record DueTick<T>(long cubeKey, CubeQueue ownerQueue, TickNode<T> node) {}

    private final Long2ObjectOpenHashMap<CubeQueue> queues = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet readyNeighbors = new LongOpenHashSet();
    private long residencyVersion;
    private long scannedVersion = -1L;
    private int lastScannedCount;

    boolean isEmpty() { return queues.isEmpty(); }

    boolean containsKey(long key) { return queues.containsKey(key); }

    @Nullable PendingTicks get(long key) {
        CubeQueue queue = queues.get(key);
        return queue == null ? null : queue.snapshot();
    }

    static net.minecraft.nbt.CompoundTag owedTag(@Nullable CubeExtras owed, @Nullable PendingTicks pending) {
        if (pending == null) return owed == null || owed.isEmpty() ? null : owed.save();
        CubeExtras snapshot = new CubeExtras();
        pending.copyTo(snapshot);
        if (owed != null) snapshot.postProcess().addAll(owed.postProcess());
        return snapshot.save();
    }

    void adopt(Cube cube, CubeExtras extras, boolean fromDisk) {
        if (cube.tickOwnership != CubicDimension.TickOwnership.CUBE || cube.readOnly || !SavedCubeTicks.hasTicks(extras)) return;
        put(cube.key, PendingTicks.take(extras));
        if (!fromDisk) cube.markUnsaved();
    }

    void put(long key, @Nullable PendingTicks ticks) {
        if (ticks == null || ticks.isEmpty()) {
            remove(key);
            return;
        }
        queues.put(key, new CubeQueue(ticks));
        readyNeighbors.add(key);
        residencyVersion++;
    }

    void remove(long key) {
        queues.remove(key);
        readyNeighbors.remove(key);
    }

    void noteResidencyChange() { residencyVersion++; }

    int lastScannedCount() { return lastScannedCount; }

    static boolean neighborsLoaded(int cx, int cy, int cz, LongPredicate cubeLoaded) {
        if (!cubeLoaded.test(CubeKey.pack(cx - 1, cy, cz)) || !cubeLoaded.test(CubeKey.pack(cx + 1, cy, cz))) return false;
        if (!cubeLoaded.test(CubeKey.pack(cx, cy, cz - 1)) || !cubeLoaded.test(CubeKey.pack(cx, cy, cz + 1))) return false;
        if (CubeWorld.inRange((cy - 1) << 4) && !cubeLoaded.test(CubeKey.pack(cx, cy - 1, cz))) return false;
        if (CubeWorld.inRange((cy + 1) << 4) && !cubeLoaded.test(CubeKey.pack(cx, cy + 1, cz))) return false;
        return true;
    }

    /** Production {@code onChanged} callback: marks the resident cube unsaved without setting {@code edited}. */
    static void markCubeUnsaved(long key, java.util.function.LongFunction<Cube> cubeLookup) {
        Cube cube = cubeLookup.apply(key);
        if (cube != null) cube.markUnsaved();
    }

    /** Production per-tick guard for due block ticks: verifies owning cube + 6 neighbors and matching live block state. */
    static boolean runIfLiveBlockTick(
            CubeCodec.PendingTick<Block> tick,
            java.util.function.LongFunction<Cube> cubeLookup,
            LongPredicate cubeLoaded,
            java.util.function.BiConsumer<BlockState, BlockPos> runner) {
        Cube cube = cubeLookup.apply(CubeKey.ofBlock(tick.pos()));
        if (cube == null || !neighborsLoaded(cube.x, cube.y, cube.z, cubeLoaded)) return false;
        BlockState state = cube.get(tick.x(), tick.y(), tick.z());
        if (!state.is(tick.type())) return false;
        runner.accept(state, tick.pos());
        return true;
    }

    /** Production per-tick guard for due fluid ticks: verifies owning cube + 6 neighbors and matching live fluid state. */
    static boolean runIfLiveFluidTick(
            CubeCodec.PendingTick<Fluid> tick,
            java.util.function.LongFunction<Cube> cubeLookup,
            LongPredicate cubeLoaded,
            java.util.function.BiConsumer<FluidState, BlockPos> runner) {
        Cube cube = cubeLookup.apply(CubeKey.ofBlock(tick.pos()));
        if (cube == null || !neighborsLoaded(cube.x, cube.y, cube.z, cubeLoaded)) return false;
        FluidState fluid = cube.get(tick.x(), tick.y(), tick.z()).getFluidState();
        if (!fluid.is(tick.type())) return false;
        runner.accept(fluid, tick.pos());
        return true;
    }

    int tick(
            LongPredicate cubeLoaded,
            BiPredicate<Integer, Integer> chunkTicking,
            Consumer<CubeCodec.PendingTick<Block>> executeBlock,
            Consumer<CubeCodec.PendingTick<Fluid>> executeFluid,
            LongConsumer onChanged) {
        if (queues.isEmpty()) {
            readyNeighbors.clear();
            scannedVersion = residencyVersion;
            lastScannedCount = 0;
            return 0;
        }
        boolean rescanAll = scannedVersion != residencyVersion;
        long[] candidates;
        if (rescanAll) {
            candidates = queues.keySet().toLongArray();
            readyNeighbors.clear();
            scannedVersion = residencyVersion;
        } else {
            if (readyNeighbors.isEmpty()) {
                lastScannedCount = 0;
                return 0;
            }
            candidates = readyNeighbors.toLongArray();
        }
        if (candidates.length > 1) java.util.Arrays.sort(candidates);
        lastScannedCount = candidates.length;

        List<DueTick<Block>> dueBlocks = null;
        List<DueTick<Fluid>> dueFluids = null;
        for (long key : candidates) {
            CubeQueue queue = queues.get(key);
            if (queue == null || queue.isEmpty()) {
                queues.remove(key);
                readyNeighbors.remove(key);
                continue;
            }
            if (!cubeLoaded.test(key)) {
                queues.remove(key);
                readyNeighbors.remove(key);
                continue;
            }
            int cx = CubeKey.x(key), cy = CubeKey.y(key), cz = CubeKey.z(key);
            if (!neighborsLoaded(cx, cy, cz, cubeLoaded)) {
                readyNeighbors.remove(key);
                continue;
            }
            readyNeighbors.add(key);
            if (!chunkTicking.test(cx, cz)) continue;

            boolean decremented = false;
            for (TickNode<Block> node = queue.blocks.head; node != null; node = node.next) {
                CubeCodec.PendingTick<Block> tick = node.tick;
                if (tick.delay() <= 0) {
                    if (dueBlocks == null) dueBlocks = new ArrayList<>();
                    dueBlocks.add(new DueTick<>(key, queue, node));
                } else {
                    node.tick = new CubeCodec.PendingTick<>(tick.pos(), tick.type(), tick.delay() - 1, tick.priority());
                    decremented = true;
                }
            }
            for (TickNode<Fluid> node = queue.fluids.head; node != null; node = node.next) {
                CubeCodec.PendingTick<Fluid> tick = node.tick;
                if (tick.delay() <= 0) {
                    if (dueFluids == null) dueFluids = new ArrayList<>();
                    dueFluids.add(new DueTick<>(key, queue, node));
                } else {
                    node.tick = new CubeCodec.PendingTick<>(tick.pos(), tick.type(), tick.delay() - 1, tick.priority());
                    decremented = true;
                }
            }
            if (decremented) {
                queue.invalidateSnapshot();
                onChanged.accept(key);
            }
        }

        int executed = 0;
        if (dueBlocks != null) {
            if (dueBlocks.size() > 1) dueBlocks.sort(Comparator.comparingInt(d -> d.node().tick.priority().getValue()));
            for (DueTick<Block> due : dueBlocks) {
                long key = due.cubeKey();
                if (queues.get(key) != due.ownerQueue() || !due.node().active) continue;
                if (!cubeLoaded.test(key) || !neighborsLoaded(CubeKey.x(key), CubeKey.y(key), CubeKey.z(key), cubeLoaded)) {
                    readyNeighbors.remove(key);
                    continue;
                }
                consumeDueBlockTick(key, due.ownerQueue(), due.node());
                onChanged.accept(key);
                executeBlock.accept(due.node().tick);
                executed++;
            }
        }
        if (dueFluids != null) {
            if (dueFluids.size() > 1) dueFluids.sort(Comparator.comparingInt(d -> d.node().tick.priority().getValue()));
            for (DueTick<Fluid> due : dueFluids) {
                long key = due.cubeKey();
                if (queues.get(key) != due.ownerQueue() || !due.node().active) continue;
                if (!cubeLoaded.test(key) || !neighborsLoaded(CubeKey.x(key), CubeKey.y(key), CubeKey.z(key), cubeLoaded)) {
                    readyNeighbors.remove(key);
                    continue;
                }
                consumeDueFluidTick(key, due.ownerQueue(), due.node());
                onChanged.accept(key);
                executeFluid.accept(due.node().tick);
                executed++;
            }
        }
        return executed;
    }

    private void consumeDueBlockTick(long key, CubeQueue ownerQueue, TickNode<Block> node) {
        ownerQueue.blocks.unlink(node);
        if (ownerQueue.isEmpty()) {
            queues.remove(key);
            readyNeighbors.remove(key);
        } else {
            ownerQueue.invalidateSnapshot();
        }
    }

    private void consumeDueFluidTick(long key, CubeQueue ownerQueue, TickNode<Fluid> node) {
        ownerQueue.fluids.unlink(node);
        if (ownerQueue.isEmpty()) {
            queues.remove(key);
            readyNeighbors.remove(key);
        } else {
            ownerQueue.invalidateSnapshot();
        }
    }
}
