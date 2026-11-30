package io.github.pirut.axismundi.playtest;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenshotEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * The CI-only client play-test driver for Axis Mundi. It is inert unless the CI supervisor sets
 * {@code AXIS_PLAYTEST_OUT} on a GitHub Actions runner: then, once the title screen is up, it starts {@link Scenario}
 * on its own thread. Render-thread work (screenshots, fog sampling, chat) happens in the event listeners here.
 */
@Mod(value = PlaytestMod.MOD_ID, dist = Dist.CLIENT)
public final class PlaytestMod {
    static final String MOD_ID = "axismundiplaytest";
    static final Logger LOG = LogUtils.getLogger();

    final Path out;
    final AtomicLong frames = new AtomicLong();
    /** Fog colour (rgba), start and end, and camera Y as set for the sky and for the terrain in the last frame drawn. */
    volatile float[] skyFog, terrainFog;
    /** Fog shape active during terrain rendering in the last frame drawn (e.g. SPHERE or CYLINDER). */
    volatile String terrainFogShape;
    /** System and chat messages received, as {timeMillis, translationKey or "", text}. */
    final List<String[]> chat = new CopyOnWriteArrayList<>();

    private final ConcurrentLinkedQueue<Capture> captures = new ConcurrentLinkedQueue<>();
    private Capture active;
    private int activeFrames;
    private boolean savedHideGui;
    private int titleTicks;
    private boolean started;

    public PlaytestMod() {
        if (io.github.pirut.axismundi.retail.PackTest.enabled()) {
            out = null;
            var test = new io.github.pirut.axismundi.retail.PackTest();
            NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> test.tick(Minecraft.getInstance()));
            NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Post event) -> test.afterFrame());
            return;
        }
        String directory = System.getenv("AXIS_PLAYTEST_OUT");
        if (directory == null || !"true".equals(System.getenv("GITHUB_ACTIONS"))) {
            out = null;
            LOG.info("Axis Mundi play-test driver is inactive (it only runs on the CI runner)");
            return;
        }
        out = Path.of(directory).toAbsolutePath();
        try {
            Files.createDirectories(out.resolve("screenshots"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        NeoForge.EVENT_BUS.addListener(this::afterFrame);
        NeoForge.EVENT_BUS.addListener(this::stage);
        NeoForge.EVENT_BUS.addListener(this::screenshot);
        NeoForge.EVENT_BUS.addListener(this::chat);
        NeoForge.EVENT_BUS.addListener(this::tick);
        LOG.info("Axis Mundi play-test driver armed, writing to {}", out);
    }

    /** A screenshot asked for by the scenario thread, taken by the render thread after a few settled frames. */
    static final class Capture {
        final String name;
        final boolean hideGui;
        final boolean save;
        final CompletableFuture<double[]> done = new CompletableFuture<>();
        volatile double[] stats;

        Capture(String name, boolean hideGui, boolean save) {
            this.name = name;
            this.hideGui = hideGui;
            this.save = save;
        }
    }

    CompletableFuture<double[]> capture(String name, boolean hideGui, boolean save) {
        Capture c = new Capture(name, hideGui, save);
        captures.add(c);
        return c.done;
    }

    private void tick(ClientTickEvent.Post event) {
        if (started) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            if (++titleTicks < 40) return;
            started = true;
            Thread thread = new Thread(new Scenario(this), "Axis play-test");
            thread.setDaemon(true);
            thread.start();
        } else {
            titleTicks = 0;
        }
    }

    private void afterFrame(RenderFrameEvent.Post event) {
        frames.incrementAndGet();
        Minecraft mc = Minecraft.getInstance();
        if (active == null) {
            active = captures.poll();
            if (active == null) return;
            activeFrames = 0;
            savedHideGui = mc.options.hideGui;
            mc.options.hideGui = active.hideGui;
            PlaytestFlawless.set(true);
            return;
        }
        // The frame just drawn had the GUI state and flawless terrain in force for at least two frames.
        if (++activeFrames < 3) return;
        Capture c = active;
        active = null;
        try {
            if (c.save) {
                grabbing = c;
                Screenshot.grab(out.toFile(), c.name + ".png", mc.getMainRenderTarget(),
                        message -> c.done.complete(c.stats != null ? c.stats : new double[0]));
                grabbing = null;
            } else {
                try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                    c.stats = stats(image);
                }
                c.done.complete(c.stats);
            }
        } catch (Throwable t) {
            c.done.completeExceptionally(t);
        } finally {
            mc.options.hideGui = savedHideGui;
            PlaytestFlawless.set(false);
        }
    }

    /** The capture whose {@link Screenshot#grab} call is running; grab fires {@link ScreenshotEvent} synchronously. */
    private Capture grabbing;

    private void screenshot(ScreenshotEvent event) {
        Capture c = grabbing;
        if (c != null) c.stats = stats(event.getImage());
    }

    /** Mean luma of the whole frame, its top 40% (mostly sky) and bottom 40%, and the mean r, g, b; 0..1. */
    static double[] stats(NativeImage image) {
        int w = image.getWidth(), h = image.getHeight();
        double all = 0, top = 0, bottom = 0, r = 0, g = 0, b = 0;
        long n = 0, nt = 0, nb = 0;
        for (int y = 0; y < h; y += 4) {
            for (int x = 0; x < w; x += 4) {
                int p = image.getPixelRGBA(x, y);
                double pr = (p & 0xFF) / 255.0, pg = (p >> 8 & 0xFF) / 255.0, pb = (p >> 16 & 0xFF) / 255.0;
                double l = 0.2126 * pr + 0.7152 * pg + 0.0722 * pb;
                all += l;
                r += pr;
                g += pg;
                b += pb;
                n++;
                if (y < h * 0.4) { top += l; nt++; }
                if (y > h * 0.6) { bottom += l; nb++; }
            }
        }
        return new double[]{all / n, top / Math.max(1, nt), bottom / Math.max(1, nb), r / n, g / n, b / n};
    }

    private void stage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            skyFog = fog(event);
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) {
            terrainFog = fog(event);
            terrainFogShape = RenderSystem.getShaderFogShape().name();
        }
    }

    private static float[] fog(RenderLevelStageEvent event) {
        float[] c = RenderSystem.getShaderFogColor();
        return new float[]{c[0], c[1], c[2], c[3], RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd(),
                (float) event.getCamera().getPosition().y};
    }

    private void chat(ClientChatReceivedEvent event) {
        String key = event.getMessage().getContents() instanceof TranslatableContents t ? t.getKey() : "";
        chat.add(new String[]{Long.toString(System.currentTimeMillis()), key, event.getMessage().getString()});
    }
}
