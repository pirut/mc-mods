package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidNet;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Spot;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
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
import net.minecraft.world.level.Level;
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
    /** Most pipes that get a new look every 5 ticks. */
    private static final int PAINTS = 150;
    /** Every so many ticks the networks share out what they hold. Whoever wants some asks once in that time. */
    public static final int ROUND = 4;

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
            this.key = Spot.key(be.getBlockPos());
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
        /** -1: its parts have been shared out anew, and none of that is in the chunks yet. */
        int savedAmount = -1;
        /** One place of it in each chunk it lies in. */
        private BlockPos[] places = {};
        /** When a machine last said that it is for what it is for. */
        private long meant = -FORGET;
        /** Everybody who wants some at the next round. */
        final List<Taker> asks = new ArrayList<>();
        int turn;
        /** What its pipes are being made to show, and how many of them have been seen to. */
        private Fluid painting;
        private int painted;
        /** While it has no {@link #kind}: the machines on it, by what they would take out of it and what they would put in. */
        private Map<Fluid, LongOpenHashSet> wanted, offered;

        private boolean wanted(Fluid f, long butBy) {
            return others(wanted, f, butBy);
        }

        /** Whether another machine would put something else in. */
        private boolean spoken(Fluid butFor, long butBy) {
            if (offered != null) for (Fluid f : offered.keySet()) if (f != butFor && others(offered, f, butBy)) return true;
            return false;
        }

        private static boolean others(@Nullable Map<Fluid, LongOpenHashSet> map, Fluid f, long me) {
            LongOpenHashSet who = map == null ? null : map.get(f);
            return who != null && who.size() > (who.contains(me) ? 1 : 0);
        }

        /** The first of something in new pipes. Returns how much went in. */
        private int begin(Fluid f, int amount) {
            int in = content.push(f, amount);
            if (in <= 0) return 0;
            kind = f;
            dry = 0;
            wanted = offered = null;
            return in;
        }
    }

    /** Something that is filled from the pipes. */
    public interface Taker {
        /** How much of a fluid it would take right now. */
        int wants(Fluid f);

        /** Gets some of it, no more than it just wanted. Returns how much it took. */
        int take(Fluid f, int amount);
    }

    private record Cut(Node a, Node b) {}

    /** A block with a {@link PipeBlockEntity} that is a pipe of another shape: a pipe tunnel's end. */
    public interface Piece {
        /** Whether it opens to this side. */
        boolean open(BlockState state, Direction side);

        /** Another piece it is joined to out of sight, or null. That one must say the same of this. */
        @Nullable
        BlockPos beyond(Level level, BlockPos pos, BlockState state);
    }

    private static boolean isPipe(BlockState s) {
        return s.getBlock() instanceof PipeBlock || s.getBlock() instanceof Piece;
    }

    private static boolean open(BlockState s, Direction side) {
        return s.getBlock() instanceof Piece p ? p.open(s, side) : s.getValue(PipeBlock.SIDES.get(side));
    }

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

    /**
     * Asks for a fluid from the pipes that open to a machine (any block of it). At the next round everybody who asked gets an equal share of
     * what there is, as far as they want it: where a machine stands, or when it was built, makes no difference. Good for one round.
     *
     * <p>Ask also with a full tank: as long as somebody asks, pipes that have run dry stay pipes for this fluid, and nothing else gets in.
     */
    public void ask(BlockPos machinePart, Fluid f, Taker taker) {
        long me = Spot.key(BigBlock.resolve(level, machinePart));
        for (Net n : at(machinePart)) {
            if (n.kind != null && n.kind != f) continue;
            if (n.kind == f) {
                n.dry = 0;
                n.meant = ticks;
            } else (n.wanted == null ? n.wanted = new EnumMap<>(Fluid.class) : n.wanted).computeIfAbsent(f, k -> new LongOpenHashSet()).add(me);
            n.asks.add(taker);
        }
    }

    /** Says what a machine will put into its pipes once it has some: it is good to know which pipes are meant for what. */
    public void offer(BlockPos machinePart, Fluid f) {
        long me = Spot.key(BigBlock.resolve(level, machinePart));
        for (Net n : at(machinePart)) {
            if (n.kind == f) {
                n.dry = 0;
                n.meant = ticks;
            } else if (n.kind == null) (n.offered == null ? n.offered = new EnumMap<>(Fluid.class) : n.offered).computeIfAbsent(f, k -> new LongOpenHashSet()).add(me);
        }
    }

    /** What the pipes of a machine that are for this fluid hold; null if it has none for it. */
    @Nullable
    public Held held(BlockPos machinePart, Fluid f) {
        for (Net n : at(machinePart)) if (n.kind == f) return new Held(f, n.content.amount(), n.content.capacity());
        return null;
    }

    /** What the pipes of a machine are for, if they are all for something and none of them is for this fluid; else null. */
    @Nullable
    public Fluid instead(BlockPos machinePart, Fluid f) {
        Fluid other = null;
        for (Net n : at(machinePart)) {
            if (n.kind == null || n.kind == f) return null;
            other = n.kind;
        }
        return other;
    }

    private static void round(Net net) {
        Fluid f = net.content.fluid();
        if (f != null) {
            int[] wants = new int[net.asks.size()];
            for (int i = 0; i < wants.length; i++) wants[i] = net.asks.get(i).wants(f);
            int[] shares = FluidNet.share(net.content.amount(), wants, net.turn++);
            int taken = 0;
            for (int i = 0; i < wants.length; i++) if (shares[i] > 0) taken += net.asks.get(i).take(f, shares[i]);
            net.content.pull(f, taken);
        }
        net.asks.clear();
    }

    /**
     * Takes up to {@code max} of a fluid out of the pipes that open to a machine (any block of it) at once, and returns how much came. For
     * what comes now and then; whoever draws all the time has to {@link #ask}, or it leaves nothing for the others.
     */
    public int pull(BlockPos machinePart, Fluid f, int max) {
        int got = 0;
        for (Net n : at(machinePart)) if (got < max) got += n.content.pull(f, max - got);
        return got;
    }

    /**
     * Puts up to {@code amount} of a fluid into the pipes that open to a machine (any block of it) and returns how much went in.
     * Pipes that carry this fluid come first. What they have no room for goes into new pipes only if somebody at their other end waits for it,
     * and nobody else means them for something else. Without any that carry it, one line of new pipes is taken: the likeliest.
     */
    public int push(BlockPos machinePart, Fluid f, int amount) {
        List<Net> around = at(machinePart);
        int done = 0;
        boolean carried = false;
        for (Net n : around) {
            if (n.kind != f) continue;
            carried = true;
            n.dry = 0;
            if (done < amount) done += n.content.push(f, amount - done);
        }
        if (done >= amount) return done;
        long me = Spot.key(BigBlock.resolve(level, machinePart));
        Net best = null;
        int most = 0;
        for (Net n : around) {
            if (n.kind != null) {
                // Into the pipe or tank itself, from a drum: what it held last is no reason to refuse
                if (n.kind != f && !isMachine(machinePart) && welcome(n, f)) return n.begin(f, amount);
                continue;
            }
            int fit = (n.wanted(f, me) ? 2 : 0) + (n.spoken(f, me) ? 0 : 1);
            if (best != null && (fit < most || fit == most && n.content.capacity() <= best.content.capacity())) continue;
            best = n;
            most = fit;
        }
        return best == null || carried && most < 3 ? done : done + best.begin(f, amount - done);
    }

    /** The fluid of which {@code amount} can be had from a tank, or null. */
    @Nullable
    public Fluid gives(BlockPos tank, int amount) {
        List<Net> around = at(tank);
        if (around.isEmpty()) return null;
        FluidNet c = around.get(0).content;
        return c.amount() >= amount ? c.fluid() : null;
    }

    /** Whether all of {@code amount} of a fluid would go into a tank. */
    public boolean takes(BlockPos tank, Fluid f, int amount) {
        List<Net> around = at(tank);
        if (around.isEmpty()) return false;
        Net n = around.get(0);
        return welcome(n, f) && n.content.capacity() - n.content.amount() >= amount;
    }

    /** How much of a fluid would go into a tank or pipe now: {@link #push} there takes exactly that. */
    public int room(BlockPos tank, Fluid f) {
        List<Net> around = at(tank);
        if (around.isEmpty()) return 0;
        Net n = around.get(0);
        return welcome(n, f) ? n.content.capacity() - n.content.amount() : 0;
    }

    /** Stands for the whole network a tank or pipe belongs to: the same object for all of it, as long as nothing is built on it. Null if there is none. */
    @Nullable
    public Object network(BlockPos tank) {
        List<Net> around = at(tank);
        return around.isEmpty() ? null : around.get(0);
    }

    /** Whether a fluid may go into a tank or pipe by hand: there is some already, or it is empty and no machine at the other end needs it for something else. */
    private boolean welcome(Net n, Fluid f) {
        if (n.content.amount() > 0) return n.content.fluid() == f;
        return n.kind == null || n.kind == f || ticks - n.meant > 2 * ROUND;
    }

    private boolean isMachine(BlockPos pos) {
        return !nodes.containsKey(Spot.key(BigBlock.resolve(level, pos)));
    }

    /** A pump, as the pipes see it: it asks on one side like any machine, and what it gets goes into the other. Keep one for each pump. */
    public static final class Mover implements Taker {
        private FluidGrid grid;
        private BlockPos pump, from, to;
        private int max, moved;
        private boolean downhill;
        private Fluid fluid;

        @Override
        public int wants(Fluid f) {
            Net a = grid.beside(pump, from), b = grid.beside(pump, to);
            if (a == null || b == null || a == b || a.content.fluid() != f || b.kind != null && b.kind != f) return 0;
            int n = Math.min(max, b.content.capacity() - b.content.amount());
            if (downhill) {
                long even = ((long) a.content.amount() * b.content.capacity() - (long) b.content.amount() * a.content.capacity()) / Math.max(1, a.content.capacity() + b.content.capacity());
                n = (int) Math.min(n, even);
            }
            return Math.max(0, n);
        }

        @Override
        public int take(Fluid f, int amount) {
            Net b = grid.beside(pump, to);
            int n = b == null ? 0 : b.kind == null ? b.begin(f, amount) : b.content.push(f, amount);
            if (n > 0) fluid = f;
            moved += n;
            max -= n;
            return n;
        }
    }

    /** What a pump between two pipes (or tanks) moved, and why it was no more. */
    public record Moved(@Nullable Fluid fluid, int amount, float fromLevel, float toLevel, boolean from, boolean to) {}

    /**
     * Has up to {@code max} moved out of the pipe or tank at one position into the one at another, both next to the machine at {@code pump},
     * at the next round. Call it once a round.
     *
     * @param downhill only as long as the first is fuller than the second: what runs by itself through an open valve
     * @return what it moved since the last call
     */
    public Moved move(Mover m, BlockPos pump, BlockPos from, BlockPos to, int max, boolean downhill) {
        settle();
        int n = m.moved;
        m.moved = 0;
        m.grid = this;
        m.pump = pump;
        m.from = from;
        m.to = to;
        m.max = max;
        m.downhill = downhill;
        Net a = beside(pump, from), b = beside(pump, to);
        if (a == null || b == null || a == b) {
            return new Moved(a == null ? null : a.kind, 0, a == null ? 0 : (float) a.content.level(), b == null ? 0 : (float) b.content.level(), a != null, b != null);
        }
        a.asks.add(m);
        // It may just have moved the last of it
        Fluid f = a.content.fluid() == null && n > 0 ? m.fluid : a.content.fluid();
        return new Moved(f, n, (float) a.content.level(), (float) b.content.level(), true, true);
    }

    /** The network of the pipe or tank at a position, if it is open to the machine next to it. */
    @Nullable
    private Net beside(BlockPos machine, BlockPos at) {
        Node n = nodes.get(Spot.key(BigBlock.resolve(level, at)));
        return n != null && (n.be instanceof TankBlockEntity || contains(n.machines, Spot.key(machine))) ? n.net : null;
    }

    /** What is in a pipe, a tank or the pipes of a machine; fluid null while there is none. */
    public record Held(@Nullable Fluid fluid, int amount, int capacity) {}

    /** What the pipe, the tank, or the pipes of a machine at this position hold: all of that network's. Null if there is no pipe. */
    @Nullable
    public Held held(BlockPos pos) {
        List<Net> around = at(pos);
        if (around.isEmpty()) return null;
        FluidNet c = around.get(0).content;
        return new Held(c.fluid(), c.amount(), c.capacity());
    }

    /** What the pipe, the tank, or the pipes of a machine at this position hold, in words. */
    public Component describe(BlockPos pos) {
        List<Net> around = at(pos);
        if (around.isEmpty()) return Txt.of("pipe.none", "No pipe here");
        FluidNet c = around.get(0).content;
        Fluid kind = around.get(0).kind;
        if (c.amount() == 0 && kind != null) return Txt.of("pipe.dry", "Empty. For %s", Status.fluid(kind));
        return c.amount() == 0 ? Txt.of("pipe.empty", "Empty, with room for %s", c.capacity())
                : Txt.of("pipe.carries", "%s: %s of %s", Status.fluidTitle(c.fluid()), c.amount(), c.capacity());
    }

    private List<Net> at(BlockPos pos) {
        settle();
        long key = Spot.key(BigBlock.resolve(level, pos));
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

    /** {@link #touch} and {@link #check}, for pieces. */
    public void changed(BlockPos pos) {
        touch(pos);
    }

    public void recheck(BlockPos pos) {
        check(pos);
    }

    /** Something changed at or next to this pipe. */
    void touch(BlockPos pos) {
        Node n = nodes.get(Spot.key(pos));
        if (n == null || n.relink) return;
        n.relink = true;
        if (n.net != null) dissolve(n.net, true);
        else stale.add(n);
    }

    /** A neighbour changed without this pipe looking any different: another machine in the same place, say. */
    void check(BlockPos pos) {
        Node n = nodes.get(Spot.key(pos));
        if (n != null && !n.relink && outdated(n)) touch(pos);
    }

    private boolean outdated(Node n) {
        BlockState state = n.be.getBlockState();
        if (!isPipe(state)) return false;
        if (state.getBlock() instanceof Piece piece) {
            BlockPos far = piece.beyond(level, n.be.getBlockPos(), state);
            if (far != null && !contains(n.pipes, Spot.key(far))) return true;
        }
        for (Direction d : Direction.values()) {
            BlockPos p = n.be.getBlockPos().relative(d);
            BlockState s = open(state, d) ? Chunks.state(level, p) : null;
            if (s == null) continue;
            if (isPipe(s) ? open(s, d.getOpposite()) != contains(n.pipes, Spot.key(p))
                    : !contains(n.machines, Spot.key(BigBlock.resolve(level, p)))) return true;
        }
        return false;
    }

    private void dissolve(Net net, boolean rebuild) {
        for (Node n : net.nodes) {
            n.share = n.share();
            n.fluid = net.kind;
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
        if (!isPipe(state)) return;
        LongArrayList pipes = new LongArrayList(6), machines = new LongArrayList(6);
        if (state.getBlock() instanceof Piece piece) {
            BlockPos far = piece.beyond(level, n.be.getBlockPos(), state);
            if (far != null) pipes.add(Spot.key(far));
            // The other end may be in a chunk that isn't there yet
            else n.unsure = true;
        }
        for (Direction d : Direction.values()) {
            if (!open(state, d)) continue;
            BlockPos p = n.be.getBlockPos().relative(d);
            BlockState s = Chunks.state(level, p);
            if (s == null) {
                n.unsure = true;
                continue;
            }
            if (isPipe(s)) {
                if (open(s, d.getOpposite())) pipes.add(Spot.key(p));
                continue;
            }
            long m = Spot.key(BigBlock.resolve(level, p));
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
        LongOpenHashSet pieces = new LongOpenHashSet();
        List<BlockPos> places = new ArrayList<>();
        for (Node n : net.nodes) {
            n.net = net;
            n.growing = null;
            if (pieces.add(Chunks.piece(level, n.be.getBlockPos()))) places.add(n.be.getBlockPos());
        }
        net.places = places.toArray(BlockPos[]::new);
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
                if (Chunks.there(level, pos.relative(d)) && Spot.key(BigBlock.resolve(level, pos.relative(d))) == other.key) closed = closed.setValue(PipeBlock.SIDES.get(d), false);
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

    /** Makes pipes show what runs through them. Long lines take a few rounds: every block of them is news for the clients. */
    private void paint() {
        int left = PAINTS;
        for (Net net : nets) {
            if (net.painting != net.kind) {
                net.painting = net.kind;
                net.painted = 0;
            }
            int want = net.kind == null ? 0 : net.kind.ordinal() + 1;
            while (net.painted < net.nodes.size()) {
                if (left <= 0) return;
                Node n = net.nodes.get(net.painted++);
                BlockState s = n.be.getBlockState();
                if (n.gone || !(s.getBlock() instanceof PipeBlock) || s.getValue(PipeBlock.FLUID) == want || level.getBlockState(n.be.getBlockPos()) != s) continue;
                level.setBlock(n.be.getBlockPos(), s.setValue(PipeBlock.FLUID, want), BeltWorld.QUIET);
                left--;
            }
        }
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
        if (ticks % ROUND == 0) for (Net net : nets) if (!net.asks.isEmpty()) round(net);
        // At once: a chunk that goes without having been saved would bring back what has long run on into the next one
        for (Net net : nets) if (net.savedAmount != net.content.amount()) keep(net);
        if (ticks % 5 == 0) {
            for (Node n : tanks) if (n.net != null) ((TankBlockEntity) n.be).show(n.net.content.fluid(), n.net.content.level());
            paint();
        }
        if (ticks % 20 == 0) {
            for (Net net : nets) {
                net.dry = net.content.amount() == 0 ? net.dry + 20 : 0;
                if (net.dry >= FORGET) net.kind = null;
            }
        }
    }

    /** Has the chunks of a network saved. */
    private void keep(Net net) {
        boolean all = true;
        for (BlockPos p : net.places) all &= Chunks.changed(level, p);
        net.savedAmount = all ? net.content.amount() : -1;
    }
}
