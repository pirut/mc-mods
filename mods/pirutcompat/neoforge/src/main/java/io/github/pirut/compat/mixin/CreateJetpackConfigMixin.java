package io.github.pirut.compat.mixin;

import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fixes the null-server NullPointerException in the dedicated-server config sync.
 * Deliberately global (every dimension, not only Earth): it is a crash fix that only changes a path that used to crash.
 */
@Pseudo
@Mixin(targets = "com.possible_triangle.create_jetpack.config.Configs", remap = false)
public abstract class CreateJetpackConfigMixin {
    @Inject(method = "syncConfig()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void pirutcompat$guardNoServer(CallbackInfo ci) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getPlayerList() == null || server.getPlayerList().getPlayers().isEmpty()) {
            ci.cancel();
        }
    }
}
