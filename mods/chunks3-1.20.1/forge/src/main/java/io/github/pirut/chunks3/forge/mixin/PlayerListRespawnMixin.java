package io.github.pirut.chunks3.forge.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.chunks3.portal.CubicTravel;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Where a player respawns: Forge 1.20.1 has no respawn position event, so the game code is asked
 * right after vanilla picks the level (from the respawn block it found, or the overworld), and
 * the new player is moved there before vanilla lifts them clear of blocks. The same mixin is in
 * the Fabric jar.
 */
@Mixin(PlayerList.class)
abstract class PlayerListRespawnMixin {
    /** The respawn the game code chose in this call to respawn, until the new player is placed. */
    @Unique @Nullable private CubicTravel.Home chunks3$home;

    @ModifyVariable(method = "respawn", at = @At("STORE"), ordinal = 1)
    private ServerLevel chunks3$respawnLevel(ServerLevel chosen, ServerPlayer player, boolean keepEverything, @Local Optional<Vec3> found) {
        chunks3$home = CubicTravel.home(player, chosen, found);
        return chunks3$home == null ? chosen : chunks3$home.level();
    }

    @Inject(method = "respawn", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/server/level/ServerLevel;noCollision(Lnet/minecraft/world/entity/Entity;)Z"))
    private void chunks3$respawnAt(ServerPlayer player, boolean keepEverything, CallbackInfoReturnable<ServerPlayer> info,
                                         @Local(ordinal = 1) ServerPlayer respawned) {
        CubicTravel.Home home = chunks3$home;
        if (home == null) return;
        chunks3$home = null;
        respawned.moveTo(home.position().x, home.position().y, home.position().z, home.yRot(), 0.0F);
    }
}
