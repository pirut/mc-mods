package io.github.pirut.clamorworksshots.mixin;

import io.github.pirut.clamorworksshots.ShotsFabric;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The moment a frame is done, where NeoForge has RenderFrameEvent.Post. */
@Mixin(Minecraft.class)
abstract class FrameMixin {
    @Inject(method = "runTick", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V"))
    private void clamorworksshots$frame(boolean tick, CallbackInfo info) {
        ShotsFabric.frame();
    }
}
