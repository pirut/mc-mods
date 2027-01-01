package io.github.pirut.clamorworks.fabric;

import io.github.pirut.clamorworks.access.GameFluids;
import io.github.pirut.clamorworks.client.ClientContent;
import io.github.pirut.clamorworks.client.ClientSink;
import io.github.pirut.clamorworks.client.WorldDraw;
import io.github.pirut.clamorworks.client.screen.ForkHud;
import io.github.pirut.clamorworks.rail.RailContent;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.fabricmc.fabric.api.client.render.fluid.v1.SimpleFluidRenderHandler;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** MenuScreens.register and BlockEntityRenderers.register are opened by Fabric API's transitive access wideners. */
public final class ClamorworksFabricClient implements ClientModInitializer, ClientSink {
    @Override
    public void onInitializeClient() {
        ClientContent.init();
        ClientContent.register(this);
        // NeoForge reads this from the model
        BlockRenderLayerMap.INSTANCE.putBlock(RailContent.HIGH_SPEED_RAIL.get(), RenderType.cutout());
        // Where other mods show our fluids: the game's own water, in their colour
        GameFluids.registered().forEach((f, r) -> FluidRenderHandlerRegistry.INSTANCE.register(r.get(), new SimpleFluidRenderHandler(SimpleFluidRenderHandler.WATER_STILL,
                SimpleFluidRenderHandler.WATER_FLOWING, f.color() & 0xFFFFFF)));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.level != null && !mc.isPaused()) ClientContent.tick();
        });
        // A screen's own events last until it is laid out again
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) ->
                ScreenKeyboardEvents.allowKeyPress(screen).register((s, key, scan, modifiers) -> !ClientContent.key(s, key, scan)));
        WorldRenderEvents.AFTER_ENTITIES.register(c ->
                WorldDraw.draw(true, c.positionMatrix(), c.camera(), c.tickCounter().getGameTimeDeltaPartialTick(false)));
        WorldRenderEvents.AFTER_TRANSLUCENT.register(c ->
                WorldDraw.draw(false, c.positionMatrix(), c.camera(), c.tickCounter().getGameTimeDeltaPartialTick(false)));
        HudRenderCallback.EVENT.register((g, delta) -> ForkHud.render(g, delta.getGameTimeDeltaPartialTick(false)));
    }

    @Override
    public <T extends BlockEntity> void blockEntity(BlockEntityType<? extends T> type, BlockEntityRendererProvider<T> renderer) {
        BlockEntityRenderers.register(type, renderer);
    }

    @Override
    public <T extends Entity> void entity(EntityType<? extends T> type, EntityRendererProvider<T> renderer) {
        EntityRendererRegistry.register(type, renderer);
    }

    @Override
    public <M extends AbstractContainerMenu, S extends Screen & MenuAccess<M>> void screen(MenuType<? extends M> type, ScreenFactory<M, S> factory) {
        MenuScreens.<M, S>register(type, factory::create);
    }
}
