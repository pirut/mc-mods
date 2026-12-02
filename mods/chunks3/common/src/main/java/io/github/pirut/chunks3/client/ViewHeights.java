package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.CubicDimension;
import io.github.pirut.chunks3.VerticalView;
import io.github.pirut.chunks3.mixin.ParticlePositionAccess;
import io.github.pirut.chunks3.platform.ClientPlatform;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import java.util.List;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;

/**
 * The {@link VerticalView}s of the level being drawn (see {@link CubicDimension#verticalView}), and how the shaders
 * take them. Render thread only.
 */
public final class ViewHeights {
    private ViewHeights() {}

    /** Past this many blocks from the camera a bound counts as none: floats keep whole blocks there. */
    static final float NONE = 1.0e7F;

    /** Reusable bounds for the inactive/all-visible case so passes with no policy allocate nothing. */
    private static final float[] ALL_BOUNDS = {-NONE, -NONE, NONE, NONE};

    @Nullable private static VerticalView.Policy policy() {
        if (!Cubic.hasAnyVerticalView()) return null;
        var level = Minecraft.getInstance().level;
        if (level == null) return null;
        CubicDimension dimension = Cubic.dimension(level.dimension());
        return dimension == null ? null : dimension.verticalView();
    }

    /** The near cubes' view for a camera at this height; null when every height shows. */
    @Nullable public static VerticalView near(double cameraY) {
        VerticalView.Policy policy = policy();
        if (policy == null) return null;
        VerticalView view = policy.near(cameraY);
        return view == null || view.all() ? null : view;
    }

    /** The far terrain's view for a camera at this height; null when every height shows. */
    @Nullable static VerticalView far(double cameraY) {
        VerticalView.Policy policy = policy();
        if (policy == null) return null;
        VerticalView view = policy.far(cameraY);
        return view == null || view.all() ? null : view;
    }

    /**
     * A view as the shaders take it ({@code VerticalView} in the cube shader, {@code earth_VerticalView} in far
     * terrain's): its four heights from the camera, hidden below, shown from, shown to, hidden above; everything
     * shown when {@code view} is null (returning a shared static array without allocating).
     */
    static float[] relative(@Nullable VerticalView view, double cameraY) {
        if (view == null || view.all()) return ALL_BOUNDS;
        return fill(view, cameraY, new float[4]);
    }

    /**
     * Same as {@link #relative(VerticalView, double)}, writing into {@code out} when active and returning the shared
     * default array when {@code view} is null or shows all heights so callers incur zero per-pass allocation.
     */
    static float[] relative(@Nullable VerticalView view, double cameraY, float[] out) {
        if (view == null || view.all()) return ALL_BOUNDS;
        return fill(view, cameraY, out);
    }

    private static float[] fill(VerticalView view, double cameraY, float[] out) {
        out[0] = bound(view.hiddenBelow() - cameraY);
        out[1] = bound(view.shownFrom() - cameraY);
        out[2] = bound(view.shownTo() - cameraY);
        out[3] = bound(view.hiddenAbove() - cameraY);
        return out;
    }

    private static float bound(double height) {
        return (float) Math.max(-NONE, Math.min(NONE, height));
    }

    /** Whether an entity's culling box overlaps the active vertical view (client render culling only). */
    public static boolean entityVisible(@Nullable VerticalView view, Entity entity) {
        if (view == null) return true;
        AABB box = entity.getBoundingBoxForCulling();
        return view.anySeen(box.minY, box.maxY);
    }

    /** Whether a block entity's render bounds overlap the active vertical view, resolving its renderer from Minecraft. */
    public static boolean blockEntityVisible(@Nullable VerticalView view, BlockEntity entity) {
        if (view == null) return true;
        return blockEntityVisible(view, entity, Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(entity));
    }

    /** Whether a block entity's render bounds overlap the active vertical view (client render culling only). */
    public static <T extends BlockEntity> boolean blockEntityVisible(@Nullable VerticalView view, T entity,
                                                                     @Nullable BlockEntityRenderer<T> renderer) {
        if (view == null) return true;
        if (renderer == null) {
            int y = entity.getBlockPos().getY();
            return view.anySeen(y, y + 1.0);
        }
        return ClientPlatform.INSTANCE.blockEntityVisible(view, entity, renderer);
    }

    /**
     * Top Y reached by an active beacon's beam, derived from its beam segments rather than capped at world Y 1024
     * (vanilla {@code BeaconRenderer} extends the final segment 1024 blocks above that segment's own start).
     */
    public static double beaconBeamMaxY(BeaconBlockEntity beacon) {
        List<BeaconBlockEntity.BeaconBeamSection> sections = beacon.getBeamSections();
        if (sections.isEmpty()) return beacon.getBlockPos().getY() + 1.0;
        long y = beacon.getBlockPos().getY() + 1L;
        for (int i = 0; i < sections.size() - 1; i++) {
            y += Math.max(0, sections.get(i).getHeight());
        }
        int lastHeight = Math.max(1024, sections.get(sections.size() - 1).getHeight());
        return (double) (y + lastHeight);
    }

    /** Whether a particle's render bounds overlap the active vertical view (client render culling only). */
    public static boolean particleVisible(@Nullable VerticalView view, Particle particle) {
        return particleVisible(view, particle, 1.0F);
    }

    /** Whether a particle's render-time bounds at {@code partialTick} overlap the active vertical view. */
    public static boolean particleVisible(@Nullable VerticalView view, Particle particle, float partialTick) {
        if (view == null) return true;
        AABB box = particle.getBoundingBox();
        double renderY = particle instanceof ParticlePositionAccess acc
                ? Mth.lerp(partialTick, acc.chunks3$yo(), acc.chunks3$y())
                : box.getCenter().y;
        float quadSize = particle instanceof SingleQuadParticle quad ? Math.max(0.0F, quad.getQuadSize(partialTick)) : 1.0F;
        return particleVisible(view, box, renderY, quadSize);
    }

    /** Package-private helper for unit testing render-time particle Y-extent culling. */
    static boolean particleVisible(@Nullable VerticalView view, AABB box, double renderY, float quadSize) {
        if (view == null) return true;
        // A rotated camera-facing billboard of half-size quadSize can reach sqrt(2) * quadSize vertically from center.
        double pad = Math.max(0.0, quadSize) * 1.5;
        return view.anySeen(Math.min(box.minY, renderY) - pad, Math.max(box.maxY, renderY) + pad);
    }

    /**
     * Turns the two clip planes the shaders cut hidden heights with on or off, and returns their previous state as a
     * 2-bit mask (bit 0 = {@code GL_CLIP_DISTANCE0}, bit 1 = {@code GL_CLIP_DISTANCE1}) to put back independently
     * with {@link #restoreClip}.
     */
    static int clip(boolean on) {
        int was = (GL11C.glIsEnabled(GL30C.GL_CLIP_DISTANCE0) ? 1 : 0)
                | (GL11C.glIsEnabled(GL30C.GL_CLIP_DISTANCE1) ? 2 : 0);
        set(on, on);
        return was;
    }

    static void restoreClip(int was) {
        set((was & 1) != 0, (was & 2) != 0);
    }

    private static void set(boolean plane0, boolean plane1) {
        if (plane0) GL11C.glEnable(GL30C.GL_CLIP_DISTANCE0);
        else GL11C.glDisable(GL30C.GL_CLIP_DISTANCE0);
        if (plane1) GL11C.glEnable(GL30C.GL_CLIP_DISTANCE1);
        else GL11C.glDisable(GL30C.GL_CLIP_DISTANCE1);
    }
}
