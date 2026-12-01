package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import java.util.function.BooleanSupplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.level.storage.ServerLevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Axis Mundi server lifecycle hooks (strictly gated on {@link AxisWorlds#isAxis}):
 * <ul>
 *   <li>Zeroes spawn chunk/radius game rules before {@code createLevels} / {@code prepareLevels} (S8/N5).</li>
 *   <li>Computes vanilla Overworld spawn XZ without calling {@code PlayerRespawnLogic.getSpawnPosInChunk} (zero FULL loads).</li>
 *   <li>Runs idle source-lease retention and empty-world prefetch cleanup on {@code tickServer} (S10).</li>
 *   <li>Flushes cubic edits first and closes Axis source extraction within one overall 10s deadline at
 *       {@code stopServer} HEAD, flushes again on an exceptional {@code stopServer} exit while rethrowing
 *       the original error (F5), and lets vanilla {@code stopServer} proceed normally (X1/Y1/N3).</li>
 * </ul>
 */
@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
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

    @Redirect(
            method = "runServer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/MinecraftServer;stopServer()V"))
    private void axismundi$flushCubesOnExceptionalStop(MinecraftServer self) {
        try {
            self.stopServer();
        } catch (Throwable t) {
            // F5: A queued task may have edited a loaded cube after stopServer() HEAD; flush again
            // on exceptional shutdown exit while keeping and rethrowing the original error.
            AxisWorlds.flushCubicSaves(self);
            throw t;
        }
    }
}
