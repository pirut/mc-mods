package io.github.pirut.axismundi;

import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/**
 * Shared cube-readiness and lease contract for Axis Mundi (consumed by arrivals, portals,
 * gateways, respawn, and the Ender Dragon arena), backed by Chunks3's {@link CubeLease} API.
 */
public final class AxisReadiness {
    private static final Map<MinecraftServer, Map<Object, CubeLease>> PINS =
            Collections.synchronizedMap(new IdentityHashMap<>());

    private AxisReadiness() {}

    /**
     * Requests generation/loading of every cube in the inclusive cube box without blocking the server thread.
     * Completes on the server thread once all cubes in the box are loaded, then releases the temporary lease.
     */
    public static CompletableFuture<Void> readyBox(
            ServerLevel axis, int minCx, int maxCx, int minCy, int maxCy, int minCz, int maxCz) {
        if (!(CubicLevel.of(axis) instanceof ServerCubeWorld cubes)) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> done = new CompletableFuture<>();
        Runnable acquire = () -> {
            try {
                CubeLease lease = cubes.lease(minCx, minCy, minCz, maxCx, maxCy, maxCz);
                lease.ready().whenComplete((ready, err) -> {
                    lease.close();
                    if (err != null) {
                        done.completeExceptionally(err);
                    } else {
                        done.complete(null);
                    }
                });
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        };
        MinecraftServer server = axis.getServer();
        if (server.isSameThread()) {
            acquire.run();
        } else {
            server.execute(acquire);
        }
        return done;
    }

    /**
     * Acquires and returns a {@link CubeLease} directly for an inclusive cube box (server thread).
     * Returns {@code null} if {@code axis} is not a cubic server level.
     */
    @Nullable
    public static CubeLease leaseBox(
            ServerLevel axis, int minCx, int maxCx, int minCy, int maxCy, int minCz, int maxCz) {
        if (!(CubicLevel.of(axis) instanceof ServerCubeWorld cubes)) {
            return null;
        }
        return cubes.lease(minCx, minCy, minCz, maxCx, maxCy, maxCz);
    }

    /**
     * Retains a cube box against unload under {@code token} (e.g., dragon arena or portal transition).
     * Replacing an existing pin under the same token closes the prior lease first.
     */
    public static CompletableFuture<Void> pinBox(
            ServerLevel axis, Object token, int minCx, int maxCx, int minCy, int maxCy, int minCz, int maxCz) {
        if (!(CubicLevel.of(axis) instanceof ServerCubeWorld cubes)) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> ready = new CompletableFuture<>();
        Runnable pin = () -> {
            try {
                Map<Object, CubeLease> serverPins =
                        PINS.computeIfAbsent(axis.getServer(), s -> new ConcurrentHashMap<>());
                CubeLease lease = cubes.lease(minCx, minCy, minCz, maxCx, maxCy, maxCz);
                CubeLease previous = serverPins.put(token, lease);
                if (previous != null) {
                    previous.close();
                }
                lease.ready().whenComplete((l, err) -> {
                    if (err != null) {
                        ready.completeExceptionally(err);
                    } else {
                        ready.complete(null);
                    }
                });
            } catch (Throwable t) {
                ready.completeExceptionally(t);
            }
        };
        MinecraftServer server = axis.getServer();
        if (server.isSameThread()) {
            pin.run();
        } else {
            server.execute(pin);
        }
        return ready;
    }

    /** Returns true if {@code token} currently holds an active (unreleased) pin on {@code axis}. */
    public static boolean isPinned(ServerLevel axis, Object token) {
        Map<Object, CubeLease> serverPins = PINS.get(axis.getServer());
        if (serverPins == null) return false;
        CubeLease lease = serverPins.get(token);
        return lease != null && !lease.isReleased();
    }

    /** Returns true if {@code token} holds an active pin whose leased cubes are all loaded and ready. */
    public static boolean isPinReady(ServerLevel axis, Object token) {
        Map<Object, CubeLease> serverPins = PINS.get(axis.getServer());
        if (serverPins == null) return false;
        CubeLease lease = serverPins.get(token);
        return lease != null && !lease.isReleased() && lease.isReady();
    }

    /** Releases a previously pinned cube box. */
    public static void unpin(ServerLevel axis, Object token) {
        Map<Object, CubeLease> serverPins = PINS.get(axis.getServer());
        if (serverPins != null) {
            CubeLease lease = serverPins.remove(token);
            if (lease != null) {
                lease.close();
            }
        }
    }

    /**
     * Bounded synchronous readiness helper for vanilla sync callbacks (e.g., bed/anchor respawn).
     * {@code cubeRadius} is clamped to at most 2 cubes and uses Chunks3's pumping {@code loadAllNow}
     * so source-level scheduling never deadlocks the server thread.
     */
    public static void ensureLoadedSync(ServerLevel axis, BlockPos pos, int cubeRadius) {
        if (!(CubicLevel.of(axis) instanceof ServerCubeWorld cubes)) return;
        int r = Math.max(0, Math.min(cubeRadius, 2));
        int side = 2 * r + 1;
        long[] keys = new long[side * side * side];
        int cx = pos.getX() >> 4;
        int cy = pos.getY() >> 4;
        int cz = pos.getZ() >> 4;
        int i = 0;
        for (int dy = -r; dy <= r; dy++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx++) {
                    keys[i++] = CubeKey.pack(cx + dx, cy + dy, cz + dz);
                }
            }
        }
        cubes.loadAllNow(keys);
    }

    static void clear(MinecraftServer server) {
        Map<Object, CubeLease> serverPins = PINS.remove(server);
        if (serverPins != null) {
            for (CubeLease lease : serverPins.values()) {
                lease.close();
            }
            serverPins.clear();
        }
    }
}
