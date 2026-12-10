package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.MicroTerrain;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The shadow under a small player. The game lays an entity's shadow on its own blocks only, so a small player on the
 * small ground had none and looked afloat (seen from behind, or by another small player). The same round shadow is
 * laid on the small blocks under them, square by square, as the game lays it on its blocks.
 */
public final class Shadows {
    private Shadows() {}

    private static final RenderType SHADOW = RenderType.entityShadow(ResourceLocation.withDefaultNamespace("textures/misc/shadow.png"));
    /** A player's shadow is half a block across at full size. */
    private static final float RADIUS = 0.5F;

    /** Draws the shadows. Call once a frame when the world, the small world with it, has been drawn. */
    public static void render(Matrix4f view, Camera camera, float partialTick) {
        if (!io.github.pirut.microcosm.Extras.SHADOWS.on()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.options.entityShadows().get()) return;
        MicroTerrain terrain = InPlace.terrain(mc.level);
        if (terrain == null) return;
        Vec3 eye = camera.getPosition();
        PoseStack pose = new PoseStack();
        if (RenderSystem.getModelViewMatrix().equals(new Matrix4f(), 1e-5F)) pose.mulPose(view);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer into = null;
        int scale = MicroSpace.SCALE;
        try {
            for (Player player : mc.level.players()) {
                if (player.getScale() > InPlace.WALKS || player.isInvisible() || player.isSpectator()) continue;
                if (player == camera.getEntity() && !camera.isDetached()) continue;
                if (player.distanceToSqr(eye) > 1.0) continue;
                double x = Mth.lerp(partialTick, player.xo, player.getX()) * scale, y = Mth.lerp(partialTick, player.yo, player.getY()) * scale,
                        z = Mth.lerp(partialTick, player.zo, player.getZ()) * scale;
                int feet = Mth.floor(y + 0.01);
                float bright = LightTexture.getBrightness(mc.level.dimensionType(), mc.level.getMaxLocalRawBrightness(BlockPos.containing(player.getX(), player.getY() + 0.01, player.getZ())));
                // Counted in longs: far from X 0 and Z 0 there are more small blocks than an int counts.
                for (long ix = Mth.lfloor(x - RADIUS); ix <= Mth.lfloor(x + RADIUS); ix++) for (long iz = Mth.lfloor(z - RADIUS); iz <= Mth.lfloor(z + RADIUS); iz++) {
                    for (int iy = feet; iy >= feet - 3; iy--) {
                        if (InPlace.solid(mc.level, terrain, (int) ix, iy, (int) iz) || !InPlace.solid(mc.level, terrain, (int) ix, iy - 1, (int) iz)) continue;
                        // The top of small block (ix, iy - 1, iz): fainter the further under the feet it lies.
                        float alpha = Math.min(1.0F, (float) (1.0 - (y - iy) * 0.5) * 0.5F * bright);
                        if (alpha <= 0) break;
                        if (into == null) into = buffers.getBuffer(SHADOW);
                        double x0 = Math.max(ix, x - RADIUS), x1 = Math.min(ix + 1, x + RADIUS), z0 = Math.max(iz, z - RADIUS), z1 = Math.min(iz + 1, z + RADIUS);
                        double top = iy + 0.015;
                        PoseStack.Pose at = pose.last();
                        corner(into, at, eye, scale, x0, top, z0, x, z, alpha);
                        corner(into, at, eye, scale, x0, top, z1, x, z, alpha);
                        corner(into, at, eye, scale, x1, top, z1, x, z, alpha);
                        corner(into, at, eye, scale, x1, top, z0, x, z, alpha);
                        break;
                    }
                }
            }
        } catch (RuntimeException failure) {
            // No shadows this frame.
        }
        if (into != null) buffers.endBatch(SHADOW);
    }

    private static void corner(VertexConsumer into, PoseStack.Pose at, Vec3 eye, int scale, double x, double y, double z, double cx, double cz, float alpha) {
        into.addVertex(at, (float) (x / scale - eye.x), (float) (y / scale - eye.y), (float) (z / scale - eye.z))
                .setColor(1.0F, 1.0F, 1.0F, alpha)
                .setUv((float) ((x - cx) / (2 * RADIUS) + 0.5), (float) ((z - cz) / (2 * RADIUS) + 0.5))
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(at, 0.0F, 1.0F, 0.0F);
    }
}
