package io.github.pirut.chunks3.mixin;

import com.mojang.authlib.GameProfile;
import io.github.pirut.chunks3.LoginSaveCheck;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.server.network.config.JoinWorldTask;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerConfigurationPacketListenerImpl.class)
abstract class CubicLoginMixin extends ServerCommonPacketListenerImpl {
    @Shadow @Final private Queue<ConfigurationTask> configurationTasks;
    @Shadow @Final private GameProfile gameProfile;
    @Shadow protected abstract void startNextTask();
    @Unique private volatile boolean chunks3$waiting;
    @Unique private boolean chunks3$checked;
    @Unique private CompletableFuture<String> chunks3$check;
    @Unique private long chunks3$deadline;

    CubicLoginMixin(MinecraftServer server, Connection connection, CommonListenerCookie cookie) {
        super(server, connection, cookie);
    }

    @Inject(method = "startNextTask", at = @At("HEAD"), cancellable = true)
    private void chunks3$beforeJoin(CallbackInfo ci) {
        if (!chunks3$checked && configurationTasks.peek() instanceof JoinWorldTask) {
            chunks3$waiting = true;
            ci.cancel();
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void chunks3$finishCheck(CallbackInfo ci) {
        if (!chunks3$waiting) return;
        if (chunks3$check == null) {
            chunks3$deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
            chunks3$check = LoginSaveCheck.start(server, gameProfile);
        }
        boolean expired = System.nanoTime() >= chunks3$deadline;
        if (!chunks3$check.isDone() && !expired) return;
        String issue = chunks3$check.getNow("Timed out checking your saved login position. Retry or ask the server operator to check the save.");
        if (issue != null && !expired) return;
        chunks3$waiting = false;
        if (issue != null) disconnect(Component.literal(issue));
        else {
            chunks3$checked = true;
            startNextTask();
        }
    }
}
