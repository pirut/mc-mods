package io.github.pirut.chunks3.mixin;

import io.github.pirut.chunks3.CubicEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where a player starts about the world spawn in a cubic level (joining for the first time, or respawning
 * with no bed): on the cubic ground within the spawn radius, as vanilla scatters players, rather than what
 * vanilla's search of the empty carrier chunks finds, which is the spawn block itself even when rock or a
 * build stands there.
 */
@Mixin(ServerPlayer.class)
abstract class CubicPlayerSpawnMixin {
    /** Minecraft 1.20.1 places the player itself here (1.21 asks adjustSpawnLocation for a block instead). */
    @Inject(method = "fudgeSpawnLocation", at = @At("HEAD"), cancellable = true)
    private void chunks3$standOnCubes(ServerLevel level, CallbackInfo info) {
        BlockPos spot = CubicEvents.spawnNear(level, level.getSharedSpawnPos());
        if (spot == null) return;
        ((ServerPlayer) (Object) this).moveTo(spot, 0.0F, 0.0F);
        info.cancel();
    }
}
