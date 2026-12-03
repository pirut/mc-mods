package io.github.pirut.axismundi.mixin.client;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.ArrivalWait;
import io.github.pirut.axismundi.client.AxisFirstDisplay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ReceivingLevelScreen.class)
abstract class AxisReceivingLevelMixin {
    @Shadow @Final private long createdAt;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void axismundi$waitForLanding(CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        if (!AxisWorlds.isAxisWorld(client.level) || AxisFirstDisplay.ready(client.getConnection()) || AxisFirstDisplay.replay(client)) return;
        if (ArrivalWait.overdue(createdAt, System.currentTimeMillis()) && client.getConnection() != null) {
            client.getConnection().getConnection().disconnect(Component.translatable("axismundi.spawn.timeout"));
        }
        ci.cancel();
    }
}
