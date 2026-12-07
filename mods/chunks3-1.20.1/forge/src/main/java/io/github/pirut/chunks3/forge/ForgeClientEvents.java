package io.github.pirut.chunks3.forge;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.client.CubicClient;
import io.github.pirut.chunks3.client.Flawless;
import io.github.pirut.chunks3.client.PerfExportCommand;
import io.github.pirut.chunks3.client.PerformanceDiagnostics;
import io.github.pirut.chunks3.compat.CubicCompat;
import io.github.pirut.chunks3.compat.axiom.AxiomCubes;
import io.github.pirut.chunks3.config.Chunks3Config;
import io.github.pirut.chunks3.config.Chunks3ConfigScreen;
import io.github.pirut.chunks3.config.PauseMenu;
import io.github.pirut.chunks3.platform.Loader;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import org.joml.Matrix4f;

/** Forge's client events, handed to the engine. */
@Mod.EventBusSubscriber(modid = Cubic.MOD_ID, value = Dist.CLIENT)
public final class ForgeClientEvents {
    private ForgeClientEvents() {}

    /** From the mod's constructor on the client: the settings, read before the engine's classes, and the config screen (Mods > Chunks3 > Config). */
    static void construct() {
        Chunks3Config.load(FMLPaths.CONFIGDIR.get());
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory((minecraft, parent) -> new Chunks3ConfigScreen(parent)));
    }

    /** The far distance and sharpness on the pause menu in cubic worlds (see {@link PauseMenu}). */
    @SubscribeEvent public static void screen(ScreenEvent.Init.Post event) {
        PauseMenu.afterInit(event.getScreen(), event.getListenersList(), event::addListener);
    }

    @SubscribeEvent public static void screenClosing(ScreenEvent.Closing event) { PauseMenu.closing(event.getScreen()); }

    /** Client setup and registration, on the mod's own event bus. */
    @Mod.EventBusSubscriber(modid = Cubic.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        private Setup() {}

        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            // The Chunks3 page in Embeddium's Video Settings, when Embeddium is installed.
            if (Loader.INSTANCE.hasClass("org.embeddedt.embeddium.api.OptionGUIConstructionEvent")) EmbeddiumOptions.register();
            event.enqueueWork(Flawless::offer);
        }
    }

    @SubscribeEvent public static void load(LevelEvent.Load event) { CubicClient.load(event.getLevel()); }
    @SubscribeEvent public static void unload(LevelEvent.Unload event) { CubicClient.unload(event.getLevel()); }

    private static final boolean AXIOM = Loader.INSTANCE.hasMod("axiom");

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            CubicClient.tickStart();
            return;
        }
        CubicClient.tick();
        CubicCompat.tick();
        if (AXIOM) AxiomCubes.flush(true);
    }

    @SubscribeEvent public static void respawn(ClientPlayerNetworkEvent.Clone event) { CubicClient.respawn(); }

    @SubscribeEvent public static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        CubicCompat.logout();
    }

    /** A frame starts and ends: Forge 1.20.1's render tick, which wraps GameRenderer.render. */
    @SubscribeEvent public static void frame(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) CubicClient.frame();
        else PerformanceDiagnostics.frame();
    }

    /**
     * The level's draw stages. In 1.20.1 the camera's model-view rotation is on the pose stack, not
     * a separate matrix, so the stage hands the engine a copy of the stack's top as the model view.
     */
    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        CubicClient.Stage stage = stage(event.getStage());
        if (stage != null) CubicClient.render(stage, event.getCamera(), event.getFrustum(), new Matrix4f(event.getPoseStack().last().pose()),
                event.getProjectionMatrix(), event.getPoseStack(), event.getPartialTick());
    }

    private static CubicClient.Stage stage(RenderLevelStageEvent.Stage stage) {
        if (stage == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) return CubicClient.Stage.AFTER_CUTOUT_BLOCKS;
        if (stage == RenderLevelStageEvent.Stage.AFTER_ENTITIES) return CubicClient.Stage.AFTER_ENTITIES;
        if (stage == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return CubicClient.Stage.AFTER_BLOCK_ENTITIES;
        if (stage == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return CubicClient.Stage.AFTER_TRANSLUCENT_BLOCKS;
        if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) return CubicClient.Stage.AFTER_PARTICLES;
        return null;
    }

    /** Forge 47 fires this every frame, debug screen or not (its lists are just empty without it): only add to the debug screen. */
    @SubscribeEvent public static void debugText(CustomizeGuiOverlayEvent.DebugText event) {
        if (net.minecraft.client.Minecraft.getInstance().options.renderDebug) CubicClient.debugText(event.getLeft());
    }

    @SubscribeEvent public static void fogColour(ViewportEvent.ComputeFogColor event) {
        float light = CubicClient.waterFogLight(event.getCamera());
        if (light == 1.0F) return;
        event.setRed(event.getRed() * light);
        event.setGreen(event.getGreen() * light);
        event.setBlue(event.getBlue() * light);
    }

    @SubscribeEvent public static void fog(ViewportEvent.RenderFog event) {
        float[] fog = CubicClient.fog(event.getMode(), event.getType(), event.getCamera(), event.getFarPlaneDistance());
        if (fog == null) return;
        event.setNearPlaneDistance(fog[0]);
        event.setFarPlaneDistance(fog[1]);
        event.setCanceled(true);
    }

    @SubscribeEvent public static void hud(RenderGuiEvent.Post event) { CubicClient.waiting(event.getGuiGraphics()); }

    @SubscribeEvent public static void clientCommands(RegisterClientCommandsEvent event) { PerfExportCommand.register(event.getDispatcher()); }
}
