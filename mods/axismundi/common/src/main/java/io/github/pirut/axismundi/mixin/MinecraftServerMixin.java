package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisMundi;
import io.github.pirut.axismundi.AxisWorlds;
import java.util.function.BooleanSupplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.level.storage.ServerLevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Axis Mundi server lifecycle hooks (strictly gated on {@link AxisWorlds#isAxis}):
 * <ul>
 *   <li>Zeroes spawn chunk/radius game rules before {@code createLevels} / {@code prepareLevels} (S8/N5).</li>
 *   <li>Computes vanilla Overworld spawn XZ without calling {@code PlayerRespawnLogic.getSpawnPosInChunk} (zero FULL loads).</li>
 *   <li>Runs directional frontier prefetching, deferred safe respawns, and idle lease expiration on {@code tickServer} (S10/N2/X3).</li>
 *   <li>Closes source extraction at {@code stopServer} HEAD and drains carrier &amp; source work without calling
 *       {@code managedBlock -> throwIfFatalException()} so a recorded fatal generation error cannot abort
 *       {@code saveAllChunks()} or {@code level.close()} and lose unsaved cube edits (N3/X1).</li>
 * </ul>
 */
@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
    @Shadow
    protected abstract void waitUntilNextTick();

    @Inject(method = "createLevels", at = @At("HEAD"))
    private void axismundi$prepareSpawnRules(ChunkProgressListener listener, CallbackInfo ci) {
        AxisWorlds.prepareSpawnRules((MinecraftServer) (Object) this);
    }

    @Inject(method = "setInitialSpawn", at = @At("HEAD"), cancellable = true)
    private static void axismundi$setInitialSpawn(
            ServerLevel level, ServerLevelData levelData, boolean generateBonusChest, boolean debug, CallbackInfo ci) {
        if (!debug && AxisWorlds.isAxis(level.getServer())) {
            AxisWorlds.initializeOverworldSpawn(level, levelData);
            ci.cancel();
        }
    }

    @Inject(method = "tickServer", at = @At("TAIL"))
    private void axismundi$tickPrefetch(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        AxisWorlds.tickPrefetch((MinecraftServer) (Object) this);
    }

    @Inject(method = "stopServer", at = @At("HEAD"))
    private void axismundi$stopBeforeDrain(CallbackInfo ci) {
        AxisWorlds.onServerStopping((MinecraftServer) (Object) this);
    }

    @Inject(
            method = "stopServer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;removeAll()V",
                    shift = At.Shift.AFTER))
    private void axismundi$drainBeforeWaitUntilNextTick(CallbackInfo ci) {
        AxisWorlds.drainLevelsForShutdown((MinecraftServer) (Object) this);
    }

    @Redirect(
            method = "stopServer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/MinecraftServer;waitUntilNextTick()V"))
    private void axismundi$safeWaitDuringStop(MinecraftServer self) {
        if (!AxisWorlds.isAxis(self)) {
            this.waitUntilNextTick();
            return;
        }
        try {
            this.waitUntilNextTick();
        } catch (Throwable t) {
            // X1: Keep the fatal error recorded, drain remaining carrier/source work via pollTask without
            // managedBlock, and allow stopServer() to proceed to saveAllChunks() and level.close().
            AxisMundi.LOGGER.error("waitUntilNextTick threw during Axis Mundi stopServer; draining cleanly so saves still run", t);
            AxisWorlds.drainLevelsForShutdown(self);
        }
    }
}
