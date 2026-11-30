package io.github.pirut.axismundi.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Belt-and-suspenders guard on {@link ServerLevel#setDefaultSpawnPos}: even if a mod or edited
 * save sets {@code spawnChunkRadius > 0} without triggering {@code GameRules.Value.onChanged},
 * Axis Mundi worlds always see radius {@code 0} and never add a {@code TicketType.START} ticket
 * that could promote hidden source chunks to {@code FULL} (S2).
 */
@Mixin(ServerLevel.class)
abstract class AxisServerLevelSpawnMixin {
    @Shadow @Final private MinecraftServer server;

    @WrapOperation(
            method = "setDefaultSpawnPos",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/GameRules;getInt(Lnet/minecraft/world/level/GameRules$Key;)I"))
    private int axismundi$zeroSpawnChunkRadiusTicket(
            GameRules rules, GameRules.Key<GameRules.IntegerValue> key, Operation<Integer> original) {
        if (key == GameRules.RULE_SPAWN_CHUNK_RADIUS && AxisWorlds.isAxis(this.server)) {
            return 0;
        }
        return original.call(rules, key);
    }
}
