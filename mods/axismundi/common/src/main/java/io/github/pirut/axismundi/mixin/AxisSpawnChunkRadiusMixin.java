package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import javax.annotation.Nullable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Enforces {@code spawnChunkRadius = 0} at runtime on Axis Mundi saves so enabling the gamerule
 * never installs a vanilla {@code TicketType.START} region ticket in the hidden source Overworld (S2).
 */
@Mixin(GameRules.Value.class)
abstract class AxisSpawnChunkRadiusMixin {
    @Inject(method = "onChanged", at = @At("HEAD"), cancellable = true)
    private void axismundi$enforceZeroSpawnChunkRadius(@Nullable MinecraftServer server, CallbackInfo ci) {
        if (server == null || !AxisWorlds.isAxis(server)) return;
        GameRules.IntegerValue spawnRadius = server.getGameRules().getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS);
        if ((Object) this == spawnRadius) {
            if (spawnRadius.get() != 0) {
                spawnRadius.set(0, null);
            }
            ci.cancel();
        }
    }
}
