package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.PoleGraph;
import io.github.pirut.clamorworks.core.PowerNet;
import io.github.pirut.clamorworks.core.access.Cables;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.PowerNode;
import io.github.pirut.clamorworks.world.Spot;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Power in one level. Posts joined by wires make a network; every {@link PowerNode} block entity with any part of its
 * footprint in a post's supply square belongs to that post's network, and is found by looking, so machines don't have to
 * sign up. Each network is solved once a tick. Server thread only; only loaded posts and machines take part.
 */
public final class PowerGrid {
    /** How a network did last tick. Amounts are per tick, except stored and capacity. */
    public record Stats(double demand, double supply, double used, double stored, double capacity, double satisfaction, int posts, int machines) {
        public static final Stats NONE = new Stats(0, 0, 0, 0, 0, 0, 0, 0);

        /** False where no post reaches. */
        public boolean connected() {
            return posts > 0;
        }
    }

    static final class Net {
        final List<PostBlockEntity> posts = new ArrayList<>();
        final List<BlockEntity> machines = new ArrayList<>();
        Stats stats = Stats.NONE;
        /** Ticks it has given less than half of what was wanted. */
        int shortFor;
    }

    /** All networks of a team, in all levels together, as of the last tick. */
    public record Totals(double supply, double demand, double used, double stored, double capacity, int posts) {}

    /** After this many ticks without players a dimension's block entities stand still. */
    private static final int ALONE = 299;
    /** Ticks between two looks around by a post. */
    private static final int SCAN_EVERY = 20;
    /** Widest footprint radius there is (BigBlock). */
    private static final int MAX_RADIUS = 2, MAX_HEIGHT = 6;

    private static final Map<ServerLevel, PowerGrid> GRIDS = new IdentityHashMap<>();

    private final ServerLevel level;
    private final Long2ObjectLinkedOpenHashMap<PostBlockEntity> posts = new Long2ObjectLinkedOpenHashMap<>();
    private final List<Net> nets = new ArrayList<>();
    private Reference2ObjectOpenHashMap<BlockEntity, Net> owners = new Reference2ObjectOpenHashMap<>();
    /** The machines of the network being solved that run. */
    private final List<PowerNode> awake = new ArrayList<>();
    private final List<Cables.Plug> plugs = new ArrayList<>();
    /** Posts or wires changed. */
    private boolean rewire;
    /** What the posts reach changed. */
    private boolean regroup;
    private long ticks;
    /** Ticks without a player in this dimension. */
    private int alone;

    private PowerGrid(ServerLevel level) {
        this.level = level;
    }

    public static PowerGrid of(ServerLevel level) {
        return GRIDS.computeIfAbsent(level, PowerGrid::new);
    }

    /** The network that feeds a machine (any block of it) or a post, or covers this spot. NONE if there is none, or on a client. */
    public static Stats statsAt(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server)) return Stats.NONE;
        PowerGrid grid = GRIDS.get(server);
        Net net = grid == null ? null : grid.netAt(pos);
        return net == null ? Stats.NONE : net.stats;
    }

    /** Call after placing or removing something that uses power, so posts notice at once instead of within a second. Optional. */
    public static void touch(Level level, BlockPos pos) {
        PowerGrid grid = level instanceof ServerLevel server ? GRIDS.get(server) : null;
        if (grid == null) return;
        for (PostBlockEntity p : grid.posts.values()) {
            int r = p.kind().supply + MAX_RADIUS;
            BlockPos at = p.getBlockPos();
            if (Math.abs(at.getX() - pos.getX()) <= r && Math.abs(at.getZ() - pos.getZ()) <= r) p.rescan = true;
        }
    }

    /** A network is that of whoever has put up most of its posts. */
    public static Totals totals(int team) {
        double supply = 0, demand = 0, used = 0, stored = 0, capacity = 0;
        int posts = 0;
        for (PowerGrid g : GRIDS.values()) {
            for (Net n : g.nets) {
                if (g.team(n) != team) continue;
                supply += n.stats.supply;
                demand += n.stats.demand;
                // What was wanted and given: that is what the machines used, whether it came from engines or from batteries
                used += n.stats.demand * n.stats.satisfaction;
                stored += n.stats.stored;
                capacity += n.stats.capacity;
                posts += n.stats.posts;
            }
        }
        return new Totals(supply, demand, used, stored, capacity, posts);
    }

    private int team(Net n) {
        if (n.posts.isEmpty() || Teams.book(level.getServer()).none()) return Teams.EVERYONE;
        // The one that is left when each post has struck out one of another team
        int best = Teams.EVERYONE, left = 0;
        for (PostBlockEntity p : n.posts) {
            int t = Teams.team(level, p.getBlockPos());
            if (left == 0) best = t;
            left += t == best ? 1 : -1;
        }
        return best;
    }

    /** Visits one post of every network that has been short of power for this long. */
    public static void forShort(ServerLevel level, int ticks, Consumer<BlockPos> visitor) {
        PowerGrid g = GRIDS.get(level);
        if (g != null) for (Net n : g.nets) if (n.shortFor >= ticks && !n.posts.isEmpty()) visitor.accept(n.posts.get(0).getBlockPos());
    }

    public interface PostVisitor {
        /** @param reach blocks around it that get power. @param met 0..1 of what its network wants, -1 if nothing there wants or makes any */
        void post(BlockPos pos, int reach, double met);
    }

    public static void forEachPost(ServerLevel level, PostVisitor visitor) {
        PowerGrid g = GRIDS.get(level);
        if (g == null) return;
        for (PostBlockEntity p : g.posts.values()) {
            Stats s = p.net == null ? Stats.NONE : p.net.stats;
            visitor.post(p.getBlockPos(), p.kind().supply, s.machines == 0 ? -1 : s.satisfaction);
        }
    }

    /** A post's switch was thrown. */
    void switched() {
        rewire = true;
    }

    private Net netAt(BlockPos pos) {
        if (!Chunks.there(level, pos)) return null;
        BlockPos at = BigBlock.resolve(level, pos);
        PostBlockEntity post = posts.get(Spot.key(at));
        if (post != null) return post.net;
        BlockEntity be = Chunks.entity(level, at);
        Net owner = be == null ? null : owners.get(be);
        if (owner != null) return owner;
        for (PostBlockEntity p : posts.values()) if (covers(p, pos, 0, 1)) return p.net;
        return null;
    }

    void add(PostBlockEntity post) {
        if (posts.put(Spot.key(post.getBlockPos()), post) != post) rewire = true;
    }

    void remove(PostBlockEntity post) {
        if (posts.remove(Spot.key(post.getBlockPos()), post)) rewire = true;
    }

    /** A post was broken (not just unloaded): its wires come down. */
    void cut(PostBlockEntity post) {
        for (int i = 0; i < post.wireCount(); i++) {
            PostBlockEntity other = posts.get(Spot.key(post.wire(i)));
            if (other != null) other.removeWire(post.getBlockPos());
        }
        // Another one in its place starts afresh. If this one comes back, it brings along what it remembers
        for (PostBlockEntity p : posts.values()) if (p != post && (p.cutFrom(post) || p.tiedTo(post))) p.forget(post.getBlockPos());
        rewire = true;
    }

    // ------------------------------------------------------------------ every tick

    static void tickAll(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally()) return;
        for (PowerGrid g : GRIDS.values()) g.tick();
    }

    static void clear() {
        GRIDS.clear();
    }

    private void tick() {
        ticks++;
        if (posts.isEmpty() && nets.isEmpty()) return;
        // The game stops all machines of a dimension some time after the last player has left it: engines that stand still must not fill batteries
        alone = level.players().isEmpty() && level.getForcedChunks().isEmpty() ? alone + 1 : 0;
        if (alone > ALONE) return;
        for (PostBlockEntity p : posts.values()) if (p.checkSignal) p.feel();
        if (rewire) {
            rewire = false;
            for (PostBlockEntity p : new ArrayList<>(posts.values())) if (p.fresh) string(p);
            rebuild();
            regroup = true;
        }
        for (PostBlockEntity p : posts.values()) {
            if (!p.rescan && (ticks + p.getBlockPos().hashCode()) % SCAN_EVERY != 0) continue;
            p.rescan = false;
            p.feel();
            List<BlockEntity> found = look(p);
            if (!found.equals(p.supplied)) {
                p.supplied = found;
                regroup = true;
            }
        }
        if (regroup) {
            regroup = false;
            group();
        }
        for (Net n : nets) solve(n);
    }

    /** Strings a new post's wires: see {@link PoleGraph#string}. */
    private void string(PostBlockEntity post) {
        post.fresh = false;
        for (PostBlockEntity p : PoleGraph.string(post, posts.values())) wire(post, p);
        // What only one of two remembers, because it came out of a plan, the other learns now
        for (PostBlockEntity p : posts.values()) {
            if (p == post || !PoleGraph.inReach(post, p)) continue;
            boolean cut = PoleGraph.cut(post, p);
            if (!cut && !post.tiedTo(p) && !p.tiedTo(post)) continue;
            post.remember(p.getBlockPos(), !cut);
            p.remember(post.getBlockPos(), !cut);
        }
        post.setChanged();
    }

    private static void wire(PostBlockEntity a, PostBlockEntity b) {
        a.addWire(b.getBlockPos());
        b.addWire(a.getBlockPos());
    }

    private void rebuild() {
        nets.clear();
        for (List<PostBlockEntity> group : PoleGraph.nets(posts.values(), this::wired)) {
            Net net = new Net();
            net.posts.addAll(group);
            for (PostBlockEntity p : group) p.net = net;
            nets.add(net);
        }
    }

    /** The posts at the other ends of its wires, as far as they are loaded. */
    private List<PostBlockEntity> wired(PostBlockEntity p) {
        List<PostBlockEntity> out = new ArrayList<>(p.wireCount());
        for (int i = p.wireCount() - 1; i >= 0; i--) {
            BlockPos far = p.wire(i);
            PostBlockEntity other = posts.get(Spot.key(far));
            BlockState there = other != null ? null : Chunks.state(level, far);
            if (other != null) out.add(other);
            // Its other end went while this chunk was away
            else if (there != null && !(there.getBlock() instanceof PostBlock)) p.removeWire(far);
        }
        return out;
    }

    // ------------------------------------------------------------------ wires by hand

    /** What came of a player's wish to have a wire between two posts changed. */
    enum Wired { CUT, JOINED, TOO_FAR, FULL }

    /** Takes the wire between two posts down if there is one, and puts one up if not. Both remember what was wanted. */
    Wired toggle(PostBlockEntity a, PostBlockEntity b) {
        if (a.wiredTo(b)) {
            part(a, b);
            return Wired.CUT;
        }
        if (!PoleGraph.inReach(a, b)) return Wired.TOO_FAR;
        if (a.wireCount() >= PoleGraph.MOST_WIRES || b.wireCount() >= PoleGraph.MOST_WIRES) return Wired.FULL;
        tie(a, b);
        return Wired.JOINED;
    }

    private void part(PostBlockEntity a, PostBlockEntity b) {
        a.remember(b.getBlockPos(), false);
        b.remember(a.getBlockPos(), false);
        a.removeWire(b.getBlockPos());
        b.removeWire(a.getBlockPos());
        rewire = true;
    }

    private void tie(PostBlockEntity a, PostBlockEntity b) {
        a.remember(b.getBlockPos(), true);
        b.remember(a.getBlockPos(), true);
        wire(a, b);
        rewire = true;
    }

    /** A post was given what another remembered, by a plan or the like: makes its wires fit that, as far as the others stand already. */
    void obey(PostBlockEntity post) {
        for (PostBlockEntity p : new ArrayList<>(posts.values())) {
            if (p == post) continue;
            if (post.cutFrom(p)) part(post, p);
            else if (post.tiedTo(p) && !post.wiredTo(p) && PoleGraph.inReach(post, p) && post.wireCount() < PoleGraph.MOST_WIRES
                    && p.wireCount() < PoleGraph.MOST_WIRES) tie(post, p);
        }
    }

    private static boolean covers(PostBlockEntity post, BlockPos pos, int radius, int height) {
        BlockPos p = post.getBlockPos();
        return PoleGraph.covers(p.getX(), p.getY(), p.getZ(), post.kind().supply, pos.getX(), pos.getY(), pos.getZ(), radius, height);
    }

    /** No machine is higher, in blocks: one that begins so far below a pole's reach may still end in it. */
    private static final int TALLEST = 8;

    private List<BlockEntity> look(PostBlockEntity post) {
        List<BlockEntity> found = new ArrayList<>();
        BlockPos p = post.getBlockPos();
        int r = post.kind().supply + MAX_RADIUS;
        int x0 = SectionPos.blockToSectionCoord(p.getX() - r), x1 = SectionPos.blockToSectionCoord(p.getX() + r);
        int z0 = SectionPos.blockToSectionCoord(p.getZ() - r), z1 = SectionPos.blockToSectionCoord(p.getZ() + r);
        for (int cx = x0; cx <= x1; cx++) {
            for (int cz = z0; cz <= z1; cz++) {
                for (BlockEntity be : Chunks.things(level, cx, cz, p.getY(), post.kind().supply + TALLEST)) {
                    if (!(be instanceof PowerNode) || be.isRemoved()) continue;
                    BigBlock big = be.getBlockState().getBlock() instanceof BigBlock b ? b : null;
                    if (covers(post, be.getBlockPos(), big == null ? 0 : big.footRadius(), big == null ? 1 : big.footHeight())) found.add(be);
                }
            }
        }
        return found;
    }

    /** Gives every machine in reach to one network, and tells those that lost theirs. */
    private void group() {
        Reference2ObjectOpenHashMap<BlockEntity, Net> before = owners;
        owners = new Reference2ObjectOpenHashMap<>();
        for (Net n : nets) {
            n.machines.clear();
            for (PostBlockEntity p : n.posts) {
                for (BlockEntity be : p.supplied) {
                    if (!be.isRemoved() && owners.putIfAbsent(be, n) == null) n.machines.add(be);
                }
            }
        }
        for (BlockEntity be : before.keySet()) {
            if (!be.isRemoved() && !owners.containsKey(be)) ((PowerNode) be).powerTick(0, 0);
        }
    }

    private void solve(Net net) {
        double demand = 0, supply = 0, stored = 0, capacity = 0;
        double[] byTurn = new double[PowerNet.TURNS];
        List<BlockEntity> machines = net.machines;
        int n = machines.size();
        awake.clear();
        plugs.clear();
        for (int i = 0; i < n; i++) {
            BlockEntity be = machines.get(i);
            if (be.isRemoved()) {
                regroup = true;
                continue;
            }
            PowerNode node = (PowerNode) be;
            // Too far from everybody to run: an engine there burns nothing and a drill digs nothing. A battery only holds, and does that anywhere
            if (node.capacity() <= 0 && !Chunks.ticks(level, be.getBlockPos())) continue;
            awake.add(node);
            demand += node.demand();
            double makes = node.supply();
            supply += makes;
            if (makes > 0) byTurn[node.powerTurn()] += makes;
            stored += node.stored();
            capacity += node.capacity();
        }
        // What cables of other mods bring and want
        for (PostBlockEntity p : net.posts) {
            Cables.Plug plug = p.plugged();
            if (plug == null) continue;
            plugs.add(plug);
            demand += plug.demand();
            supply += plug.supply();
            byTurn[PowerNet.ENGINES] += plug.supply();
        }
        PowerNet.Result r = PowerNet.solve(demand, supply, stored, capacity);
        double[] load = PowerNet.shares(r.used() * supply, byTurn);
        for (PowerNode node : awake) {
            if (r.storedDelta() != 0 && node.capacity() > 0) {
                // Charge by free room, drain by what is there, so several stores fill and empty together
                double share = r.storedDelta() > 0 ? (node.capacity() - node.stored()) / Math.max(1e-9, capacity - stored)
                        : node.stored() / Math.max(1e-9, stored);
                node.addStored(r.storedDelta() * share);
            }
            node.powerTick(r.satisfaction(), load[node.powerTurn()]);
        }
        for (Cables.Plug plug : plugs) plug.tick(r.satisfaction(), load[PowerNet.ENGINES]);
        net.shortFor = demand > 0 && r.satisfaction() < 0.5 ? net.shortFor + 1 : 0;
        net.stats = new Stats(demand, supply, r.used() * supply, stored + r.storedDelta(), capacity, r.satisfaction(), net.posts.size(), n);
    }
}
