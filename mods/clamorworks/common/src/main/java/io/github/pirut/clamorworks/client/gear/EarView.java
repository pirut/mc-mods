package io.github.pirut.clamorworks.client.gear;

import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.gear.EchoSight;
import io.github.pirut.clamorworks.world.Sounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/**
 * After a strike of the tuning fork with the echo plug-in: round the crosshair a mark for every group of Skarn that is farther out than one sees through the
 * rock, where one has to turn to face it (straight ahead is up, behind is down), with the blocks to it. More waves for more of them. And a ring from over there.
 */
final class EarView {
    /** Crystal, and its edge; as the crystal itself. */
    private static final int WAVE = 0xFF8FF0DF, EDGE = 0xC0123A36;
    private static final int OUT = 52, LASTS = EchoSight.LASTS;

    private static int[] at = {};
    private static int age = 1000, rang;

    static void told(CompoundTag t) {
        at = t.getIntArray("at");
        age = 0;
        // The echo takes its time
        rang = 14;
        EchoView.strike();
    }

    static void tick(LocalPlayer p) {
        age++;
        if (age > LASTS || at.length < 3 || --rang > 0) return;
        rang = 10_000;
        // The nearest of them
        double best = 1e9, x = 0, z = 0;
        for (int i = 0; i + 2 < at.length; i += 3) {
            double dx = at[i] - p.getX(), dz = at[i + 1] - p.getZ(), d = Math.sqrt(dx * dx + dz * dz);
            if (d >= best || d < 1) continue;
            best = d;
            x = dx / d;
            z = dz / d;
        }
        if (best < 1e9) Sounds.ECHO_RING.at(p.level(), p.getX() + x * 9, p.getEyeY(), p.getZ() + z * 9, 0.35f, best < 50 ? 1.3f : best < 100 ? 1.1f : 0.9f);
    }

    static void render(GuiGraphics g, float partial) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || age > LASTS) return;
        Font font = Minecraft.getInstance().font;
        int cx = g.guiWidth() / 2, cy = g.guiHeight() / 2;
        for (int i = 0; i + 2 < at.length; i += 3) {
            double dx = at[i] - Mth.lerp(partial, p.xo, p.getX()), dz = at[i + 1] - Mth.lerp(partial, p.zo, p.getZ());
            float turn = Mth.wrapDegrees((float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90 - p.getViewYRot(partial));
            int waves = at[i + 2] < 15 ? 1 : at[i + 2] < 60 ? 2 : 3;
            g.pose().pushPose();
            g.pose().translate(cx, cy, 0);
            g.pose().mulPose(Axis.ZP.rotationDegrees(turn));
            for (int k = 0; k < waves; k++) {
                // An arc of three strokes, each farther out and wider than the last
                int y = -OUT - k * 4, half = 4 + k * 2;
                Ui.fill(g, -half - 2, y + 1, half * 2 + 4, 2, EDGE);
                Ui.fill(g, -half, y, half * 2, 1, WAVE);
                Ui.fill(g, -half - 1, y + 1, 1, 1, WAVE);
                Ui.fill(g, half, y + 1, 1, 1, WAVE);
            }
            g.pose().popPose();
            // The number stays upright
            double a = turn * Mth.DEG_TO_RAD;
            String far = String.valueOf((int) Math.round(Math.sqrt(dx * dx + dz * dz)));
            int out = OUT + 8 + waves * 4;
            g.drawString(font, far, cx + (int) Math.round(Math.sin(a) * out * 1.08) - font.width(far) / 2, cy - (int) Math.round(Math.cos(a) * out) - 4, WAVE, true);
        }
    }

    private EarView() {}
}
