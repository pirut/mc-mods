package io.github.pirut.clamorworks.client.skarn;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Plain bars of white light. */
final class Light {
    /** SPEC section 1: light. */
    private static final int WHITE = 0xf4f6ff;

    /** A square bar from a to b, in the PoseStack's space, {@code wide} blocks across. alpha 0..1. */
    static void bar(PoseStack ps, MultiBufferSource buf, Vec3 a, Vec3 b, float wide, float alpha) {
        Vec3 along = b.subtract(a);
        if (along.lengthSqr() < 1e-6 || alpha <= 0.01f) return;
        along = along.normalize();
        Vec3 u = along.cross(Math.abs(along.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize().scale(wide / 2);
        Vec3 v = along.cross(u.normalize()).scale(wide / 2);
        VertexConsumer out = buf.getBuffer(RenderType.debugQuads());
        Matrix4f m = ps.last().pose();
        int color = Math.min(255, (int) (alpha * 255)) << 24 | WHITE;
        Vec3[] round = {u.add(v), v.subtract(u), u.add(v).scale(-1), u.subtract(v)};
        for (int i = 0; i < 4; i++) {
            Vec3 p = round[i], q = round[(i + 1) % 4];
            point(out, m, a.add(p), color);
            point(out, m, a.add(q), color);
            point(out, m, b.add(q), color);
            point(out, m, b.add(p), color);
        }
        for (Vec3 end : new Vec3[]{a, b}) for (Vec3 p : round) point(out, m, end.add(p), color);
    }

    private static void point(VertexConsumer out, Matrix4f m, Vec3 p, int color) {
        out.addVertex(m, (float) p.x, (float) p.y, (float) p.z).setColor(color);
    }

    private Light() {}
}
