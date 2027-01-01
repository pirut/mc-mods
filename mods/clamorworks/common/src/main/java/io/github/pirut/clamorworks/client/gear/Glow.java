package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Plain bars and boxes of one colour: tracers, sparks, and stand-ins for models that are not there yet. */
final class Glow {
    /** A square bar from a to b, {@code wide} blocks across. alpha 0..1. */
    static void bar(PoseStack ps, MultiBufferSource buf, Vec3 a, Vec3 b, double wide, int rgb, float alpha) {
        Vec3 along = b.subtract(a);
        if (along.lengthSqr() < 1e-6 || alpha <= 0.01f) return;
        along = along.normalize();
        Vec3 side = along.cross(Math.abs(along.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
        Vec3 u = side.scale(wide / 2), v = along.cross(side).scale(wide / 2);
        VertexConsumer out = buf.getBuffer(RenderType.debugQuads());
        Matrix4f m = ps.last().pose();
        int color = Math.min(255, (int) (alpha * 255)) << 24 | rgb & 0xFFFFFF;
        Vec3[] round = {u.add(v), v.subtract(u), u.add(v).scale(-1), u.subtract(v)};
        for (int i = 0; i < 4; i++) {
            Vec3 p = round[i], q = round[(i + 1) % 4];
            quad(out, m, a.add(p), a.add(q), b.add(q), b.add(p), color);
        }
        quad(out, m, a.add(round[0]), a.add(round[1]), a.add(round[2]), a.add(round[3]), color);
        quad(out, m, b.add(round[3]), b.add(round[2]), b.add(round[1]), b.add(round[0]), color);
    }

    /** A box, darker below and on its sides. */
    static void box(PoseStack ps, MultiBufferSource buf, AABB b, int rgb, float alpha) {
        VertexConsumer out = buf.getBuffer(RenderType.debugQuads());
        Matrix4f m = ps.last().pose();
        Vec3[] c = new Vec3[8];
        for (int i = 0; i < 8; i++) c[i] = new Vec3((i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ);
        quad(out, m, c[2], c[6], c[7], c[3], shade(rgb, 1, alpha));
        quad(out, m, c[0], c[1], c[5], c[4], shade(rgb, 0.5f, alpha));
        quad(out, m, c[0], c[2], c[3], c[1], shade(rgb, 0.8f, alpha));
        quad(out, m, c[4], c[5], c[7], c[6], shade(rgb, 0.8f, alpha));
        quad(out, m, c[0], c[4], c[6], c[2], shade(rgb, 0.6f, alpha));
        quad(out, m, c[1], c[3], c[7], c[5], shade(rgb, 0.6f, alpha));
    }

    private static int shade(int rgb, float k, float alpha) {
        return (int) (alpha * 255) << 24 | (int) ((rgb >> 16 & 255) * k) << 16 | (int) ((rgb >> 8 & 255) * k) << 8 | (int) ((rgb & 255) * k);
    }

    private static void quad(VertexConsumer out, Matrix4f m, Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color) {
        for (Vec3 p : new Vec3[]{a, b, c, d}) out.addVertex(m, (float) p.x, (float) p.y, (float) p.z).setColor(color);
    }

    private Glow() {}
}
