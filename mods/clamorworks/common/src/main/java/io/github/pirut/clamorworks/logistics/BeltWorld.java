package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Spot;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * All belts of one level: the graph, and what keeps clients' copies of it true.
 *
 * <p>Server and client run the same simulation. It is exact and only depends on what lies on the belts, so a client that
 * starts from the same contents at the same tick needs no more messages until something other than the belts themselves
 * (an arm, a player, a new belt) changes them. So every message says at which tick of the server's simulation it was
 * true, and the client runs its own a few ticks behind and applies each one at exactly that tick. Cells that had something
 * changed are sent whole; moving ones are sent again every few seconds in case a client missed something, such as items
 * that came in from belts it doesn't have.
 */
public final class BeltWorld {
    /** Ticks between two messages about changes to one cell, in the long run; this many may come at once. */
    private static final int SEND_GAP = 4, SEND_BURST = 3;
    private static final int REFRESH_EVERY = 60;
    /** How far off items may be before a client that has run ahead of a message is put right, in belt units. */
    private static final int TOLERANCE = 24;
    /** Ticks a client tries to stay behind, so that messages come in time. A new belt's block is sent a tick after the message about it. */
    private static final int BEHIND = 3;
    /** A client this many ticks off starts over instead of catching up. */
    private static final int LOST = 40;

    private static final Map<Level, BeltWorld> SERVER = new IdentityHashMap<>(), CLIENT = new IdentityHashMap<>();

    private static final class Area {
        final ChunkPos chunk;
        final List<BeltBlockEntity> belts = new ArrayList<>();

        Area(BlockPos in) {
            chunk = new ChunkPos(in);
        }
    }

    /** @param filter a divider's, when the whole block entity was sent, and then also {@code rules}; null if only what lies on it */
    private record Arrival(long tick, BlockPos pos, BeltLoad load, @Nullable ItemStack filter, int rules) {}

    private final Level level;
    private final BeltGraph<ItemStack> graph = new BeltGraph<>();
    private final Long2ObjectOpenHashMap<Area> areas = new Long2ObjectOpenHashMap<>();
    /** Server: ticks simulated. Client: the server tick the local copy is at. */
    private long ticks;

    /** Server: belts whose slope or curve has to be looked at again. */
    private LongOpenHashSet reshape = new LongOpenHashSet();
    /** The same, but what lies next to them isn't loaded yet. */
    private final LongOpenHashSet waiting = new LongOpenHashSet();

    // Client
    private boolean started, held;
    private int hold;
    private final List<Arrival> arrivals = new ArrayList<>();
    /** How early messages came lately, at worst. */
    private long margin = Long.MAX_VALUE;
    private int marginAge;

    private BeltWorld(Level level) {
        this.level = level;
    }

    public static BeltWorld of(Level level) {
        return (level instanceof ServerLevel ? SERVER : CLIENT).computeIfAbsent(level, BeltWorld::new);
    }

    /** The belt at a place, or null. */
    @Nullable
    public BeltGraph.Cell<ItemStack> cell(int x, int y, int z) {
        return graph.get(x, y, z);
    }

    /** Server: how many ticks the belts have run. Client: which of those ticks the picture here has got to. */
    public long ticks() {
        return ticks;
    }

    // ------------------------------------------------------------------ cells

    BeltGraph.Cell<ItemStack> add(BeltBlockEntity be, BeltGraph.Spec spec) {
        BlockPos p = be.getBlockPos();
        // Never share a cell with a block entity that is about to go
        if (graph.get(p.getX(), p.getY(), p.getZ()) != null) graph.remove(p.getX(), p.getY(), p.getZ());
        BeltGraph.Cell<ItemStack> cell = graph.put(p.getX(), p.getY(), p.getZ(), spec);
        long key = Chunks.piece(level, p);
        Area area = areas.get(key);
        if (area == null) areas.put(key, area = new Area(p));
        be.slot = area.belts.size();
        area.belts.add(be);
        return cell;
    }

    void remove(BeltBlockEntity be) {
        BlockPos p = be.getBlockPos();
        long key = Chunks.piece(level, p);
        Area area = areas.get(key);
        if (area == null || be.slot < 0 || be.slot >= area.belts.size() || area.belts.get(be.slot) != be) return;
        BeltBlockEntity last = area.belts.remove(area.belts.size() - 1);
        if (last != be) {
            area.belts.set(be.slot, last);
            last.slot = be.slot;
        }
        be.slot = -1;
        if (area.belts.isEmpty()) areas.remove(key);
        // Another block entity may have been put in this one's place already
        if (graph.get(p.getX(), p.getY(), p.getZ()) == be.cell()) graph.remove(p.getX(), p.getY(), p.getZ());
    }

    void respec(BeltBlockEntity be, BeltGraph.Spec spec) {
        BlockPos p = be.getBlockPos();
        graph.put(p.getX(), p.getY(), p.getZ(), spec);
    }

    /** Server: a belt at this position came, went or turned, so it and those around it may need another shape. */
    void changedAround(BlockPos pos) {
        reshape.add(Spot.key(pos));
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos side = pos.relative(d);
            for (int dy = -1; dy <= 1; dy++) reshape.add(Spot.key(side.above(dy)));
        }
        reshape.add(Spot.key(pos.below()));
    }

    // ------------------------------------------------------------------ server

    static void tickServer(MinecraftServer server) {
        boolean run = server.tickRateManager().runsNormally();
        for (ServerLevel level : server.getAllLevels()) {
            BeltWorld world = SERVER.get(level);
            if (world != null) world.serverTick(level, run);
        }
    }

    static void clear() {
        SERVER.clear();
    }

    private void serverTick(ServerLevel level, boolean run) {
        if (!waiting.isEmpty() && ticks % 20 == 0) {
            reshape.addAll(waiting);
            waiting.clear();
        }
        if (!reshape.isEmpty()) reshape(level);
        // Before the belts move: what an arm does to one cell this tick moves others up with it, which clients can work out themselves
        send(level);
        if (run) {
            graph.tick();
            ticks++;
        }
    }

    private void send(ServerLevel level) {
        BeltSync out = new BeltSync(level, ticks);
        List<BeltBlockEntity> louder = new ArrayList<>();
        // Nothing in here may load land or tell neighbours: belts that come or go would change the map under our feet
        for (Area area : areas.values()) {
            List<ServerPlayer> players = null;
            boolean active = false;
            for (int i = 0; i < area.belts.size(); i++) {
                BeltBlockEntity be = area.belts.get(i);
                BeltGraph.Cell<ItemStack> cell = be.cell();
                int count = cell.count(0) + cell.count(1);
                boolean moving = count > 0 && (cell.count(0) > 0 && cell.moving(0) || cell.count(1) > 0 && cell.moving(1));
                if (moving) {
                    be.settled = false;
                    active = true;
                }
                int version = cell.version(), now = (int) ticks;
                boolean send = false, changed = version != be.sentVersion;
                if (changed) {
                    active = true;
                    int credit = Math.max(be.sentTick, now - SEND_GAP * SEND_BURST);
                    send = now - credit >= SEND_GAP;
                    if (send) be.sentTick = credit + SEND_GAP;
                } else if (!be.settled && (now + be.hashCode() & 0x7FFFFFFF) % REFRESH_EVERY == 0) {
                    send = true;
                    be.settled = !moving;
                }
                if (listen(level, be, now)) louder.add(be);
                if (!send) {
                    be.waited = changed;
                    continue;
                }
                be.sentVersion = version;
                if (players == null) players = Sync.watching(level, area.chunk);
                if (players.isEmpty()) continue;
                out.add(players, be.getBlockPos(), cell);
                // If the message had to wait, what was on it may have run on since the change
                BeltGraph.Cell<ItemStack> next = changed && be.waited ? cell.next() : null;
                if (next != null) out.add(players, new BlockPos(next.x, next.y, next.z), next);
            }
            if (active) Chunks.changed(level, area.belts.get(0).getBlockPos());
        }
        out.send();
        for (BeltBlockEntity be : louder) if (!be.isRemoved()) level.updateNeighbourForOutputSignal(be.getBlockPos(), be.getBlockState().getBlock());
    }

    /** Comparators are only told when there is one: nearly no belt has any, and contents change all the time. True if there is news for one. */
    private static boolean listen(ServerLevel level, BeltBlockEntity be, int now) {
        if (be.askListeners || (now + be.hashCode() & 0x7FFFFFFF) % 40 == 7) {
            be.askListeners = false;
            be.listened = false;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos p = be.getBlockPos().relative(d);
                BlockState s = Chunks.state(level, p);
                if (s != null && s.isRedstoneConductor(level, p)) s = Chunks.state(level, p.relative(d));
                be.listened |= s != null && s.is(Blocks.COMPARATOR);
            }
        }
        if (!be.listened) return false;
        int signal = be.fullness();
        if (signal == be.signal) return false;
        be.signal = signal;
        return true;
    }

    /** Building reaches clients a little sooner or later than it happened to the belts here: tells them what lay around it. */
    private static void resend(ServerLevel level, BlockPos pos) {
        if (Chunks.entity(level, pos) instanceof BeltBlockEntity be) be.sentVersion = -1;
    }

    private static boolean surrounded(ServerLevel level, BlockPos pos) {
        for (Direction d : Direction.Plane.HORIZONTAL) if (!Chunks.there(level, pos.relative(d))) return false;
        // Slopes ask what lies a block higher and lower beside them: in tall worlds that may be missing by itself
        return !Lands.cubic(level) || Chunks.there(level, pos, 1);
    }

    private void reshape(ServerLevel level) {
        LongOpenHashSet todo = reshape;
        reshape = new LongOpenHashSet();
        for (long key : todo) {
            BlockPos pos = Spot.of(key);
            BlockState state = Chunks.state(level, pos);
            if (state == null) continue;
            if (state.getBlock() instanceof FlowBlock) resend(level, pos);
            if (state.getBlock() instanceof DiveBlock dive) {
                Direction facing = state.getValue(FlowBlock.FACING);
                for (int i = -dive.tier.reach - 1; i <= dive.tier.reach + 1; i++) resend(level, pos.relative(facing, i));
            }
            if (!(state.getBlock() instanceof BeltBlock)) continue;
            if (!surrounded(level, pos)) {
                // What it has to fit is still on its way
                waiting.add(key);
                continue;
            }
            BeltShape now = state.getValue(BeltBlock.SHAPE), want = FlowBlock.slope(level, pos, state.getValue(FlowBlock.FACING), now);
            if (want == BeltShape.STRAIGHT) {
                if (now.sloped()) {
                    // The graph can't tell the curve before it knows that this is flat
                    BeltBlock.setShape(level, pos, state, BeltShape.STRAIGHT);
                    state = level.getBlockState(pos);
                    now = BeltShape.STRAIGHT;
                }
                BeltGraph.Cell<ItemStack> cell = graph.get(pos.getX(), pos.getY(), pos.getZ());
                if (cell != null) want = BeltShape.of(cell.shape());
            }
            if (want != now) BeltBlock.setShape(level, pos, state, want);
        }
    }

    // ------------------------------------------------------------------ client

    /** Forgets every level but this one. */
    public static void keepClient(Level level) {
        CLIENT.keySet().removeIf(l -> l != level);
    }

    /** Contents of a cell as they were at a server tick. */
    void arrive(BlockPos pos, BeltLoad load, @Nullable ItemStack filter, int rules, long tick) {
        hear(tick);
        arrivals.add(new Arrival(tick, pos, load, filter, rules));
    }

    /** Client: a message from {@link BeltSync}. */
    public static void receive(Level level, CompoundTag tag) {
        BeltSync.receive(level, tag);
    }

    /** A message that was sent at this server tick has just come in. */
    void hear(long tick) {
        long early = tick - ticks;
        if (!started || early > LOST || early < -LOST) {
            started = true;
            ticks = tick - BEHIND;
            hold = 0;
            margin = Long.MAX_VALUE;
        } else {
            margin = Math.min(margin, early);
        }
    }

    /** Once per client tick while the game runs. */
    public void clientTick() {
        if (!level.tickRateManager().runsNormally()) {
            held = true;
            apply(Long.MAX_VALUE);
            return;
        }
        if (margin < 0) {
            // Messages come later than thought: wait for the server, and then stay a tick further behind
            hold = (int) Math.min(20, 1 - margin);
            margin = Long.MAX_VALUE;
            marginAge = 0;
        }
        held = hold > 0;
        if (held) {
            hold--;
        } else {
            step();
            boolean early = margin != Long.MAX_VALUE && margin > BEHIND + 1;
            // A game that stood still for a moment comes back far behind, and shouldn't show old news for long
            if (++marginAge > (early && margin > BEHIND + 5 ? 10 : 100)) {
                if (early) for (long i = margin - BEHIND; i > 0; i--) step();
                margin = Long.MAX_VALUE;
                marginAge = 0;
            }
        }
    }

    private void step() {
        apply(ticks);
        graph.tick();
        ticks++;
    }

    private void apply(long upTo) {
        if (arrivals.isEmpty()) return;
        for (Iterator<Arrival> it = arrivals.iterator(); it.hasNext(); ) {
            Arrival a = it.next();
            if (a.tick > upTo) continue;
            it.remove();
            BeltGraph.Cell<ItemStack> cell = graph.get(a.pos.getX(), a.pos.getY(), a.pos.getZ());
            if (a.filter != null && level.getBlockEntity(a.pos) instanceof BeltBlockEntity be) {
                be.filterArrived(a.filter);
                be.rulesArrived(a.rules);
            }
            if (cell != null) putRight(cell, a.load, (int) Math.max(0, Math.min(20, ticks - a.tick)));
        }
    }

    /**
     * Makes a cell like the server's. Items that are already where they should be are left alone, so nothing twitches: nearly always
     * that is all but the one that was put on or taken off.
     *
     * @param late ticks that passed here since the contents were true. At 0 they must match to the unit, or the two would drift apart
     *             at the next divider; else what is a little off, or may have crossed an edge since, is no mistake
     */
    private static void putRight(BeltGraph.Cell<ItemStack> cell, BeltLoad load, int late) {
        int slack = late == 0 ? 0 : TOLERANCE + late * cell.spec.speed();
        for (int lane = 0; lane < 2; lane++) {
            int[] pos = load.pos[lane];
            List<ItemStack> items = load.items.get(lane);
            List<Integer> missing = null;
            int i = 0, j = 0;
            while (i < pos.length || j < cell.count(lane)) {
                int have = j < cell.count(lane) ? cell.pos(lane, j) : Integer.MIN_VALUE;
                if (i < pos.length) {
                    if (have != Integer.MIN_VALUE && Math.abs(have - pos[i]) <= slack && ItemStack.isSameItemSameComponents(cell.item(lane, j), items.get(i))) {
                        i++;
                        j++;
                        continue;
                    }
                    if (pos[i] > have) {
                        boolean passedOn = late > 0 && pos[i] >= cell.length() - slack;
                        if (!passedOn) {
                            if (missing == null) missing = new ArrayList<>();
                            missing.add(i);
                        }
                        i++;
                        continue;
                    }
                }
                if (late > 0 && have <= slack) j++;
                else cell.take(lane, j);
            }
            if (missing == null) continue;
            boolean fits = true;
            for (int k : missing) fits = fits && pos[k] < BeltGraph.UNIT && cell.insert(lane, pos[k], items.get(k));
            if (!fits) cell.set(lane, pos, items);
        }
        if (cell.phase() != load.phase) cell.phase(load.phase);
    }

    // ------------------------------------------------------------------ for the renderers

    /** Use in place of the partial tick for anything on a belt: the belts here may stand still for a tick to let the server catch up. */
    public float partial(float partialTick) {
        return held ? 1 : partialTick;
    }

    /** The moment the picture is at, in server ticks: what moves with the belts (their surface, arms) goes by this. */
    public double clock(float partialTick) {
        return ticks - 1 + (held ? 1 : partialTick);
    }

    static void blockChanged(Level level, BlockPos pos) {
        if (level instanceof ServerLevel) of(level).changedAround(pos);
    }

    /** setBlock flags for a change of looks alone: clients hear of it, neighbours don't. */
    static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
}
