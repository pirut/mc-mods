package io.github.pirut.compat;

import java.util.concurrent.ScheduledExecutorService;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Creates daemon schedulers for Neruina 3.3.5's {@code ConditionalRunnable} and shuts them down with the server they
 * were created for.
 *
 * <p>Neruina's {@code ConditionalRunnable} uses {@code Executors.newScheduledThreadPool(1)} with the default non-daemon
 * thread factory to wait for a player when a ticking-entity exception happens on an empty server. If the server stops
 * before a player joins, that thread never stops and keeps a dedicated server's JVM alive. Daemon threads guarantee it
 * can never block JVM exit, whatever else happens.
 *
 * <p>On top of that, each scheduler is tied to the {@link MinecraftServer} current at creation time. An early sweep runs
 * on {@link ServerStoppingEvent}; the final cleanup runs on {@link ServerStoppedEvent}, which fires after teardown and
 * also after a crash that skips the stopping event. Once a server is closed, any scheduler created for it afterwards is
 * born shut down and ignores submissions quietly, so a late Neruina broadcast cannot keep polling or pin the old server
 * in singleplayer. Stopping one server never touches a newer server's schedulers.
 *
 * <p>A scheduler created while no server is current (nothing to tie it to) is only daemon, not tracked.
 */
public final class NeruinaSchedulers {
    private static final ServerScopedSchedulers<MinecraftServer> SCHEDULERS =
        new ServerScopedSchedulers<>(PirutCompatMod.LOGGER, "neruina-conditional-");

    private NeruinaSchedulers() {}

    public static ScheduledExecutorService create(int corePoolSize) {
        return SCHEDULERS.create(ServerLifecycleHooks.getCurrentServer(), corePoolSize);
    }

    static void onServerStopping(ServerStoppingEvent event) {
        log(SCHEDULERS.sweep(event.getServer()), "stopping");
    }

    static void onServerStopped(ServerStoppedEvent event) {
        log(SCHEDULERS.close(event.getServer()), "stopped");
    }

    private static void log(int stopped, String phase) {
        if (stopped > 0) {
            PirutCompatMod.LOGGER.info("Shut down {} pending Neruina broadcast scheduler(s) on server {}", stopped, phase);
        }
    }
}
