package io.github.pirut.axismundi.portal;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisRespawn;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.feature.EndPlatformFeature;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/**
 * End portals inside {@code axismundi:world} (design §4.2, ledger S10 + N7).
 *
 * <ul>
 *   <li><b>Entry:</b> an End portal anywhere below the End band runs vanilla's own End-entry calculation
 *       ({@code EndPortalBlock.getPortalDestination}) with {@code ServerLevel.END_SPAWN_POINT} raised by the End
 *       band's offset: the platform at {@code (100, 689, 0)}, so obsidian at 688 and air 689..691, and a player's feet
 *       at 689.0 facing west (other entities at 690.0, as vanilla drops them one block higher).</li>
 *   <li><b>Exit fountain:</b> an End portal in the End band is the End's exit. A player who hasn't seen the credits
 *       gets the real {@code ServerPlayer.showEndCredits()}; their respawn afterwards goes through
 *       {@code findRespawnPositionAndUseSpawnBlock}, which is {@link AxisRespawn}. Everyone else goes there directly.
 *       The respawn cubes are leased when the credits start and the respawn waits for them, so it never loads cubes on
 *       the server thread.</li>
 * </ul>
 */
public final class AxisEndPortals {
    /** Vanilla's {@code ServerLevel.END_SPAWN_POINT} {@code (100, 50, 0)}, in the End band. */
    public static final BlockPos END_SPAWN_POINT = ServerLevel.END_SPAWN_POINT.above(AxisBands.END_OFFSET);
    /** The cubes the End platform and an arrival on it read: the platform's 5x5, plus a cube round it. */
    private static final long[] ENTRY_CUBES = AxisTrips.blockBox(
            END_SPAWN_POINT.getX() - 18, END_SPAWN_POINT.getX() + 18,
            END_SPAWN_POINT.getY() - 18, END_SPAWN_POINT.getY() + 18,
            END_SPAWN_POINT.getZ() - 18, END_SPAWN_POINT.getZ() + 18);
    /** Ticks a credits respawn lease is kept for a player who never respawns. */
    private static final int CREDITS_TICKS = 6000;

    private static final Map<MinecraftServer, Map<UUID, Credits>> CREDITS = Collections.synchronizedMap(new IdentityHashMap<>());

    private AxisEndPortals() {}

    private record Credits(CubeLease lease, long[] keys, int started) {}

    /** True when an End portal at {@code y} is the End's exit rather than a way in. */
    public static boolean isExit(int y) {
        return AxisBands.ofY(y) == AxisBands.Band.END;
    }

    /** An entity touched an End portal block: start readying where it leads. */
    public static void touch(ServerLevel axis, Entity entity, BlockPos pos) {
        if (isExit(pos.getY())) {
            AxisTrips.touch(axis, entity, AxisTrips.Kind.END_EXIT, pos, AxisEndPortals::exitSource);
        } else {
            AxisTrips.touch(axis, entity, AxisTrips.Kind.END_ENTRY, pos, AxisEndPortals::entrySource);
        }
    }

    /** Vanilla asks where the End portal at {@code pos} leads (null, holding the entity, while its cubes load). */
    @Nullable
    public static DimensionTransition destination(ServerLevel axis, Entity entity, BlockPos pos) {
        return isExit(pos.getY())
                ? AxisTrips.destination(axis, entity, AxisTrips.Kind.END_EXIT, pos, true, AxisEndPortals::exitSource)
                : AxisTrips.destination(axis, entity, AxisTrips.Kind.END_ENTRY, pos, true, AxisEndPortals::entrySource);
    }

    /**
     * An End portal trip's source: every End portal of a kind (way in, or exit) leads to the same place, so one trip;
     * it holds while the block the entity entered by is still an End portal of that kind (S4).
     */
    private record Portal(AxisTrips.Kind kind, BlockPos entry, AxisTrips.Step first) implements AxisTrips.Source {
        @Override public Object key() { return kind; }

        @Override
        public boolean holds(ServerLevel axis, ServerCubeWorld cubes, Entity entity) {
            return cubes.getBlockState(entry).is(net.minecraft.world.level.block.Blocks.END_PORTAL)
                    && isExit(entry.getY()) == (kind == AxisTrips.Kind.END_EXIT);
        }
    }

    private static AxisTrips.Source entrySource(ServerLevel axis, ServerCubeWorld cubes, Entity entity, BlockPos portal) {
        return new Portal(AxisTrips.Kind.END_ENTRY, portal.immutable(), entry(axis, cubes, entity, portal));
    }

    private static AxisTrips.Source exitSource(ServerLevel axis, ServerCubeWorld cubes, Entity entity, BlockPos portal) {
        return new Portal(AxisTrips.Kind.END_EXIT, portal.immutable(), exit(axis, cubes, entity, portal));
    }

    private static AxisTrips.Step entry(ServerLevel axis, ServerCubeWorld cubes, Entity entity, BlockPos portal) {
        return new AxisTrips.Step() {
            @Override public long[] cubes() { return ENTRY_CUBES; }

            @Override public AxisTrips.Outcome run(ServerLevel level, ServerCubeWorld cubes, Entity who) {
                return new AxisTrips.Arrive(AxisEndPortals::enterEnd);
            }
        };
    }

    /** Vanilla's End entry, raised into the End band (EndPortalBlock.getPortalDestination, the End branch). */
    private static DimensionTransition enterEnd(Entity entity) {
        ServerLevel axis = (ServerLevel) entity.level();
        Vec3 vec3 = END_SPAWN_POINT.getBottomCenter();
        EndPlatformFeature.createEndPlatform(axis, BlockPos.containing(vec3).below(), true);
        float yRot = Direction.WEST.toYRot();
        if (entity instanceof ServerPlayer) {
            vec3 = vec3.subtract(0.0, 1.0, 0.0);
        }
        return new DimensionTransition(axis, vec3, entity.getDeltaMovement(), yRot, entity.getXRot(),
                DimensionTransition.PLAY_PORTAL_SOUND.then(DimensionTransition.PLACE_PORTAL_TICKET));
    }

    private static AxisTrips.Step exit(ServerLevel axis, ServerCubeWorld cubes, Entity entity, BlockPos portal) {
        long[] keys = entity instanceof ServerPlayer player ? respawnCubes(axis, player) : spawnCubes(axis);
        return new AxisTrips.Step() {
            @Override public long[] cubes() { return keys; }

            @Override public AxisTrips.Outcome run(ServerLevel level, ServerCubeWorld cubes, Entity who) {
                return new AxisTrips.Arrive(AxisEndPortals::leaveEnd);
            }
        };
    }

    /** Vanilla's End exit (EndPortalBlock.getPortalDestination, the other branch), through {@link AxisRespawn}. */
    @Nullable
    private static DimensionTransition leaveEnd(Entity entity) {
        ServerLevel axis = (ServerLevel) entity.level();
        if (entity instanceof ServerPlayer player) {
            // S5: core's AxisRespawn (behind findRespawnPositionAndUseSpawnBlock). Its loaded-only spawn scan reads the
            // cubes this trip leased; when it finds no verified spot it returns a holding spot whose post-transition
            // hands the player to arriveWhenReady, after this trip's own teleport, like a first-login arrival.
            return player.findRespawnPositionAndUseSpawnBlock(false, DimensionTransition.DO_NOTHING);
        }
        BlockPos spawn = axis.getSharedSpawnPos();
        Vec3 landing = AxisRespawn.resolveSafeOverworldSpawn(axis, spawn.getX(), spawn.getZ());
        // S5: no verified spot within core's bounded search: the mob stays in the fountain this time.
        if (landing == null) return null;
        return new DimensionTransition(axis, landing, entity.getDeltaMovement(), entity.getYRot(), entity.getXRot(),
                DimensionTransition.PLAY_PORTAL_SOUND.then(DimensionTransition.PLACE_PORTAL_TICKET));
    }

    /**
     * A player who hasn't seen the credits stepped into the exit fountain: the real credits, and a lease on the cubes
     * their respawn will read.
     */
    public static void showCredits(ServerLevel axis, ServerPlayer player) {
        player.showEndCredits();
        if (!(CubicLevel.of(axis) instanceof ServerCubeWorld cubes)) return;
        Map<UUID, Credits> credits = CREDITS.computeIfAbsent(axis.getServer(), s -> new HashMap<>());
        Credits old = credits.remove(player.getUUID());
        if (old != null) old.lease().close();
        long[] keys = respawnCubes(axis, player);
        credits.put(player.getUUID(), new Credits(cubes.lease(keys), keys, axis.getServer().getTickCount()));
    }

    /**
     * A player who saw the credits asked to respawn: null when the respawn may go ahead now, else what to wait for
     * before asking again (its cubes loading). A lease that lapsed during long credits is taken again (S5).
     */
    @Nullable
    public static java.util.concurrent.CompletableFuture<?> respawnWait(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        ServerLevel axis = AxisWorlds.world(server);
        if (axis == null || !(CubicLevel.of(axis) instanceof ServerCubeWorld cubes)) return null;
        Map<UUID, Credits> credits = CREDITS.computeIfAbsent(server, s -> new HashMap<>());
        Credits pending = credits.get(player.getUUID());
        if (pending == null || pending.lease().isReleased()) {
            if (pending != null) credits.remove(player.getUUID(), pending);
            long[] keys = respawnCubes(axis, player);
            pending = new Credits(cubes.lease(keys), keys, server.getTickCount());
            credits.put(player.getUUID(), pending);
        }
        for (long key : pending.keys()) {
            if (cubes.cube(key) == null) {
                if (pending.lease().ready().isDone()) {
                    // Failed (the server stopping): don't wait on it again.
                    credits.remove(player.getUUID());
                    return null;
                }
                return pending.lease().ready();
            }
        }
        return null;
    }

    /** The respawn after the credits went ahead: let go of its cubes. */
    public static void respawned(ServerPlayer player) {
        Map<UUID, Credits> credits = CREDITS.get(player.getServer());
        Credits done = credits == null ? null : credits.remove(player.getUUID());
        if (done != null) done.lease().close();
    }

    private record Replay(int queuedAt, Runnable run) {}

    private static final Map<MinecraftServer, java.util.List<Replay>> REPLAYS = Collections.synchronizedMap(new IdentityHashMap<>());

    /**
     * Runs {@code replay} on the server thread on a later server tick than this one (N5): never inline, and never in
     * the task queue the server drains before this tick's count moves on.
     */
    public static void replayNextTick(MinecraftServer server, Runnable replay) {
        int now = server.getTickCount();
        server.execute(() -> REPLAYS.computeIfAbsent(server, s -> new java.util.ArrayList<>()).add(new Replay(now, replay)));
    }

    public static void tick(MinecraftServer server) {
        java.util.List<Replay> replays = REPLAYS.get(server);
        if (replays != null && !replays.isEmpty()) {
            int now = server.getTickCount();
            java.util.List<Replay> due = new java.util.ArrayList<>();
            replays.removeIf(r -> r.queuedAt() < now && due.add(r));
            for (Replay r : due) r.run().run();
        }
        expireCredits(server, CREDITS_TICKS);
    }

    /** The tick a credits respawn's current lease was taken on, or -1 (for the tests). */
    public static int creditsStarted(ServerPlayer player) {
        Map<UUID, Credits> credits = CREDITS.get(player.getServer());
        Credits pending = credits == null ? null : credits.get(player.getUUID());
        return pending == null ? -1 : pending.started();
    }

    /**
     * Lets go of credits leases older than {@code maxAge} ticks (any age below 0). N5: each is out of the map before
     * it is closed, since closing a waiting lease runs its waiters, and a waiter may take a new lease for the same player.
     */
    public static void expireCredits(MinecraftServer server, int maxAge) {
        Map<UUID, Credits> credits = CREDITS.get(server);
        if (credits == null || credits.isEmpty()) return;
        int now = server.getTickCount();
        java.util.List<Credits> expired = new java.util.ArrayList<>();
        for (Map.Entry<UUID, Credits> entry : new java.util.ArrayList<>(credits.entrySet())) {
            if (maxAge >= 0 && now - entry.getValue().started() <= maxAge) continue;
            credits.remove(entry.getKey(), entry.getValue());
            expired.add(entry.getValue());
        }
        for (Credits c : expired) c.lease().close();
    }

    /** The lease a credits respawn is waiting on, or null (for the tests). */
    @Nullable
    public static CubeLease creditsLease(ServerPlayer player) {
        Map<UUID, Credits> credits = CREDITS.get(player.getServer());
        Credits pending = credits == null ? null : credits.get(player.getUUID());
        return pending == null ? null : pending.lease();
    }

    public static void clear(MinecraftServer server) {
        REPLAYS.remove(server);
        Map<UUID, Credits> credits = CREDITS.remove(server);
        if (credits != null) for (Credits c : credits.values()) c.lease().close();
    }

    /** The cubes {@link AxisRespawn} reads for a player: round their bed or anchor, and round the world spawn. */
    static long[] respawnCubes(ServerLevel axis, ServerPlayer player) {
        BlockPos respawn = player.getRespawnPosition();
        if (respawn != null && AxisWorlds.WORLD.equals(player.getRespawnDimension())) {
            return AxisTrips.union(around(respawn), spawnCubes(axis));
        }
        return spawnCubes(axis);
    }

    /** The cubes {@link AxisRespawn#resolveSafeOverworldSpawn} loads round the world spawn. */
    static long[] spawnCubes(ServerLevel axis) {
        BlockPos spawn = axis.getSharedSpawnPos();
        int estY = 64;
        if (CubicLevel.of(axis) instanceof ServerCubeWorld cubes) {
            estY = cubes.generator() instanceof AxisGenerator gen
                    ? Math.max(gen.surfaceY(spawn.getX(), spawn.getZ()), gen.waterY(spawn.getX(), spawn.getZ()))
                    : Math.max(cubes.generator().surfaceY(spawn.getX(), spawn.getZ()), cubes.generator().waterY(spawn.getX(), spawn.getZ()));
        }
        // Clamped exactly as resolveSafeOverworldSpawn clamps it before loading.
        int clamped = Math.min(AxisBands.OVERWORLD_MAX_Y - 2, Math.max(AxisBands.OVERWORLD_MIN_Y + 1, estY));
        return around(new BlockPos(spawn.getX(), clamped, spawn.getZ()));
    }

    /** The 3x3x3 cubes round a block, as {@code AxisReadiness.ensureLoadedSync(.., 1)} loads them. */
    private static long[] around(BlockPos pos) {
        int cx = pos.getX() >> 4, cy = pos.getY() >> 4, cz = pos.getZ() >> 4;
        return AxisTrips.box(cx - 1, cx + 1, cy - 1, cy + 1, cz - 1, cz + 1);
    }
}
