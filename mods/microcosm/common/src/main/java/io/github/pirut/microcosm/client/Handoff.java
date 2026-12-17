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
import com.mojang.blaze3d.vertex.VertexSorting;
import io.github.pirut.chunks3.client.ClientCubeWorld;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Shrinking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;

/**
 * The moment a shrunken player is put among the real blocks of the small world, and the moment they are taken out
 * again. Both views show the same place from the same eye, but the game has the new one to load: for those few frames
 * the last picture of the old view is kept on screen, and then melts into the new one as it stands ready. The hand and
 * everything drawn over the world are never held.
 */
public final class Handoff {
    /** At least this long, in milliseconds, the old picture is held; and no longer than this, whatever is not there yet. */
    private static final long LEAST = 150, MOST = 4000;
    /** How long the old picture takes to melt away once the new view is there, and how long that view is given to be drawn first. */
    private static final long MELT = 350, SETTLE = 250;

    private static RenderTarget kept;
    private static boolean wasInside, wasTiny, known, held;
    private static float sizeBefore = 1;
    private static long since, visibleSince, meltAt;
    /** Set for the camera at a hand-off: the eye is at its height at once, not eased up from the height it had at the other size. */
    public static volatile long snapEyeUntil;
    /** Counts hand-offs and the frames a kept picture was shown in: for tests. */
    public static volatile int count, shown;

    static {
        // No "Loading terrain" line over the kept picture.
        io.github.pirut.chunks3.client.CubicClient.quiet = Handoff::holding;
    }

    private Handoff() {}

    /** Whether the old picture is on screen now. */
    public static boolean holding() { return held; }

    /** Run when the world has been drawn, before the hand and the rest. Render thread. */
    public static void afterWorld() {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            known = held = false;
            return;
        }
        boolean inside = Shrinking.inside(player);
        long now = net.minecraft.Util.getMillis();
        // A hand-off is a change of place and a change of size, told in two messages that may come a frame or more
        // apart: whichever comes first starts it, and the view between the two (the small world seen at a speck's size,
        // or the normal one from a small player's spot at full size) is never shown or kept.
        float size = player.getScale();
        // All at once, that is: growing and shrinking pass through the sizes between over many frames.
        boolean tiny = size < 0.05F, moved = inside != wasInside, resized = tiny != wasTiny && (tiny ? sizeBefore : size) > 0.5F;
        // In the small world everyone is full size: the first frame of anything less is the way out beginning. (The size
        // is eased on screen over a tick, so it is no jump; shown, it was the eye sinking into the ground in the dark.)
        if (inside && wasInside && size < 0.999F && sizeBefore >= 0.999F) resized = true;
        sizeBefore = size;
        if (known && (moved || resized) && kept != null) {
            if (!held) {
                since = now;
                count++;
            }
            held = true;
            visibleSince = meltAt = 0;
            snapEyeUntil = now + 800;
        }
        known = true;
        wasInside = inside;
        wasTiny = tiny;
        RenderTarget main = mc.getMainRenderTarget();
        if (!held) {
            // The picture is kept only where a hand-off can come: in the small world, and near the end of a shrink.
            if (inside ? size >= 0.999F : tiny) keep(main);
            return;
        }
        long age = now - since;
        if (meltAt == 0 && age >= LEAST) {
            // A respawn can put us back at full size without another move.
            if (age >= MOST || (age > 600 && !inside && size > 0.5F)) meltAt = now;
            // The destination must stay in view across consecutive renders for the whole settling interval.
            else if (!there(player, age)) visibleSince = 0;
            else if (visibleSince == 0) visibleSince = now;
            else if (now - visibleSince >= SETTLE) meltAt = now;
        }
        float alpha = meltAt == 0 ? 1 : 1 - (now - meltAt) / (float) MELT;
        if (alpha <= 0 || kept == null || kept.width != main.width || kept.height != main.height) {
            held = false;
            return;
        }
        draw(main, alpha);
        shown++;
    }

    /** Whether the destination has both block data and terrain in view. */
    private static boolean there(Player player, long age) {
        boolean inside = Shrinking.inside(player);
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        var eye = camera.getPosition();
        if (MicroSpace.inZone(eye.x, eye.z) != inside) return false;
        // Out of the small world, small in the normal one: its small blocks are drawn by this mod, and must be made first.
        if (!inside) {
            if (player.getScale() > 0.05F) return false;
            if (!SmallCubes.covers(io.github.pirut.microcosm.Builds.at(player.getBlockX(), player.getBlockY(), player.getBlockZ()))) return false;
        }
        // In the small world but not yet their size there: half of a hand-off has still to come.
        else if (player.getScale() < 0.5F) return false;
        ClientCubeWorld world = ClientCubeWorld.current();
        if (world == null) return false;
        for (int dy = -2; dy <= 2; dy += 2) {
            if (world.cubeAtBlock(player.getBlockX(), player.getBlockY() + dy * 8, player.getBlockZ()) == null) return false;
        }
        if (!inside) return true; // SmallCubes supplies the ground on the way out.
        // Collision can be live while the mesher is still working. A stray mesh can leave just sky.
        var renderer = world.renderer();
        int visible = renderer.visibleMeshCount();
        if (visible >= 4 && renderer.drawCallCount() > 0) return true;
        // A tight cave may fit in one section. Looking straight up may show no terrain at all.
        // Give ordinary views a head start, then still require the full settling interval.
        if (age < 750) return false;
        boolean up = camera.getXRot() <= -80;
        boolean roof = world.skyTop(player.getBlockX(), player.getBlockZ()) >= player.getEyeY();
        if (visible == 0) return up && !roof && renderer.meshCount() > 0;
        return renderer.drawCallCount() > 0 && (roof || up || renderer.pendingCount() == 0);
    }

    private static void keep(RenderTarget main) {
        if (kept == null || kept.width != main.width || kept.height != main.height) {
            if (kept != null) kept.destroyBuffers();
            kept = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        }
        GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER, kept.frameBufferId);
        GlStateManager._glBlitFrameBuffer(0, 0, main.width, main.height, 0, 0, kept.width, kept.height, org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT, org.lwjgl.opengl.GL11.GL_NEAREST);
        main.bindWrite(false);
    }

    private static void draw(RenderTarget main, float alpha) {
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting sorting = RenderSystem.getVertexSorting();
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, 1, 0, 1, -1, 1), VertexSorting.ORTHOGRAPHIC_Z);
        RenderSystem.getModelViewStack().pushMatrix().identity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, kept.getColorTextureId());
        RenderSystem.setShaderColor(1, 1, 1, Math.min(1, alpha));
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buffer.addVertex(0, 0, 0).setUv(0, 0);
        buffer.addVertex(1, 0, 0).setUv(1, 0);
        buffer.addVertex(1, 1, 0).setUv(1, 1);
        buffer.addVertex(0, 1, 0).setUv(0, 1);
        BufferUploader.drawWithShader(buffer.buildOrThrow());
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.getModelViewStack().popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(projection, sorting);
    }
}
