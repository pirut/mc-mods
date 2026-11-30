package io.github.pirut.axismundi.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.axismundi.AxisWorlds;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Clamps {@code UntouchedStoreQueue.drainEntryOnce}'s wait timeout to the active
 * {@link AxisWorlds#remainingSkyHoldLoadNanos()} budget so pending untouched saves cannot push
 * {@link AxisWorlds#skyHoldPosition} past its 2-second synchronous deadline.
 */
@Mixin(targets = "io.github.pirut.chunks3.ServerCubeWorld$UntouchedStoreQueue", remap = false)
abstract class AxisUntouchedStoreQueueMixin {
    @WrapOperation(
            method = "drainEntryOnce",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/concurrent/CompletableFuture;get(JLjava/util/concurrent/TimeUnit;)Ljava/lang/Object;",
                    remap = false),
            remap = false)
    private Object axismundi$boundSkyHoldDrainTimeout(
            CompletableFuture<?> future,
            long timeout,
            TimeUnit unit,
            Operation<Object> original) throws InterruptedException, ExecutionException, TimeoutException {
        if (!AxisWorlds.hasSkyHoldLoadDeadline()) {
            return original.call(future, timeout, unit);
        }
        long remainingNanos = AxisWorlds.remainingSkyHoldLoadNanos();
        if (remainingNanos <= 0L) {
            throw new TimeoutException("Axis sky-hold load deadline exceeded");
        }
        long clampedNanos = Math.min(unit.toNanos(timeout), remainingNanos);
        return original.call(future, Math.max(1L, clampedNanos), TimeUnit.NANOSECONDS);
    }
}
