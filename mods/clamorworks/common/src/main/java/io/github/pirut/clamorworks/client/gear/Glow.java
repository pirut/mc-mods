package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pirut.clamorworks.Clamorworks;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Plain bars and boxes of one colour: tracers, sparks, and stand-ins for models that are not there yet. And light: pixel stars and glows that add to what is behind them. */
final class Glow {
    /** The two pictures of a muzzle flash, one for each of its ticks: see docs/art/gear.md. Anything see-through in them is black, as adding needs it. */
    static final ResourceLocation[] STAR = {Clamorworks.id("textures/block/muzzle_flash_0.png"), Clamorworks.id("textures/block/muzzle_flash_1.png")};

    /**
     * A pixel star that faces the camera.
     *
     * @param wide   blocks from tip to tip
     * @param angle  turned by, in radians
     * @param bright 0..1
     */
    static void star(PoseStack ps, MultiBufferSource buf, Camera camera, Vec3 at, double wide, float angle, int picture, float bright) {
        square(ps, buf, camera, at, 0, 0, wide, angle, picture, 0, 0, 1, 1, light(0xFFFFFF, bright));
    }

    /** A round glow of soft pixels that faces the camera: bright in the middle, nothing at the rim. */
    static void halo(PoseStack ps, MultiBufferSource buf, Camera camera, Vec3 at, double radius, int rgb, float bright) {
        int n = 7;
        double cell = radius / n;
        for (int x = -n; x <= n; x++) {
            for (int y = -n; y <= n; y++) {
                double k = 1 - Math.sqrt(x * x + y * y) / (n + 0.5);
                // The very middle of the first picture is plain white
                if (k > 0.02) square(ps, buf, camera, at, x * cell, y * cell, cell, 0, 0, 0.48f, 0.48f, 0.52f, 0.52f, light(rgb, bright * (float) (k * k)));
            }
        }
    }

    /** Added light has no alpha: less of it is darker. */
    private static int light(int rgb, float bright) {
        float k = Math.max(0, Math.min(1, bright));
        return 0xFF000000 | (int) ((rgb >> 16 & 255) * k) << 16 | (int) ((rgb >> 8 & 255) * k) << 8 | (int) ((rgb & 255) * k);
    }

    private static void square(PoseStack ps, MultiBufferSource buf, Camera camera, Vec3 at, double x, double y, double wide, float angle, int picture, float u0, float v0, float u1, float v1, int color) {
        Vector3f left = camera.getLeftVector(), up = camera.getUpVector();
        VertexConsumer out = buf.getBuffer(RenderType.eyes(STAR[picture]));
        PoseStack.Pose pose = ps.last();
        double c = Math.cos(angle) * wide / 2, s = Math.sin(angle) * wide / 2;
        // Once round, against the clock as the camera sees it
        for (int i = 0; i < 4; i++) {
            int a = i == 1 || i == 2 ? 1 : -1, b = i >= 2 ? 1 : -1;
            double right = x + a * c - b * s, high = y + a * s + b * c;
            out.addVertex(pose, (float) (at.x - left.x() * right + up.x() * high), (float) (at.y - left.y() * right + up.y() * high), (float) (at.z - left.z() * right + up.z() * high))
                    .setColor(color).setUv(a > 0 ? u1 : u0, b > 0 ? v0 : v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
        }
    }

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
