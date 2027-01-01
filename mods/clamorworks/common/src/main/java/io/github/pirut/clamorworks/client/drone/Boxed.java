package io.github.pirut.clamorworks.client.drone;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Boxes, edges and see-through sides, in the world. Colours are ARGB. */
final class Boxed {
    static void edges(PoseStack ps, MultiBufferSource buffers, Vec3 eye, double x0, double y0, double z0, double x1, double y1, double z1, int color) {
        LevelRenderer.renderLineBox(ps, buffers.getBuffer(RenderType.lines()), x0 - eye.x, y0 - eye.y, z0 - eye.z, x1 - eye.x, y1 - eye.y, z1 - eye.z,
                (color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, (color >>> 24) / 255f);
    }

    static void sides(PoseStack ps, MultiBufferSource buffers, Vec3 eye, double x0, double y0, double z0, double x1, double y1, double z1, int color, boolean topAndBottom) {
        VertexConsumer out = buffers.getBuffer(RenderType.debugQuads());
        Matrix4f m = ps.last().pose();
        float ax = (float) (x0 - eye.x), ay = (float) (y0 - eye.y), az = (float) (z0 - eye.z), bx = (float) (x1 - eye.x), by = (float) (y1 - eye.y), bz = (float) (z1 - eye.z);
        quad(out, m, color, ax, ay, az, ax, by, az, bx, by, az, bx, ay, az);
        quad(out, m, color, ax, ay, bz, bx, ay, bz, bx, by, bz, ax, by, bz);
        quad(out, m, color, ax, ay, az, ax, ay, bz, ax, by, bz, ax, by, az);
        quad(out, m, color, bx, ay, az, bx, by, az, bx, by, bz, bx, ay, bz);
        if (!topAndBottom) return;
        quad(out, m, color, ax, ay, az, bx, ay, az, bx, ay, bz, ax, ay, bz);
        quad(out, m, color, ax, by, az, ax, by, bz, bx, by, bz, bx, by, az);
    }

    static void line(PoseStack ps, MultiBufferSource buffers, Vec3 eye, Vec3 a, Vec3 b, int color) {
        VertexConsumer out = buffers.getBuffer(RenderType.lines());
        PoseStack.Pose pose = ps.last();
        Vec3 n = b.subtract(a).normalize(), p = a.subtract(eye), q = b.subtract(eye);
        out.addVertex(pose, (float) p.x, (float) p.y, (float) p.z).setColor(color).setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
        out.addVertex(pose, (float) q.x, (float) q.y, (float) q.z).setColor(color).setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
    }

    private static void quad(VertexConsumer out, Matrix4f m, int color, float... p) {
        for (int i = 0; i < 12; i += 3) out.addVertex(m, p[i], p[i + 1], p[i + 2]).setColor(color);
    }

    private Boxed() {}
}
