package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.core.logic.Calculator;
import io.github.pirut.clamorworks.core.logic.Comparer;
import io.github.pirut.clamorworks.core.logic.Condition;
import io.github.pirut.clamorworks.core.logic.Constant;
import io.github.pirut.clamorworks.core.logic.In;
import io.github.pirut.clamorworks.core.logic.Op;
import io.github.pirut.clamorworks.core.logic.Sense;
import io.github.pirut.clamorworks.core.logic.SignalGraph;
import io.github.pirut.clamorworks.core.logic.Signals;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.core.logic.Tie;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Spot;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

/**
 * All signal cables of one level. What they are tied to, and how each of those blocks is set, is kept here and not in the blocks, so a lamp
 * can have a condition as well as an arm can, and sums go on while the chunks they stand in are away. Server thread only.
 */
public final class SignalWorld extends SavedData {
    private static final String NAME = "clamorworks_signals";
    /** Ticks between two tries at a block whose chunk isn't there. */
    private static final int AWAY = 20;
    /** How far what happens to a block here may reach: redstone goes through one block and asks the wire behind it where it leads. */
    static final int NEAR = 3;
    /** For a block that only shows something else: its neighbours' shapes don't depend on that, so they aren't asked. */
    static final int SHOW = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static final Object NOBODY = new Object();

    private static final Map<ServerLevel, SignalWorld> WORLDS = new IdentityHashMap<>();

    /** A block with cables, or one made for them. */
    static final class Knot {
        final BlockPos pos;
        final KnotKind kind;
        final SignalGraph.Node node;
        /** Ties and sensors. */
        @Nullable
        final Tie tie;
        /** How it is set, and how it was when it was new. */
        String set, first;
        /** Where its cables end, per colour: see {@link Cables#knob}. 0 until one is tied. */
        final int[] knobs = new int[SignalGraph.COLORS];
        Sense sense;
        /** The tick of the next look, and the block entity that was last told whether its condition is met: null for a block without one. */
        long look;
        Object told = NOBODY;
        boolean toldMet = true, listed;
        /** Comparers: the redstone its neighbours were last told of. */
        int strength;
        /** Sensors: what lay on the belt at the last look; null before the first one. */
        @Nullable
        Object[] passed;

        private Knot(BlockPos pos, KnotKind kind, SignalGraph.Node node, @Nullable Tie tie) {
            this.pos = pos;
            this.kind = kind;
            this.node = node;
            this.tie = tie;
        }
    }

    /** A cable, always written from the same end. */
    private record Cord(int color, long a, int sideA, long b, int sideB) {
        static Cord of(int color, long a, int sideA, long b, int sideB) {
            return a < b || a == b && sideA <= sideB ? new Cord(color, a, sideA, b, sideB) : new Cord(color, b, sideB, a, sideA);
        }
    }

    /** Cables that came with a plan. Nobody paid for them, so nobody gets them back. */
    private final Set<Cord> gifts = new HashSet<>();
    private ServerLevel level;
    private final SignalGraph graph = new SignalGraph();
    private final Long2ObjectOpenHashMap<Knot> knots = new Long2ObjectOpenHashMap<>();
    /** Those that have to be looked at now and then. */
    private final List<Knot> lookers = new ArrayList<>();
    /** Those that heard something in this tick. */
    private final List<Knot> stirred = new ArrayList<>();
    /** Comparers that changed while their land was away: they show it, and give their redstone, when it is back. */
    private final Set<Knot> late = new LinkedHashSet<>();
    /** Goes up with every change to the cables of a chunk; see {@link CableSync}. */
    final Long2IntOpenHashMap versions = new Long2IntOpenHashMap();
    final CableSync sync = new CableSync();
    private long time;

    private SignalWorld() {
        graph.watch(n -> {
            Knot k = knots.get(n.id);
            if (k == null || k.listed || k.kind != KnotKind.TIE && k.kind != KnotKind.COMPARER) return;
            k.listed = true;
            stirred.add(k);
        });
    }

    public static SignalWorld of(ServerLevel level) {
        return WORLDS.computeIfAbsent(level, l -> {
            SignalWorld w = l.getDataStorage().computeIfAbsent(new SavedData.Factory<>(SignalWorld::new, SignalWorld::load, DataFixTypes.LEVEL), NAME);
            w.level = l;
            return w;
        });
    }

    static void stopped(MinecraftServer server) {
        WORLDS.clear();
    }

    // ------------------------------------------------------------------ asking

    /** Whether the condition of the block here is met; true without one. {@link SignalPort#allowed}. */
    static boolean allowed(Level level, BlockPos pos) {
        SignalWorld w = level instanceof ServerLevel ? WORLDS.get(level) : null;
        Knot k = w == null ? null : w.knots.get(Spot.key(pos));
        return k == null || met(k);
    }

    /** {@link SignalPort#rule}. */
    static SignalPort.Rule rule(Level level, BlockPos pos) {
        SignalWorld w = level instanceof ServerLevel ? WORLDS.get(level) : null;
        Knot k = w == null ? null : w.knots.get(Spot.key(pos));
        if (k == null || k.tie == null || k.tie.set().when() == null || k.node.cables() == 0 || !k.tie.sure()) return SignalPort.Rule.NONE;
        return k.tie.met() ? SignalPort.Rule.MET : SignalPort.Rule.UNMET;
    }

    /** A condition only counts while there is a cable to hear. */
    static boolean met(Knot k) {
        return k.tie == null || k.node.cables() == 0 || k.tie.met();
    }

    @Nullable
    Knot knot(BlockPos pos) {
        return knots.get(Spot.key(pos));
    }

    SignalGraph graph() {
        return graph;
    }

    /** The redstone a comparer gives. */
    int strength(BlockPos pos) {
        Knot k = knot(pos);
        return k != null && k.node.brain() instanceof Comparer c ? c.strength() : 0;
    }

    /** What the others say on the cables of the block here, both colours together and without what it says itself. Nothing if it has no cable. */
    public static Signals others(ServerLevel level, BlockPos pos) {
        SignalWorld w = of(level);
        Knot k = w.knot(pos);
        if (k == null || k.node.cables() == 0) return Signals.NONE;
        Signals all = w.graph.heard(k.node, SignalGraph.IN), own = k.node.said();
        if (own.isEmpty()) return all;
        In.Pad p = new In.Pad();
        all.forEach(p::add);
        own.forEach((signal, n) -> p.add(signal, -(long) n));
        return p.done();
    }

    // ------------------------------------------------------------------ building

    /** The knot of a block that can have one, made if it isn't there yet. Null if this block can't. */
    @Nullable
    Knot make(BlockPos pos) {
        Knot k = knot(pos);
        if (k != null) return k;
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof Knotted b) return add(pos, b.kind(), b.kind().fresh());
        SignalPort port = Ties.port(level, pos);
        if (port == null) return null;
        boolean sends = Ties.sort(level, pos, state) == Ties.Sort.PORT && port.sendsAtFirst();
        // A lamp without a condition would do nothing at all: light up for anything
        Condition first = Ties.sort(level, pos, state) == Ties.Sort.PORT || !port.takesCondition() ? null : new Condition(Term.EACH, Op.MORE, Term.of(0));
        return add(pos, KnotKind.TIE, new Tie.Settings(sends, first, List.of(), false).text());
    }

    private Knot add(BlockPos pos, KnotKind kind, String set) {
        pos = pos.immutable();
        Tie tie = kind == KnotKind.TIE ? new Tie(Tie.Settings.parse(set)) : kind == KnotKind.SENSOR ? new Tie(Tie.Settings.parse(KnotKind.TIE.fresh())) : null;
        Knot k = new Knot(pos, kind, graph.put(Spot.key(pos), tie != null ? tie : brain(kind, set, false)), tie);
        k.set = k.first = set;
        if (kind == KnotKind.SENSOR) k.sense = Sense.parse(set);
        knots.put(Spot.key(pos), k);
        if (tie != null) lookers.add(k);
        setDirty();
        return k;
    }

    private static SignalGraph.Brain brain(KnotKind kind, String set, boolean on) {
        return switch (kind) {
            case CALCULATOR -> Calculator.parse(set);
            case COMPARER -> new Comparer(Comparer.Settings.parse(set), on);
            case CONSTANT -> Constant.parse(set);
            case TIE, SENSOR -> throw new IllegalArgumentException();
        };
    }

    /** Sets a block anew. False if the settings are no good for it. */
    boolean set(Knot k, String set) {
        if (!k.kind.good(set)) return false;
        if (set.equals(k.set)) return true;
        k.set = set;
        switch (k.kind) {
            case TIE -> {
                k.tie.set(Tie.Settings.parse(set));
                graph.wake(k.node);
                k.look = 0;
            }
            case SENSOR -> {
                k.sense = Sense.parse(set);
                k.passed = null;
                k.look = 0;
            }
            default -> graph.put(k.node.id, brain(k.kind, set, k.node.brain() instanceof Comparer c && c.on()));
        }
        setDirty();
        return true;
    }

    /** As {@link #set}, for what a player does: a board shows at once whether it is switched on. */
    boolean change(Knot k, String set) {
        if (!set(k, set)) return false;
        BlockState s = level.getBlockState(k.pos);
        if (k.kind == KnotKind.CONSTANT && s.getBlock() instanceof LogicBlock) level.setBlock(k.pos, s.setValue(LogicBlock.ON, set.startsWith("1")), SHOW);
        return true;
    }

    enum Done { TIED, TAKEN, GIFT_TAKEN }

    /** Ties two blocks together, or takes that cable off if it is there. */
    Done toggle(int color, Knot a, int sideA, Knot b, int sideB) {
        boolean there = graph.linked(color, a.node.id, sideA, b.node.id, sideB), gift = there && gifts.remove(Cord.of(color, a.node.id, sideA, b.node.id, sideB));
        if (there) graph.unlink(color, a.node.id, sideA, b.node.id, sideB);
        else graph.link(color, a.node.id, sideA, b.node.id, sideB);
        touched(a);
        touched(b);
        a.look = b.look = Math.min(a.look, time);
        // Also those that hear nothing new have to be told that they are on a cable now, or no longer
        graph.wake(a.node);
        graph.wake(b.node);
        setDirty();
        if (there) {
            tidy(a);
            tidy(b);
        }
        return !there ? Done.TIED : gift ? Done.GIFT_TAKEN : Done.TAKEN;
    }

    /** A block that isn't made for cables needs no place here without one, unless the player has set something already. */
    void tidy(Knot k) {
        if (k.kind != KnotKind.TIE || k.node.cables() > 0) return;
        if (k.set.equals(k.first)) remove(k);
        else tell(k);
    }

    /** Takes a block away with all its cables. Returns how many there were of each colour. */
    int[] remove(Knot k) {
        int[] n = cut(k);
        if (knots.remove(k.node.id) == null) return n;
        graph.remove(k.node.id);
        lookers.remove(k);
        late.remove(k);
        if (k.kind == KnotKind.TIE && !k.toldMet && Chunks.there(level, k.pos, NEAR)) {
            SignalPort port = Ties.port(level, k.pos);
            if (port != null) port.conditionChanged(true);
        }
        setDirty();
        return n;
    }

    /** Takes all cables off a block. Returns how many there were of each colour, without those nobody paid for. */
    int[] cut(Knot k) {
        int[] n = new int[SignalGraph.COLORS];
        List<long[]> ends = new ArrayList<>();
        k.node.cables((color, side, other, otherSide) -> ends.add(new long[] {color, side, other, otherSide}));
        touched(k);
        List<Knot> left = new ArrayList<>();
        for (long[] e : ends) {
            if (!graph.unlink((int) e[0], k.node.id, (int) e[1], e[2], (int) e[3])) continue;
            if (!gifts.remove(Cord.of((int) e[0], k.node.id, (int) e[1], e[2], (int) e[3]))) n[(int) e[0]]++;
            Knot o = knots.get(e[2]);
            if (o != null && o != k) left.add(o);
        }
        for (Knot o : left) {
            touched(o);
            if (knots.get(o.node.id) == o) tidy(o);
        }
        if (!ends.isEmpty()) setDirty();
        return n;
    }

    /** The cables of this block have to be sent again. */
    private void touched(Knot k) {
        versions.addTo(ChunkPos.asLong(k.pos), 1);
        // A cable is sent with one of its ends, which may be the other one
        k.node.cables((color, side, other, otherSide) -> versions.addTo(ChunkPos.asLong(Spot.of(other)), 1));
        sync.hurry = true;
    }

    /** It was turned, so its studs are elsewhere. */
    void turned(BlockPos pos) {
        Knot k = knot(pos);
        if (k != null) {
            touched(k);
            k.look = 0;
        }
    }

    // ------------------------------------------------------------------ every tick

    static void tickAll(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally()) return;
        for (ServerLevel level : server.getAllLevels()) of(level).tick();
    }

    private void tick() {
        time++;
        for (int i = lookers.size() - 1; i >= 0; i--) {
            // One look may take several blocks away, when the last cable goes with the first
            if (i < lookers.size() && time >= lookers.get(i).look) look(lookers.get(i));
        }
        graph.tick();
        if (!stirred.isEmpty()) {
            // Told in the order of their places, so a works does the same every time
            if (stirred.size() > 1) stirred.sort(Comparator.comparingLong(k -> k.node.id));
            for (int i = 0; i < stirred.size(); i++) {
                Knot k = stirred.get(i);
                k.listed = false;
                if (knots.get(k.node.id) != k) continue;
                if (k.kind != KnotKind.COMPARER) tell(k);
                else if (Chunks.there(level, k.pos, NEAR)) LogicBlock.show(level, k.pos, (Comparer) k.node.brain());
                else late.add(k);
            }
            stirred.clear();
        }
        if (!late.isEmpty() && time % AWAY == 0) {
            for (Knot k : List.copyOf(late)) {
                if (!Chunks.there(level, k.pos, NEAR)) continue;
                late.remove(k);
                LogicBlock.show(level, k.pos, (Comparer) k.node.brain());
            }
        }
        if (graph.thoughts() > 0) setDirty();
        if (sync.hurry || time % 10 == 0) sync.send(level, this);
    }

    private final In.Pad pad = new In.Pad();

    /** Its land, or that of the block it looks at, isn't there. What it said last stays on the cable, but for things that only went by. */
    private void away(Knot k) {
        k.told = NOBODY;
        pad.clear();
        if (k.kind == KnotKind.SENSOR && k.sense.mode() == Sense.Mode.PASSING) {
            k.passed = null;
            say(k, AWAY);
        }
        k.look = time + AWAY;
    }

    /** Reads what a block has to say, and sees whether it is still there. */
    private void look(Knot k) {
        if (!Chunks.there(level, k.pos, NEAR)) {
            away(k);
            return;
        }
        BlockState state = level.getBlockState(k.pos);
        if (k.kind == KnotKind.SENSOR) {
            if (!(state.getBlock() instanceof SensorBlock)) {
                Cables.pop(level, k.pos, remove(k));
                return;
            }
            // Waiting for a chunk would stop the whole game: it looks again when that has come
            int wait = Reads.sense(level, k.pos.relative(state.getValue(SensorBlock.FACING)), state.getValue(SensorBlock.FACING).getOpposite(), k, pad);
            if (wait < 0) {
                away(k);
                return;
            }
            say(k, wait);
            boolean on = !k.node.next().isEmpty();
            if (state.getValue(SensorBlock.ON) != on) level.setBlock(k.pos, state.setValue(SensorBlock.ON, on), SHOW);
            return;
        }
        SignalPort port = Ties.port(level, k.pos);
        if (port == null) {
            // Broken, or something else stands there now: whoever strung the cables gets them back
            Cables.pop(level, k.pos, remove(k));
            return;
        }
        k.tie.curious = port.hearsAll();
        Ties.Sort sort = Ties.sort(level, k.pos, state);
        if (k.tie.set().send()) port.writeSignals(pad::add);
        say(k, sort == Ties.Sort.PORT ? Math.max(1, port.signalsEvery()) : Ties.LOOK_EVERY);
        // Another block entity than last time, or none since its chunk came back: it doesn't know yet
        Object now = level.getBlockEntity(k.pos);
        if (now != k.told) tell(k);
        if (sort != Ties.Sort.PORT) Ties.drive(level, k.pos, sort, k.tie, k.tie.curious ? graph.heard(k.node, SignalGraph.IN) : Signals.NONE, time);
    }

    private void say(Knot k, int wait) {
        Signals words = pad.done();
        k.tie.words(words);
        graph.say(k.node, words);
        // Spread out, but the same way each time the game runs
        k.look = time + (wait <= 1 || k.look > 0 ? wait : 1 + Math.floorMod(k.pos.hashCode(), wait));
    }

    /** Lets a block know whether its condition is met, if that is news. */
    private void tell(Knot k) {
        // Away: the next look finds that it hasn't been told
        if (!Chunks.there(level, k.pos, NEAR)) return;
        SignalPort port = Ties.port(level, k.pos);
        if (port == null) return;
        Object now = level.getBlockEntity(k.pos);
        boolean met = met(k), fresh = now != k.told;
        if (met != k.toldMet || fresh && !met) port.conditionChanged(met);
        k.told = now;
        k.toldMet = met;
        k.tie.curious = port.hearsAll();
        if (k.tie.curious) port.readSignals(graph.heard(k.node, SignalGraph.IN));
    }

    // ------------------------------------------------------------------ plans

    /** How a block is set and where its cables go, for a plan or for putting it back; null if there is nothing to tell. */
    @Nullable
    public static CompoundTag copy(ServerLevel level, BlockPos pos) {
        SignalWorld w = of(level);
        Knot k = w.knot(pos);
        if (k == null || k.node.cables() == 0 && k.set.equals(k.first)) return null;
        CompoundTag tag = new CompoundTag();
        tag.putString("set", k.set);
        if (k.node.cables() > 0) {
            ListTag cables = new ListTag();
            k.node.cables((color, side, other, otherSide) -> {
                BlockPos o = Spot.of(other).subtract(pos);
                CompoundTag c = new CompoundTag();
                c.putIntArray("to", new int[] {o.getX(), o.getY(), o.getZ(), color, side, otherSide});
                cables.add(c);
            });
            tag.put("cables", cables);
            tag.putIntArray("knobs", k.knobs);
        }
        return tag;
    }

    /**
     * Sets a block that was just built as {@link #copy} found another one, and ties its cables to those of its neighbours that are there already;
     * the others tie theirs when their turn comes. {@code turn} turns a step between two blocks (and a knob) the way the plan was turned.
     */
    public static void paste(ServerLevel level, BlockPos pos, CompoundTag tag, UnaryOperator<BlockPos> turn) {
        SignalWorld w = of(level);
        Knot k = w.make(pos);
        if (k == null) return;
        if (k.kind.good(tag.getString("set"))) w.set(k, tag.getString("set"));
        int[] knobs = tag.getIntArray("knobs");
        for (int c = 0; c < SignalGraph.COLORS && c < knobs.length; c++) if (knobs[c] != 0) k.knobs[c] = Cables.turned(knobs[c], turn);
        ListTag cables = tag.getList("cables", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(64, cables.size()); i++) {
            int[] to = cables.getCompound(i).getIntArray("to");
            if (to.length != 6 || (to[3] | to[4] | to[5]) >>> 1 != 0) continue;
            BlockPos step = turn.apply(new BlockPos(to[0], to[1], to[2])), other = pos.offset(step);
            if (!Chunks.there(level, other) || !other.closerThan(pos, Cables.LONGEST + 0.5) && !Cables.posts(level, pos, other)) continue;
            Knot o = step.equals(BlockPos.ZERO) ? k : w.make(other);
            if (o == null || w.graph.linked(to[3], k.node.id, to[4], o.node.id, to[5]) || o == k && to[4] == to[5]) continue;
            w.toggle(to[3], k, to[4], o, to[5]);
            w.gifts.add(Cord.of(to[3], k.node.id, to[4], o.node.id, to[5]));
        }
        w.tidy(k);
    }

    // ------------------------------------------------------------------ saving

    private static CompoundTag write(Signals s) {
        CompoundTag tag = new CompoundTag();
        s.forEach(tag::putInt);
        return tag;
    }

    private static Signals read(CompoundTag tag) {
        In.Pad p = new In.Pad();
        for (String k : tag.getAllKeys()) p.add(k, tag.getInt(k));
        return p.done();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        List<Long> cables = new ArrayList<>();
        for (SignalGraph.Node n : graph.nodes()) {
            Knot k = knots.get(n.id);
            CompoundTag t = new CompoundTag();
            Spot.put(t, "at", k.pos);
            t.putByte("kind", (byte) k.kind.ordinal());
            t.putString("set", k.set);
            if (!k.first.equals(k.set)) t.putString("first", k.first);
            if (k.knobs[0] != 0 || k.knobs[1] != 0) t.putIntArray("knobs", k.knobs);
            if (!n.said().isEmpty()) t.put("said", write(n.said()));
            if (!n.next().equals(n.said())) t.put("next", write(n.next()));
            if (n.brain() instanceof Comparer c && c.on()) t.putBoolean("on", true);
            list.add(t);
            n.cables((color, side, other, otherSide) -> {
                // Both ends tell of it: write it down once
                if (other < n.id || other == n.id && otherSide < side) return;
                cables.add(n.id);
                cables.add(other);
                cables.add((long) (color | side << 1 | otherSide << 2 | (gifts.contains(Cord.of(color, n.id, side, other, otherSide)) ? 8 : 0)));
            });
        }
        tag.put("knots", list);
        tag.putLongArray("cables", Spots.out(cables.stream().mapToLong(Long::longValue).toArray()));
        return tag;
    }

    private static SignalWorld load(CompoundTag tag, HolderLookup.Provider registries) {
        SignalWorld w = new SignalWorld();
        ListTag list = tag.getList("knots", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            KnotKind kind = KnotKind.byId(t.getByte("kind"));
            String set = t.getString("set");
            Knot k = w.add(Spot.get(t, "at"), kind, kind.good(set) ? set : kind.fresh());
            if (t.contains("first")) k.first = t.getString("first");
            int[] knobs = t.getIntArray("knobs");
            if (knobs.length == k.knobs.length) System.arraycopy(knobs, 0, k.knobs, 0, knobs.length);
            if (t.getBoolean("on")) w.graph.put(k.node.id, brain(kind, k.set, true));
            if (t.contains("said")) w.graph.restore(k.node, read(t.getCompound("said")));
            if (t.contains("next")) w.graph.say(k.node, read(t.getCompound("next")));
            if (k.tie != null) k.tie.words(k.node.next());
        }
        long[] cables = Spots.in(tag.getLongArray("cables"));
        for (int i = 0; i + 2 < cables.length; i += 3) {
            int bits = (int) cables[i + 2];
            if (!w.graph.link(bits & 1, cables[i], bits >> 1 & 1, cables[i + 1], bits >> 2 & 1)) continue;
            if ((bits & 8) != 0) w.gifts.add(Cord.of(bits & 1, cables[i], bits >> 1 & 1, cables[i + 1], bits >> 2 & 1));
            w.versions.put(ChunkPos.asLong(Spot.of(cables[i])), 1);
            w.versions.put(ChunkPos.asLong(Spot.of(cables[i + 1])), 1);
        }
        w.setDirty(false);
        return w;
    }

    /** All cables that are sent with a chunk: those whose lower end is in it. */
    void cablesOf(long chunk, CableSync.Sink out) {
        // Few chunks have any, and it is only asked when one changed
        for (Knot k : knots.values()) {
            if (ChunkPos.asLong(k.pos) != chunk) continue;
            k.node.cables((color, side, other, otherSide) -> {
                if (other < k.node.id || other == k.node.id && otherSide < side) return;
                Knot o = knots.get(other);
                if (o != null) out.cable(k, color, side, o, otherSide);
            });
        }
    }
}
