package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.InPlace;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The sounds a small player makes (their steps, their digging and building) carry as far as a small
 * thing's sounds do: sixteen of their own blocks, fading with distance, not sixteen full-size blocks at full strength.
 * A full-size player does not hear someone 1/128 their size walking about a house away; another small player close by
 * does.
 */
@Mixin(ServerLevel.class)
abstract class ServerLevelSoundMixin {
    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
            at = @At("HEAD"), cancellable = true)
    private void microcosm$smallSounds(Player by, double x, double y, double z, Holder<SoundEvent> sound, SoundSource source, float volume, float pitch, long seed,
            CallbackInfo info) {
        if (by == null || by.getScale() > InPlace.WALKS || !io.github.pirut.microcosm.Extras.SMALL_SOUNDS.on()) return;
        info.cancel();
        double reach = 16.0 * by.getScale() * Math.max(volume, 1.0F);
        for (ServerPlayer hearer : ((ServerLevel) (Object) this).players()) {
            if (hearer == by) continue;
            double far = Math.sqrt(hearer.distanceToSqr(x, y - hearer.getEyeHeight(), z));
            if (far >= reach) continue;
            hearer.connection.send(new ClientboundSoundPacket(sound, source, x, y, z, (float) (volume * (1 - far / reach)), pitch, seed));
        }
    }
}
