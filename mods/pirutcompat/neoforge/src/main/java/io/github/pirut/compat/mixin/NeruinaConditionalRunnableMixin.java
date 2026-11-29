package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.NeruinaSchedulers;
import java.util.concurrent.ScheduledExecutorService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Prevents Neruina 3.3.5's {@code ConditionalRunnable} scheduler thread from keeping a dedicated server's JVM alive
 * after {@code stop}.
 *
 * <p>When Neruina catches a ticking-entity exception while no player is online, {@code MessageHandler.broadcastToPlayers}
 * calls {@code ConditionalRunnable.create} to poll {@code getPlayerCount() > 0} every 10 ms. Its constructor creates a
 * single-thread pool with {@code Executors.newScheduledThreadPool(1)} using the default non-daemon thread factory and
 * never shuts it down if the server stops before a player joins.
 *
 * <p>This wraps that pool creation to use daemon threads and registers each scheduler with {@link NeruinaSchedulers},
 * scoped to the server it was created for, so it is also shut down when that server stops ({@code ServerStoppedEvent}).
 * Submissions to an already shut-down scheduler are a quiet no-op. Neruina's tick-error recovery and delayed player
 * notifications while the server is running are unchanged.
 *
 * <p>Deliberately global (every dimension, not only Earth): it is a server-lifecycle thread fix, not world behaviour.
 * Pinned to Neruina 3.3.5 exactly by {@code PirutCompatMixinPlugin}.
 */
@Pseudo
@Mixin(targets = "com.bawnorton.neruina.thread.ConditionalRunnable", remap = false)
public abstract class NeruinaConditionalRunnableMixin {
    @WrapOperation(
        method = "<init>(Ljava/lang/Runnable;Lcom/bawnorton/neruina/thread/ConditionalRunnable$ConditionChecker;)V",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/concurrent/Executors;newScheduledThreadPool(I)Ljava/util/concurrent/ScheduledExecutorService;"
        ),
        require = 0
    )
    private ScheduledExecutorService pirutcompat$daemonScheduler(
        int corePoolSize,
        Operation<ScheduledExecutorService> original
    ) {
        return NeruinaSchedulers.create(corePoolSize);
    }
}
