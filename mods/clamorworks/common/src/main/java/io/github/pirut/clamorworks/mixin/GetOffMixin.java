package io.github.pirut.clamorworks.mixin;

import io.github.pirut.clamorworks.gear.Skyship;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Nobody steps off a Skyship high up by mistake. Only NeoForge has an event for that. */
@Mixin(Player.class)
public abstract class GetOffMixin {
    @Inject(method = "wantsToStopRiding", at = @At("RETURN"), cancellable = true)
    private void clamorworks$sure(CallbackInfoReturnable<Boolean> cir) {
        Player me = (Player) (Object) this;
        if (cir.getReturnValueZ() && me.getVehicle() instanceof Skyship ship && !ship.lets(me)) cir.setReturnValue(false);
    }
}
