package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.PowerNet;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.world.PowerNode;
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
import net.minecraft.world.level.chunk.LevelChunk;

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

    /** All networks of all levels together, as of the last tick. */
    public record Totals(double supply, double demand, double used, double stored, double capacity, int posts) {}

    /** Wires strung from one new post, and the most any post takes. */
    private static final int NEW_WIRES = 5, MOST_WIRES = 10;
    /** Ticks between two looks around by a post. */
    private static final int SCAN_EVERY = 20;
    /** Widest footprint radius there is (BigBlock). */
    private static final int MAX_RADIUS = 2, MAX_HEIGHT = 6;

    private static final Map<ServerLevel, PowerGrid> GRIDS = new IdentityHashMap<>();

    private final ServerLevel level;
    private final Long2ObjectLinkedOpenHashMap<PostBlockEntity> posts = new Long2ObjectLinkedOpenHashMap<>();
    private final List<Net> nets = new ArrayList<>();
    private Reference2ObjectOpenHashMap<BlockEntity, Net> owners = new Reference2ObjectOpenHashMap<>();
    /** Posts or wires changed. */
    private boolean rewire;
    /** What the posts reach changed. */
    private boolean regroup;
    private long ticks;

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

    public static Totals totals() {
        double supply = 0, demand = 0, used = 0, stored = 0, capacity = 0;
        int posts = 0;
        for (PowerGrid g : GRIDS.values()) {
            for (Net n : g.nets) {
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
        BlockPos at = BigBlock.resolve(level, pos);
        PostBlockEntity post = posts.get(at.asLong());
        if (post != null) return post.net;
        BlockEntity be = level.getBlockEntity(at);
        Net owner = be == null ? null : owners.get(be);
        if (owner != null) return owner;
        for (PostBlockEntity p : posts.values()) if (covers(p, pos, 0, 1)) return p.net;
        return null;
    }

    void add(PostBlockEntity post) {
        if (posts.put(post.getBlockPos().asLong(), post) != post) rewire = true;
    }

    void remove(PostBlockEntity post) {
        if (posts.remove(post.getBlockPos().asLong(), post)) rewire = true;
    }

    /** A post was broken (not just unloaded): its wires come down. */
    void cut(PostBlockEntity post) {
        for (int i = 0; i < post.wireCount(); i++) {
            PostBlockEntity other = posts.get(post.wire(i).asLong());
            if (other != null) other.removeWire(post.getBlockPos());
        }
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
        if (rewire) {
            rewire = false;
            for (PostBlockEntity p : new ArrayList<>(posts.values())) if (p.fresh) string(p);
            rebuild();
            regroup = true;
        }
        for (PostBlockEntity p : posts.values()) {
            if (!p.rescan && (ticks + p.getBlockPos().hashCode()) % SCAN_EVERY != 0) continue;
            p.rescan = false;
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

    /** Strings a new post's wires to the nearest posts, leaving out those it reaches by way of a nearer one. */
    private void string(PostBlockEntity post) {
        post.fresh = false;
        BlockPos at = post.getBlockPos();
        int reach = post.kind().reach;
        List<PostBlockEntity> near = new ArrayList<>();
        for (PostBlockEntity p : posts.values()) {
            double r = Math.min(reach, p.kind().reach);
            if (p != post && p.wireCount() < MOST_WIRES && p.getBlockPos().distSqr(at) <= r * r) near.add(p);
        }
        near.sort((a, b) -> Double.compare(a.getBlockPos().distSqr(at), b.getBlockPos().distSqr(at)));
        int strung = 0;
        for (int i = 0; i < near.size() && strung < NEW_WIRES; i++) {
            PostBlockEntity p = near.get(i);
            if (post.wiredTo(p.getBlockPos())) continue;
            boolean joined = false;
            for (int j = 0; j < i && !joined; j++) joined = between(post, near.get(j), p);
            if (joined) continue;
            post.addWire(p.getBlockPos());
            p.addWire(at);
            strung++;
        }
        post.setChanged();
    }

    /** Whether b stands between a and c, nearer to both than they are to each other, and is or will be joined to c. */
    private static boolean between(PostBlockEntity a, PostBlockEntity b, PostBlockEntity c) {
        double direct = a.getBlockPos().distSqr(c.getBlockPos()), last = b.getBlockPos().distSqr(c.getBlockPos());
        int reach = Math.min(b.kind().reach, c.kind().reach);
        return last < direct && last <= reach * reach && (b.net == null || c.net == null || b.net == c.net);
    }

    private void rebuild() {
        nets.clear();
        for (PostBlockEntity p : posts.values()) p.net = null;
        List<PostBlockEntity> queue = new ArrayList<>();
        for (PostBlockEntity start : posts.values()) {
            if (start.net != null) continue;
            Net net = new Net();
            nets.add(net);
            start.net = net;
            queue.add(start);
            while (!queue.isEmpty()) {
                PostBlockEntity p = queue.remove(queue.size() - 1);
                net.posts.add(p);
                // Switched off: still feeds what is around it, if anything there makes power, but nothing goes along its wires
                if (!p.conducts()) continue;
                for (int i = p.wireCount() - 1; i >= 0; i--) {
                    BlockPos far = p.wire(i);
                    PostBlockEntity other = posts.get(far.asLong());
                    if (other == null) {
                        // Its other end went while this chunk was away
                        if (level.isLoaded(far) && !(level.getBlockState(far).getBlock() instanceof PostBlock)) p.removeWire(far);
                    } else if (other.net == null && other.conducts()) {
                        other.net = net;
                        queue.add(other);
                    }
                }
            }
        }
    }

    private static boolean covers(PostBlockEntity post, BlockPos pos, int radius, int height) {
        BlockPos p = post.getBlockPos();
        int r = post.kind().supply;
        return Math.abs(pos.getX() - p.getX()) <= r + radius && Math.abs(pos.getZ() - p.getZ()) <= r + radius
                && pos.getY() <= p.getY() + r && pos.getY() + height - 1 >= p.getY() - r;
    }

    private List<BlockEntity> look(PostBlockEntity post) {
        List<BlockEntity> found = new ArrayList<>();
        BlockPos p = post.getBlockPos();
        int r = post.kind().supply + MAX_RADIUS;
        int x0 = SectionPos.blockToSectionCoord(p.getX() - r), x1 = SectionPos.blockToSectionCoord(p.getX() + r);
        int z0 = SectionPos.blockToSectionCoord(p.getZ() - r), z1 = SectionPos.blockToSectionCoord(p.getZ() + r);
        for (int cx = x0; cx <= x1; cx++) {
            for (int cz = z0; cz <= z1; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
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
        List<BlockEntity> machines = net.machines;
        int n = machines.size();
        for (int i = 0; i < n; i++) {
            BlockEntity be = machines.get(i);
            if (be.isRemoved()) {
                regroup = true;
                continue;
            }
            PowerNode node = (PowerNode) be;
            demand += node.demand();
            supply += node.supply();
            stored += node.stored();
            capacity += node.capacity();
        }
        PowerNet.Result r = PowerNet.solve(demand, supply, stored, capacity);
        for (int i = 0; i < n; i++) {
            BlockEntity be = machines.get(i);
            if (be.isRemoved()) continue;
            PowerNode node = (PowerNode) be;
            if (r.storedDelta() != 0 && node.capacity() > 0) {
                // Charge by free room, drain by what is there, so several stores fill and empty together
                double share = r.storedDelta() > 0 ? (node.capacity() - node.stored()) / Math.max(1e-9, capacity - stored)
                        : node.stored() / Math.max(1e-9, stored);
                node.addStored(r.storedDelta() * share);
            }
            node.powerTick(r.satisfaction(), r.used());
        }
        net.shortFor = demand > 0 && r.satisfaction() < 0.5 ? net.shortFor + 1 : 0;
        net.stats = new Stats(demand, supply, r.used() * supply, stored + r.storedDelta(), capacity, r.satisfaction(), net.posts.size(), n);
    }
}
