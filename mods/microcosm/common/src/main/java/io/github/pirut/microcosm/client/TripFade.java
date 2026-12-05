package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;

/**
 * The moment the two worlds change places, made into one unbroken view. The player is the same apparent size on both
 * sides of it, looking the same way, so the two views are nearly one picture already; what is left to hide is the
 * instant the far end takes to arrive. The last frame of the near end is kept and held over the screen, still
 * closing in as the shrink was, and melts into the far end once its ground is there. Nothing whitens.
 */
public final class TripFade {
    private TripFade() {}

    /** The longest the kept frame is held waiting for the far end, how long the ground is given to be drawn, and the melt. */
    private static final long PATIENCE = 2500, SETTLE = 150, MELT = 350;
    /** How fast the view closes in during a shrink: sixteen times in four seconds. */
    private static final double RATE = Math.log(16) / 4.0;

    private static TextureTarget kept;
    /** Whether the kept frame is the one before this: only then is it the near end of a hand-off. */
    private static boolean fresh;
    private static boolean known, wasMicro, shrinking, ready, broken;
    private static long swapped = -1, readyAt;

    /** Run once a frame, when the world and the hand are drawn and the rest of the screen is not yet. */
    public static void frame(GuiGraphics graphics) {
        if (broken) return;
        try {
            run(graphics);
        } catch (RuntimeException failure) {
            broken = true;
            Microcosm.LOGGER.warn("The hand-off cannot be smoothed here; it will be a plain cut", failure);
        }
    }

    private static void run(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            known = fresh = false;
            swapped = -1;
            return;
        }
        boolean micro = MicroSpace.inZone(player.getX());
        double scale = player.getScale();
        long now = Util.getMillis();
        if (known && micro != wasMicro && fresh && swapped < 0) {
            swapped = now;
            shrinking = micro;
            ready = false;
        }
        known = true;
        wasMicro = micro;
        if (swapped < 0) {
            // On a trip and close to the hand-off: this may be the last frame of this world.
            fresh = micro ? scale > 2.0 : scale < 0.25;
            if (fresh) keep(mc.getMainRenderTarget());
            return;
        }
        fresh = false;
        if (!ready && (now - swapped > PATIENCE || arrived(mc, player) && (micro || MiniWorlds.settled()))) {
            ready = true;
            readyAt = now + SETTLE;
        }
        float alpha = !ready || now < readyAt ? 1 : 1 - (now - readyAt) / (float) MELT;
        if (alpha <= 0) {
            swapped = -1;
            return;
        }
        float zoom = shrinking ? (float) Math.min(1.7, Math.exp(RATE * (now - swapped) / 1000.0)) : 1;
        draw(graphics, alpha * alpha * (3 - 2 * alpha), zoom);
    }

    /** Whether the far end is there: ground under the player's feet. */
    private static boolean arrived(Minecraft mc, LocalPlayer player) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int x = player.getBlockX(), z = player.getBlockZ(), top = (int) Math.floor(player.getEyeY());
        for (int y = top; y > top - 48; y--) if (!mc.level.getBlockState(pos.set(x, y, z)).isAir()) return true;
        return false;
    }

    private static void keep(RenderTarget main) {
        if (kept == null) kept = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        else if (kept.width != main.width || kept.height != main.height) kept.resize(main.width, main.height, Minecraft.ON_OSX);
        GlStateManager._glBindFramebuffer(36008, main.frameBufferId);
        GlStateManager._glBindFramebuffer(36009, kept.frameBufferId);
        GlStateManager._glBlitFrameBuffer(0, 0, main.width, main.height, 0, 0, kept.width, kept.height, 16384, 9728);
        // Solid everywhere: what the world left see-through in the frame would let the far end show early.
        kept.bindWrite(false);
        RenderSystem.colorMask(false, false, false, true);
        RenderSystem.clearColor(0, 0, 0, 1);
        RenderSystem.clear(16384, Minecraft.ON_OSX);
        RenderSystem.colorMask(true, true, true, true);
        main.bindWrite(false);
    }

    private static void draw(GuiGraphics graphics, float alpha, float zoom) {
        if (kept == null) return;
        graphics.flush();
        float w = graphics.guiWidth(), h = graphics.guiHeight(), cx = w / 2, cy = h / 2, hw = cx * zoom, hh = cy * zoom;
        Matrix4f matrix = graphics.pose().last().pose();
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, kept.getColorTextureId());
        RenderSystem.setShaderColor(1, 1, 1, alpha);
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        // The kept frame is stored bottom row first.
        builder.addVertex(matrix, cx - hw, cy - hh, 0).setUv(0, 1);
        builder.addVertex(matrix, cx - hw, cy + hh, 0).setUv(0, 0);
        builder.addVertex(matrix, cx + hw, cy + hh, 0).setUv(1, 0);
        builder.addVertex(matrix, cx + hw, cy - hh, 0).setUv(1, 1);
        BufferUploader.drawWithShader(builder.buildOrThrow());
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableDepthTest();
    }
}
