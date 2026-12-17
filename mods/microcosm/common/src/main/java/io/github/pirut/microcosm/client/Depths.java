package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/**
 * How near and how far a small eye sees sharply. A small eye has to see what is a hundredth of a block in front of it,
 * and a picture drawn from that near to the horizon has nothing left to tell far things apart by: hills, water and
 * clouds a hundred blocks off flicker through each other as the view turns.
 *
 * <p>So the picture is drawn in two depths. The game's own world, and the small world with it, are drawn from as far
 * off as the nearest thing of the game's own (a block, a mob): usually a few small blocks away, often the full-size
 * distance. What is nearer than that can only be the small world, which is drawn a second time for just that near
 * slice once everything else is done, over all of it.
 */
public final class Depths {
    private Depths() {}

    /** The nearest the game's own things are drawn from this frame, and the nearest anything is, in blocks. */
    private static float split = 0.05F, least = 0.05F;
    private static boolean small;
    /** The depth terms of the game's projection this frame. */
    private static float a, b;

    private static double keyX, keyY, keyZ;
    private static long keyTime;
    private static float kept;

    /** The near distance to draw the game's world from, for the game's usual one. Called as the projection is made. */
    public static float near(float usual) {
        Minecraft mc = Minecraft.getInstance();
        float size = mc.getCameraEntity() instanceof LivingEntity living ? Math.min(1.0F, living.getScale()) : 1.0F;
        small = size < 0.999F && mc.level != null;
        if (!small) return split = least = usual;
        least = usual * size;
        split = least;
        try {
            split = Math.clamp(0.25F * clear(mc), least, usual);
        } catch (RuntimeException failure) {
            // Drawn from right by the eye, as it would be without any of this.
        }
        return split;
    }

    /** The projection the game made with that near distance: its depth terms are kept for the near slice. */
    public static void projected(Matrix4f projection) {
        a = projection.m22();
        b = projection.m32();
    }

    /** How far the eye is from the nearest thing of the game's own, in blocks (at most 1). */
    private static float clear(Minecraft mc) {
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 eye = camera.getPosition();
        long time = net.minecraft.Util.getMillis() >> 3;
        if (eye.x == keyX && eye.y == keyY && eye.z == keyZ && time == keyTime) return kept;
        double best = 1;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int bx = (int) Math.floor(eye.x), by = (int) Math.floor(eye.y), bz = (int) Math.floor(eye.z);
        for (int x = bx - 1; x <= bx + 1; x++) for (int y = by - 1; y <= by + 1; y++) for (int z = bz - 1; z <= bz + 1; z++) {
            BlockState state = mc.level.getBlockState(at.set(x, y, z));
            if (state.isAir()) continue;
            VoxelShape shape = state.getFluidState().isEmpty() ? state.getShape(mc.level, at) : Shapes.block();
            if (shape.isEmpty()) continue;
            if (shape == Shapes.block()) {
                best = Math.min(best, away(eye, x, y, z, x + 1, y + 1, z + 1));
            } else {
                for (AABB part : shape.toAabbs()) {
                    best = Math.min(best, away(eye, x + part.minX, y + part.minY, z + part.minZ, x + part.maxX, y + part.maxY, z + part.maxZ));
                }
            }
        }
        // The server can still have the local player's box down at the anchor. The near pass draws only
        // small terrain, so it must end before the player as rendered, even between the server's corrections.
        AABB model = SmallCamera.model(camera);
        if (model != null) best = Math.min(best, Math.sqrt(model.distanceToSqr(eye)));
        Entity self = camera.isDetached() && model == null ? null : camera.getEntity();
        for (Entity entity : mc.level.getEntities(self, new AABB(eye, eye).inflate(best))) {
            AABB box = entity.getBoundingBox();
            best = Math.min(best, away(eye, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ));
        }
        keyX = eye.x;
        keyY = eye.y;
        keyZ = eye.z;
        keyTime = time;
        return kept = (float) best;
    }

    private static double away(Vec3 eye, double x0, double y0, double z0, double x1, double y1, double z1) {
        double dx = Math.max(Math.max(x0 - eye.x, 0), eye.x - x1), dy = Math.max(Math.max(y0 - eye.y, 0), eye.y - y1),
                dz = Math.max(Math.max(z0 - eye.z, 0), eye.z - z1);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * The world is about to be drawn: the small block looked at is found afresh for this frame, as the game finds its
     * own, so the outline keeps up with a turning view.
     */
    public static void begin(float partialTick) {
        try {
            TinyReach.aim(partialTick);
        } catch (RuntimeException failure) {
            // Aimed again next tick.
        }
    }

    /**
     * The world has been drawn, from {@link #split} outwards. Now the near slice: the small world once more, from right
     * by the eye to just past where the rest began, over everything else. Nothing drawn so far is nearer than it, so the
     * depths of the rest are wiped first and the slice has the whole depth range to itself.
     *
     * @param view the camera's rotation
     */
    public static void end(Matrix4f view, Camera camera, float partialTick) {
        if (!small || split <= least * 1.01F || b == 0) return;
        float near = least, far = split * 1.02F;
        float an = (far + near) / (near - far), bn = 2.0F * far * near / (near - far);
        Matrix4f whole = RenderSystem.getProjectionMatrix();
        VertexSorting sorting = RenderSystem.getVertexSorting();
        // The game's projection (with the bob of the view in it) with its two depth terms changed for the slice's.
        Matrix4f slice = new Matrix4f().m22(bn / b).m32(a * bn / b - an).mul(whole);
        RenderSystem.depthMask(true);
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.setProjectionMatrix(slice, sorting);
        // Out to the far corners of the slice at the widest view there is.
        within = far * 4.0;
        try {
            GiantsClient.render(view, camera, partialTick);
        } finally {
            within = Double.POSITIVE_INFINITY;
            RenderSystem.setProjectionMatrix(whole, sorting);
        }
    }

    /** While the near slice is drawn, how far from the eye anything in it can be, in blocks. */
    private static double within = Double.POSITIVE_INFINITY;

    /**
     * Whether a cube of the small world can be left out of what is being drawn now: while the near slice is drawn, all
     * that lies wholly beyond it. The cube's low corner is given from the eye, in blocks.
     */
    public static boolean beyond(double x, double y, double z, double size) {
        if (within == Double.POSITIVE_INFINITY) return false;
        double dx = Math.max(Math.max(x, 0), -(x + size)), dy = Math.max(Math.max(y, 0), -(y + size)), dz = Math.max(Math.max(z, 0), -(z + size));
        return dx * dx + dy * dy + dz * dz > within * within;
    }
}
