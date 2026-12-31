package io.github.pirut.chunks3.mixin;

import io.github.pirut.chunks3.client.ClientCubeWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the far terrain of every place the server puts the player, as two such packets can come within one tick. */
@Mixin(ClientPacketListener.class)
abstract class CubicPlayerPlacedMixin {
    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void chunks3$movedTo(ClientboundPlayerPositionPacket packet, CallbackInfo info) {
        var player = Minecraft.getInstance().player;
        ClientCubeWorld world = player == null ? null : ClientCubeWorld.current();
        if (world != null) world.far().movedTo(player.getBlockX(), player.getBlockZ());
    }
}
