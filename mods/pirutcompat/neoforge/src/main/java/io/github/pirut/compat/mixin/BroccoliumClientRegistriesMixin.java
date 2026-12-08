package io.github.pirut.compat.mixin;

import io.github.pirut.compat.ClientRegistries;
import net.minecraft.core.HolderLookup;
import net.neoforged.fml.loading.FMLEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Broccolium 1.4.6 (bundled in Turtlematic and UnlimitedPeripheralWorks) looks registries up through the running
 * {@code MinecraftServer}. A client on a multiplayer server has none, so the lookup is null, Tweakium's
 * {@code ComputerPlatformRegistries} fails to initialise, and opening the creative inventory crashes the game
 * while it builds the Turtlematic tab (JEI also drops every Turtlematic item). On the client this falls back to
 * the connection's registries, which are the server's synced ones.
 */
@Pseudo
@Mixin(targets = "site.siredvin.broccolium.modules.platform.ForgeInnerPlatformToolkit", remap = false)
public abstract class BroccoliumClientRegistriesMixin {
    @Inject(method = "getRegistries", at = @At("RETURN"), cancellable = true, require = 0)
    private void pirutcompat$clientRegistries(CallbackInfoReturnable<HolderLookup.Provider> cir) {
        if (cir.getReturnValue() == null && FMLEnvironment.dist.isClient()) {
            HolderLookup.Provider client = ClientRegistries.get();
            if (client != null) {
                cir.setReturnValue(client);
            }
        }
    }
}
