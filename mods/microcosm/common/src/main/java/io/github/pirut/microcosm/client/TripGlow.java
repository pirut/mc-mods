package io.github.pirut.microcosm.client;

import io.github.pirut.microcosm.MicroSpace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;

/**
 * The glow of the Shrink Ray at the middle of a trip. The two worlds change places while the player is a sixteenth of
 * full size in one and eight times full size in the other; the screen whitens toward that moment and clears after
 * it, so the change of worlds is never seen. It is read off the player's own size, which the server already sends.
 */
public final class TripGlow {
    private TripGlow() {}

    /** The player's size at the hand-off in each world, and where the glow starts. */
    private static final double SMALL = 1.0 / 16, SMALL_FROM = 0.2, LARGE = MicroSpace.SCALE / 16.0, LARGE_FROM = 2.6;

    /** How white the screen is, 0 to 1. */
    static double strength(double scale, boolean micro) {
        // A size is a step on a geometric path, so the glow is even in its logarithm.
        double glow = micro
                ? Math.log(scale / LARGE_FROM) / Math.log(LARGE / LARGE_FROM)
                : Math.log(SMALL_FROM / scale) / Math.log(SMALL_FROM / SMALL);
        glow = Math.clamp(glow, 0, 1);
        return glow * glow * (3 - 2 * glow);
    }

    /** Draws the glow over the screen. Call it once a frame, after the rest of the screen. */
    public static void render(GuiGraphics graphics) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        double scale = player.getScale();
        if (scale > SMALL_FROM && scale < LARGE_FROM) return;
        int alpha = (int) Math.round(strength(scale, MicroSpace.inZone(player.getX())) * 255);
        if (alpha <= 0) return;
        graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), alpha << 24 | 0xF4FAFF);
    }
}
