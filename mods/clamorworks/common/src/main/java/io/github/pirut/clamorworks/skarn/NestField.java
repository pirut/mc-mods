package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.core.gear.Blast;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Spot;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * One field of geodes, the Skarn that stand idle round it, and its spires. They are a number, a seed and one bit for each that has fallen; only while a
 * player is near do they stand there as bodies, asleep, and go back to being a number when everybody has left.
 */
final class NestField {
    /** Players closer to the middle than this see the guards; beyond {@link #CLOSES} they are put away. */
    private static final int OPENS = 112, CLOSES = 144, AT_MOST = 120;
    /** Bodies put up in one look (each second). */
    private static final int A_LOOK = 24;
    /** One that fell is back after about this many ticks, if nobody is near. */
    private static final int HEALS = 2400;

    /** A spire that fell is back after this many ticks, and there is time for another one after so many; nobody may stand near. */
    private static final int REGROWS = 36_000, ANOTHER = 6000;

    /** The place of a spire. Once there it stays, whatever becomes of the geodes round it. */
    static final class Post {
        final int x, z;
        /** In the Nether, about its height. */
        int y;
        /** Damage it has taken; the time at which one that fell is back, 0 if it stands. */
        float worn;
        long back;
        /** It hasn't been seen yet: it comes out of the ground when it is. */
        boolean fresh;
        @Nullable
        SkarnSpire body;

        Post(int x, int z) {
            this.x = x;
            this.z = z;
        }
    }

    final BlockPos centre;
    final List<BlockPos> geodes = new ArrayList<>();
    /** The chunks with geodes in them, as x and z in turn: where the field listens. */
    int[] ears = new int[0];
    /** Din taken in, towards the next attack; game times until which it rests, and until which it has had its revenge. */
    double fill;
    /** How loud it is here of all the noise in the land: see {@link io.github.pirut.clamorworks.core.DinField#rumble}. */
    double rumble;
    long restUntil, angryUntil;
    /** Trains that run past: how much of them has been heard lately, where one came nearest, and until when nobody goes after another. */
    double rails;
    private double nearest = Double.MAX_VALUE;
    @Nullable
    private BlockPos track;
    long railsUntil;

    /** A train is heard at a place. {@code loud}: for a second of it, 1 is a few cars at full speed right beside the nest. */
    void hears(BlockPos at, double loud) {
        rails += loud;
        double d = distance(at);
        if (d >= nearest) return;
        nearest = d;
        track = at.immutable();
    }

    /** A second goes by. Returns where the line comes nearest, if that was enough; else null. */
    @Nullable
    BlockPos tracked(double enough) {
        BlockPos out = rails >= enough ? track : null;
        rails *= 0.97;
        if (out != null || rails < 0.05) {
            rails = out == null ? rails : 0;
            nearest = Double.MAX_VALUE;
            track = null;
        }
        return out;
    }
    private final BitSet fallen = new BitSet();
    private long healed;

    /** Who stands at each berth now. */
    private final SkarnEntity[] bodies = new SkarnEntity[AT_MOST];
    private boolean open;
    private int empty;
    private final List<Post> posts = new ArrayList<>();
    /** The most geodes it ever had. */
    int most;
    /**
     * How many geodes the world has planned for it, as long as nobody has been there to see them: it hears and sends attacks all the same. 0 once one
     * was found, or if there turned out to be none.
     */
    int planned;
    /** When this field was first looked at, and when its last spire was added; 0: never. */
    private long born, grew;

    NestField(BlockPos centre) {
        this.centre = centre.immutable();
    }

    void add(BlockPos geode) {
        planned = 0;
        if (!geodes.contains(geode)) geodes.add(geode.immutable());
        most = Math.max(most, geodes.size());
        listen();
    }

    boolean remove(BlockPos geode) {
        boolean there = geodes.remove(geode);
        if (there) listen();
        return there;
    }

    private void listen() {
        int[] out = new int[geodes.size() * 2];
        int n = 0;
        for (BlockPos g : geodes) {
            int cx = g.getX() >> 4, cz = g.getZ() >> 4;
            boolean known = false;
            for (int i = 0; i < n; i += 2) known |= out[i] == cx && out[i + 1] == cz;
            if (known) continue;
            out[n++] = cx;
            out[n++] = cz;
        }
        ears = Arrays.copyOf(out, n);
    }

    private long seed() {
        return centre.asLong() * 0x9E3779B97F4A7C15L;
    }

    /** Who guards it, all told. */
    private Waking.Wave guard(double waking) {
        return Waking.guard(waking, geodes.size(), seed()).times(Math.min(1, SkarnConfig.swarm())).capped(AT_MOST);
    }

    /** How many geodes it has, found or only planned. */
    int size() {
        return Math.max(planned, geodes.size());
    }

    /** How many guards it has left. */
    int guards(double waking) {
        int n = guard(waking).size();
        return n - fallen.get(0, Math.max(n, 1)).cardinality();
    }

    // ------------------------------------------------------------------ once a second

    void tick(ServerLevel level, Swarm swarm, double waking, long now) {
        double near = Double.MAX_VALUE;
        for (ServerPlayer p : level.players()) {
            if (!p.isSpectator()) near = Math.min(near, Math.hypot(p.getX() - centre.getX(), p.getZ() - centre.getZ()));
        }
        if (near < OPENS) open = true;
        else if (near > CLOSES && open) close();
        if (!fallen.isEmpty() && near > 64 && now - healed > HEALS) {
            healed = now;
            fallen.clear(fallen.nextSetBit(0));
        }
        // Somebody stands where it should be, and there is nothing
        if (planned > 0 && near < 40 && Chunks.alive(level, centre.getX(), centre.getY(), centre.getZ()) && ++empty > 10) planned = 0;
        if (geodes.isEmpty()) return;
        if (open) fill(level, swarm, waking);
        spires(level, swarm, waking, near, now);
    }

    // ------------------------------------------------------------------ spires

    private void spires(ServerLevel level, Swarm swarm, double waking, double near, long now) {
        boolean first = born == 0;
        if (first) born = Math.max(1, now);
        int want = (int) Math.round(Waking.spires(waking, geodes.size(), (now - born) / 24_000.0, seed()) * Math.min(1, SkarnConfig.swarm()));
        // A field has those it is old enough for when it is found. After that they come one by one
        while (posts.size() < want && (first || now - grew > ANOTHER && near > 40)) {
            Post p = plant(posts.size());
            if (p == null) break;
            p.fresh = !first;
            posts.add(p);
            grew = now;
        }
        float full = (float) SkarnKind.SPIRE.health(Waking.grade(waking));
        for (Post p : posts) {
            if (p.body != null && p.body.isRemoved()) p.body = null;
            if (p.back != 0) {
                if (now < p.back || near < 40) continue;
                p.back = 0;
                p.worn = 0;
                p.fresh = true;
            }
            if (p.body != null) {
                p.worn = p.body.getMaxHealth() - p.body.getHealth();
                if (near > 64 && p.worn > 0) p.body.heal(full * 0.01f);
                continue;
            }
            p.worn = Math.max(0, p.worn - full * 0.01f);
            if (open) raise(level, swarm, waking, p, now);
        }
    }

    private void raise(ServerLevel level, Swarm swarm, double waking, Post p, long now) {
        if (!Chunks.alive(level, p.x, centre.getY(), p.z)) return;
        SkarnEntity e;
        if (swarm.cinder()) {
            e = swarm.land.floor(p.x, p.z, p.y, 8, SkarnKind.SPIRE.height, false) == Land.WALL ? null : swarm.placeAt(SkarnKind.SPIRE, Waking.grade(waking), p.x + 0.5, p.z + 0.5, p.y, true);
        } else {
            int top = Lands.surface(level, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.x, p.z, centre.getY()) - 1;
            boolean wet = !level.getBlockState(new BlockPos(p.x, top, p.z)).getFluidState().isEmpty();
            e = wet ? null : swarm.placeAt(SkarnKind.SPIRE, Waking.grade(waking), p.x + 0.5, p.z + 0.5, Integer.MIN_VALUE, true);
        }
        if (!(e instanceof SkarnSpire s)) {
            // Nothing to stand on
            p.back = now + REGROWS;
            return;
        }
        s.nest = this;
        s.post = p;
        s.setYRot((float) Math.toDegrees(Math.atan2(-(p.x - centre.getX()), p.z - centre.getZ())));
        s.setHealth(Math.max(1, s.getMaxHealth() - p.worn));
        if (p.fresh) s.grow();
        p.fresh = false;
        p.body = s;
        swarm.enlist(s);
    }

    /** A place for the next one: behind a geode, seen from the middle, so that they look out over the land round the field. */
    @Nullable
    private Post plant(int number) {
        SplittableRandom r = new SplittableRandom(seed() ^ (number + 1) * 0x632BE59BD9B4E019L);
        for (int tries = 0; tries < 24; tries++) {
            BlockPos g = geodes.get(r.nextInt(geodes.size()));
            double a = Math.atan2(g.getZ() - centre.getZ(), g.getX() - centre.getX()) + (r.nextDouble() - 0.5) * 2, d = 5 + r.nextDouble() * 4;
            int x = g.getX() + (int) Math.round(Math.cos(a) * d), z = g.getZ() + (int) Math.round(Math.sin(a) * d);
            boolean free = true;
            for (BlockPos o : geodes) free &= Math.max(Math.abs(o.getX() - x), Math.abs(o.getZ() - z)) >= 4;
            for (Post o : posts) free &= Math.hypot(o.x - x, o.z - z) >= 9;
            if (!free) continue;
            Post p = new Post(x, z);
            p.y = g.getY();
            return p;
        }
        return null;
    }

    /** Where its spires stand. */
    void forEachSpire(Consumer<BlockPos> out) {
        for (Post p : posts) if (p.back == 0) out.accept(new BlockPos(p.x, p.body != null ? p.body.getBlockY() : p.y != 0 ? p.y : centre.getY(), p.z));
    }

    /** A shell falls here from far off. Those nobody stands near take it as numbers. Returns whether it hit any. */
    boolean shelled(double x, double z, double radius, double damage, double waking, long now) {
        boolean hit = false;
        for (Post p : posts) {
            double d = Math.hypot(p.x + 0.5 - x, p.z + 0.5 - z) - SkarnKind.SPIRE.width * 0.5;
            if (p.back != 0 || d > radius) continue;
            hit = true;
            if (p.body != null && !p.body.isRemoved()) continue;
            p.worn += (float) (damage * SkarnSpire.FORCE * Blast.falloff(Math.max(0, d), radius));
            if (p.worn >= SkarnKind.SPIRE.health(Waking.grade(waking))) p.back = now + REGROWS;
        }
        return hit;
    }

    private void fill(ServerLevel level, Swarm swarm, double waking) {
        Waking.Wave guard = guard(waking);
        int made = 0;
        for (int i = 0; i < guard.size() && made < A_LOOK; i++) {
            SkarnEntity e = bodies[i];
            if (e != null && !e.isRemoved() || fallen.get(i)) continue;
            SplittableRandom r = new SplittableRandom(seed() + i * 7919L);
            BlockPos g = geodes.get(i % geodes.size());
            double a = r.nextDouble() * Math.PI * 2, d = 3 + r.nextDouble() * 9;
            double x = g.getX() + 0.5 + Math.cos(a) * d, z = g.getZ() + 0.5 + Math.sin(a) * d;
            if (!Chunks.alive(level, x, centre.getY(), z)) continue;
            made++;
            // The big ones have the first berths
            SkarnKind kind = i < guard.monoliths() ? SkarnKind.MONOLITH : i < guard.monoliths() + guard.rams() ? SkarnKind.RAM
                    : i < guard.size() - guard.chippers() ? SkarnKind.LOBBER : SkarnKind.CHIPPER;
            e = swarm.placeAt(kind, guard.grade(), x, z, swarm.cinder() ? g.getY() : Integer.MIN_VALUE, true);
            if (e == null) continue;
            e.nest = this;
            e.berth = i;
            e.postX = x;
            e.postZ = z;
            e.setAsleep(true);
            bodies[i] = e;
            swarm.enlist(e);
        }
    }

    private void close() {
        open = false;
        for (int i = 0; i < bodies.length; i++) {
            SkarnEntity e = bodies[i];
            if (e != null && !e.isRemoved()) e.discard();
            bodies[i] = null;
        }
        for (Post p : posts) {
            if (p.body != null && !p.body.isRemoved()) p.body.discard();
            p.body = null;
        }
    }

    // ------------------------------------------------------------------ what happens to it

    /** A body of it is gone, or went off to an attack. */
    void lost(SkarnEntity e) {
        if (e instanceof SkarnSpire s) {
            if (s.post == null || s.post.body != s) return;
            s.post.body = null;
            s.post.worn = Math.max(0, s.getMaxHealth() - s.getHealth());
            if (s.isDeadOrDying()) s.post.back = s.level().getGameTime() + REGROWS;
            return;
        }
        if (e.berth < 0 || e.berth >= bodies.length || bodies[e.berth] != e) return;
        bodies[e.berth] = null;
        if (!e.isRemoved() || e.getRemovalReason() == Entity.RemovalReason.KILLED) fallen.set(e.berth);
    }

    /** Everyone within reach of the noise wakes. */
    void alarm(Swarm swarm, double x, double z, double radius, @Nullable LivingEntity foe) {
        for (SkarnEntity e : bodies) {
            if (e == null || !e.isAsleep() || e.isRemoved()) continue;
            double dx = e.getX() - x, dz = e.getZ() - z;
            if (dx * dx + dz * dz <= radius * radius) swarm.wake(e, foe);
        }
    }

    /** All its guards leave for an attack. Returns how many. */
    int rouse(Swarm swarm, BlockPos target) {
        int n = 0;
        for (SkarnEntity e : bodies.clone()) {
            if (e == null || e.isRemoved() || e.isDeadOrDying()) continue;
            swarm.join(e, target);
            n++;
        }
        return n;
    }

    /** Its last geode is broken: those who are left are awake for a while, then lie down. */
    void disband(Swarm swarm) {
        for (SkarnEntity e : bodies.clone()) {
            if (e == null || e.isRemoved()) continue;
            swarm.wake(e, null);
            e.nest = null;
            e.crumbleIn = 400 + e.getRandom().nextInt(1200);
        }
        // Spires have no root without a nest
        for (Post p : posts) if (p.body != null && !p.body.isRemoved()) p.body.kill();
    }

    double distance(BlockPos pos) {
        return Math.hypot(pos.getX() - centre.getX(), pos.getZ() - centre.getZ());
    }

    // ------------------------------------------------------------------ saving

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        Spot.put(t, "at", centre);
        long[] g = new long[geodes.size()];
        for (int i = 0; i < g.length; i++) g[i] = Spot.key(geodes.get(i));
        t.putLongArray("geodes", Spots.out(g));
        t.putLongArray("fallen", fallen.toLongArray());
        t.putDouble("fill", fill);
        t.putLong("rest", restUntil);
        t.putLong("born", born);
        t.putInt("most", most);
        if (planned > 0) t.putInt("planned", planned);
        t.putLong("grew", grew);
        ListTag spires = new ListTag();
        for (Post p : posts) {
            CompoundTag s = new CompoundTag();
            s.putInt("x", p.x);
            s.putInt("z", p.z);
            s.putInt("y", p.y);
            if (p.worn > 0) s.putFloat("worn", p.worn);
            if (p.back != 0) s.putLong("back", p.back);
            if (p.fresh) s.putBoolean("fresh", true);
            spires.add(s);
        }
        t.put("spires", spires);
        return t;
    }

    static NestField load(CompoundTag t) {
        NestField n = new NestField(Spot.get(t, "at"));
        for (long g : Spots.in(t.getLongArray("geodes"))) n.geodes.add(Spot.of(g));
        n.fallen.or(BitSet.valueOf(t.getLongArray("fallen")));
        n.fill = Mth.clamp(t.getDouble("fill"), 0, 1e4);
        n.restUntil = t.getLong("rest");
        n.born = t.getLong("born");
        n.planned = t.getInt("planned");
        n.most = Math.max(n.geodes.size(), t.getInt("most"));
        n.grew = t.getLong("grew");
        ListTag spires = t.getList("spires", Tag.TAG_COMPOUND);
        for (int i = 0; i < spires.size(); i++) {
            CompoundTag s = spires.getCompound(i);
            Post p = new Post(s.getInt("x"), s.getInt("z"));
            p.y = s.getInt("y");
            p.worn = s.getFloat("worn");
            p.back = s.getLong("back");
            p.fresh = s.getBoolean("fresh");
            n.posts.add(p);
        }
        n.listen();
        return n;
    }
}
