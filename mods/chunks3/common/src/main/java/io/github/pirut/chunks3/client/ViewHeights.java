package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.CubicDimension;
import io.github.pirut.chunks3.VerticalView;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;

/**
 * The {@link VerticalView}s of the level being drawn (see {@link CubicDimension#verticalView}), and how the shaders
 * take them. Render thread only.
 */
final class ViewHeights {
    private ViewHeights() {}

    /** Past this many blocks from the camera a bound counts as none: floats keep whole blocks there. */
    static final float NONE = 1.0e7F;

    @Nullable private static VerticalView.Policy policy() {
        var level = Minecraft.getInstance().level;
        if (level == null) return null;
        CubicDimension dimension = Cubic.dimension(level.dimension());
        return dimension == null ? null : dimension.verticalView();
    }

    /** The near cubes' view for a camera at this height; null when every height shows. */
    @Nullable static VerticalView near(double cameraY) {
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
     * shown when {@code view} is null.
     */
    static float[] relative(@Nullable VerticalView view, double cameraY) {
        if (view == null) return new float[] {-NONE, -NONE, NONE, NONE};
        return new float[] {bound(view.hiddenBelow() - cameraY), bound(view.shownFrom() - cameraY),
                bound(view.shownTo() - cameraY), bound(view.hiddenAbove() - cameraY)};
    }

    private static float bound(double height) {
        return (float) Math.max(-NONE, Math.min(NONE, height));
    }

    /**
     * Turns the two clip planes the shaders cut hidden heights with on or off, and returns whether they were on, to
     * put back with {@link #restoreClip}.
     */
    static boolean clip(boolean on) {
        boolean was = GL11C.glIsEnabled(GL30C.GL_CLIP_DISTANCE0);
        set(on);
        return was;
    }

    static void restoreClip(boolean was) { set(was); }

    private static void set(boolean on) {
        if (on) {
            GL11C.glEnable(GL30C.GL_CLIP_DISTANCE0);
            GL11C.glEnable(GL30C.GL_CLIP_DISTANCE1);
        } else {
            GL11C.glDisable(GL30C.GL_CLIP_DISTANCE0);
            GL11C.glDisable(GL30C.GL_CLIP_DISTANCE1);
        }
    }
}
