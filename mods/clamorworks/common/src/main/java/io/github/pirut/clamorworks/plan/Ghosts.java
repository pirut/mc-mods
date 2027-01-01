package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Done;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Site;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Task;
import io.github.pirut.clamorworks.core.drone.Vigil;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.Tiers;
import io.github.pirut.clamorworks.core.plan.Turn;
import io.github.pirut.clamorworks.drone.ChunkFeed;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.drone.ItemKey;
import io.github.pirut.clamorworks.drone.TagUse;
import io.github.pirut.clamorworks.drone.Whose;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Mending;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Spot;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

/**
 * What is planned in one level and not done yet: blocks to be built (ghosts), and blocks marked to be taken down or changed for a better
 * one. Saved with the level and shown to players near. Each is also a site for the builder drones, if a tower reaches it; players do them
 * by hand ({@link HandWork}). The doing itself is in {@link BlockWork}.
 */
public final class Ghosts extends SavedData {
    private static final String NAME = "clamorworks_plans";
    /** Orders of one player that can be taken back, and ticks until a finished one is forgotten otherwise. */
    private static final int BACK = 8, REMEMBERED = 1200;
    /** Most of them in a level. */
    private static final int MOST = 120_000;
    /** Ticks until somebody who was told that they may not build somewhere tries again. */
    static final int ASK_AGAIN = 200;
    /** Values in the marks' feed. */
    public static final int TAKE_DOWN = 1, UPGRADE = 2;

    /** One block to be built; or, with the block there, the tag to be stuck on it. */
    static final class Ghost {
        final BlockPos pos;
        final BlockState state;
        @Nullable
        final CompoundTag settings;
        final Turn turn;
        final int paste;
        /** The block is there; its tag isn't. */
        final boolean tagOnly;
        /** In whose name it is built; null for nobody's. */
        @Nullable
        final UUID by;
        /** Something that was broken and is to be put back: whose it was. Nobody has to allow that, but it stays theirs. */
        @Nullable
        UUID owner;
        Site<ItemKey> site;
        /** Until then it isn't asked again whether this may be built there: for drones, and for somebody who does it by hand. */
        long denied, refused;

        Ghost(BlockPos pos, BlockState state, @Nullable CompoundTag settings, Turn turn, int paste, boolean tagOnly, @Nullable UUID by) {
            this.pos = pos.immutable();
            this.state = state;
            this.settings = settings;
            this.turn = turn;
            this.paste = paste;
            this.tagOnly = tagOnly;
            this.by = by;
        }

        /** Whose drones build it. */
        @Nullable
        UUID who() {
            return by != null ? by : owner;
        }

        Ghost of(@Nullable UUID owner) {
            this.owner = owner;
            return this;
        }
    }

    /** One block to be taken down ({@code to} null) or changed into another. */
    static final class Mark {
        final BlockPos pos;
        /** What was marked: the mark means nothing to any other block. AIR for a mark from an older world, until it is looked at. */
        Block was;
        @Nullable
        final Block to;
        final int paste;
        /** In whose name. */
        @Nullable
        final UUID by;
        /** If there is so much in it that it takes several ways. */
        final Vigil.Emptying emptying = new Vigil.Emptying();
        Site<ItemKey> site;
        /** As in {@link Ghost}. */
        long denied, refused;

        Mark(BlockPos pos, Block was, @Nullable Block to, int paste, @Nullable UUID by) {
            this.pos = pos.immutable();
            this.was = was;
            this.to = to;
            this.paste = paste;
            this.by = by;
        }
    }

    /** All that came of one paste or one marker: how far it is, and how to take it back. */
    static final class Order {
        final int id;
        final Remote.Kind kind;
        final String name;
        @Nullable
        final UUID by;
        final int x0, z0, x1, z1;
        /** From the map, for a place where nobody may be: {@link RemoteWork} keeps towers awake for it. */
        final boolean far;
        /** Which of the level's lands it is in: see {@link Lands#at}. */
        int part;
        /** As long as it can be taken back: where it is from. */
        @Nullable
        Ghosts in;
        int total, left;
        /** When something was last done for it, and when all was. */
        long moved = Long.MIN_VALUE, finished = Long.MIN_VALUE;
        /** Whether it gets on: work that stands still keeps no land loaded. */
        final Vigil.Watch watch = new Vigil.Watch();
        /** What was built, and what was changed for something else: what it was before. */
        final Map<BlockPos, BlockState> built = new LinkedHashMap<>();
        final Map<BlockPos, Block> changed = new LinkedHashMap<>();

        Order(int id, Remote.Kind kind, String name, @Nullable UUID by, int x0, int z0, int x1, int z1, boolean far) {
            this.id = id;
            this.kind = kind;
            this.name = name;
            this.by = by;
            this.x0 = Math.min(x0, x1);
            this.z0 = Math.min(z0, z1);
            this.x1 = Math.max(x0, x1);
            this.z1 = Math.max(z0, z1);
            this.far = far;
        }
    }

    private static final Map<ServerLevel, Ghosts> ALL = new IdentityHashMap<>();

    final Map<BlockPos, Ghost> ghosts = new LinkedHashMap<>();
    final Map<BlockPos, Mark> marks = new LinkedHashMap<>();
    private final Map<BlockPos, Site<ItemKey>> repairs = new HashMap<>();
    final Map<Integer, Order> orders = new LinkedHashMap<>();
    /** What somebody ordered, the last one first, as far as it can be taken back: one list for all levels, since orders from the map can be for any of them. */
    private static final Map<UUID, ArrayDeque<Order>> UNDO = new HashMap<>();
    /** Marks whose block is gone, found while the builders' lists were being gone through. */
    private final List<BlockPos> stale = new ArrayList<>();
    final ChunkFeed ghostFeed = new ChunkFeed(PlanNet.GHOSTS), markFeed = new ChunkFeed(PlanNet.MARKS);
    private int nextPaste = 1;
    private ServerLevel level;

    /** Server thread only. */
    public static Ghosts of(ServerLevel level) {
        Ghosts g = ALL.get(level);
        if (g == null) {
            g = level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Ghosts::new, Ghosts::load, DataFixTypes.LEVEL), NAME);
            g.level = level;
            ALL.put(level, g);
            for (Ghost x : g.ghosts.values()) g.begin(x);
            for (Mark x : g.marks.values()) g.begin(x);
        }
        return g;
    }

    static void clear() {
        ALL.clear();
        UNDO.clear();
    }

    ServerLevel level() {
        return level;
    }

    private DroneGrid<ItemKey> grid() {
        return DroneLevel.of(level).grid();
    }

    // ------------------------------------------------------------------ adding and dropping

    private void begin(Ghost g) {
        Parts.Cost cost = g.tagOnly ? new Parts.Cost(ItemKey.of(DroneLevel.tagItem(g.settings.getCompound(DroneLevel.TAG))), 1) : Parts.cost(g.state);
        if (cost == null) return;
        g.site = new Site<>(Task.PLACE, g.pos.getX() + 0.5, g.pos.getY() + 1.1, g.pos.getZ() + 0.5, cost.item(), cost.count(), g).team(team(g.who(), g.pos));
        grid().addSite(g.site);
        // A tag is a small thing to look at: its chest is there already
        if (!g.tagOnly) ghostFeed.put(g.pos, Block.getId(g.state));
    }

    private void begin(Mark m) {
        Parts.Cost cost = m.to == null ? null : Parts.cost(m.to.defaultBlockState());
        if (m.to != null && cost == null) return;
        m.site = new Site<>(m.to == null ? Task.REMOVE : Task.SWAP, m.pos.getX() + 0.5, m.pos.getY() + 1.1, m.pos.getZ() + 0.5, cost == null ? null : cost.item(),
                cost == null ? 0 : cost.count(), m).team(team(m.by, m.pos));
        grid().addSite(m.site);
        markFeed.put(m.pos, m.to == null ? TAKE_DOWN : UPGRADE);
    }

    /** Whose towers build for somebody. Nobody's work (repairs) is for whoever is near. */
    private int team(@Nullable UUID who, BlockPos pos) {
        return Whose.side(level, pos.getY(), who == null ? DroneGrid.ANY : Whose.team(level.getServer(), who));
    }

    /** Teams change: every site again. Now and then. */
    public void teams() {
        for (Ghost g : ghosts.values()) if (g.site != null) grid().team(g.site, team(g.who(), g.pos));
        for (Mark m : marks.values()) if (m.site != null) grid().team(m.site, team(m.by, m.pos));
        for (Map.Entry<BlockPos, Site<ItemKey>> e : repairs.entrySet()) grid().team(e.getValue(), team(Whose.owner(level, e.getKey()), e.getKey()));
    }

    private void count(int order, int by) {
        Order o = orders.get(order);
        if (o != null) o.left += by;
    }

    private void add(Ghost g) {
        drop(g.pos);
        ghosts.put(g.pos, g);
        count(g.paste, 1);
        begin(g);
        setDirty();
    }

    private void add(Mark m) {
        unmark(m.pos);
        marks.put(m.pos, m);
        count(m.paste, 1);
        begin(m);
        setDirty();
    }

    /** Forgets a ghost. */
    void drop(BlockPos pos) {
        Ghost g = ghosts.remove(pos);
        if (g == null) return;
        count(g.paste, -1);
        if (g.site != null) grid().removeSite(g.site);
        ghostFeed.put(pos, 0);
        setDirty();
    }

    void unmark(BlockPos pos) {
        Mark m = marks.remove(pos);
        if (m == null) return;
        count(m.paste, -1);
        if (m.site != null) grid().removeSite(m.site);
        markFeed.put(pos, 0);
        setDirty();
    }

    /** A ghost became a block. */
    void built(Ghost g) {
        drop(g.pos);
        Order o = orders.get(g.paste);
        if (o != null) {
            o.moved = level.getGameTime();
            o.built.put(g.pos, g.state);
        }
        if (!g.tagOnly && g.settings != null && g.settings.contains(DroneLevel.TAG) && TagUse.at(level, g.pos) == 0) {
            add(new Ghost(g.pos, g.state, g.settings, g.turn, g.paste, true, g.by).of(g.owner));
        }
    }

    // ------------------------------------------------------------------ pasting

    /** What came of a paste or a mark. */
    public record Count(int done, int there, int blocked, int outside) {}

    private Order order(Remote.Kind kind, String name, ServerPlayer by, BlockPos a, BlockPos b, boolean far) {
        Order o = new Order(nextPaste++, kind, name, by.getUUID(), a.getX(), a.getZ(), b.getX(), b.getZ(), far);
        o.part = Lands.at(level, a);
        orders.put(o.id, o);
        ArrayDeque<Order> mine = UNDO.computeIfAbsent(by.getUUID(), k -> new ArrayDeque<>());
        o.in = this;
        mine.addFirst(o);
        if (mine.size() > BACK) mine.removeLast().in = null;
        return o;
    }

    static BlockState[] states(PlanShape shape, Turn turn) {
        BlockState[] states = new BlockState[shape.palette.size()];
        for (int i = 0; i < states.length; i++) states[i] = turned(shape.palette.get(i), turn);
        return states;
    }

    /** The lowest corner of a plan, from where the middle of its bottom layer is. */
    static BlockPos corner(PlanShape shape, BlockPos anchor, Turn turn) {
        return anchor.offset(-(turn.width(shape.sx, shape.sz) - 1) / 2, 0, -(turn.depth(shape.sx, shape.sz) - 1) / 2);
    }

    /** @param anchor where the middle of its bottom layer goes. @param clear take down what is in the way. @param far see {@link Order#far} */
    Count paste(ServerPlayer by, PlanShape shape, BlockPos anchor, Turn turn, boolean clear, String name, boolean far) {
        BlockState[] states = states(shape, turn);
        BlockPos corner = corner(shape, anchor, turn);
        UUID me = by.getUUID();
        Order order = order(Remote.Kind.PASTE, name, by, corner, corner.offset(turn.width(shape.sx, shape.sz) - 1, 0, turn.depth(shape.sx, shape.sz) - 1), far);
        int paste = order.id;
        int done = 0, there = 0, blocked = 0, outside = 0;
        // Before the first ghost, or a big machine would be in its own way
        List<Ghost> all = new ArrayList<>();
        List<Mark> swaps = new ArrayList<>();
        Set<BlockPos> inTheWay = new LinkedHashSet<>();
        for (int i = 0; i < shape.size(); i++) {
            BlockState want = states[shape.state(i)];
            if (want == null) continue;
            BlockPos at = corner.offset(turn.x(shape.x(i), shape.z(i), shape.sx, shape.sz), shape.y(i), turn.z(shape.x(i), shape.z(i), shape.sx, shape.sz));
            if (!may(by, at) || ghosts.size() + all.size() >= MOST) {
                outside++;
                continue;
            }
            CompoundTag settings = Settings.read(shape.settings(i));
            if (Parts.same(level.getBlockState(at), want)) {
                there++;
                if (!planned(by, at)) drop(at);
                // It is wanted after all
                if (!marked(by, at)) unmark(at);
                if (settings == null || !Land.mayBreak(level, at, me)) continue;
                Settings.paste(level, at, settings, turn);
                if (settings.contains(DroneLevel.TAG) && TagUse.at(level, at) == 0) all.add(new Ghost(at, want, settings, turn, paste, true, me));
                continue;
            }
            if (planned(by, at) || marked(by, at)) {
                blocked++;
                continue;
            }
            // The same thing in another tier, lying just as it should: changed where it is
            Block old = level.getBlockState(at).getBlock();
            if (settings == null && swaps(level.getBlockState(at), want)) {
                drop(at);
                swaps.add(new Mark(at, old, want.getBlock(), paste, me));
                done++;
                continue;
            }
            List<BlockPos> others = BlockWork.obstacles(level, at, want);
            if (!others.isEmpty() && !clear) {
                blocked++;
                continue;
            }
            inTheWay.addAll(others);
            all.add(new Ghost(at, want, settings, turn, paste, false, me));
            done++;
        }
        for (Ghost g : all) add(g);
        for (Mark m : swaps) add(m);
        for (BlockPos p : inTheWay) if (may(by, p) && !marked(by, p) && BlockWork.canTakeDown(level, p)) add(new Mark(p, level.getBlockState(p).getBlock(), null, paste, me));
        order.total = order.left;
        return new Count(done, there, blocked, outside);
    }

    /** Whether something only has to be changed for the same in another tier, where it stands. */
    static boolean swaps(BlockState there, BlockState want) {
        return Tiers.alike(BuiltInRegistries.BLOCK.getKey(there.getBlock()).toString(), BuiltInRegistries.BLOCK.getKey(want.getBlock()).toString())
                && Parts.same(want.getBlock().withPropertiesOf(there), want);
    }

    /** Null for blocks this game doesn't have, and for what can't be planned. */
    @Nullable
    private static BlockState turned(String text, Turn turn) {
        BlockState s = PlanShapes.state(text);
        if (s == null) return null;
        s = Parts.plain(s.mirror(Settings.mirror(turn)).rotate(Settings.rotation(turn)));
        return s == null || Parts.cost(s) == null ? null : s;
    }

    /** Whether something planned is none of a player's business: another team's. What nobody planned is everybody's. */
    private boolean theirs(ServerPlayer p, @Nullable UUID who) {
        return who != null && !who.equals(p.getUUID()) && Whose.team(p.server, who) != Whose.team(p.server, p.getUUID());
    }

    /** Whether another team has a plan for a block. */
    boolean planned(ServerPlayer p, BlockPos at) {
        Ghost g = ghosts.get(at);
        return g != null && theirs(p, g.who());
    }

    /** Whether another team has marked a block. */
    boolean marked(ServerPlayer p, BlockPos at) {
        Mark m = marks.get(at);
        return m != null && theirs(p, m.by);
    }

    /** Whether a player may have something done here. Never loads a chunk. */
    private boolean may(ServerPlayer p, BlockPos at) {
        return Chunks.there(level, at) && !Lands.outside(level, at) && level.mayInteract(p, at);
    }

    /**
     * For the demo: a small plan written down as letters, one string a row (along x), one array a layer, and a wall to take down.
     *
     * @param corner the lowest corner of the plan
     */
    public void demo(BlockPos corner, BlockPos downA, BlockPos downB, String[][] layers) {
        for (int y = 0; y < layers.length; y++) {
            for (int z = 0; z < layers[y].length; z++) {
                for (int x = 0; x < layers[y][z].length(); x++) {
                    BlockState s = switch (layers[y][z].charAt(x)) {
                        case 'l' -> Blocks.SPRUCE_LOG.defaultBlockState();
                        case 'p' -> Blocks.OAK_PLANKS.defaultBlockState();
                        case 'g' -> Blocks.GLASS.defaultBlockState();
                        case 'o' -> Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true);
                        case 'd' -> Blocks.OAK_DOOR.defaultBlockState();
                        case 'n' -> Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
                        case 's' -> Blocks.OAK_STAIRS.defaultBlockState();
                        default -> null;
                    };
                    if (s != null) add(new Ghost(corner.offset(x, y, z), s, null, Turn.NONE, 0, false, null));
                }
            }
        }
        for (BlockPos p : BlockPos.betweenClosed(downA, downB)) add(new Mark(p, level.getBlockState(p).getBlock(), null, 0, null));
    }

    /** Nobody goes on with an order. Its land needn't be there. Returns how many blocks were still to come. */
    int stop(Order u) {
        int n = 0;
        for (Ghost g : new ArrayList<>(ghosts.values())) {
            if (g.paste != u.id) continue;
            drop(g.pos);
            n++;
        }
        for (Mark m : new ArrayList<>(marks.values())) {
            if (m.paste != u.id) continue;
            unmark(m.pos);
            if (u.kind != Remote.Kind.PASTE) n++;
        }
        return n;
    }

    /**
     * Marks what came of an order to be taken down or changed back, and it is off the list. Its land has to be there.
     *
     * @param far the player isn't near: see {@link Order#far}
     */
    int back(ServerPlayer by, Order u, boolean far) {
        ArrayDeque<Order> mine = UNDO.get(by.getUUID());
        if (mine != null) mine.remove(u);
        u.in = null;
        int n = 0;
        if (u.built.isEmpty() && u.changed.isEmpty()) return n;
        // What it takes to undo that is no order to be undone: that would go round and round
        Order back = new Order(nextPaste++, Remote.Kind.TAKE_DOWN, u.name, u.by, u.x0, u.z0, u.x1, u.z1, far);
        back.part = u.part;
        orders.put(back.id, back);
        for (Map.Entry<BlockPos, BlockState> e : u.built.entrySet()) {
            if (!may(by, e.getKey()) || marked(by, e.getKey()) || !Parts.same(level.getBlockState(e.getKey()), e.getValue())) continue;
            add(new Mark(e.getKey(), e.getValue().getBlock(), null, back.id, by.getUUID()));
            n++;
        }
        for (Map.Entry<BlockPos, Block> e : u.changed.entrySet()) {
            if (!may(by, e.getKey()) || marked(by, e.getKey()) || level.getBlockState(e.getKey()).is(e.getValue())) continue;
            add(new Mark(e.getKey(), level.getBlockState(e.getKey()).getBlock(), e.getValue(), back.id, by.getUUID()));
            n++;
        }
        back.total = back.left;
        return n;
    }

    /** What a player ordered last, in whatever level ({@link Order#in}); null if there is nothing to take back. */
    @Nullable
    static Order last(ServerPlayer by) {
        ArrayDeque<Order> mine = UNDO.get(by.getUUID());
        while (mine != null && !mine.isEmpty()) {
            Order o = mine.peekFirst();
            if (o.left > 0 || !o.built.isEmpty() || !o.changed.isEmpty()) return o;
            mine.removeFirst().in = null;
        }
        return null;
    }

    // ------------------------------------------------------------------ marking

    enum Marker { TAKE_DOWN, UP, TOP, DOWN, ERASE }

    /** What a marker would change a block into; null if it doesn't come in another tier. */
    @Nullable
    Block next(BlockPos p, Marker how) {
        Tiers.Step step = how == Marker.UP ? Tiers.Step.UP : how == Marker.TOP ? Tiers.Step.TOP : Tiers.Step.DOWN;
        String to = Tiers.after(BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock()).toString(), step,
                id -> BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(id)));
        return to == null ? null : BuiltInRegistries.BLOCK.get(ResourceLocation.parse(to));
    }

    /**
     * The blocks in a box that a marker is for, those to be seen to first at the beginning.
     *
     * @param ground  if there is nothing else in it, the ground counts
     * @param outside counts what isn't there or may not be touched, in its first place
     */
    List<BlockPos> find(ServerPlayer by, BlockPos a, BlockPos b, Marker how, boolean ground, int[] outside) {
        Set<BlockPos> found = new LinkedHashSet<>(), earth = new LinkedHashSet<>();
        // From the top down
        for (int y = Math.max(a.getY(), b.getY()); y >= Math.min(a.getY(), b.getY()); y--) {
            for (BlockPos p : BlockPos.betweenClosed(Math.min(a.getX(), b.getX()), y, Math.min(a.getZ(), b.getZ()), Math.max(a.getX(), b.getX()), y, Math.max(a.getZ(), b.getZ()))) {
                if (!Chunks.there(level, p)) {
                    outside[0]++;
                    continue;
                }
                if (level.getBlockState(p).isAir()) continue;
                BlockPos at = Parts.anchor(level, p);
                if (how != Marker.TAKE_DOWN) {
                    if (!found.contains(at) && next(at, how) != null) found.add(at);
                } else if (BlockWork.canTakeDown(level, at)) {
                    if (!Parts.natural(level.getBlockState(at))) found.add(at);
                    else if (ground) earth.add(at);
                }
            }
        }
        // What hangs on other blocks first, or it would fall off them
        List<BlockPos> out = new ArrayList<>(), later = new ArrayList<>();
        for (BlockPos p : found.isEmpty() ? earth : found) {
            if (!may(by, p)) outside[0]++;
            else if (how == Marker.TAKE_DOWN && (level.getBlockState(p).isCollisionShapeFullBlock(level, p) || level.getBlockState(p).getBlock() instanceof BigBlock)) later.add(p);
            else out.add(p);
        }
        out.addAll(later);
        return out;
    }

    /** Marks the blocks in a box; the ground stays, unless there is nothing but ground in it and {@code ground} says so. */
    Count mark(ServerPlayer by, BlockPos a, BlockPos b, Marker how, boolean ground, boolean far) {
        int done = 0;
        if (how == Marker.ERASE) return new Count(erase(by, p -> inside(p, a, b)), 0, 0, 0);
        int[] outside = {0};
        List<BlockPos> all = find(by, a, b, how, ground, outside);
        if (all.isEmpty()) return new Count(0, 0, 0, outside[0]);
        Order order = order(switch (how) {
            case TAKE_DOWN -> Remote.Kind.TAKE_DOWN;
            case UP -> Remote.Kind.UP;
            case TOP -> Remote.Kind.TOP;
            default -> Remote.Kind.LOWER;
        }, "", by, a, b, far);
        for (BlockPos p : all) {
            if (marks.size() >= MOST) break;
            if (marked(by, p)) continue;
            Block to = how == Marker.TAKE_DOWN ? null : next(p, how);
            if (how != Marker.TAKE_DOWN && to == null) continue;
            add(new Mark(p, level.getBlockState(p).getBlock(), to, order.id, by.getUUID()));
            done++;
        }
        order.total = order.left;
        // A plan for the same place would only put it back
        if (how == Marker.TAKE_DOWN) for (BlockPos p : new ArrayList<>(ghosts.keySet())) if (inside(p, a, b) && may(by, p) && !planned(by, p)) drop(p);
        return new Count(done, 0, 0, outside[0]);
    }

    /** How much {@link #erase} would forget. */
    int count(ServerPlayer by, Predicate<BlockPos> where) {
        int n = 0;
        for (BlockPos p : ghosts.keySet()) if (where.test(p) && !planned(by, p)) n++;
        for (BlockPos p : marks.keySet()) if (where.test(p) && !marked(by, p)) n++;
        return n;
    }

    /** Forgets what is planned, but for other teams' plans. */
    int erase(ServerPlayer by, Predicate<BlockPos> where) {
        int done = 0;
        for (BlockPos p : new ArrayList<>(ghosts.keySet())) {
            if (!where.test(p) || !may(by, p) || planned(by, p)) continue;
            drop(p);
            done++;
        }
        for (BlockPos p : new ArrayList<>(marks.keySet())) {
            if (!where.test(p) || !may(by, p) || marked(by, p)) continue;
            unmark(p);
            done++;
        }
        return done;
    }

    private static boolean inside(BlockPos p, BlockPos a, BlockPos b) {
        return between(p.getX(), a.getX(), b.getX()) && between(p.getY(), a.getY(), b.getY()) && between(p.getZ(), a.getZ(), b.getZ());
    }

    private static boolean between(int v, int a, int b) {
        return v >= Math.min(a, b) && v <= Math.max(a, b);
    }

    // ------------------------------------------------------------------ for builders

    /** Drone towers ask this often. */
    public boolean ready(Site<ItemKey> site) {
        if (site.tag instanceof Ghost g) return level.getGameTime() >= g.denied && canBuild(g);
        if (site.tag instanceof Mark m) {
            BlockState there = Chunks.state(level, m.pos);
            if (there == null || level.getGameTime() < m.denied || !BlockWork.there(level, m.pos, there)) return false;
            if (holds(m)) return true;
            stale.add(m.pos);
            return false;
        }
        return site.tag instanceof BlockPos p && Chunks.there(level, p);
    }

    /** Whether what was marked still stands there. Not if it was taken away and something else put in its place; that grass grew on earth is no matter. */
    boolean holds(Mark m) {
        BlockState there = level.getBlockState(m.pos);
        if (m.was == Blocks.AIR) m.was = there.getBlock();
        return !there.isAir() && (there.is(m.was) || Parts.natural(there) && Parts.natural(m.was.defaultBlockState()));
    }

    boolean canBuild(Ghost g) {
        return hindrance(g) == null;
    }

    /** Why something planned isn't there yet. Up to OCCUPIED: nobody could build it now. */
    private enum Why { ASLEEP, TAKE_DOWN, IN_THE_WAY, NO_HOLD, DRY, FORBIDDEN, OCCUPIED, COMING, NO_TOWER, NO_BUILDER, NO_ITEM, FAILED, WAITING }

    /** What keeps anybody from building this now; null for nothing. Asked often: {@link #why} looks closer. */
    @Nullable
    private Why hindrance(Ghost g) {
        if (!BlockWork.there(level, g.pos, g.state)) return Why.ASLEEP;
        if (g.tagOnly) return null;
        // Done already, by somebody: a builder who finds that out only brings the item back
        if (Parts.same(level.getBlockState(g.pos), g.state)) return null;
        if (marks.containsKey(g.pos)) return Why.TAKE_DOWN;
        if (!BlockWork.fits(level, g.pos, g.state)) return Why.IN_THE_WAY;
        if (!BlockWork.wet(level, g.pos, g.state)) return Why.DRY;
        if (!g.state.canSurvive(level, g.pos)) return Why.NO_HOLD;
        return g.state.getBlock() instanceof BigBlock || level.isUnobstructed(g.state, g.pos, CollisionContext.empty()) ? null : Why.OCCUPIED;
    }

    private Why why(Ghost g) {
        Why now = hindrance(g);
        if (now == Why.IN_THE_WAY) {
            List<BlockPos> others = BlockWork.obstacles(level, g.pos, g.state);
            return others.isEmpty() ? Why.OCCUPIED : marks.keySet().containsAll(others) ? Why.TAKE_DOWN : Why.IN_THE_WAY;
        }
        if (now != null) return now;
        if (level.getGameTime() < g.denied) return Why.FORBIDDEN;
        if (g.site == null) return Why.WAITING;
        if (g.site.taken()) return Why.COMING;
        DroneGrid.Net<ItemKey> net = g.site.net();
        if (net == null) return Why.NO_TOWER;
        if (net.idle(DroneGrid.Kind.BUILDER) + net.flying(DroneGrid.Kind.BUILDER) == 0) return Why.NO_BUILDER;
        if (net.stock(g.site.item) < g.site.count) return Why.NO_ITEM;
        return g.site.fails() > 0 ? Why.FAILED : Why.WAITING;
    }

    private Component say(Ghost g) {
        Why why = why(g);
        return switch (why) {
            case ASLEEP -> Component.empty();
            case TAKE_DOWN -> Txt.of("look.now.plan_take_down", "Waits until what stands here is taken down");
            case IN_THE_WAY -> {
                Component what = level.getBlockState(g.pos).getBlock().getName();
                for (BlockPos p : BlockWork.obstacles(level, g.pos, g.state)) {
                    if (marks.containsKey(p)) continue;
                    what = level.getBlockState(p).getBlock().getName();
                    break;
                }
                yield todo(Txt.of("look.now.plan_in_the_way", "%s is in the way", what));
            }
            case NO_HOLD -> todo(Txt.of("look.now.plan_no_hold", "Nothing here holds it yet"));
            case DRY -> todo(Txt.of("look.now.plan_dry", "This only grows in water"));
            case FORBIDDEN -> todo(Txt.of("look.now.plan_forbidden", "Nothing may be built here: the land is somebody's"));
            case OCCUPIED -> todo(Txt.of("look.now.plan_occupied", "Somebody stands in the way, or there is no room"));
            case COMING -> Txt.of("look.now.plan_coming", "A builder drone is on its way");
            case NO_TOWER -> Txt.of("look.now.plan_no_tower", "No Drone Tower reaches it. Come close with a plan in hand to build it yourself");
            case NO_BUILDER -> todo(Txt.of("look.now.plan_no_builder", "Needs a Builder Drone. Put one into the Drone Tower"));
            case NO_ITEM -> todo(Txt.of("look.now.needs_item", "Waiting for %s", g.site.item.stack(1).getHoverName()));
            case FAILED -> todo(Txt.of("look.now.plan_failed", "It couldn't be placed here. Next try in %s seconds", Math.max(1, (g.site.notBefore() - grid().now() + 19) / 20)));
            case WAITING -> Txt.of("look.now.plan_waiting", "Waiting for a builder drone");
        };
    }

    private static Component todo(MutableComponent line) {
        return line.withStyle(ChatFormatting.YELLOW);
    }

    /** For the label at the crosshair: why what is planned at a place isn't there yet. Null if nothing is planned there. */
    @Nullable
    public static Component why(ServerLevel level, BlockPos pos) {
        Ghosts all = of(level);
        Ghost g = all.ghosts.get(pos);
        return g == null || g.tagOnly ? null : all.say(g);
    }

    /** For a tower's label: what is planned there that can't be built, and why. Null if the site is no such thing, or can be built. */
    @Nullable
    public Component stuck(@Nullable Site<ItemKey> site) {
        if (site == null || !(site.tag instanceof Ghost g) || g.tagOnly) return null;
        Why why = why(g);
        if (why.ordinal() > Why.OCCUPIED.ordinal() && why != Why.FAILED || why == Why.ASLEEP) return null;
        return todo(Txt.of("look.now.tower_stuck", "Can't build %s yet: %s", g.state.getBlock().getName(), say(g)));
    }

    /** For scripts: what is still planned at a place and why, as one word; null if nothing is. */
    @Nullable
    public String missing(BlockPos pos) {
        Ghost g = ghosts.get(pos);
        if (g == null) return null;
        int fails = g.site == null ? 0 : g.site.fails();
        return BuiltInRegistries.BLOCK.getKey(g.state.getBlock()).getPath() + "@" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + ":"
                + why(g).name().toLowerCase(Locale.ROOT) + (fails > 0 ? ":tries=" + fails : "");
    }

    /** A builder is there. See {@link DroneGrid.Hands#work}. */
    public Done work(Site<ItemKey> site, int room, DroneGrid.Out<ItemKey> out) {
        if (!ready(site) || denied(site)) return Done.LATER;
        if (site.tag instanceof Ghost g) return build(g, null) ? Done.DONE : ghosts.get(g.pos) == g ? Done.LATER : Done.GONE;
        if (site.tag instanceof Mark m) {
            // Whoever was asked just now may have done something to it
            if (!holds(m)) {
                unmark(m.pos);
                return Done.GONE;
            }
            if (m.to != null) {
                boolean did = change(m, out, null);
                return did ? Done.DONE : Done.GONE;
            }
            if (!BlockWork.canTakeDown(level, m.pos)) {
                unmark(m.pos);
                return Done.GONE;
            }
            int[] took = {0};
            boolean down = BlockWork.takeDown(level, m.pos, room, (item, n) -> {
                took[0] += n;
                out.add(item, n);
            }, BlockWork.carefully(level));
            if (!down) {
                Order o = orders.get(m.paste);
                if (m.emptying.took(took[0], BlockWork.inside(level, m.pos)) && o != null) {
                    o.moved = level.getGameTime();
                    o.watch.step();
                }
                return Done.MORE;
            }
            done(m);
            return Done.DONE;
        }
        if (site.tag instanceof BlockPos p) {
            repairs.remove(p);
            Mending.heal(level, p);
            BlockWork.sparks(level, p);
        }
        return Done.DONE;
    }

    /** Changes a marked block for the one it is to become; the mark is gone in any case. True if that used up what it costs. */
    boolean change(Mark m, DroneGrid.Out<ItemKey> out, @Nullable UUID hand) {
        boolean did = BlockWork.swap(level, m.pos, m.to, out);
        Order o = did ? orders.get(m.paste) : null;
        if (o != null) o.changed.put(m.pos, m.was);
        UUID who = hand != null ? hand : m.by;
        // In nobody's name: then it stays whose it was
        if (did && who != null) Whose.built(level, m.pos, who);
        done(m);
        return did;
    }

    /** What was marked has been seen to. */
    void done(Mark m) {
        Order o = orders.get(m.paste);
        if (o != null) o.moved = level.getGameTime();
        unmark(m.pos);
    }

    /** Whether those who guard the land say no to what is to be done here. Asked only when a builder is there, and not again for a while. */
    private boolean denied(Site<ItemKey> site) {
        if (site.tag instanceof Ghost g && !(g.tagOnly ? Land.mayBreak(level, g.pos, g.by) : Land.mayPlace(level, g.pos, g.by))) {
            g.denied = level.getGameTime() + ASK_AGAIN;
            return true;
        }
        if (site.tag instanceof Mark m && !may(m, m.by)) {
            m.denied = level.getGameTime() + ASK_AGAIN;
            return true;
        }
        return false;
    }

    /** To change a block is to take it away and put another there. */
    boolean may(Mark m, @Nullable UUID who) {
        return Land.mayBreak(level, m.pos, who) && (m.to == null || Land.mayPlace(level, m.pos, who));
    }

    /** Makes a ghost real. True if that used up what it costs. {@code hand}: who does it, if it is no drone; else it is the work of whoever planned it. */
    boolean build(Ghost g, @Nullable UUID hand) {
        if (g.tagOnly) {
            CompoundTag tag = g.settings.getCompound(DroneLevel.TAG);
            drop(g.pos);
            return DroneLevel.of(level).stick(g.pos, tag, whose(g, hand), d -> Settings.rotation(g.turn).rotate(Settings.mirror(g.turn).mirror(d)));
        }
        if (Parts.same(level.getBlockState(g.pos), g.state)) {
            if (g.settings != null) Settings.paste(level, g.pos, g.settings, g.turn);
            built(g);
            return false;
        }
        if (!canBuild(g)) return false;
        if (!BlockWork.place(level, g.pos, g.state)) {
            // Nothing changed, and it is the right block: this is as near to the plan as the place allows
            if (level.getBlockState(g.pos).is(g.state.getBlock())) built(g);
            return false;
        }
        Whose.built(level, g.pos, whose(g, hand));
        if (g.settings != null) Settings.paste(level, g.pos, g.settings, g.turn);
        built(g);
        return true;
    }

    /** Who it belongs to from now on. */
    @Nullable
    private static UUID whose(Ghost g, @Nullable UUID hand) {
        return g.owner != null ? g.owner : hand != null ? hand : g.by;
    }

    /** Something that lay on a block or hung on it when that was broken, and the ground to put back for it; null if the block itself is planned anew. */
    private record Leaning(BlockPos at, BlockState state, @Nullable CompoundTag settings, @Nullable UUID owner, BlockPos on, @Nullable BlockState ground, long when) {}

    private final List<Leaning> leaning = new ArrayList<>();

    /** The Skarn break a block, inside a tower's square. If somebody built it, or if something falls with it, the builders will put it back. */
    private static void lost(ServerLevel level, BlockPos pos, BlockState state) {
        if (!DroneLevel.of(level).covers(pos)) return;
        Ghosts all = of(level);
        boolean earth = Parts.natural(state);
        for (Direction d : Direction.values()) {
            BlockPos at = pos.relative(d);
            BlockState s = Chunks.state(level, at);
            if (s == null || s.isAir() || Parts.natural(s) || s.isCollisionShapeFullBlock(level, at) || !Parts.anchor(level, at).equals(at) || all.leaning.size() >= 4096) continue;
            all.leaning.add(new Leaning(at, s, PlanShapes.settings(level, at), Whose.owner(level, at), pos.immutable(), earth ? Parts.patch(state) : null, level.getGameTime()));
        }
        if (!earth) all.again(pos);
    }

    /** What has fallen in the meantime: rails, signals, torches. */
    private void fallen(long now) {
        List<Leaning> due = new ArrayList<>();
        leaning.removeIf(l -> now - l.when > 1 && due.add(l));
        for (Leaning l : due) {
            BlockState there = Chunks.state(level, l.at);
            if (there == null || there.is(l.state.getBlock())) continue;
            BlockState plan = Parts.plain(l.state);
            if (plan == null || Parts.cost(plan) == null) continue;
            again(l.at, plan, l.settings, l.owner);
            if (l.ground != null && level.getBlockState(l.on).canBeReplaced()) again(l.on, l.ground, null, l.owner);
        }
    }

    private void again(BlockPos pos) {
        BlockPos at = Parts.anchor(level, pos);
        again(at, Parts.plain(level.getBlockState(at)), PlanShapes.settings(level, at), Whose.owner(level, at));
    }

    /** Plans what stands there once more, before it is gone. In nobody's name: see {@link Land}. */
    private void again(BlockPos at, @Nullable BlockState plan, @Nullable CompoundTag settings, @Nullable UUID owner) {
        if (plan == null || Parts.cost(plan) == null || ghosts.size() >= MOST || marks.containsKey(at)) return;
        Ghost there = ghosts.get(at);
        // A plan for the place goes first
        if (there != null && there.by != null) return;
        add(new Ghost(at, plan, settings, Turn.NONE, 0, false, null).of(owner));
    }

    static void listen() {
        Mending.lost = Ghosts::lost;
    }

    // ------------------------------------------------------------------ the tick

    public void tick() {
        ghostFeed.tick(level);
        markFeed.tick(level);
        for (BlockPos p : stale) {
            Mark m = marks.get(p);
            if (m != null && Chunks.there(level, p) && !holds(m)) unmark(p);
        }
        stale.clear();
        long now = level.getGameTime();
        if (!leaning.isEmpty()) fallen(now);
        if (now % 20 == 7) mend();
        if (now % 20 == 13 && !orders.isEmpty()) {
            for (Order o : orders.values()) if (o.left <= 0 && o.finished == Long.MIN_VALUE) o.finished = now;
            orders.values().removeIf(o -> o.left <= 0 && now - o.finished > REMEMBERED && o.in == null);
        }
    }

    /** Damaged blocks are sites as well. */
    private void mend() {
        List<BlockPos> hurt = Mending.hurt(level);
        if (hurt.isEmpty() && repairs.isEmpty()) return;
        Set<BlockPos> now = new HashSet<>(hurt);
        repairs.entrySet().removeIf(e -> {
            if (now.contains(e.getKey())) return false;
            grid().removeSite(e.getValue());
            return true;
        });
        DroneLevel drones = DroneLevel.of(level);
        for (BlockPos p : hurt) {
            if (repairs.containsKey(p) || !drones.covers(p) || !Chunks.there(level, p)) continue;
            BlockState s = level.getBlockState(p);
            // A hurt car may stand where there is no block
            if (!s.isAir() && Parts.natural(s)) continue;
            Site<ItemKey> site = new Site<ItemKey>(Task.REPAIR, p.getX() + 0.5, p.getY() + 1.1, p.getZ() + 0.5, null, 0, p).team(team(Whose.owner(level, p), p));
            repairs.put(p, site);
            grid().addSite(site);
        }
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        Map<BlockState, Integer> index = new LinkedHashMap<>();
        long[] at = new long[ghosts.size()];
        int[] what = new int[at.length], paste = new int[at.length], turn = new int[at.length], by = new int[at.length], owner = new int[at.length];
        Map<UUID, Integer> people = new LinkedHashMap<>();
        ListTag settings = new ListTag();
        int i = 0;
        for (Ghost g : ghosts.values()) {
            at[i] = Spot.key(g.pos);
            what[i] = index.computeIfAbsent(g.state, s -> index.size());
            paste[i] = g.paste;
            turn[i] = g.turn.code() | (g.tagOnly ? 8 : 0);
            by[i] = number(people, g.by);
            owner[i] = number(people, g.owner);
            if (g.settings != null) {
                CompoundTag s = new CompoundTag();
                s.putInt("i", i);
                s.put("s", g.settings);
                settings.add(s);
            }
            i++;
        }
        ListTag palette = new ListTag();
        for (BlockState s : index.keySet()) palette.add(NbtUtils.writeBlockState(s));
        tag.put("states", palette);
        tag.putLongArray("at", Spots.out(at));
        tag.putIntArray("what", what);
        tag.putIntArray("paste", paste);
        tag.putIntArray("turn", turn);
        tag.put("settings", settings);
        tag.putIntArray("by", by);
        tag.putIntArray("owner", owner);
        List<Mark> gone = marks.values().stream().filter(m -> m.to == null).toList();
        tag.putLongArray("down", Spots.out(gone.stream().mapToLong(m -> Spot.key(m.pos)).toArray()));
        Map<Block, Integer> blocks = new LinkedHashMap<>();
        tag.putIntArray("down_was", gone.stream().mapToInt(m -> blocks.computeIfAbsent(m.was, b -> blocks.size())).toArray());
        tag.putIntArray("down_by", gone.stream().mapToInt(m -> number(people, m.by)).toArray());
        tag.putIntArray("down_paste", gone.stream().mapToInt(m -> m.paste).toArray());
        ListTag names = new ListTag();
        for (Block b : blocks.keySet()) names.add(StringTag.valueOf(BuiltInRegistries.BLOCK.getKey(b).toString()));
        tag.put("blocks", names);
        ListTag swaps = new ListTag();
        for (Mark m : marks.values()) {
            if (m.to == null) continue;
            CompoundTag s = new CompoundTag();
            Spot.put(s, "at", m.pos);
            s.putString("to", BuiltInRegistries.BLOCK.getKey(m.to).toString());
            s.putString("was", BuiltInRegistries.BLOCK.getKey(m.was).toString());
            if (m.by != null) s.putUUID("by", m.by);
            s.putInt("paste", m.paste);
            swaps.add(s);
        }
        ListTag going = new ListTag();
        for (Order o : orders.values()) {
            if (o.left <= 0) continue;
            CompoundTag s = new CompoundTag();
            s.putInt("id", o.id);
            s.putString("kind", o.kind.name());
            s.putString("name", o.name);
            if (o.by != null) s.putUUID("by", o.by);
            s.putIntArray("box", new int[] {o.x0, o.z0, o.x1, o.z1});
            s.putInt("total", o.total);
            if (o.far) s.putBoolean("far", true);
            if (o.part != 0) s.putInt("part", o.part);
            going.add(s);
        }
        tag.put("orders", going);
        tag.put("swaps", swaps);
        ListTag ids = new ListTag();
        for (UUID u : people.keySet()) ids.add(NbtUtils.createUUID(u));
        tag.put("people", ids);
        tag.putInt("next", nextPaste);
        return tag;
    }

    /** The place of somebody in a list, which they are put into; -1 for nobody. */
    private static int number(Map<UUID, Integer> people, @Nullable UUID who) {
        return who == null ? -1 : people.computeIfAbsent(who, u -> people.size());
    }

    @Nullable
    private static UUID person(UUID[] people, int[] by, int i) {
        return i < by.length && by[i] >= 0 && by[i] < people.length ? people[by[i]] : null;
    }

    /** AIR for none, or for one this game doesn't have. */
    private static Block block(String id) {
        ResourceLocation key = id.isEmpty() ? null : ResourceLocation.tryParse(id);
        return key == null ? Blocks.AIR : BuiltInRegistries.BLOCK.get(key);
    }

    private static Ghosts load(CompoundTag tag, HolderLookup.Provider registries) {
        Ghosts g = new Ghosts();
        ListTag going = tag.getList("orders", Tag.TAG_COMPOUND);
        for (int i = 0; i < going.size(); i++) {
            CompoundTag s = going.getCompound(i);
            int[] box = s.getIntArray("box");
            if (box.length != 4) continue;
            Remote.Kind kind = Remote.Kind.PASTE;
            for (Remote.Kind k : Remote.Kind.values()) if (k.name().equals(s.getString("kind"))) kind = k;
            Order o = new Order(s.getInt("id"), kind, s.getString("name"), s.hasUUID("by") ? s.getUUID("by") : null, box[0], box[1], box[2], box[3], s.getBoolean("far"));
            o.total = s.getInt("total");
            o.part = s.getInt("part");
            g.orders.put(o.id, o);
        }
        ListTag palette = tag.getList("states", Tag.TAG_COMPOUND);
        BlockState[] states = new BlockState[palette.size()];
        for (int i = 0; i < states.length; i++) {
            BlockState s = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), palette.getCompound(i));
            // By today's rules: what may not be planned any more is forgotten
            s = Parts.plain(s);
            states[i] = s == null || Parts.cost(s) == null ? null : s;
        }
        Map<Integer, CompoundTag> settings = new HashMap<>();
        ListTag list = tag.getList("settings", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) settings.put(list.getCompound(i).getInt("i"), list.getCompound(i).getCompound("s"));
        long[] at = Spots.in(tag.getLongArray("at"));
        int[] what = tag.getIntArray("what"), paste = tag.getIntArray("paste"), turn = tag.getIntArray("turn"), by = tag.getIntArray("by"), owner = tag.getIntArray("owner");
        ListTag ids = tag.getList("people", Tag.TAG_INT_ARRAY);
        UUID[] people = new UUID[ids.size()];
        for (int i = 0; i < people.length; i++) people[i] = NbtUtils.loadUUID(ids.get(i));
        for (int i = 0; i < at.length && i < what.length && i < paste.length && i < turn.length; i++) {
            BlockState s = what[i] >= 0 && what[i] < states.length ? states[what[i]] : null;
            boolean tagOnly = (turn[i] & 8) != 0;
            if (s == null || tagOnly && settings.get(i) == null) continue;
            Ghost x = new Ghost(Spot.of(at[i]), s, settings.get(i), Turn.of(turn[i]), paste[i], tagOnly, person(people, by, i)).of(person(people, owner, i));
            if (g.ghosts.put(x.pos, x) == null) g.count(x.paste, 1);
        }
        long[] down = Spots.in(tag.getLongArray("down"));
        int[] was = tag.getIntArray("down_was"), downBy = tag.getIntArray("down_by"), downPaste = tag.getIntArray("down_paste");
        ListTag blocks = tag.getList("blocks", Tag.TAG_STRING);
        for (int i = 0; i < down.length; i++) {
            // Older worlds don't say what was marked
            Block b = i < was.length && was[i] >= 0 && was[i] < blocks.size() ? block(blocks.getString(was[i])) : Blocks.AIR;
            Mark m = new Mark(Spot.of(down[i]), b, null, i < downPaste.length ? downPaste[i] : 0, person(people, downBy, i));
            if (g.marks.put(m.pos, m) == null) g.count(m.paste, 1);
        }
        ListTag swaps = tag.getList("swaps", Tag.TAG_COMPOUND);
        for (int i = 0; i < swaps.size(); i++) {
            ResourceLocation to = ResourceLocation.tryParse(swaps.getCompound(i).getString("to"));
            if (to == null || !BuiltInRegistries.BLOCK.containsKey(to)) continue;
            CompoundTag s = swaps.getCompound(i);
            Mark m = new Mark(Spot.get(s, "at"), block(s.getString("was")), BuiltInRegistries.BLOCK.get(to), s.getInt("paste"), s.hasUUID("by") ? s.getUUID("by") : null);
            if (g.marks.put(m.pos, m) == null) g.count(m.paste, 1);
        }
        g.nextPaste = Math.max(1, tag.getInt("next"));
        return g;
    }

    public Ghosts() {}
}
