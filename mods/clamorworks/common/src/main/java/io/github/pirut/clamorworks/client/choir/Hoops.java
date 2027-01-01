package io.github.pirut.clamorworks.client.choir;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Noise one can see: square hoops of plain light, as on all of our machines that listen or shout. */
final class Hoops {
    static final int COPPER = 0xffc89a, TEAL = 0x8ff0df, EMBER = 0xff8a3a;

    /** A square hoop round {@code at}, across the way it goes. {@code half}: from its middle to a side, {@code wide}: of its rim. */
    static void hoop(PoseStack ps, MultiBufferSource buf, Vec3 at, Vec3 way, double half, double wide, int rgb, float alpha) {
        if (alpha <= 0.01f || half <= 0) return;
        Vec3 u = way.cross(Math.abs(way.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize(), v = way.cross(u).normalize();
        Vec3[] corner = {at.add(u.scale(half)).add(v.scale(half)), at.add(u.scale(-half)).add(v.scale(half)),
                at.add(u.scale(-half)).add(v.scale(-half)), at.add(u.scale(half)).add(v.scale(-half))};
        for (int i = 0; i < 4; i++) bar(ps, buf, corner[i], corner[(i + 1) % 4], way, wide, rgb, alpha);
    }

    /** A flat ring of bars lying on the ground. {@code from}, {@code to}: its inner and outer radius. */
    static void ring(PoseStack ps, MultiBufferSource buf, Vec3 at, double from, double to, int rgb, float alpha) {
        if (alpha <= 0.01f) return;
        VertexConsumer out = buf.getBuffer(RenderType.debugQuads());
        Matrix4f m = ps.last().pose();
        int color = Math.min(255, (int) (alpha * 255)) << 24 | rgb;
        int n = 24;
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n, b = Math.PI * 2 * (i + 1) / n;
            point(out, m, at.add(Math.cos(a) * from, 0, Math.sin(a) * from), color);
            point(out, m, at.add(Math.cos(b) * from, 0, Math.sin(b) * from), color);
            point(out, m, at.add(Math.cos(b) * to, 0, Math.sin(b) * to), color);
            point(out, m, at.add(Math.cos(a) * to, 0, Math.sin(a) * to), color);
        }
    }

    private static void bar(PoseStack ps, MultiBufferSource buf, Vec3 a, Vec3 b, Vec3 way, double wide, int rgb, float alpha) {
        VertexConsumer out = buf.getBuffer(RenderType.debugQuads());
        Matrix4f m = ps.last().pose();
        int color = Math.min(255, (int) (alpha * 255)) << 24 | rgb;
        Vec3 deep = way.normalize().scale(wide / 2), side = b.subtract(a).normalize().cross(way).normalize().scale(wide / 2);
        // Ends overlap, so that the corners are closed
        Vec3 more = b.subtract(a).normalize().scale(wide / 2);
        a = a.subtract(more);
        b = b.add(more);
        Vec3[] round = {deep.add(side), deep.subtract(side), deep.scale(-1).subtract(side), side.subtract(deep)};
        for (int i = 0; i < 4; i++) {
            Vec3 p = round[i], q = round[(i + 1) % 4];
            point(out, m, a.add(p), color);
            point(out, m, a.add(q), color);
            point(out, m, b.add(q), color);
            point(out, m, b.add(p), color);
        }
    }

    private static void point(VertexConsumer out, Matrix4f m, Vec3 p, int color) {
        out.addVertex(m, (float) p.x, (float) p.y, (float) p.z).setColor(color);
    }

    private Hoops() {}
}
