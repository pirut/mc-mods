package io.github.pirut.microcosmshots;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryUtil;

/**
 * Films the game for a video: every frame of a clip is read straight from the game's framebuffer and piped to
 * ffmpeg, while the game's clock is stepped a thirtieth of a second a frame, so the film is smooth however slowly
 * the software renderer draws. The server keeps the same clock, so a second of film is a second of play.
 */
final class Film {
    static final int FPS = "teaser".equals(System.getenv("MICROCOSM_FILM")) ? 60 : 30;
    private final Path out;
    private volatile boolean virtual;
    private long base;
    private long vframe;
    private volatile long vnanos;
    private volatile Clip clip;
    private ByteBuffer buf;
    /** Run before each filmed frame with the clip's time in seconds: where the camera looks. */
    volatile DoubleConsumer each;

    private static final class Clip {
        String name;
        volatile int frame;
        volatile boolean stop;
        Process proc;
        WritableByteChannel ch;
        final CompletableFuture<Void> done = new CompletableFuture<>();
    }

    Film(Path out) {
        this.out = out;
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> pre());
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> post());
    }

    private void pre() {
        // A teaser shows the world and nothing over it: no "new recipes" pop-ups.
        if (FPS == 60) Minecraft.getInstance().getToasts().clear();
        Clip c = clip;
        DoubleConsumer look = each;
        if (c == null || look == null) return;
        try {
            look.accept(c.frame / (double) FPS);
        } catch (Throwable t) {
            ShotsMod.LOG.warn("[shots] a camera move failed", t);
            each = null;
        }
    }

    private void post() {
        Clip c = clip;
        if (c != null) {
            try {
                capture(c);
                c.frame++;
                if (c.stop) {
                    clip = null;
                    c.ch.close();
                    c.done.complete(null);
                }
            } catch (Throwable t) {
                clip = null;
                c.done.completeExceptionally(t);
            }
        }
        if (virtual) {
            vframe++;
            vnanos = base + vframe * 1_000_000_000L / FPS;
        }
    }

    private void capture(Clip c) throws Exception {
        RenderTarget rt = Minecraft.getInstance().getMainRenderTarget();
        int w = rt.width, h = rt.height, n = w * h * 4;
        if (c.proc == null) {
            ProcessBuilder pb = new ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb0",
                    "-video_size", w + "x" + h, "-framerate", String.valueOf(FPS), "-i", "pipe:0", "-vf", "vflip", "-c:v", "libx264",
                    "-preset", "medium", "-crf", FPS == 60 ? "16" : "20", "-pix_fmt", "yuv420p", out.resolve(c.name + ".mp4").toString());
            pb.redirectErrorStream(true);
            pb.redirectOutput(out.resolve("ffmpeg-" + c.name + ".log").toFile());
            c.proc = pb.start();
            c.ch = Channels.newChannel(c.proc.getOutputStream());
            ShotsMod.LOG.info("[shots] filming {} at {}x{}", c.name, w, h);
        }
        if (buf == null || buf.capacity() != n) {
            if (buf != null) MemoryUtil.memFree(buf);
            buf = MemoryUtil.memAlloc(n);
        }
        buf.clear();
        RenderSystem.bindTexture(rt.getColorTextureId());
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
        buf.clear();
        while (buf.hasRemaining()) c.ch.write(buf);
    }

    /** From here on the game's clock moves a thirtieth of a second for each frame drawn. Client thread. */
    void stepClock() {
        base = Util.getNanos();
        vnanos = base;
        vframe = 0;
        Util.timeSource = () -> vnanos;
        virtual = true;
    }

    /** Starts a clip: every frame from now is in it. */
    void start(String name, DoubleConsumer look) {
        each = look;
        Clip c = new Clip();
        c.name = name;
        clip = c;
    }

    /** Seconds of the clip being filmed so far. */
    double elapsed() {
        Clip c = clip;
        return c == null ? 0 : c.frame / (double) FPS;
    }

    /** Ends the clip and waits for its file. */
    void stop() throws Exception {
        Clip c = clip;
        if (c == null) return;
        c.stop = true;
        c.done.get(20, TimeUnit.MINUTES);
        each = null;
        if (!c.proc.waitFor(10, TimeUnit.MINUTES) || c.proc.exitValue() != 0) throw new IllegalStateException("ffmpeg failed for " + c.name);
        ShotsMod.LOG.info("[shots] filmed {} ({} frames)", c.name, c.frame);
    }

    /** Waits this long by the game's clock. */
    void sleep(long ms) throws InterruptedException {
        if (!virtual) {
            Thread.sleep(ms);
            return;
        }
        long target = vnanos + ms * 1_000_000L;
        while (vnanos < target) Thread.sleep(2);
    }
}
