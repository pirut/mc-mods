package io.github.pirut.chunks3.playtest;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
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
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * The CI-only client play-test driver for Chunks3. It is inert unless the CI supervisor sets {@code C3_PLAYTEST_OUT}
 * on a GitHub Actions runner: then, once the title screen is up, it starts {@link Scenario} on its own thread.
 * Render-thread work (screenshots, the frame clock, the zoom's field of view) happens in the event listeners here.
 */
@Mod(value = PlaytestMod.MOD_ID, dist = Dist.CLIENT)
public final class PlaytestMod {
    static final String MOD_ID = "chunks3playtest";
    static final Logger LOG = LogUtils.getLogger();

    final Path out;
    final AtomicLong frames = new AtomicLong();
    /** System and chat messages received, as {timeMillis, translationKey or "", text}. */
    final List<String[]> chat = new CopyOnWriteArrayList<>();
    /**
     * The field of view the zoom draws at, in degrees, or 0 for the game's own. Set from the scenario thread; read by
     * the render thread in {@link ViewportEvent.ComputeFov}, which is how zoom mods narrow the view. Chunks3 works out
     * its zoom from the projection that results (see its FarZoom), so this is the same path a zoom mod takes.
     */
    volatile double zoomFov;
    /** Wall-clock ms of the first level frame drawn with no screen open, since {@link #armFirstFrame}; 0 until then. */
    volatile long firstWorldFrame;
    private volatile boolean watchFirstFrame;

    /** When each frame ended (System.nanoTime), for the frame-time percentiles of a phase. */
    private long[] frameEnds = new long[1 << 16];
    private int frameCount;

    private final ConcurrentLinkedQueue<Capture> captures = new ConcurrentLinkedQueue<>();
    private Capture active;
    private int activeFrames;
    private boolean savedHideGui;
    private int titleTicks;
    private boolean started;

    public PlaytestMod() {
        String directory = System.getenv("C3_PLAYTEST_OUT");
        if (directory == null || !"true".equals(System.getenv("GITHUB_ACTIONS"))) {
            out = null;
            LOG.info("Chunks3 play-test driver is inactive (it only runs on the CI runner)");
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
        NeoForge.EVENT_BUS.addListener(this::fov);
        LOG.info("Chunks3 play-test driver armed, writing to {}", out);
    }

    /** A screenshot asked for by the scenario thread, taken by the render thread after a few frames. */
    static final class Capture {
        final String name;
        final boolean hideGui;
        final boolean flawless;
        final CompletableFuture<double[]> done = new CompletableFuture<>();
        volatile double[] stats;

        Capture(String name, boolean hideGui, boolean flawless) {
            this.name = name;
            this.hideGui = hideGui;
            this.flawless = flawless;
        }
    }

    /**
     * Saves screenshots/{name}.png. {@code flawless} turns on Chunks3's flawless frames for it, so it shows all the
     * terrain the client has; off, it shows what a player sees at that moment (the zoom profile's timed shots).
     */
    CompletableFuture<double[]> capture(String name, boolean hideGui, boolean flawless) {
        Capture c = new Capture(name, hideGui, flawless);
        captures.add(c);
        return c.done;
    }

    void armFirstFrame() {
        firstWorldFrame = 0;
        watchFirstFrame = true;
    }

    /** Frames ended so far; pass to {@link #frameTimesSince} to read a phase's frames. */
    synchronized int frameMark() {
        return frameCount;
    }

    /** The frame times, in ms, of the frames that ended after {@code mark}. */
    synchronized double[] frameTimesSince(int mark) {
        int from = Math.max(1, mark);
        if (frameCount <= from) return new double[0];
        double[] ms = new double[frameCount - from];
        for (int i = from; i < frameCount; i++) ms[i - from] = (frameEnds[i] - frameEnds[i - 1]) / 1e6;
        return ms;
    }

    private synchronized void recordFrame(long now) {
        if (frameCount == frameEnds.length) frameEnds = Arrays.copyOf(frameEnds, frameEnds.length * 2);
        frameEnds[frameCount++] = now;
    }

    private void tick(ClientTickEvent.Post event) {
        if (started) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            if (++titleTicks < 40) return;
            started = true;
            Thread thread = new Thread(new Scenario(this), "Chunks3 play-test");
            thread.setDaemon(true);
            thread.start();
        } else {
            titleTicks = 0;
        }
    }

    private void fov(ViewportEvent.ComputeFov event) {
        double fov = zoomFov;
        if (fov > 0 && event.usedConfiguredFov()) event.setFOV(fov);
    }

    private void stage(RenderLevelStageEvent event) {
        if (watchFirstFrame && event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.player != null && mc.screen == null) {
                firstWorldFrame = System.currentTimeMillis();
                watchFirstFrame = false;
            }
        }
    }

    private void afterFrame(RenderFrameEvent.Post event) {
        recordFrame(System.nanoTime());
        frames.incrementAndGet();
        Minecraft mc = Minecraft.getInstance();
        if (active == null) {
            active = captures.poll();
            if (active == null) return;
            activeFrames = 0;
            savedHideGui = mc.options.hideGui;
            mc.options.hideGui = active.hideGui;
            if (active.flawless) PlaytestFlawless.set(true);
            return;
        }
        // The frame just drawn had the GUI state (and flawless terrain, if asked) in force for at least two frames.
        if (++activeFrames < 3) return;
        Capture c = active;
        active = null;
        try {
            grabbing = c;
            Screenshot.grab(out.toFile(), c.name + ".png", mc.getMainRenderTarget(),
                    message -> c.done.complete(c.stats != null ? c.stats : new double[0]));
            grabbing = null;
        } catch (Throwable t) {
            c.done.completeExceptionally(t);
        } finally {
            grabbing = null;
            mc.options.hideGui = savedHideGui;
            if (c.flawless) PlaytestFlawless.set(false);
        }
    }

    /** The capture whose {@link Screenshot#grab} call is running; grab fires {@link ScreenshotEvent} synchronously. */
    private Capture grabbing;

    private void screenshot(ScreenshotEvent event) {
        Capture c = grabbing;
        if (c != null) c.stats = stats(event.getImage());
    }

    /**
     * Mean luma of the whole frame, its top 40% (mostly sky) and bottom 40%, the mean r, g, b (0..1), the share of
     * pixels that are near black, and the luma's standard deviation (a flat frame, such as a menu backdrop or a black
     * frame, has almost none).
     */
    static double[] stats(NativeImage image) {
        int w = image.getWidth(), h = image.getHeight();
        double all = 0, top = 0, bottom = 0, r = 0, g = 0, b = 0, sq = 0;
        long n = 0, nt = 0, nb = 0, dark = 0;
        for (int y = 0; y < h; y += 4) {
            for (int x = 0; x < w; x += 4) {
                int p = image.getPixelRGBA(x, y);
                double pr = (p & 0xFF) / 255.0, pg = (p >> 8 & 0xFF) / 255.0, pb = (p >> 16 & 0xFF) / 255.0;
                double l = 0.2126 * pr + 0.7152 * pg + 0.0722 * pb;
                all += l;
                sq += l * l;
                r += pr;
                g += pg;
                b += pb;
                n++;
                if (l < 0.03) dark++;
                if (y < h * 0.4) { top += l; nt++; }
                if (y > h * 0.6) { bottom += l; nb++; }
            }
        }
        double mean = all / n;
        return new double[]{mean, top / Math.max(1, nt), bottom / Math.max(1, nb), r / n, g / n, b / n, (double) dark / n,
                Math.sqrt(Math.max(0, sq / n - mean * mean))};
    }

    private void chat(ClientChatReceivedEvent event) {
        String key = event.getMessage().getContents() instanceof TranslatableContents t ? t.getKey() : "";
        chat.add(new String[]{Long.toString(System.currentTimeMillis()), key, event.getMessage().getString()});
    }
}
