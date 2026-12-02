package io.github.pirut.axismundi.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.axismundi.AxisRespawn;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Coordinates Axis Mundi hold/arrival handoffs with Chunks3's unchanged {@link CubicEvents}:
 * <ul>
 *   <li>Intercepts the 6-arg {@code arriveWhenReady} (which both 5-arg and 6-arg callers go through)
 *       so any replacement arrival cancels an existing Axis handoff cleanly.</li>
 *   <li>Intercepts {@code cancelArrival} so external cancellation releases Axis holds and defers
 *       {@code ARRIVALS} list mutation while {@code arrive} is iterating.</li>
 *   <li>Guards {@code arrive} on Axis worlds against {@link IndexOutOfBoundsException} from mid-loop
 *       cancellations/replacements, skips landing for entries cancelled mid-loop, isolates per-player
 *       landing exemption, and reconciles {@code GIVE_UP} / cancelled-teleport exits at return.</li>
 * </ul>
 */
@Mixin(value = CubicEvents.class, remap = false)
abstract class AxisCubicEventsMixin {
    @Shadow(remap = false) @Final private static List<?> ARRIVALS;

    @Inject(
            method = "arriveWhenReady(Lnet/minecraft/commands/CommandSourceStack;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/server/level/ServerLevel;II[I)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = true)
    private static void axismundi$onArriveWhenReady(
            CommandSourceStack source,
            ServerPlayer player,
            ServerLevel level,
            int x,
            int z,
            @Nullable int[] view,
            CallbackInfo ci) {
        if (player.isRemoved() || !(CubicLevel.of(level) instanceof ServerCubeWorld)) {
            return;
        }
        AxisRespawn.onArrivalReplacing(player, source);
        if (AxisRespawn.deferArriveWhenReadyIfInArrive(source, player, level, x, z, view)) {
            ci.cancel();
        }
    }

    @Inject(method = "cancelArrival", at = @At("HEAD"), cancellable = true, remap = false)
    private static void axismundi$onCancelArrival(ServerPlayer player, CallbackInfo ci) {
        AxisRespawn.onExternalCancelArrival(player);
        if (AxisRespawn.deferCancelArrivalIfInArrive(player)) {
            ci.cancel();
        }
    }

    @WrapOperation(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lio/github/pirut/chunks3/CubicEvents;arrive(Lnet/minecraft/server/level/ServerLevel;Lio/github/pirut/chunks3/ServerCubeWorld;)V",
                    remap = true),
            remap = false)
    private static void axismundi$guardArrive(
            ServerLevel level, ServerCubeWorld cubes, Operation<Void> original) {
        if (!AxisWorlds.isAxisWorld(level)) {
            original.call(level, cubes);
            return;
        }
        AxisRespawn.pruneCancelledHandoffs(level, ARRIVALS);
        AxisRespawn.beginCubicArrive(level);
        try {
            original.call(level, cubes);
        } finally {
            AxisRespawn.endCubicArrive(level);
        }
    }

    @WrapOperation(
            method = "arrive",
            at = @At(value = "INVOKE", target = "Ljava/util/List;get(I)Ljava/lang/Object;", remap = false),
            remap = false)
    private static Object axismundi$captureCurrentArrival(
            List<?> list, int index, Operation<Object> original) {
        Object entry = original.call(list, index);
        if (AxisRespawn.isInCubicArrive()) {
            AxisRespawn.setCurrentArrivalEntry(entry);
        }
        return entry;
    }

    @WrapOperation(
            method = "arrive",
            at = @At(
                    value = "INVOKE",
                    target = "Lio/github/pirut/chunks3/CubicEvents;standOn(Lio/github/pirut/chunks3/ServerCubeWorld;IIIZ)Lnet/minecraft/world/phys/Vec3;",
                    remap = true),
            remap = false)
    private static @Nullable Vec3 axismundi$guardStandOn(
            ServerCubeWorld cubes,
            int x,
            int z,
            int reach,
            boolean loadAll,
            Operation<Vec3> original) {
        if (!AxisRespawn.isInCubicArrive()) {
            return original.call(cubes, x, z, reach, loadAll);
        }
        return AxisRespawn.runGuardedStandOn(cubes, x, z, reach, loadAll, () -> original.call(cubes, x, z, reach, loadAll));
    }

    @WrapOperation(
            method = "arrive",
            at = @At(
                    value = "INVOKE",
                    target = "Lio/github/pirut/chunks3/ServerCubeWorld;landHeld(Ljava/lang/Object;Ljava/lang/Runnable;)V",
                    remap = false),
            remap = false)
    private static void axismundi$guardLanding(
            ServerCubeWorld cubes, Object holder, Runnable land, Operation<Void> original) {
        if (!AxisRespawn.isInCubicArrive()) {
            original.call(cubes, holder, land);
            return;
        }
        AxisRespawn.runGuardedLanding(cubes, holder, () -> original.call(cubes, holder, land));
    }
}
