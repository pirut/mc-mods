package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.SkarnClient;
import io.github.pirut.clamorworks.client.gear.GearHud;
import io.github.pirut.clamorworks.skarn.DinMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;

/** The loudness strip in the corner of the view, while a tuning fork is in hand or a wave has just woken. */
public final class ForkHud {
    private static final int W = 82, H = 15, HOT_END = 0xFF5A2A1C, IRON = 0xFFE6E6E6;
    private static float din, lastDin;
    /** How loud it is when the Skarn wake: where the hot end begins. */
    private static float wakes = 40;
    private static int ticks;
    private static boolean shown;

    /** Every client tick in a level. */
    public static void tick() {
        LookHud.tick();
        LocalPlayer p = Minecraft.getInstance().player;
        shown = p != null && (p.isHolding(ModItems.TUNING_FORK.get()) || SkarnClient.waveSeconds() < 10);
        lastDin = din;
        if (!shown || p == null) return;
        ticks++;
        SkarnClient.askDinMap();
        DinMap map = SkarnClient.dinMap();
        if (map != null) wakes = Math.max(1, map.wakesAt());
        float now = map == null ? 0 : map.at(p.chunkPosition().x - map.centreX(), p.chunkPosition().z - map.centreZ());
        din += (now - din) * 0.15f;
    }

    /** Over the game's own HUD: both loaders call this one, so the label at the crosshair goes along. */
    public static void render(GuiGraphics g, float partial) {
        LookHud.render(g);
        GearHud.render(g, partial);
        Minecraft mc = Minecraft.getInstance();
        if (!shown || mc.options.hideGui || mc.level == null) return;
        float v = Mth.lerp(partial, lastDin, din);
        g.pose().pushPose();
        g.pose().translate(g.guiWidth() - W - 4, g.guiHeight() - H - 4, 0);
        int fx = Math.round(1 + 60 * Math.min(1.3f, v / wakes));
        int apart = v >= wakes ? ticks % 2 : v >= 0.4f * wakes ? ticks / 2 % 2 : 0;
        // A gauge with a hot end, where the Skarn wake, and the fork riding on it
        Ui.fill(g, 0, 3, W, 9, Theme.EDGE);
        Ui.fill(g, 1, 4, W - 2, 7, Theme.WELL);
        Ui.fill(g, 62, 4, 19, 7, HOT_END);
        int lit = Math.min(fx, W - 2), color = v >= wakes ? Theme.FIRE : Theme.COPPER;
        Ui.fill(g, 1, 4, lit, 7, color);
        Ui.fill(g, 1, 4, lit, 1, Theme.shade(color, 0.35f));
        Ui.fill(g, 1, 10, lit, 1, Theme.shade(color, -0.35f));
        Ui.fill(g, 61, 4, 1, 7, Theme.FIRE_CORE);
        fork(g, fx, apart, 1, Theme.EDGE);
        fork(g, fx, apart, 0, IRON);
        g.pose().popPose();
    }

    private static void fork(GuiGraphics g, int x, int apart, int grow, int color) {
        part(g, x - 2 - apart, 0, 1, 12, grow, color);
        part(g, x + 2 + apart, 0, 1, 12, grow, color);
        part(g, x - 2, 12, 5, 1, grow, color);
        part(g, x, 13, 1, 2, grow, color);
    }

    private static void part(GuiGraphics g, int x, int y, int w, int h, int grow, int color) {
        Ui.fill(g, x - grow, y - grow, w + 2 * grow, h + 2 * grow, color);
    }

    private ForkHud() {}
}
