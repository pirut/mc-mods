package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.client.TripFade;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The view of the world, before anything of the screen is drawn over it: where the hand-off of a trip is smoothed. */
@Mixin(Gui.class)
abstract class GuiMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void microcosm$trip(GuiGraphics graphics, net.minecraft.client.DeltaTracker delta, CallbackInfo info) {
        TripFade.frame(graphics);
    }
}
