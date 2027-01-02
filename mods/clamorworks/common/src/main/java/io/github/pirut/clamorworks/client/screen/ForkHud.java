package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.SkarnClient;
import io.github.pirut.clamorworks.client.gear.GearHud;
import io.github.pirut.clamorworks.client.rail.SpeedHud;
import io.github.pirut.clamorworks.skarn.DinMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The loudness strip in the corner of the view, while a tuning fork is in hand or a wave has just woken. Over it, for who holds a fork: which way the
 * nearest lodes and oil lie, and how far.
 */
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
        HandsHud.render(g);
        GearHud.render(g, partial);
        SpeedHud.render(g);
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
        if (mc.player != null && mc.player.isHolding(ModItems.TUNING_FORK.get())) finds(g, mc.player, partial);
    }

    private static final int ROW = 11, WIDE = 46;
    private static ItemStack[] icons;
    /** An arrow up, and one up and to the right; the others are these turned. */
    private static final String[][] ARROWS = {{"..#..", ".###.", "#.#.#", "..#..", "..#.."}, {".####", "...##", "..#.#", ".#..#", "#...."}};

    private static void finds(GuiGraphics g, LocalPlayer p, float partial) {
        List<DinMap.Found> all = DinMap.found();
        if (all.isEmpty()) return;
        if (icons == null) {
            icons = new ItemStack[] {new ItemStack(Items.RAW_IRON), new ItemStack(Items.RAW_COPPER), new ItemStack(Items.COAL), new ItemStack(Items.COBBLESTONE),
                    ModItems.stack("raw_ember", 1), ModItems.stack("seep", 1), new ItemStack(Items.QUARTZ), new ItemStack(Items.GLOWSTONE_DUST), new ItemStack(Items.NETHERITE_SCRAP)};
        }
        int x = g.guiWidth() - WIDE - 4, y = g.guiHeight() - H - 8 - ROW * all.size();
        Ui.fill(g, x - 2, y - 2, WIDE + 4, ROW * all.size() + 2, 0x90000000);
        for (DinMap.Found f : all) {
            double dx = f.x() + 0.5 - p.getX(), dz = f.z() + 0.5 - p.getZ();
            int away = (int) Math.round(Math.hypot(dx, dz));
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().scale(0.5f, 0.5f, 1);
            if (f.kind() < icons.length) g.renderItem(icons[f.kind()], 0, 0);
            g.pose().popPose();
            Ui.right(g, Component.literal(String.valueOf(away)), x + WIDE - 9, y, IRON);
            if (away > 3) arrow(g, x + WIDE - 6, y + 1, Math.round((float) (Math.toDegrees(Math.atan2(-dx, dz)) - p.getViewYRot(partial)) / 45));
            y += ROW;
        }
    }

    /** {@code turn}: eighths of a circle to the right of straight ahead. */
    private static void arrow(GuiGraphics g, int x, int y, int turn) {
        turn = Math.floorMod(turn, 8);
        String[] a = ARROWS[turn & 1];
        for (int v = 0; v < 5; v++) {
            for (int u = 0; u < 5; u++) {
                if (a[v].charAt(u) != '#') continue;
                int ax = u, ay = v;
                for (int k = 0; k < turn / 2; k++) {
                    int t = ax;
                    ax = 4 - ay;
                    ay = t;
                }
                Ui.fill(g, x + ax, y + ay, 1, 1, IRON);
            }
        }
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
