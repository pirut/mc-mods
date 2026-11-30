package io.github.pirut.axismundi.playtest;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;

public final class FabricPlaytest implements ClientModInitializer {
    private static PlaytestMod driver;

    public static void afterFrame() {
        if (driver != null) driver.afterFrame();
    }

    @Override public void onInitializeClient() {
        PlaytestMod playtest = new PlaytestMod();
        if (playtest.out == null) return;
        driver = playtest;
        ClientTickEvents.END_CLIENT_TICK.register(mc -> playtest.tick());
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> playtest.chat(message));
        WorldRenderEvents.AFTER_SETUP.register(ctx -> playtest.sampleFog(true, ctx.camera().getPosition().y));
        WorldRenderEvents.AFTER_ENTITIES.register(ctx -> playtest.sampleFog(false, ctx.camera().getPosition().y));
    }
}
