package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.Waking;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.SplittableRandom;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * One field of geodes and the Skarn that stand idle round it. They are a number, a seed and one bit for each that has fallen; only while a
 * player is near do they stand there as bodies, asleep, and go back to being a number when everybody has left.
 */
final class NestField {
    /** Players closer to the middle than this see the guards; beyond {@link #CLOSES} they are put away. */
    private static final int OPENS = 112, CLOSES = 144, AT_MOST = 120;
    /** Bodies put up in one look (each second). */
    private static final int A_LOOK = 24;
    /** One that fell is back after about this many ticks, if nobody is near. */
    private static final int HEALS = 2400;

    final BlockPos centre;
    final List<BlockPos> geodes = new ArrayList<>();
    /** The chunks with geodes in them, as x and z in turn: where the field listens. */
    int[] ears = new int[0];
    /** Din taken in, towards the next attack; game times until which it rests, and until which it has had its revenge. */
    double fill;
    long restUntil, angryUntil;
    private final BitSet fallen = new BitSet();
    private long healed;

    /** Who stands at each berth now. */
    private final SkarnEntity[] bodies = new SkarnEntity[AT_MOST];
    private boolean open;

    NestField(BlockPos centre) {
        this.centre = centre.immutable();
    }

    void add(BlockPos geode) {
        if (!geodes.contains(geode)) geodes.add(geode.immutable());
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
        if (open && !geodes.isEmpty()) fill(level, swarm, waking);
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
            if (!level.isPositionEntityTicking(BlockPos.containing(x, 64, z))) continue;
            made++;
            // The big ones have the first berths
            SkarnKind kind = i < guard.monoliths() ? SkarnKind.MONOLITH : i < guard.monoliths() + guard.rams() ? SkarnKind.RAM
                    : i < guard.size() - guard.chippers() ? SkarnKind.LOBBER : SkarnKind.CHIPPER;
            e = swarm.placeAt(kind, guard.grade(), x, z, Integer.MIN_VALUE, true);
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
    }

    // ------------------------------------------------------------------ what happens to it

    /** A body of it is gone, or went off to an attack. */
    void lost(SkarnEntity e) {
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
    }

    double distance(BlockPos pos) {
        return Math.hypot(pos.getX() - centre.getX(), pos.getZ() - centre.getZ());
    }

    // ------------------------------------------------------------------ saving

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putLong("at", centre.asLong());
        long[] g = new long[geodes.size()];
        for (int i = 0; i < g.length; i++) g[i] = geodes.get(i).asLong();
        t.putLongArray("geodes", g);
        t.putLongArray("fallen", fallen.toLongArray());
        t.putDouble("fill", fill);
        t.putLong("rest", restUntil);
        return t;
    }

    static NestField load(CompoundTag t) {
        NestField n = new NestField(BlockPos.of(t.getLong("at")));
        for (long g : t.getLongArray("geodes")) n.geodes.add(BlockPos.of(g));
        n.fallen.or(BitSet.valueOf(t.getLongArray("fallen")));
        n.fill = Mth.clamp(t.getDouble("fill"), 0, 1e4);
        n.restUntil = t.getLong("rest");
        n.listen();
        return n;
    }
}
