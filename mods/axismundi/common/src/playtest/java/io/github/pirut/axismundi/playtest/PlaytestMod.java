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
import org.slf4j.Logger;

/**
 * The CI-only client play-test driver for Axis Mundi. It is inert unless the CI supervisor sets
 * {@code AXIS_PLAYTEST_OUT} on a GitHub Actions runner: then, once the title screen is up, it starts {@link Scenario}
 * on its own thread. Render-thread work (screenshots, fog sampling, chat) happens in the event listeners here.
 */
public final class PlaytestMod {
    static final String MOD_ID = "axismundiplaytest";
    static final Logger LOG = LogUtils.getLogger();

    final Path out;
    final AtomicLong frames = new AtomicLong();
    /** When each of the last {@link #FRAME_RING} frames ended (System.nanoTime), by frame number modulo the ring. */
    static final int FRAME_RING = 8192;
    final long[] frameEnds = new long[FRAME_RING];
    /** Fog colour (rgba), start and end, and camera Y as set for the sky and for the terrain in the last frame drawn. */
    volatile float[] skyFog, terrainFog;
    /** Render-thread-only samples while the End approach station is active. */
    List<float[]> fogSweep;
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

    void tick() {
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

    void afterFrame() {
        long frame = frames.get();
        frameEnds[(int) (frame % FRAME_RING)] = System.nanoTime();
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
            try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                if (c.save) {
                    Path file = out.resolve("screenshots").resolve(c.name + ".png");
                    Files.createDirectories(file.getParent());
                    image.writeToFile(file);
                }
                c.done.complete(stats(image));
            }
        } catch (Throwable t) {
            c.done.completeExceptionally(t);
        } finally {
            mc.options.hideGui = savedHideGui;
            PlaytestFlawless.set(false);
        }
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

    void sampleFog(boolean sky, double cameraY) {
        float[] c = RenderSystem.getShaderFogColor();
        float[] sample = {c[0], c[1], c[2], c[3], RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd(), (float) cameraY};
        if (sky) skyFog = sample;
        else {
            if (fogSweep != null) fogSweep.add(sample);
            terrainFog = sample;
            terrainFogShape = RenderSystem.getShaderFogShape().name();
        }
    }

    void chat(net.minecraft.network.chat.Component message) {
        String key = message.getContents() instanceof TranslatableContents t ? t.getKey() : "";
        chat.add(new String[]{Long.toString(System.currentTimeMillis()), key, message.getString()});
    }
}
