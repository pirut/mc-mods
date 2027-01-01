package io.github.pirut.clamorworks.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix4f;

/**
 * Drawing in the world what is neither an entity nor a block: drones, tags on chests, ghosts of planned blocks, boxes and lines. Add
 * painters at client setup; both loaders call {@link #draw} every frame.
 */
public final class WorldDraw {
    public interface Painter {
        /**
         * @param ps      its origin is the camera: translate by the place minus {@code camera.getPosition()}. Leave it as you found it
         * @param buffers drawn to the screen right after the last painter
         */
        void paint(PoseStack ps, MultiBufferSource buffers, Camera camera, float partial);
    }

    private static final List<Painter> SOLID = new CopyOnWriteArrayList<>(), SEE_THROUGH = new CopyOnWriteArrayList<>();

    /** Drawn with the entities. */
    public static void solid(Painter p) {
        SOLID.add(p);
    }

    /** Drawn after water and glass. */
    public static void seeThrough(Painter p) {
        SEE_THROUGH.add(p);
    }

    /**
     * For the loaders.
     *
     * @param view the camera's rotation
     */
    public static void draw(boolean solid, Matrix4f view, Camera camera, float partial) {
        List<Painter> painters = solid ? SOLID : SEE_THROUGH;
        Minecraft mc = Minecraft.getInstance();
        if (painters.isEmpty() || mc.level == null || mc.player == null) return;
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack ps = new PoseStack();
        // The camera's rotation is usually in RenderSystem's matrix already; if a loader or another mod took it out, it goes here
        if (RenderSystem.getModelViewMatrix().equals(new Matrix4f(), 1e-5f)) ps.mulPose(view);
        for (Painter p : painters) p.paint(ps, buffers, camera, partial);
        buffers.endBatch();
    }

    private WorldDraw() {}
}
