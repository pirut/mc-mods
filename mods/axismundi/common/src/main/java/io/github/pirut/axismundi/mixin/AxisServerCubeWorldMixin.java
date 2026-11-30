package io.github.pirut.axismundi.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.function.BooleanSupplier;
import net.minecraft.util.thread.BlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Bounds {@link ServerCubeWorld#loadAllNow} during {@link AxisWorlds#skyHoldPosition} so a stalled
 * disk, untouched-save drain, or generator read returns early and lets sky-hold fall back cleanly to
 * {@link AxisWorlds#SAFE_CEILING_HOLD_Y}.
 */
@Mixin(value = ServerCubeWorld.class, remap = false)
abstract class AxisServerCubeWorldMixin {
    @Inject(method = "untouchedSettled", at = @At("HEAD"), cancellable = true, remap = false)
    private static void axismundi$boundSkyHoldUntouchedSettled(CallbackInfoReturnable<Boolean> cir) {
        if (AxisWorlds.isSkyHoldLoadTimedOut()) {
            cir.setReturnValue(false);
        }
    }

    @WrapOperation(
            method = "loadAllNow",
            at = @At(
                    value = "INVOKE",
                    target = "Lio/github/pirut/chunks3/ServerTasks;await(Lnet/minecraft/util/thread/BlockableEventLoop;Ljava/util/function/BooleanSupplier;Ljava/util/function/BooleanSupplier;Ljava/util/function/BooleanSupplier;)V",
                    remap = true),
            remap = false)
    private void axismundi$boundSkyHoldAwait(
            BlockableEventLoop<?> server,
            BooleanSupplier poll,
            BooleanSupplier done,
            BooleanSupplier stop,
            Operation<Void> original) {
        BooleanSupplier boundedStop = AxisWorlds.hasSkyHoldLoadDeadline()
                ? () -> stop.getAsBoolean() || AxisWorlds.isSkyHoldLoadTimedOut()
                : stop;
        original.call(server, poll, done, boundedStop);
    }
}
