package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Done;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Site;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Task;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.Tiers;
import io.github.pirut.clamorworks.core.plan.Turn;
import io.github.pirut.clamorworks.drone.ChunkFeed;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.drone.ItemKey;
import io.github.pirut.clamorworks.drone.TagUse;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Mending;
import io.github.pirut.clamorworks.world.Chunks;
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

    /** Somebody's last paste, for taking it back. */
    private static final class Undo {
        final int paste;
        final Map<BlockPos, BlockState> built = new LinkedHashMap<>();

        Undo(int paste) {
            this.paste = paste;
        }
    }

    private static final Map<ServerLevel, Ghosts> ALL = new IdentityHashMap<>();

    final Map<BlockPos, Ghost> ghosts = new LinkedHashMap<>();
    final Map<BlockPos, Mark> marks = new LinkedHashMap<>();
    private final Map<BlockPos, Site<ItemKey>> repairs = new HashMap<>();
    private final Map<UUID, Undo> undo = new HashMap<>();
    /** Marks whose block is gone, found while the builders' lists were being gone through. */
    private final List<BlockPos> stale = new ArrayList<>();
    private final ChunkFeed ghostFeed = new ChunkFeed(PlanNet.GHOSTS), markFeed = new ChunkFeed(PlanNet.MARKS);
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
        g.site = new Site<>(Task.PLACE, g.pos.getX() + 0.5, g.pos.getY() + 1.1, g.pos.getZ() + 0.5, cost.item(), cost.count(), g);
        grid().addSite(g.site);
        // A tag is a small thing to look at: its chest is there already
        if (!g.tagOnly) ghostFeed.put(g.pos, Block.getId(g.state));
    }

    private void begin(Mark m) {
        Parts.Cost cost = m.to == null ? null : Parts.cost(m.to.defaultBlockState());
        if (m.to != null && cost == null) return;
        m.site = new Site<>(m.to == null ? Task.REMOVE : Task.SWAP, m.pos.getX() + 0.5, m.pos.getY() + 1.1, m.pos.getZ() + 0.5, cost == null ? null : cost.item(),
                cost == null ? 0 : cost.count(), m);
        grid().addSite(m.site);
        markFeed.put(m.pos, m.to == null ? TAKE_DOWN : UPGRADE);
    }

    private void add(Ghost g) {
        drop(g.pos);
        ghosts.put(g.pos, g);
        begin(g);
        setDirty();
    }

    private void add(Mark m) {
        unmark(m.pos);
        marks.put(m.pos, m);
        begin(m);
        setDirty();
    }

    /** Forgets a ghost. */
    void drop(BlockPos pos) {
        Ghost g = ghosts.remove(pos);
        if (g == null) return;
        if (g.site != null) grid().removeSite(g.site);
        ghostFeed.put(pos, 0);
        setDirty();
    }

    void unmark(BlockPos pos) {
        Mark m = marks.remove(pos);
        if (m == null) return;
        if (m.site != null) grid().removeSite(m.site);
        markFeed.put(pos, 0);
        setDirty();
    }

    /** A ghost became a block. */
    void built(Ghost g) {
        drop(g.pos);
        for (Undo u : undo.values()) if (u.paste == g.paste && g.paste != 0) u.built.put(g.pos, g.state);
        if (!g.tagOnly && g.settings != null && g.settings.contains(DroneLevel.TAG) && TagUse.at(level, g.pos) == 0) {
            add(new Ghost(g.pos, g.state, g.settings, g.turn, g.paste, true, g.by));
        }
    }

    // ------------------------------------------------------------------ pasting

    /** What came of a paste or a mark. */
    public record Count(int done, int there, int blocked, int outside) {}

    /** @param anchor where the middle of its bottom layer goes. @param clear take down what is in the way */
    Count paste(ServerPlayer by, PlanShape shape, BlockPos anchor, Turn turn, boolean clear) {
        BlockState[] states = new BlockState[shape.palette.size()];
        for (int i = 0; i < states.length; i++) states[i] = turned(shape.palette.get(i), turn);
        int paste = nextPaste++;
        int w = turn.width(shape.sx, shape.sz), d = turn.depth(shape.sx, shape.sz);
        BlockPos corner = anchor.offset(-(w - 1) / 2, 0, -(d - 1) / 2);
        UUID me = by.getUUID();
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
                drop(at);
                // It is wanted after all
                unmark(at);
                if (settings == null || !Land.mayBreak(level, at, me)) continue;
                Settings.paste(level, at, settings, turn);
                if (settings.contains(DroneLevel.TAG) && TagUse.at(level, at) == 0) all.add(new Ghost(at, want, settings, turn, paste, true, me));
                continue;
            }
            // The same thing in another tier, lying just as it should: changed where it is
            Block old = level.getBlockState(at).getBlock();
            if (settings == null && Tiers.alike(BuiltInRegistries.BLOCK.getKey(old).toString(), BuiltInRegistries.BLOCK.getKey(want.getBlock()).toString())
                    && Parts.same(want.getBlock().withPropertiesOf(level.getBlockState(at)), want)) {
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
        undo.put(me, new Undo(paste));
        for (Ghost g : all) add(g);
        for (Mark m : swaps) add(m);
        for (BlockPos p : inTheWay) if (may(by, p) && BlockWork.canTakeDown(level, p)) add(new Mark(p, level.getBlockState(p).getBlock(), null, paste, me));
        return new Count(done, there, blocked, outside);
    }

    /** Null for blocks this game doesn't have, and for what can't be planned. */
    @Nullable
    private static BlockState turned(String text, Turn turn) {
        BlockState s = PlanShapes.state(text);
        if (s == null) return null;
        s = Parts.plain(s.mirror(Settings.mirror(turn)).rotate(Settings.rotation(turn)));
        return s == null || Parts.cost(s) == null ? null : s;
    }

    /** Whether a player may have something done here. Never loads a chunk. */
    private boolean may(ServerPlayer p, BlockPos at) {
        return Chunks.there(level, at) && level.isInWorldBounds(at) && level.mayInteract(p, at);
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

    /** Takes the player's last paste back: ghosts vanish, and what was built from it is marked to be taken down. */
    int undo(ServerPlayer by) {
        Undo u = undo.remove(by.getUUID());
        if (u == null) return 0;
        int n = 0;
        for (Ghost g : new ArrayList<>(ghosts.values())) {
            if (g.paste != u.paste) continue;
            drop(g.pos);
            n++;
        }
        for (Mark m : new ArrayList<>(marks.values())) if (m.paste == u.paste) unmark(m.pos);
        for (Map.Entry<BlockPos, BlockState> e : u.built.entrySet()) {
            if (!may(by, e.getKey()) || !Parts.same(level.getBlockState(e.getKey()), e.getValue())) continue;
            add(new Mark(e.getKey(), e.getValue().getBlock(), null, 0, by.getUUID()));
            n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ marking

    enum Marker { TAKE_DOWN, UP, TOP, DOWN, ERASE }

    /** Marks the blocks in a box; the ground stays, unless there is nothing but ground in it. */
    Count mark(ServerPlayer by, BlockPos a, BlockPos b, Marker how) {
        Set<BlockPos> found = new LinkedHashSet<>(), ground = new LinkedHashSet<>();
        int done = 0, outside = 0;
        if (how == Marker.ERASE) {
            for (BlockPos p : new ArrayList<>(ghosts.keySet())) {
                if (!inside(p, a, b) || !may(by, p)) continue;
                drop(p);
                done++;
            }
            for (BlockPos p : new ArrayList<>(marks.keySet())) {
                if (!inside(p, a, b) || !may(by, p)) continue;
                unmark(p);
                done++;
            }
            return new Count(done, 0, 0, 0);
        }
        // From the top down
        for (int y = Math.max(a.getY(), b.getY()); y >= Math.min(a.getY(), b.getY()); y--) {
            for (BlockPos p : BlockPos.betweenClosed(Math.min(a.getX(), b.getX()), y, Math.min(a.getZ(), b.getZ()), Math.max(a.getX(), b.getX()), y, Math.max(a.getZ(), b.getZ()))) {
                if (!Chunks.there(level, p)) {
                    outside++;
                    continue;
                }
                if (level.getBlockState(p).isAir()) continue;
                BlockPos at = Parts.anchor(level, p);
                if (how != Marker.TAKE_DOWN) found.add(at);
                else if (BlockWork.canTakeDown(level, at)) (Parts.natural(level.getBlockState(at)) ? ground : found).add(at);
            }
        }
        if (found.isEmpty()) found = ground;
        if (how == Marker.TAKE_DOWN) {
            // What hangs on other blocks first, or it would fall off them
            List<BlockPos> later = new ArrayList<>();
            for (BlockPos p : found) {
                if (!may(by, p)) {
                    outside++;
                } else if (level.getBlockState(p).isCollisionShapeFullBlock(level, p) || level.getBlockState(p).getBlock() instanceof BigBlock) {
                    later.add(p);
                } else if (marks.size() < MOST) {
                    add(new Mark(p, level.getBlockState(p).getBlock(), null, 0, by.getUUID()));
                    done++;
                }
            }
            for (BlockPos p : later) {
                if (marks.size() >= MOST) break;
                add(new Mark(p, level.getBlockState(p).getBlock(), null, 0, by.getUUID()));
                done++;
            }
            // A plan for the same place would only put it back
            for (BlockPos p : new ArrayList<>(ghosts.keySet())) if (inside(p, a, b) && may(by, p)) drop(p);
            return new Count(done, 0, 0, outside);
        }
        Tiers.Step step = how == Marker.UP ? Tiers.Step.UP : how == Marker.TOP ? Tiers.Step.TOP : Tiers.Step.DOWN;
        for (BlockPos p : found) {
            String to = Tiers.after(BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock()).toString(), step,
                    id -> BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(id)));
            if (to == null) continue;
            if (!may(by, p)) {
                outside++;
                continue;
            }
            add(new Mark(p, level.getBlockState(p).getBlock(), BuiltInRegistries.BLOCK.get(ResourceLocation.parse(to)), 0, by.getUUID()));
            done++;
        }
        return new Count(done, 0, 0, outside);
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
        if (site.tag instanceof Ghost g) return build(g) ? Done.DONE : ghosts.get(g.pos) == g ? Done.LATER : Done.GONE;
        if (site.tag instanceof Mark m) {
            // Whoever was asked just now may have done something to it
            if (!holds(m)) {
                unmark(m.pos);
                return Done.GONE;
            }
            if (m.to != null) {
                boolean did = BlockWork.swap(level, m.pos, m.to, out);
                unmark(m.pos);
                return did ? Done.DONE : Done.GONE;
            }
            if (!BlockWork.canTakeDown(level, m.pos)) {
                unmark(m.pos);
                return Done.GONE;
            }
            if (!BlockWork.takeDown(level, m.pos, room, out, BlockWork.carefully(level))) return Done.MORE;
            unmark(m.pos);
            return Done.DONE;
        }
        if (site.tag instanceof BlockPos p) {
            repairs.remove(p);
            Mending.heal(level, p);
            BlockWork.sparks(level, p);
        }
        return Done.DONE;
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

    /** Makes a ghost real. True if that used up what it costs. */
    boolean build(Ghost g) {
        if (g.tagOnly) {
            CompoundTag tag = g.settings.getCompound(DroneLevel.TAG);
            drop(g.pos);
            return DroneLevel.of(level).stick(g.pos, tag, d -> Settings.rotation(g.turn).rotate(Settings.mirror(g.turn).mirror(d)));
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
        if (g.settings != null) Settings.paste(level, g.pos, g.settings, g.turn);
        built(g);
        return true;
    }

    /** The Skarn break a block that somebody built, inside a tower's square: the builders will put it back. */
    private static void lost(ServerLevel level, BlockPos pos, BlockState state) {
        if (Parts.natural(state) || !DroneLevel.of(level).covers(pos)) return;
        Ghosts all = of(level);
        BlockPos at = Parts.anchor(level, pos);
        BlockState plan = Parts.plain(level.getBlockState(at));
        if (plan == null || Parts.cost(plan) == null || all.ghosts.size() >= MOST || all.marks.containsKey(at)) return;
        all.add(new Ghost(at, plan, PlanShapes.settings(level, at), Turn.NONE, 0, false, null));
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
        if (level.getGameTime() % 20 == 7) mend();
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
            if (repairs.containsKey(p) || !drones.covers(p) || Parts.natural(level.getBlockState(p))) continue;
            Site<ItemKey> s = new Site<>(Task.REPAIR, p.getX() + 0.5, p.getY() + 1.1, p.getZ() + 0.5, null, 0, p);
            repairs.put(p, s);
            grid().addSite(s);
        }
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        Map<BlockState, Integer> index = new LinkedHashMap<>();
        long[] at = new long[ghosts.size()];
        int[] what = new int[at.length], paste = new int[at.length], turn = new int[at.length], by = new int[at.length];
        Map<UUID, Integer> people = new LinkedHashMap<>();
        ListTag settings = new ListTag();
        int i = 0;
        for (Ghost g : ghosts.values()) {
            at[i] = g.pos.asLong();
            what[i] = index.computeIfAbsent(g.state, s -> index.size());
            paste[i] = g.paste;
            turn[i] = g.turn.code() | (g.tagOnly ? 8 : 0);
            by[i] = number(people, g.by);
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
        tag.putLongArray("at", at);
        tag.putIntArray("what", what);
        tag.putIntArray("paste", paste);
        tag.putIntArray("turn", turn);
        tag.put("settings", settings);
        tag.putIntArray("by", by);
        List<Mark> gone = marks.values().stream().filter(m -> m.to == null).toList();
        tag.putLongArray("down", gone.stream().mapToLong(m -> m.pos.asLong()).toArray());
        Map<Block, Integer> blocks = new LinkedHashMap<>();
        tag.putIntArray("down_was", gone.stream().mapToInt(m -> blocks.computeIfAbsent(m.was, b -> blocks.size())).toArray());
        tag.putIntArray("down_by", gone.stream().mapToInt(m -> number(people, m.by)).toArray());
        ListTag names = new ListTag();
        for (Block b : blocks.keySet()) names.add(StringTag.valueOf(BuiltInRegistries.BLOCK.getKey(b).toString()));
        tag.put("blocks", names);
        ListTag swaps = new ListTag();
        for (Mark m : marks.values()) {
            if (m.to == null) continue;
            CompoundTag s = new CompoundTag();
            s.putLong("at", m.pos.asLong());
            s.putString("to", BuiltInRegistries.BLOCK.getKey(m.to).toString());
            s.putString("was", BuiltInRegistries.BLOCK.getKey(m.was).toString());
            if (m.by != null) s.putUUID("by", m.by);
            swaps.add(s);
        }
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
        long[] at = tag.getLongArray("at");
        int[] what = tag.getIntArray("what"), paste = tag.getIntArray("paste"), turn = tag.getIntArray("turn"), by = tag.getIntArray("by");
        ListTag ids = tag.getList("people", Tag.TAG_INT_ARRAY);
        UUID[] people = new UUID[ids.size()];
        for (int i = 0; i < people.length; i++) people[i] = NbtUtils.loadUUID(ids.get(i));
        for (int i = 0; i < at.length && i < what.length && i < paste.length && i < turn.length; i++) {
            BlockState s = what[i] >= 0 && what[i] < states.length ? states[what[i]] : null;
            boolean tagOnly = (turn[i] & 8) != 0;
            if (s == null || tagOnly && settings.get(i) == null) continue;
            Ghost x = new Ghost(BlockPos.of(at[i]), s, settings.get(i), Turn.of(turn[i]), paste[i], tagOnly, person(people, by, i));
            g.ghosts.put(x.pos, x);
        }
        long[] down = tag.getLongArray("down");
        int[] was = tag.getIntArray("down_was"), downBy = tag.getIntArray("down_by");
        ListTag blocks = tag.getList("blocks", Tag.TAG_STRING);
        for (int i = 0; i < down.length; i++) {
            // Older worlds don't say what was marked
            Block b = i < was.length && was[i] >= 0 && was[i] < blocks.size() ? block(blocks.getString(was[i])) : Blocks.AIR;
            Mark m = new Mark(BlockPos.of(down[i]), b, null, 0, person(people, downBy, i));
            g.marks.put(m.pos, m);
        }
        ListTag swaps = tag.getList("swaps", Tag.TAG_COMPOUND);
        for (int i = 0; i < swaps.size(); i++) {
            ResourceLocation to = ResourceLocation.tryParse(swaps.getCompound(i).getString("to"));
            if (to == null || !BuiltInRegistries.BLOCK.containsKey(to)) continue;
            CompoundTag s = swaps.getCompound(i);
            Mark m = new Mark(BlockPos.of(s.getLong("at")), block(s.getString("was")), BuiltInRegistries.BLOCK.get(to), 0, s.hasUUID("by") ? s.getUUID("by") : null);
            g.marks.put(m.pos, m);
        }
        g.nextPaste = Math.max(1, tag.getInt("next"));
        return g;
    }

    public Ghosts() {}
}
