package io.github.pirut.clamorworks.neoforge;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.access.GameFluids;
import io.github.pirut.clamorworks.client.ClientContent;
import io.github.pirut.clamorworks.client.ClientSink;
import io.github.pirut.clamorworks.client.WorldDraw;
import io.github.pirut.clamorworks.client.screen.ForkHud;
import io.github.pirut.clamorworks.client.settings.SettingsView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

/** The client half. Only loaded in a game client. */
final class ClamorworksNeoForgeClient {
    static void init(IEventBus modBus, ModContainer container) {
        ClientContent.init();
        container.registerExtensionPoint(IConfigScreenFactory.class, (IConfigScreenFactory) (mod, back) -> SettingsView.screen(back));
        modBus.addListener((EntityRenderersEvent.RegisterRenderers e) -> ClientContent.register(new ClientSink() {
            @Override
            public <T extends BlockEntity> void blockEntity(BlockEntityType<? extends T> type, BlockEntityRendererProvider<T> renderer) {
                e.registerBlockEntityRenderer(type, renderer);
            }

            @Override
            public <T extends Entity> void entity(EntityType<? extends T> type, EntityRendererProvider<T> renderer) {
                e.registerEntityRenderer(type, renderer);
            }
        }));
        modBus.addListener((RegisterMenuScreensEvent e) -> ClientContent.register(new ClientSink() {
            @Override
            public <M extends AbstractContainerMenu, S extends Screen & MenuAccess<M>> void screen(MenuType<? extends M> type, ScreenFactory<M, S> factory) {
                e.<M, S>register(type, factory::create);
            }
        }));
        // Where other mods show our fluids: the game's own water, in their colour
        modBus.addListener((RegisterClientExtensionsEvent e) -> GameFluids.registered().keySet().forEach(f -> e.registerFluidType(new IClientFluidTypeExtensions() {
            @Override
            public int getTintColor() {
                return f.color();
            }

            @Override
            public ResourceLocation getStillTexture() {
                return ResourceLocation.withDefaultNamespace("block/water_still");
            }

            @Override
            public ResourceLocation getFlowingTexture() {
                return ResourceLocation.withDefaultNamespace("block/water_flow");
            }
        }, NeoForgePipes.type(f))));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && !mc.isPaused()) ClientContent.tick();
        });
        NeoForge.EVENT_BUS.addListener((ScreenEvent.KeyPressed.Pre e) -> {
            if (ClientContent.key(e.getScreen(), e.getKeyCode(), e.getScanCode())) e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent e) -> {
            boolean solid = e.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES;
            if (!solid && e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
            WorldDraw.draw(solid, e.getModelViewMatrix(), e.getCamera(), e.getPartialTick().getGameTimeDeltaPartialTick(false));
        });
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Post e) ->
                ForkHud.render(e.getGuiGraphics(), e.getPartialTick().getGameTimeDeltaPartialTick(false)));
    }

    private ClamorworksNeoForgeClient() {}
}
