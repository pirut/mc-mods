package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.core.heat.HeatNet;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Spot;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * The heat in one level: a {@link HeatNet} whose nodes are heat pipes, reactors and exchangers, joined where they touch. Nodes come and
 * go with their block entities; who touches whom is looked up at the next tick, when everything that is being loaded is there. Server thread only.
 */
public final class HeatGrid {
    private static final Map<ServerLevel, HeatGrid> GRIDS = new IdentityHashMap<>();
    /** Ticks between two looks at how hot each pipe is. */
    private static final int LOOK_EVERY = 20;

    private final ServerLevel level;
    private final HeatNet<BlockPos> net = new HeatNet<>();
    private final Long2ObjectOpenHashMap<HeatNet.Node<BlockPos>> nodes = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<HeatPipeBlockEntity> pipes = new Long2ObjectOpenHashMap<>();
    private LongOpenHashSet stale = new LongOpenHashSet();
    /** Pipes with an open side towards a chunk that wasn't there. */
    private final LongOpenHashSet unsure = new LongOpenHashSet();
    private long ticks;
    /** What has to wait until no block entity is ticking. */
    private List<Runnable> later = new ArrayList<>();

    private HeatGrid(ServerLevel level) {
        this.level = level;
    }

    public static HeatGrid of(ServerLevel level) {
        return GRIDS.computeIfAbsent(level, HeatGrid::new);
    }

    // ------------------------------------------------------------------ nodes

    /** A machine with heat in it: {@code pos} is its controller. */
    public HeatNet.Node<BlockPos> add(BlockPos pos, double mass, double temp) {
        long key = Spot.key(pos);
        HeatNet.Node<BlockPos> old = nodes.get(key);
        if (old != null) net.remove(old);
        HeatNet.Node<BlockPos> n = net.add(pos.immutable(), mass, temp);
        nodes.put(key, n);
        stale.add(key);
        return n;
    }

    HeatNet.Node<BlockPos> add(HeatPipeBlockEntity pipe, double mass, double temp) {
        pipes.put(Spot.key(pipe.getBlockPos()), pipe);
        return add(pipe.getBlockPos(), mass, temp);
    }

    public void remove(HeatNet.Node<BlockPos> n) {
        long key = Spot.key(n.tag);
        net.remove(n);
        if (!nodes.remove(key, n)) return;
        pipes.remove(key);
        stale.remove(key);
        unsure.remove(key);
    }

    /** A side of this pipe opened or closed. */
    void touch(BlockPos pos) {
        if (nodes.containsKey(Spot.key(pos))) stale.add(Spot.key(pos));
    }

    /** Runs something between two ticks of the block entities: a blast that breaks some of them, and the one that asks for it. */
    public void later(Runnable r) {
        later.add(r);
    }

    public void heat(HeatNet.Node<BlockPos> n, double units) {
        net.heat(n, units);
    }

    /** Degrees of the pipe or machine at a position (any block of it); NaN if there is no heat here. */
    public double temp(BlockPos pos) {
        HeatNet.Node<BlockPos> n = Chunks.there(level, pos) ? nodes.get(Spot.key(BigBlock.resolve(level, pos))) : null;
        return n == null ? Double.NaN : n.temp();
    }

    // ------------------------------------------------------------------ who touches whom

    private void settle() {
        if (stale.isEmpty()) return;
        LongOpenHashSet todo = stale;
        stale = new LongOpenHashSet();
        for (long key : todo) {
            HeatNet.Node<BlockPos> n = nodes.get(key);
            if (n == null) continue;
            net.unlink(n);
            if (pipes.containsKey(key)) linkPipe(n, key);
            else linkMachine(n);
        }
    }

    private void linkPipe(HeatNet.Node<BlockPos> n, long key) {
        unsure.remove(key);
        BlockState state = pipes.get(key).getBlockState();
        if (!(state.getBlock() instanceof HeatPipeBlock)) return;
        for (Direction d : Direction.values()) {
            if (!state.getValue(HeatPipeBlock.SIDES.get(d))) continue;
            BlockPos at = n.tag.relative(d);
            if (!Chunks.there(level, at)) {
                unsure.add(key);
                continue;
            }
            join(n, at, d);
        }
    }

    private void linkMachine(HeatNet.Node<BlockPos> n) {
        BlockState state = Chunks.state(level, n.tag);
        if (state == null || !(state.getBlock() instanceof BigBlock big)) return;
        int r = big.footRadius(), h = big.footHeight();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                join(n, at.setWithOffset(n.tag, x, -1, z), Direction.DOWN);
                join(n, at.setWithOffset(n.tag, x, h, z), Direction.UP);
            }
        }
        for (int y = 0; y < h; y++) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                Direction along = d.getClockWise();
                for (int i = -r; i <= r; i++) {
                    join(n, at.setWithOffset(n.tag, d.getStepX() * (r + 1) + along.getStepX() * i, y, d.getStepZ() * (r + 1) + along.getStepZ() * i), d);
                }
            }
        }
    }

    /** Joins a node to what is at a position next to it, on its side {@code d}, if that is open towards it. What isn't there yet joins when it comes. */
    private void join(HeatNet.Node<BlockPos> n, BlockPos at, Direction d) {
        if (!Chunks.there(level, at)) return;
        long key = Spot.key(BigBlock.resolve(level, at));
        HeatNet.Node<BlockPos> other = nodes.get(key);
        if (other == null) return;
        HeatPipeBlockEntity pipe = pipes.get(key);
        if (pipe != null && !(pipe.getBlockState().getBlock() instanceof HeatPipeBlock && pipe.getBlockState().getValue(HeatPipeBlock.SIDES.get(d.getOpposite())))) return;
        net.link(n, other);
    }

    // ------------------------------------------------------------------ every tick

    static void tickAll(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally()) return;
        for (HeatGrid g : GRIDS.values()) g.tick();
    }

    static void clear() {
        GRIDS.clear();
    }

    private void tick() {
        ticks++;
        if (!later.isEmpty()) {
            List<Runnable> now = later;
            later = new ArrayList<>();
            now.forEach(Runnable::run);
        }
        if (nodes.isEmpty()) return;
        if (ticks % LOOK_EVERY == 0 && !unsure.isEmpty()) stale.addAll(unsure);
        settle();
        net.tick();
        if (ticks % LOOK_EVERY != 0) return;
        for (HeatPipeBlockEntity p : pipes.values().toArray(new HeatPipeBlockEntity[0])) glow(p);
    }

    /** Lets a pipe look as hot as it is, and has its chunk saved when that has changed a good deal. */
    private void glow(HeatPipeBlockEntity pipe) {
        if (!Chunks.there(level, pipe.getBlockPos())) return;
        double temp = pipe.temp();
        if (Math.abs(temp - pipe.marked) > 8) {
            pipe.marked = temp;
            level.blockEntityChanged(pipe.getBlockPos());
        }
        BlockState state = pipe.getBlockState();
        if (!(state.getBlock() instanceof HeatPipeBlock)) return;
        int now = state.getValue(HeatPipeBlock.GLOW), to = HeatPipeBlock.glowAt(temp, now);
        if (to != now) level.setBlock(pipe.getBlockPos(), state.setValue(HeatPipeBlock.GLOW, to), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    /** For the map and the look-at label: null where there is no heat. */
    @Nullable
    public static Double at(ServerLevel level, BlockPos pos) {
        HeatGrid g = GRIDS.get(level);
        double t = g == null ? Double.NaN : g.temp(pos);
        return Double.isNaN(t) ? null : t;
    }
}
