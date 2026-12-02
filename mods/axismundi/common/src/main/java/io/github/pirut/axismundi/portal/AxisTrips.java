package io.github.pirut.axismundi.portal;

import io.github.pirut.axismundi.AxisMundi;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Portal trips inside {@code axismundi:world}: every Nether portal, End portal and End gateway crossing waits for the
 * cubes it reads and writes to be loaded, through Chunks3 cube leases, so the server thread never generates or loads a
 * cube for a portal.
 *
 * <p>A trip is a chain of {@link Step}s. Each step names the cubes it needs; once they are all loaded it runs on the
 * server thread and either names a next step, arrives, or stops. Leases are asked for when an entity first touches a
 * portal (so a player standing in a Nether portal for its four seconds usually finds everything ready), but steps
 * that change the world (building an exit frame, an End platform, a gateway) only run once vanilla asks for the
 * destination, as vanilla only builds when it teleports.
 *
 * <p>When vanilla asks before the cubes are ready, the destination is null for now, the entity is held where it is
 * (End portals and gateways only, so nobody falls through a stronghold portal into its lava), and the trip finishes
 * the teleport itself on the tick the cubes arrive. Server thread only.
 */
public final class AxisTrips {
    /** What a trip is for; one trip per entity at a time. */
    public enum Kind { NETHER, END_ENTRY, END_EXIT, GATEWAY }

    /** One stage of a trip: the cubes it needs, then what it does with them. */
    public interface Step {
        /** Cube keys ({@link io.github.pirut.chunks3.CubeKey#pack}) that must be loaded before {@link #run}. */
        long[] cubes();

        /** Server thread, every cube of {@link #cubes} loaded and leased. */
        Outcome run(ServerLevel axis, ServerCubeWorld cubes, Entity entity);
    }

    /** Where an arriving entity lands, worked out at the moment it goes (its offset in a frame, say). */
    @FunctionalInterface
    public interface Exit {
        @Nullable DimensionTransition toward(Entity entity);
    }

    public sealed interface Outcome permits Next, Arrive, Stop {}
    public record Next(Step step) implements Outcome {}
    public record Arrive(Exit exit) implements Outcome {}
    public record Stop(String why) implements Outcome {}

    /** Ticks a trip whose entity left the portal keeps its leases before giving up. */
    private static final int UNTOUCHED_TICKS = 100;
    /** Ticks a trip vanilla asked for may wait for its cubes before it gives up and lets go of the entity. */
    private static final int WAIT_TICKS = 1200;
    /** Most steps one trip runs back to back in a tick. */
    private static final int MAX_STEPS = 8;

    private static final Map<MinecraftServer, Map<UUID, Trip>> TRIPS = Collections.synchronizedMap(new IdentityHashMap<>());

    /** Diagnostics (read by the headless tests). */
    private static final AtomicLong DEFERRED = new AtomicLong();
    private static final AtomicLong IMMEDIATE = new AtomicLong();
    private static final AtomicLong UNREADY_RUNS = new AtomicLong();
    private static final AtomicLong REKEYED_RUNS = new AtomicLong();
    /** The cubes the running step was leased and checked for (server thread, set only while a step runs). */
    @Nullable private static long[] runningStepKeys;
    private static final AtomicLong LONGEST_ADVANCE_NANOS = new AtomicLong();

    private AxisTrips() {}

    /** Teleports finished by a trip itself, after vanilla asked before the cubes were ready. */
    public static long deferredTeleports() { return DEFERRED.get(); }

    /** Destinations returned straight to vanilla, the cubes already loaded. */
    public static long immediateTeleports() { return IMMEDIATE.get(); }

    /** Steps that found a cube of their own lease missing when they ran (re-leased instead). Should stay 0. */
    public static long unreadyRuns() { return UNREADY_RUNS.get(); }

    /**
     * Steps that found they need cubes they were not leased for, because the world changed while they waited (another
     * trip linked or built a frame nearby), and so asked for those cubes and waited again. Expected now and then.
     */
    public static long rekeyedRuns() { return REKEYED_RUNS.get(); }

    /** Longest time one call into a trip's steps took on the server thread, in milliseconds (building included). */
    public static double longestAdvanceMillis() { return LONGEST_ADVANCE_NANOS.get() / 1_000_000.0; }

    /** Trips in flight on a server. */
    public static int active(MinecraftServer server) {
        Map<UUID, Trip> trips = TRIPS.get(server);
        return trips == null ? 0 : trips.size();
    }

    /** Whether an entity has a trip in flight. */
    public static boolean pending(Entity entity) {
        Map<UUID, Trip> trips = entity.getServer() == null ? null : TRIPS.get(entity.getServer());
        return trips != null && trips.containsKey(entity.getUUID());
    }

    /**
     * Starts readying a trip when an entity touches a portal, without changing the world. Does nothing if the entity
     * already has a trip through the same portal.
     */
    public static void touch(ServerLevel axis, Entity entity, Kind kind, BlockPos entry, SourceFactory sources) {
        Trip trip = trip(axis, entity, kind, entry, sources);
        if (trip != null) trip.lastTouch = axis.getServer().getTickCount();
    }

    /**
     * Where a trip starts: the portal an entity is in, named exactly (a Nether frame by its full anchor), whether the
     * entity may still go through it, and the trip's first step.
     */
    public interface Source {
        /** The portal's identity; touching a portal with another identity starts another trip. */
        Object key();

        /**
         * Server thread, every tick until the trip ends: the portal still stands as it was and the entity can still go
         * through it (for a Nether frame, it still overlaps the frame). A trip whose source no longer holds is dropped.
         */
        boolean holds(ServerLevel axis, ServerCubeWorld cubes, Entity entity);

        Step first();
    }

    /** The source of a trip through the portal block {@code entry}, or null when that portal leads nowhere. */
    @FunctionalInterface
    public interface SourceFactory {
        @Nullable Source source(ServerLevel axis, ServerCubeWorld cubes, Entity entity, BlockPos entry);
    }

    /**
     * Vanilla asks where a portal leads: the transition if every step can run now, else null while the cubes load
     * (the trip then teleports the entity itself when they do). {@code hold} keeps the entity in place meanwhile.
     */
    @Nullable
    public static DimensionTransition destination(ServerLevel axis, Entity entity, Kind kind, BlockPos entry, boolean hold, SourceFactory sources) {
        Trip trip = trip(axis, entity, kind, entry, sources);
        if (trip == null) return null;
        // N4: from now on the trip stands or falls with the portal block vanilla chose for this request.
        AxisTrips.Source chosen = sources.source(axis, trip.cubes, entity, entry);
        if (chosen != null && chosen.key().equals(trip.source.key())) trip.source = chosen;
        int now = axis.getServer().getTickCount();
        trip.lastTouch = now;
        if (!trip.requested) {
            trip.requested = true;
            trip.requestedAt = now;
        }
        DimensionTransition transition = advance(trip);
        if (transition != null) {
            IMMEDIATE.incrementAndGet();
            return transition;
        }
        if (trip.closed) return null;
        if (hold && trip.hold == null) trip.hold = entity.position();
        return null;
    }

    @Nullable
    private static Trip trip(ServerLevel axis, Entity entity, Kind kind, BlockPos entry, SourceFactory sources) {
        if (!AxisWorlds.isAxisWorld(axis) || !(CubicLevel.of(axis) instanceof ServerCubeWorld cubes)) return null;
        MinecraftServer server = axis.getServer();
        Source source = sources.source(axis, cubes, entity, entry);
        if (source == null || !source.holds(axis, cubes, entity)) return null;
        Map<UUID, Trip> trips = TRIPS.computeIfAbsent(server, s -> new HashMap<>());
        Trip trip = trips.get(entity.getUUID());
        if (trip != null && trip.entity == entity && trip.kind == kind && trip.source.key().equals(source.key())) return trip;
        if (trip != null) trip.close();
        trip = new Trip(axis, cubes, entity, kind, source, server.getTickCount());
        trips.put(entity.getUUID(), trip);
        trip.lease();
        return trip;
    }

    /** Runs a trip's steps as far as its cubes allow; the transition once it arrives, else null. */
    @Nullable
    private static DimensionTransition advance(Trip trip) {
        long start = System.nanoTime();
        try {
            return advanceSteps(trip);
        } finally {
            LONGEST_ADVANCE_NANOS.accumulateAndGet(System.nanoTime() - start, Math::max);
        }
    }

    @Nullable
    private static DimensionTransition advanceSteps(Trip trip) {
        for (int i = 0; i < MAX_STEPS && !trip.closed; i++) {
            if (trip.exit == null) {
                if (!trip.stepReady()) return null;
                Outcome outcome;
                runningStepKeys = trip.stepKeys;
                try {
                    outcome = trip.step.run(trip.axis, trip.cubes, trip.entity);
                } catch (RuntimeException failure) {
                    AxisMundi.LOGGER.error("Axis Mundi {} trip for {} failed", trip.kind, trip.entity, failure);
                    trip.close();
                    return null;
                } finally {
                    runningStepKeys = null;
                }
                if (outcome instanceof Stop stop) {
                    AxisMundi.LOGGER.debug("Axis Mundi {} trip for {} stopped: {}", trip.kind, trip.entity, stop.why());
                    trip.close();
                    return null;
                }
                if (outcome instanceof Next next) {
                    trip.step = next.step();
                    trip.lease();
                    continue;
                }
                trip.exit = ((Arrive) outcome).exit();
            }
            DimensionTransition transition = trip.exit.toward(trip.entity);
            if (transition == null) {
                trip.close();
                return null;
            }
            // The leases are let go once the entity is there; the arrival's own view holds the cubes after that.
            return new DimensionTransition(transition.newLevel(), transition.pos(), transition.speed(), transition.yRot(),
                    transition.xRot(), transition.missingRespawnBlock(), transition.postDimensionTransition().then(e -> trip.close()));
        }
        return null;
    }

    /** Server tick: holds waiting entities, finishes trips whose cubes arrived, and drops stale ones. */
    public static void tick(MinecraftServer server) {
        Map<UUID, Trip> trips = TRIPS.get(server);
        if (trips == null || trips.isEmpty()) return;
        int now = server.getTickCount();
        for (Trip trip : new ArrayList<>(trips.values())) {
            if (trip.closed) continue;
            Entity entity = trip.entity;
            if (entity.isRemoved() || entity.level() != trip.axis || !trip.source.holds(trip.axis, trip.cubes, entity)) {
                // Gone, or out of the portal, or the portal is gone: no trip, as in vanilla.
                trip.close();
                continue;
            }
            if (!trip.requested) {
                if (now - trip.lastTouch > UNTOUCHED_TICKS) trip.close();
                continue;
            }
            if (now - trip.requestedAt > WAIT_TICKS) {
                AxisMundi.LOGGER.warn("Axis Mundi {} trip for {} gave up after {} ticks waiting for cubes", trip.kind, entity, WAIT_TICKS);
                trip.close();
                continue;
            }
            DimensionTransition transition = advance(trip);
            if (transition != null) {
                DEFERRED.incrementAndGet();
                entity.setPortalCooldown();
                entity.changeDimension(transition);
                trip.close();
            } else if (!trip.closed && trip.hold != null) {
                hold(entity, trip.hold);
            }
        }
        trips.values().removeIf(t -> t.closed);
    }

    private static void hold(Entity entity, Vec3 at) {
        entity.setDeltaMovement(Vec3.ZERO);
        entity.resetFallDistance();
        if (entity.position().distanceToSqr(at) < 0.01) return;
        if (entity instanceof ServerPlayer player) {
            player.connection.teleport(at.x, at.y, at.z, player.getYRot(), player.getXRot());
        } else {
            entity.setPos(at);
        }
    }

    /** Server stop: lets go of every trip's leases. */
    public static void clear(MinecraftServer server) {
        Map<UUID, Trip> trips = TRIPS.remove(server);
        if (trips == null) return;
        for (Trip trip : trips.values()) trip.close();
    }

    private static final class Trip {
        final ServerLevel axis;
        final ServerCubeWorld cubes;
        final Entity entity;
        final Kind kind;
        final List<CubeLease> leases = new ArrayList<>();
        Source source;
        Step step;
        long[] stepKeys;
        @Nullable Exit exit;
        @Nullable Vec3 hold;
        boolean requested;
        boolean closed;
        int requestedAt;
        int lastTouch;

        Trip(ServerLevel axis, ServerCubeWorld cubes, Entity entity, Kind kind, Source source, int now) {
            this.axis = axis;
            this.cubes = cubes;
            this.entity = entity;
            this.kind = kind;
            this.source = source;
            this.step = source.first();
            this.lastTouch = now;
        }

        void lease() {
            stepKeys = step.cubes();
            if (stepKeys.length == 0) return;
            CubeLease lease = cubes.lease(stepKeys);
            leases.add(lease);
            lease.ready().whenComplete((ready, failure) -> {
                if (failure != null && !closed) close();
            });
        }

        boolean stepReady() {
            for (long key : stepKeys) {
                if (cubes.cube(key) == null) return false;
            }
            return true;
        }

        void close() {
            if (closed) return;
            closed = true;
            for (CubeLease lease : leases) lease.close();
            leases.clear();
            Map<UUID, Trip> trips = TRIPS.get(axis.getServer());
            if (trips != null) trips.remove(entity.getUUID(), this);
        }
    }

    /**
     * Whether every cube of a key set is loaded (for steps that check before reading). A missing cube the running step
     * was leased for counts as {@link #unreadyRuns} (a bug: leased cubes stay loaded); one it was not leased for, as
     * {@link #rekeyedRuns} (its key set grew while it waited).
     */
    static boolean loaded(ServerCubeWorld cubes, long[] keys) {
        for (long key : keys) {
            if (cubes.cube(key) == null) {
                (contains(runningStepKeys, key) ? UNREADY_RUNS : REKEYED_RUNS).incrementAndGet();
                return false;
            }
        }
        return true;
    }

    private static boolean contains(@Nullable long[] keys, long key) {
        if (keys == null) return false;
        for (long k : keys) {
            if (k == key) return true;
        }
        return false;
    }

    /** Joins key arrays, dropping repeats. */
    static long[] union(long[]... parts) {
        it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet set = new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet();
        for (long[] part : parts) for (long key : part) set.add(key);
        return set.toLongArray();
    }

    /** Cube keys of an inclusive cube box. */
    static long[] box(int minCx, int maxCx, int minCy, int maxCy, int minCz, int maxCz) {
        int count = (maxCx - minCx + 1) * (maxCy - minCy + 1) * (maxCz - minCz + 1);
        long[] keys = new long[Math.max(0, count)];
        int i = 0;
        for (int cy = minCy; cy <= maxCy; cy++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                for (int cx = minCx; cx <= maxCx; cx++) keys[i++] = io.github.pirut.chunks3.CubeKey.pack(cx, cy, cz);
            }
        }
        return keys;
    }

    /** Cube keys of the block box, inclusive. */
    static long[] blockBox(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        return box(minX >> 4, maxX >> 4, minY >> 4, maxY >> 4, minZ >> 4, maxZ >> 4);
    }
}
