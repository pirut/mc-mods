package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidNet;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * The fluids in the pipes of one level. Pipes and tanks that are joined share one {@link FluidNet}: what goes in at one end
 * can be taken out at the other at once. Networks are put together again whenever a part of them changes. Two that hold
 * different fluids are kept apart by closing the pipe between them. Server thread only.
 */
public final class FluidGrid {
    private static final Map<ServerLevel, FluidGrid> GRIDS = new IdentityHashMap<>();
    private static final long[] NOTHING = {};
    /** Ticks an empty network remembers what it carried. */
    private static final int FORGET = 200;

    /** One pipe or tank. */
    static final class Node {
        final PipeBlockEntity be;
        final long key;
        final int capacity;
        private Net net;
        /** Room in the network's nodes before this one, by which the contents are shared out to the last unit. */
        private int before;
        // Its own share, while it has no network
        private Fluid fluid;
        private int share;
        /** Joined pipes, and controllers of the tanks and machines this pipe opens to. */
        private long[] pipes = NOTHING, machines = NOTHING;
        private boolean relink = true, unsure, gone;
        private Net growing;

        private Node(PipeBlockEntity be, Fluid fluid, int share) {
            this.be = be;
            this.key = be.getBlockPos().asLong();
            this.capacity = be.capacity();
            this.fluid = fluid;
            this.share = Math.max(0, Math.min(share, capacity));
        }

        int share() {
            if (net == null) return share;
            long all = net.content.capacity(), amount = net.content.amount();
            return (int) (amount * (before + capacity) / all - amount * before / all);
        }

        /** What it holds, or held last if it is empty. */
        @Nullable
        Fluid fluid() {
            return net == null ? fluid : net.kind;
        }

        @Nullable
        private Fluid holds() {
            return net != null ? net.content.fluid() : share > 0 ? fluid : null;
        }
    }

    private static final class Net {
        final List<Node> nodes = new ArrayList<>();
        FluidNet content;
        /** What last ran through: a pipe that has run dry for a moment is still a water pipe. */
        Fluid kind;
        int dry;
        int savedAmount;
    }

    private record Cut(Node a, Node b) {}

    private final ServerLevel level;
    private final Long2ObjectOpenHashMap<Node> nodes = new Long2ObjectOpenHashMap<>();
    /** Controller of a tank or machine: the pipes that open to it. */
    private final Long2ObjectOpenHashMap<LongOpenHashSet> openings = new Long2ObjectOpenHashMap<>();
    private final Set<Net> nets = new LinkedHashSet<>();
    private List<Node> stale = new ArrayList<>();
    private final List<Cut> cuts = new ArrayList<>();
    private final List<Node> tanks = new ArrayList<>();
    private long ticks;

    private FluidGrid(ServerLevel level) {
        this.level = level;
    }

    public static FluidGrid of(ServerLevel level) {
        return GRIDS.computeIfAbsent(level, FluidGrid::new);
    }

    // ------------------------------------------------------------------ for machines

    /** Takes up to {@code max} of a fluid out of the pipes that open to a machine (any block of it) and returns how much came. */
    public int pull(BlockPos machinePart, Fluid f, int max) {
        int got = 0;
        for (Net n : at(machinePart)) if (got < max) got += n.content.pull(f, max - got);
        return got;
    }

    /**
     * Puts up to {@code amount} of a fluid into the pipes that open to a machine (any block of it) and returns how much went in.
     * Empty pipes are only used if none of them carries this fluid: a boiler doesn't steam up its own water pipe.
     */
    public int push(BlockPos machinePart, Fluid f, int amount) {
        List<Net> around = at(machinePart);
        int done = 0;
        boolean carried = false;
        for (Net n : around) {
            if (n.kind != f) continue;
            carried = true;
            if (done < amount) done += n.content.push(f, amount - done);
        }
        if (carried) return done;
        for (Net n : around) {
            if (done >= amount || n.kind != null) continue;
            int in = n.content.push(f, amount - done);
            if (in > 0) n.kind = f;
            done += in;
        }
        return done;
    }

    /** What the pipe, the tank, or the pipes of a machine at this position hold, in words. */
    public Component describe(BlockPos pos) {
        List<Net> around = at(pos);
        if (around.isEmpty()) return Txt.of("pipe.none", "No pipe here");
        FluidNet c = around.get(0).content;
        return c.amount() == 0 ? Txt.of("pipe.empty", "Empty, with room for %s", c.capacity())
                : Txt.of("pipe.holds", "%s of %s, %s", c.amount(), c.capacity(), Status.fluid(c.fluid()));
    }

    private List<Net> at(BlockPos pos) {
        settle();
        long key = BigBlock.resolve(level, pos).asLong();
        Node own = nodes.get(key);
        if (own != null) return own.net == null ? List.of() : List.of(own.net);
        LongOpenHashSet pipes = openings.get(key);
        if (pipes == null) return List.of();
        List<Net> out = new ArrayList<>(2);
        for (long p : pipes) {
            Node n = nodes.get(p);
            if (n != null && n.net != null && !out.contains(n.net)) out.add(n.net);
        }
        return out;
    }

    // ------------------------------------------------------------------ pipes coming and going

    Node add(PipeBlockEntity be, @Nullable Fluid fluid, int share) {
        Node n = new Node(be, fluid, share);
        Node old = nodes.put(n.key, n);
        if (old != null) drop(old);
        if (be instanceof TankBlockEntity) tanks.add(n);
        stale.add(n);
        return n;
    }

    void remove(Node n) {
        if (n.gone) return;
        nodes.remove(n.key, n);
        drop(n);
    }

    private void drop(Node n) {
        if (n.net != null) dissolve(n.net, true);
        n.gone = true;
        unlink(n);
        if (n.be instanceof TankBlockEntity) tanks.remove(n);
    }

    /** Something changed at or next to this pipe. */
    void touch(BlockPos pos) {
        Node n = nodes.get(pos.asLong());
        if (n == null || n.relink) return;
        n.relink = true;
        if (n.net != null) dissolve(n.net, true);
        else stale.add(n);
    }

    /** A neighbour changed without this pipe looking any different: another machine in the same place, say. */
    void check(BlockPos pos) {
        Node n = nodes.get(pos.asLong());
        if (n != null && !n.relink && outdated(n)) touch(pos);
    }

    private boolean outdated(Node n) {
        BlockState state = n.be.getBlockState();
        if (!(state.getBlock() instanceof PipeBlock)) return false;
        for (Direction d : Direction.values()) {
            BlockPos p = n.be.getBlockPos().relative(d);
            if (!state.getValue(PipeBlock.SIDES.get(d)) || !level.isLoaded(p)) continue;
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof PipeBlock ? s.getValue(PipeBlock.SIDES.get(d.getOpposite())) != contains(n.pipes, p.asLong())
                    : !contains(n.machines, BigBlock.resolve(level, p).asLong())) return true;
        }
        return false;
    }

    private void dissolve(Net net, boolean rebuild) {
        for (Node n : net.nodes) {
            n.share = n.share();
            n.fluid = net.content.fluid();
        }
        for (Node n : net.nodes) {
            n.net = null;
            if (rebuild) stale.add(n);
        }
        nets.remove(net);
    }

    private void unlink(Node n) {
        for (long m : n.machines) {
            LongOpenHashSet pipes = openings.get(m);
            if (pipes != null && pipes.remove(n.key) && pipes.isEmpty()) openings.remove(m);
        }
        n.pipes = n.machines = NOTHING;
    }

    /** Looks at what a pipe opens to. */
    private void link(Node n) {
        n.relink = n.unsure = false;
        unlink(n);
        BlockState state = n.be.getBlockState();
        if (!(state.getBlock() instanceof PipeBlock)) return;
        LongArrayList pipes = new LongArrayList(6), machines = new LongArrayList(6);
        for (Direction d : Direction.values()) {
            if (!state.getValue(PipeBlock.SIDES.get(d))) continue;
            BlockPos p = n.be.getBlockPos().relative(d);
            if (!level.isLoaded(p)) {
                n.unsure = true;
                continue;
            }
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof PipeBlock) {
                if (s.getValue(PipeBlock.SIDES.get(d.getOpposite()))) pipes.add(p.asLong());
                continue;
            }
            long m = BigBlock.resolve(level, p).asLong();
            if (machines.contains(m)) continue;
            machines.add(m);
            openings.computeIfAbsent(m, k -> new LongOpenHashSet()).add(n.key);
        }
        n.pipes = pipes.toLongArray();
        n.machines = machines.toLongArray();
    }

    // ------------------------------------------------------------------ networks

    private void settle() {
        if (stale.isEmpty()) return;
        List<Node> todo = stale;
        stale = new ArrayList<>();
        for (Node n : todo) if (!n.gone && n.relink) link(n);
        for (Node n : todo) if (!n.gone && n.net == null) grow(n);
    }

    /** Makes a network of everything joined to a node. */
    private void grow(Node start) {
        Net net = new Net();
        ArrayDeque<Node> queue = new ArrayDeque<>();
        Fluid[] fluid = {null};
        join(net, null, start, fluid, queue);
        for (Node n; (n = queue.poll()) != null; ) {
            for (long k : n.pipes) {
                Node m = nodes.get(k);
                if (m != null && contains(m.pipes, n.key)) join(net, n, m, fluid, queue);
            }
            for (long k : n.machines) {
                Node m = nodes.get(k);
                if (m != null) join(net, n, m, fluid, queue);
            }
            LongOpenHashSet into = n.be instanceof TankBlockEntity ? openings.get(n.key) : null;
            if (into != null) for (long k : into) {
                Node m = nodes.get(k);
                if (m != null) join(net, n, m, fluid, queue);
            }
        }
        int room = 0, amount = 0;
        Fluid kind = fluid[0];
        for (Node n : net.nodes) {
            n.before = room;
            room += n.capacity;
            amount += n.share;
            if (kind == null) kind = n.fluid;
        }
        net.content = new FluidNet(room);
        net.content.set(fluid[0], amount);
        net.kind = kind;
        net.savedAmount = net.content.amount();
        for (Node n : net.nodes) {
            n.net = net;
            n.growing = null;
        }
        nets.add(net);
    }

    private void join(Net net, @Nullable Node from, Node n, Fluid[] fluid, ArrayDeque<Node> queue) {
        if (n.gone || n.growing == net) return;
        Fluid holds = n.holds();
        if (holds != null && fluid[0] != null && holds != fluid[0]) {
            cuts.add(new Cut(from, n));
            return;
        }
        if (fluid[0] == null) fluid[0] = holds;
        // One that was whole until now comes along whole
        List<Node> group = n.net == null ? List.of(n) : n.net.nodes;
        if (n.net != null) dissolve(n.net, false);
        for (Node m : group) {
            m.growing = net;
            net.nodes.add(m);
            queue.add(m);
        }
    }

    private static boolean contains(long[] in, long key) {
        for (long k : in) if (k == key) return true;
        return false;
    }

    /** Closes the pipe between two networks that can't be one. */
    private void close(Cut cut) {
        for (int i = 0; i < 2; i++) {
            Node pipe = i == 0 ? cut.a : cut.b, other = i == 0 ? cut.b : cut.a;
            if (pipe == null || pipe.gone || other.gone) continue;
            BlockPos pos = pipe.be.getBlockPos();
            BlockState state = level.getBlockState(pos), closed = state;
            if (!(state.getBlock() instanceof PipeBlock)) continue;
            for (Direction d : Direction.values()) {
                if (BigBlock.resolve(level, pos.relative(d)).asLong() == other.key) closed = closed.setValue(PipeBlock.SIDES.get(d), false);
            }
            if (closed != state) level.setBlock(pos, closed, BeltWorld.QUIET);
        }
    }

    // ------------------------------------------------------------------ every tick

    static void tickAll(MinecraftServer server) {
        for (FluidGrid g : GRIDS.values()) g.tick();
    }

    static void clear() {
        GRIDS.clear();
    }

    private void tick() {
        ticks++;
        if (ticks % 20 == 0) {
            // A machine across a chunk border may have been loaded since
            for (Node n : nodes.values()) if (n.unsure) check(n.be.getBlockPos());
        }
        settle();
        if (!cuts.isEmpty()) {
            List<Cut> todo = new ArrayList<>(cuts);
            cuts.clear();
            todo.forEach(this::close);
        }
        if (ticks % 5 == 0) {
            for (Node n : tanks) if (n.net != null) ((TankBlockEntity) n.be).show(n.net.content.fluid(), n.net.content.level());
        }
        if (ticks % 20 == 0) {
            LongOpenHashSet chunks = new LongOpenHashSet();
            for (Net net : nets) {
                net.dry = net.content.amount() == 0 ? net.dry + 20 : 0;
                if (net.dry >= FORGET) net.kind = null;
                if (net.savedAmount == net.content.amount()) continue;
                net.savedAmount = net.content.amount();
                for (Node n : net.nodes) if (chunks.add(ChunkPos.asLong(n.be.getBlockPos()))) level.blockEntityChanged(n.be.getBlockPos());
            }
        }
    }
}
