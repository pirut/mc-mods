package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Kind;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Net;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Tower;
import io.github.pirut.clamorworks.core.drone.Vigil;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.drone.ItemKey;
import io.github.pirut.clamorworks.drone.Whose;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Awake;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Spot;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Building from the map: see {@link Remote}, which says who does what.
 *
 * <p>Land is loaded for two reasons only. For an order, what it touches, until it has been written down: one order of a player at a time, a few
 * of all players, and no longer than {@link #PATIENCE}. And for the work itself, the squares of the towers that do it, until all of it is done, or
 * nothing has happened for {@link Vigil#IDLE}, and never more than the settings allow.
 */
final class RemoteWork implements Remote.Hands {
    private static final TicketType<ChunkPos> ORDER = TicketType.create("clamorworks_plan", Comparator.comparingLong(ChunkPos::toLong), 60),
            WORK = TicketType.create("clamorworks_drones", Comparator.comparingLong(ChunkPos::toLong), 100);
    /** Orders whose land is being loaded at the same time, and ticks until one is given up. */
    private static final int AT_ONCE = 3, PATIENCE = 600;
    private static final int KEEP_EVERY = 20;
    /** Blocks over the ground that a box reaches at most, in the open and under a roof; and pieces of land that what is taken back may lie in. */
    private static final int HIGH = 64, LOW = 32, MOST_BACK = 256;
    /** What is missing is listed up to this many kinds. */
    private static final int LISTED = 8;
    /** Blocks in a box that are looked through to say what would come of an order. */
    private static final int MOST_LOOKED = 300_000;
    /** What one player asks for may take a twentieth of the server's time: after something that took this many nanoseconds they wait a tick. */
    private static final long TICK_FOR = 2_500_000;

    // ------------------------------------------------------------------ one after the other

    /** Something that waits for its land. */
    private static final class Job {
        final ServerPlayer by;
        final ServerLevel level;
        /** A place in every piece of land it takes; null as long as that isn't known. */
        final Supplier<List<BlockPos>> where;
        final Runnable run;
        final Consumer<Component> then;
        List<BlockPos> land;
        long until = Long.MIN_VALUE;

        Job(ServerPlayer by, ServerLevel level, Supplier<List<BlockPos>> where, Runnable run, Consumer<Component> then) {
            this.by = by;
            this.level = level;
            this.where = where;
            this.run = run;
            this.then = then;
        }

        boolean ready() {
            if (land == null) land = where.get();
            return land != null && there(level, land);
        }
    }

    /** What a player last wanted to know, as long as it is too early to tell them. */
    private static final class Asked {
        final ServerPlayer by;
        Remote.Order order;
        final List<Consumer<Remote.Forecast>> then = new ArrayList<>();

        Asked(ServerPlayer by) {
            this.by = by;
        }
    }

    private static final Map<UUID, Job> JOBS = new LinkedHashMap<>();
    private static final Map<UUID, Asked> ASKED = new LinkedHashMap<>();
    /** From which tick on something is done for a player again. */
    private static final Map<UUID, Long> REST = new HashMap<>();

    static void clear() {
        JOBS.clear();
        ASKED.clear();
        REST.clear();
    }

    private static boolean rests(ServerPlayer p) {
        Long from = REST.get(p.getUUID());
        return from != null && p.server.getTickCount() < from;
    }

    private static void timed(ServerPlayer p, Runnable what) {
        long t = System.nanoTime();
        what.run();
        long ticks = (System.nanoTime() - t) / TICK_FOR;
        if (ticks > 0) REST.put(p.getUUID(), p.server.getTickCount() + ticks);
    }

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        int n = 0;
        for (Job j : new ArrayList<>(JOBS.values())) {
            if (j.by.hasDisconnected()) {
                JOBS.remove(j.by.getUUID());
                j.then.accept(Component.empty());
                continue;
            }
            if (rests(j.by) || ++n > AT_ONCE) continue;
            if (j.until == Long.MIN_VALUE) j.until = now + PATIENCE;
            if (j.ready()) {
                JOBS.remove(j.by.getUUID());
                timed(j.by, j.run);
            } else if (now > j.until) {
                JOBS.remove(j.by.getUUID());
                j.then.accept(warn(Txt.of("remote.no_land", "The land there didn't load. Try again")));
            } else if (j.land != null && (j.until - now) % 20 == 0) {
                load(j.level, j.by, j.land);
            }
        }
        for (Asked a : new ArrayList<>(ASKED.values())) if (a.by.hasDisconnected() || !rests(a.by)) answer(a);
        if (now % 1200 == 0) REST.values().removeIf(from -> from < now);
        if (now % KEEP_EVERY == 3) for (ServerLevel l : server.getAllLevels()) keep(l);
    }

    /** At once if its land is there, or else as soon as it is. */
    private static void when(Job j) {
        if (!rests(j.by) && j.ready()) timed(j.by, j.run);
        else JOBS.put(j.by.getUUID(), j);
    }

    /** True if this player has to wait for an earlier order. */
    private static boolean busy(ServerPlayer by, Consumer<Component> then) {
        if (!JOBS.containsKey(by.getUUID())) return false;
        then.accept(warn(Txt.of("remote.one", "One at a time: the last order is still on its way")));
        return true;
    }

    private static Component warn(MutableComponent line) {
        return line.withStyle(ChatFormatting.YELLOW);
    }

    // ------------------------------------------------------------------ land

    private static boolean there(ServerLevel level, List<BlockPos> land) {
        for (BlockPos p : land) if (!Chunks.there(level, p)) return false;
        return true;
    }

    /** For three seconds. */
    private static void load(ServerLevel level, ServerPlayer by, List<BlockPos> land) {
        LongOpenHashSet done = new LongOpenHashSet();
        for (BlockPos p : land) {
            ChunkPos c = new ChunkPos(p);
            if (done.add(c.toLong())) level.getChunkSource().addRegionTicket(ORDER, c, 0, c);
            Chunks.keep(level, List.of("clamorworks_plan", by.getUUID(), Chunks.piece(level, p)), 60, p, 0);
        }
    }

    /**
     * The land one has to see to tell how high the ground is: every chunk of a box and of what its edge reaches into. Where land is kept in cubes, those at
     * the ground; null while that is being worked out.
     */
    @Nullable
    private static List<BlockPos> ground(ServerLevel level, int[] box, boolean under, boolean[] asked) {
        List<BlockPos> out = new ArrayList<>(), unknown = new ArrayList<>();
        boolean cubic = Lands.cubic(level);
        for (int cx = box[0] - 3 >> 4; cx <= box[2] + 3 >> 4; cx++) {
            for (int cz = box[1] - 3 >> 4; cz <= box[3] + 3 >> 4; cz++) {
                int x = cx * 16 + 8, z = cz * 16 + 8, y = Lands.height(level, under ? Lands.BELOW : Lands.OPEN);
                if (!cubic) {
                    out.add(new BlockPos(x, y, z));
                    continue;
                }
                if (!under) {
                    y = Lands.ground(level, x, z, false);
                    if (y == Lands.NONE) {
                        unknown.add(new BlockPos(x, 0, z));
                        continue;
                    }
                }
                for (int up = -16; up <= 16; up += 16) out.add(new BlockPos(x, y + up, z));
            }
        }
        if (unknown.isEmpty()) return out;
        if (!asked[0]) {
            asked[0] = true;
            Util.backgroundExecutor().execute(() -> {
                for (BlockPos p : unknown) {
                    try {
                        Lands.ground(level, p.getX(), p.getZ(), true);
                    } catch (RuntimeException notNow) {
                        // Its map data is still on the way. The order waits, and gives up in the end
                    }
                }
            });
        }
        return null;
    }

    /** The land between two heights of a box: nothing more than the ground where land is kept in chunks. */
    private static List<BlockPos> body(ServerLevel level, int[] box, int from, int to) {
        List<BlockPos> out = new ArrayList<>();
        if (!Lands.cubic(level)) return out;
        for (int cx = box[0] - 3 >> 4; cx <= box[2] + 3 >> 4; cx++) {
            for (int cz = box[1] - 3 >> 4; cz <= box[3] + 3 >> 4; cz++) {
                for (int cy = from - 3 >> 4; cy <= to + 3 >> 4; cy++) out.add(new BlockPos(cx * 16 + 8, cy * 16 + 8, cz * 16 + 8));
            }
        }
        return out;
    }

    /** {x0, z0, x1, z1} of what an order is about; null if its plan is lost. */
    @Nullable
    private static int[] box(ServerPlayer by, Remote.Order o) {
        if (o.kind() != Remote.Kind.PASTE) return new int[] {Math.min(o.x0(), o.x1()), Math.min(o.z0(), o.z1()), Math.max(o.x0(), o.x1()), Math.max(o.z0(), o.z1())};
        PlanShape shape = Uploads.shape(by.server, o.plan());
        if (shape == null) return null;
        BlockPos c = Ghosts.corner(shape, new BlockPos(o.x0(), 0, o.z0()), o.turn());
        return new int[] {c.getX(), c.getZ(), c.getX() + o.turn().width(shape.sx, shape.sz) - 1, c.getZ() + o.turn().depth(shape.sx, shape.sz) - 1};
    }

    /** Which of the level's lands an order is for. */
    private static int part(Remote.Order o) {
        return o.under() && Lands.cubic(o.level()) ? Lands.BELOW : Lands.OPEN;
    }

    /** The height of its bottom layer, once its ground is there; NONE if there is no ground. */
    private static int bottom(Remote.Order o, int[] box) {
        if (o.y() != Remote.AUTO) return o.y();
        int y = o.kind() == Remote.Kind.PASTE ? Surface.most(o.level(), box, o.under()) : Surface.lowest(o.level(), box, o.under());
        return y == Surface.NONE ? y : y + o.lift();
    }

    /** The height of its top layer. */
    private static int top(ServerPlayer by, Remote.Order o, int[] box, int y) {
        if (o.kind() != Remote.Kind.PASTE) return Surface.highest(o.level(), box, o.under(), y, o.under() ? LOW : HIGH);
        PlanShape shape = Uploads.shape(by.server, o.plan());
        return shape == null ? y : y + shape.sy - 1;
    }

    // ------------------------------------------------------------------ orders

    @Override
    public void order(ServerPlayer by, Remote.Order o, Consumer<Component> then) {
        if (busy(by, then)) return;
        int[] box = box(by, o);
        if (box == null) {
            then.accept(lost());
            return;
        }
        boolean[] asked = {false};
        when(new Job(by, o.level(), () -> ground(o.level(), box, o.under(), asked), () -> {
            if (o.kind() == Remote.Kind.ERASE) {
                then.accept(erase(by, o, box));
                return;
            }
            int y = bottom(o, box);
            if (y == Surface.NONE) {
                then.accept(warn(Txt.of("remote.no_ground", "There is no ground there")));
                return;
            }
            int top = top(by, o, box, y);
            when(new Job(by, o.level(), () -> body(o.level(), box, y, top), () -> then.accept(run(by, o, box, y, top)), then));
        }, then));
    }

    private static Component lost() {
        return warn(Txt.of("plan.lost", "This plan has faded: nobody used it for too long"));
    }

    /** Some time may have passed since they were asked. */
    private static boolean may(ServerPlayer by) {
        return !by.isSpectator() && by.mayBuild();
    }

    private static Component notYours() {
        return warn(Txt.of("plan.not_yours", "You may not build here"));
    }

    private static Component erase(ServerPlayer by, Remote.Order o, int[] box) {
        if (!may(by)) return notYours();
        return PlanNet.marked(Ghosts.Marker.ERASE, Ghosts.of(o.level()).erase(by, in(o, box)));
    }

    /** What lies in the box of an order, at any height of its land. */
    private static Predicate<BlockPos> in(Remote.Order o, int[] box) {
        int part = part(o);
        return p -> p.getX() >= box[0] && p.getX() <= box[2] && p.getZ() >= box[1] && p.getZ() <= box[3] && Lands.at(o.level(), p) == part;
    }

    /** All its land is there. */
    private static Component run(ServerPlayer by, Remote.Order o, int[] box, int y, int top) {
        if (!may(by)) return notYours();
        Ghosts all = Ghosts.of(o.level());
        if (o.kind() == Remote.Kind.PASTE) {
            PlanShape shape = Uploads.shape(by.server, o.plan());
            if (shape == null) return lost();
            Ghosts.Count n = all.paste(by, shape, new BlockPos(o.x0(), y, o.z0()), o.turn(), o.clear(), o.name(), true);
            return n.done() > 0 ? reached(by, o, box, PlanNet.pasted(n)) : PlanNet.pasted(n);
        }
        Ghosts.Marker how = marker(o.kind());
        int n = all.mark(by, new BlockPos(box[0], y, box[1]), new BlockPos(box[2], top, box[3]), how, false, true).done();
        if (n == 0 && how == Ghosts.Marker.TAKE_DOWN) return warn(Txt.of("remote.nothing", "Nothing in there that anybody built"));
        return n > 0 ? reached(by, o, box, PlanNet.marked(how, n)) : PlanNet.marked(how, n);
    }

    /** Adds to an answer that nobody will come, if that is so. */
    private static Component reached(ServerPlayer by, Remote.Order o, int[] box, Component text) {
        int side = DroneGrid.side(Whose.team(by.server, by.getUUID()), part(o));
        for (Tower<ItemKey> t : DroneLevel.of(o.level()).grid().towers()) if (t.team() == side && touches(t, box[0], box[1], box[2], box[3])) return text;
        return Component.empty().append(text).append(". ").append(warn(Txt.of("remote.no_tower", "No Drone Tower reaches it")));
    }

    private static Ghosts.Marker marker(Remote.Kind k) {
        return switch (k) {
            case UP -> Ghosts.Marker.UP;
            case TOP -> Ghosts.Marker.TOP;
            case LOWER -> Ghosts.Marker.DOWN;
            case ERASE -> Ghosts.Marker.ERASE;
            default -> Ghosts.Marker.TAKE_DOWN;
        };
    }

    @Override
    public void undo(ServerPlayer by, Consumer<Component> then) {
        if (busy(by, then)) return;
        if (!may(by)) {
            then.accept(notYours());
            return;
        }
        Ghosts.Order last = Ghosts.last(by);
        if (last == null) {
            then.accept(PlanNet.undone(0));
            return;
        }
        Ghosts all = last.in;
        ServerLevel level = all.level();
        List<BlockPos> land = new ArrayList<>();
        LongOpenHashSet pieces = new LongOpenHashSet();
        for (Set<BlockPos> some : List.of(last.built.keySet(), last.changed.keySet())) for (BlockPos p : some) if (pieces.add(Chunks.piece(level, p))) land.add(p);
        if (land.size() > MOST_BACK) {
            then.accept(warn(Txt.of("remote.too_far", "That is too spread out to take back from here")));
            return;
        }
        // From now on nobody builds on. What is there already can only be seen to once its land is
        int stopped = all.stop(last);
        when(new Job(by, level, () -> land, () -> then.accept(may(by) ? PlanNet.undone(stopped + all.back(by, last, last.far || !near(by, level, last))) : notYours()), then));
    }

    /** Whether a player is so close to an order that the towers there are awake because of them. */
    private static boolean near(ServerPlayer by, ServerLevel level, Ghosts.Order o) {
        return by.level() == level && by.getX() > o.x0 - 64 && by.getX() < o.x1 + 64 && by.getZ() > o.z0 - 64 && by.getZ() < o.z1 + 64;
    }

    // ------------------------------------------------------------------ what would come of it

    @Override
    public void look(ServerPlayer by, Remote.Order o, Consumer<Remote.Forecast> then) {
        Asked a = ASKED.computeIfAbsent(by.getUUID(), k -> new Asked(by));
        a.order = o;
        a.then.add(then);
        if (!rests(by)) answer(a);
    }

    /** Questions that came while it was too early get the answer to the last one: the plan has been moved on since. */
    private static void answer(Asked a) {
        ASKED.remove(a.by.getUUID());
        timed(a.by, () -> {
            Remote.Forecast f = a.by.hasDisconnected() ? Remote.Forecast.no(Component.empty()) : look(a.by, a.order);
            for (Consumer<Remote.Forecast> t : a.then) t.accept(f);
        });
    }

    private static Remote.Forecast look(ServerPlayer by, Remote.Order o) {
        int[] box = box(by, o);
        if (box == null) return Remote.Forecast.no(lost());
        ServerLevel level = o.level();
        Sum sum = new Sum(DroneLevel.of(level).grid(), DroneGrid.side(Whose.team(by.server, by.getUUID()), part(o)));
        if (o.kind() == Remote.Kind.ERASE) {
            int n = Ghosts.of(level).count(by, in(o, box));
            return new Remote.Forecast(null, o.y(), n, n, -1, -1, List.of(), 0, 0, 0);
        }
        List<BlockPos> ground = ground(level, box, o.under(), new boolean[] {true});
        boolean known = ground != null && there(level, ground);
        int y = known || o.y() != Remote.AUTO ? bottom(o, box) : Remote.AUTO;
        if (known && y == Surface.NONE) return Remote.Forecast.no(Txt.of("remote.no_ground", "There is no ground there"));
        int top = y == Remote.AUTO ? y : top(by, o, box, y);
        known = known && there(level, body(level, box, y, top));
        if (o.kind() == Remote.Kind.PASTE) return build(by, o, sum, y, known);
        if (!known || (long) (box[2] - box[0] + 1) * (box[3] - box[1] + 1) * (top - y + 1) > MOST_LOOKED) {
            return new Remote.Forecast(null, y, -1, percent(sum, box), -1, -1, List.of(), 0, builders(sum), 0);
        }
        Ghosts all = Ghosts.of(level);
        Ghosts.Marker how = marker(o.kind());
        for (BlockPos p : all.find(by, new BlockPos(box[0], y, box[1]), new BlockPos(box[2], top, box[3]), how, false, new int[1])) {
            Block to = how == Ghosts.Marker.TAKE_DOWN ? null : all.next(p, how);
            Parts.Cost cost = to == null ? null : Parts.cost(to.defaultBlockState());
            sum.add(p.getX(), p.getY(), p.getZ(), cost == null ? null : cost.item(), cost == null ? 1 : cost.count());
        }
        return sum.forecast(y, true);
    }

    private static Remote.Forecast build(ServerPlayer by, Remote.Order o, Sum sum, int y, boolean known) {
        ServerLevel level = o.level();
        PlanShape shape = Uploads.shape(by.server, o.plan());
        BlockState[] states = Ghosts.states(shape, o.turn());
        Ghosts all = Ghosts.of(level);
        // How high it lies makes no difference to what it takes, and little to the power
        BlockPos corner = Ghosts.corner(shape, new BlockPos(o.x0(), y == Remote.AUTO ? Lands.height(level, part(o)) : y, o.z0()), o.turn());
        for (int i = 0; i < shape.size(); i++) {
            BlockState want = states[shape.state(i)];
            Parts.Cost cost = want == null ? null : Parts.cost(want);
            if (cost == null) continue;
            BlockPos at = corner.offset(o.turn().x(shape.x(i), shape.z(i), shape.sx, shape.sz), shape.y(i), o.turn().z(shape.x(i), shape.z(i), shape.sx, shape.sz));
            if (known) {
                BlockState there = level.getBlockState(at);
                if (Parts.same(there, want)) {
                    sum.there++;
                    continue;
                }
                if (Lands.outside(level, at) || all.planned(by, at) || all.marked(by, at) || !o.clear() && !Ghosts.swaps(there, want) && !BlockWork.fits(level, at, want)) {
                    sum.blocked++;
                    continue;
                }
            }
            sum.add(at.getX(), at.getY(), at.getZ(), cost.item(), cost.count());
        }
        return sum.forecast(y, known);
    }

    /** Adds up what an order takes, net by net. */
    private static final class Sum {
        final DroneGrid<ItemKey> grid;
        final int side;
        /** Which net each column is in: most of them come many times. */
        final Map<Long, Net<ItemKey>> nets = new HashMap<>();
        final Map<Net<ItemKey>, Map<ItemKey, int[]>> needs = new LinkedHashMap<>();
        /** Under no tower. */
        final Map<ItemKey, int[]> loose = new LinkedHashMap<>();
        int blocks, reached, there, blocked;
        double x, y, z;

        Sum(DroneGrid<ItemKey> grid, int side) {
            this.grid = grid;
            this.side = side;
            // Has them sorted out if something changed
            grid.nets();
        }

        @Nullable
        Net<ItemKey> net(int px, int pz) {
            long column = ChunkPos.asLong(px, pz);
            Net<ItemKey> net = nets.get(column);
            if (net != null || nets.containsKey(column)) return net;
            Tower<ItemKey> t = grid.towerAt(px + 0.5, pz + 0.5, side);
            nets.put(column, net = t == null ? null : t.net());
            return net;
        }

        /** @param item null: taken down */
        void add(int px, int py, int pz, @Nullable ItemKey item, int n) {
            blocks++;
            x += px;
            y += py;
            z += pz;
            Net<ItemKey> net = net(px, pz);
            if (net != null) reached++;
            Map<ItemKey, int[]> into = net == null ? loose : needs.computeIfAbsent(net, k -> new LinkedHashMap<>());
            into.computeIfAbsent(item, k -> new int[1])[0] += n;
        }

        Remote.Forecast forecast(int height, boolean known) {
            Map<ItemKey, Integer> missing = new LinkedHashMap<>();
            double power = 0, k = Math.max(1, blocks);
            for (Map.Entry<Net<ItemKey>, Map<ItemKey, int[]>> e : needs.entrySet()) {
                Net<ItemKey> net = e.getKey();
                for (Map.Entry<ItemKey, int[]> i : e.getValue().entrySet()) {
                    ItemKey item = i.getKey();
                    int n = i.getValue()[0];
                    power += grid.quote(net, item, n, x / k, y / k, z / k);
                    if (item == null) continue;
                    // What other plans here will take isn't there for this one
                    int lacks = n - Math.max(0, net.stock(item) - net.due(item));
                    if (lacks > 0) missing.merge(item, lacks, Integer::sum);
                }
            }
            for (Map.Entry<ItemKey, int[]> i : loose.entrySet()) if (i.getKey() != null) missing.merge(i.getKey(), i.getValue()[0], Integer::sum);
            List<ItemStack> list = new ArrayList<>();
            missing.entrySet().stream().sorted((a, b) -> Integer.compare(b.getValue(), a.getValue())).limit(LISTED).forEach(e -> list.add(e.getKey().stack(e.getValue())));
            return new Remote.Forecast(null, height, blocks, reached, known ? there : -1, known ? blocked : -1, list, missing.size() - list.size(), builders(this), power);
        }
    }

    /** How much of a box towers reach, in percent. */
    private static int percent(Sum sum, int[] box) {
        int all = 0, in = 0, dx = Math.max(1, (box[2] - box[0]) / 16), dz = Math.max(1, (box[3] - box[1]) / 16);
        for (int x = box[0]; x <= box[2]; x += dx) {
            for (int z = box[1]; z <= box[3]; z += dz) {
                all++;
                Net<ItemKey> net = sum.net(x, z);
                if (net == null) continue;
                in++;
                sum.needs.computeIfAbsent(net, k -> new LinkedHashMap<>());
            }
        }
        return Math.round(100f * in / Math.max(1, all));
    }

    private static int builders(Sum sum) {
        int n = 0;
        for (Net<ItemKey> net : sum.needs.keySet()) n += net.drones(Kind.BUILDER);
        return n;
    }

    // ------------------------------------------------------------------ what goes on

    @Override
    public List<Remote.Work> works(ServerLevel level) {
        long now = level.getGameTime();
        List<Remote.Work> out = new ArrayList<>();
        for (Ghosts.Order o : Ghosts.of(level).orders.values()) {
            // Taken back before anything came of it, or done for a while: no news
            if (o.total <= 0 || o.left <= 0 && (o.moved == Long.MIN_VALUE || o.finished != Long.MIN_VALUE && now - o.finished > 1200)) continue;
            out.add(new Remote.Work(o.id, o.kind, o.name, o.by, o.x0, o.z0, o.x1, o.z1, o.total, Math.max(0, o.left), o.moved != Long.MIN_VALUE && now - o.moved < 200));
        }
        return out;
    }

    @Override
    public void planned(ServerLevel level, int x0, int z0, int x1, int z1, Remote.Cells out) {
        Ghosts all = Ghosts.of(level);
        all.ghostFeed.each(x0, z0, x1, z1, (x, z, v) -> out.cell(x, z, Remote.Kind.PASTE));
        all.markFeed.each(x0, z0, x1, z1, (x, z, v) -> out.cell(x, z, v == Ghosts.TAKE_DOWN ? Remote.Kind.TAKE_DOWN : Remote.Kind.UP));
    }

    // ------------------------------------------------------------------ towers that stay awake

    private static boolean touches(Tower<?> t, int x0, int z0, int x1, int z1) {
        return t.x + t.range >= x0 && t.x - t.range <= x1 + 1 && t.z + t.range >= z0 && t.z - t.range <= z1 + 1;
    }

    /** Keeps the towers awake that have work from the map to do, and those they need for it: see {@link Vigil}. */
    private static void keep(ServerLevel level) {
        Ghosts all = Ghosts.of(level);
        int most = AllSettings.DRONE_CHUNK_CAP.whole();
        if (all.orders.isEmpty() || most <= 0) return;
        DroneGrid<ItemKey> grid = DroneLevel.of(level).grid();
        grid.nets();
        Vigil<Ghosts.Order, Tower<ItemKey>> vigil = new Vigil<>(o -> o.watch, o -> o.far ? o.left : 0, o -> towers(level, grid, o), t -> {
            BlockPos at = Spot.of(t.id);
            return Vigil.chunk(at.getX() >> 4, at.getZ() >> 4);
        });
        Set<Tower<ItemKey>> awake = vigil.awake(all.orders.values(), most, level.getGameTime());
        for (Tower<ItemKey> t : awake) {
            ChunkPos c = new ChunkPos(Spot.of(t.id));
            level.getChunkSource().addRegionTicket(WORK, c, Vigil.ROUND, c);
            Chunks.keep(level, List.of("clamorworks_drones", t.id), 100, Spot.of(t.id), Vigil.ROUND);
        }
        // Without anybody in it a level stops its machines after a while, loaded or not, and the power grid with them: no drone would charge
        if (!awake.isEmpty()) Awake.keep(level, 3 * KEEP_EVERY);
    }

    private static Set<Tower<ItemKey>> towers(ServerLevel level, DroneGrid<ItemKey> grid, Ghosts.Order o) {
        int side = DroneGrid.side(Whose.team(level.getServer(), o.by), o.part);
        Map<Net<ItemKey>, Set<Tower<ItemKey>>> nets = new LinkedHashMap<>();
        for (Tower<ItemKey> t : grid.towers()) {
            if (t.net() != null && t.team() == side && touches(t, o.x0, o.z0, o.x1, o.z1)) nets.computeIfAbsent(t.net(), k -> new LinkedHashSet<>()).add(t);
        }
        Set<Tower<ItemKey>> out = new LinkedHashSet<>();
        nets.forEach((net, some) -> {
            grid.needed(net, some);
            out.addAll(some);
        });
        return out;
    }
}
