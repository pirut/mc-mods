package io.github.pirut.clamorworks.client.gear;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.SkarnClient;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.gear.GunItem;
import io.github.pirut.clamorworks.gear.Vehicle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

/** The gear on the player's screen: shield and charge left of the hotbar, shots and the vehicle right of it, and a mark at the crosshair for hits. */
public final class GearHud {
    private static final int SHIELD = 0xFF6FB6E0, LOW = 0xFFC8401E, GOOD = 0xFF6FA84F;
    private static final int BAR = 62;

    /** As last told by the server; shots fired since then are taken off. */
    private static int charge, holds, shield, full, left, bag;
    private static String gun = "", ammo = "";

    static void told(CompoundTag t) {
        charge = t.getInt("charge");
        holds = t.getInt("holds");
        shield = t.getInt("shield");
        full = t.getInt("full");
        gun = t.getString("gun");
        left = t.getInt("left");
        bag = t.getInt("bag");
        ammo = t.getString("ammo");
    }

    static int left(Gun g) {
        return g.id.equals(gun) ? left : 0;
    }

    static String ammo(Gun g) {
        return g.id.equals(gun) ? ammo : "";
    }

    static void fired() {
        if (left > 0) left--;
    }

    /** While somebody fires, nothing else belongs at the crosshair. */
    public static boolean firing() {
        return Feel.busy();
    }

    static int charge() {
        return charge;
    }

    static int holds() {
        return holds;
    }

    /** In tenths. */
    static int shield() {
        return shield;
    }

    static int full() {
        return full;
    }

    /** Over the game's own HUD, every frame. */
    public static void render(GuiGraphics g, float partial) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.options.hideGui || p.isSpectator()) return;
        int mid = g.guiWidth() / 2, bottom = g.guiHeight();
        if (holds > 0 || full > 0) suit(g, mid - 91 - 36 - BAR, bottom - 20);
        // The noise gauge comes up in that corner when a wave wakes
        int x = mid + 91 + 28, y = bottom - (SkarnClient.waveSeconds() < 10 ? 38 : 18);
        Gun held = GunItem.of(p.getMainHandItem());
        if (held != null) {
            shots(g, mc.font, x, y, held.id.equals(gun) && !ammo.isEmpty() ? ammo : held.loads.get(0).item(), p.hasInfiniteMaterials() ? -1 : left(held), held.id.equals(gun) ? bag : 0);
            y -= 20;
        }
        if (p.getVehicle() instanceof Vehicle v) vehicle(g, mc.font, x, y, v, held == null && v.armed() && v.gunner() == p);
        hit(g, mid, bottom / 2, partial);
    }

    private static void suit(GuiGraphics g, int x, int y) {
        if (full > 0) {
            // A little shield
            Ui.fill(g, x - 8, y, 5, 3, SHIELD);
            Ui.fill(g, x - 7, y + 3, 3, 2, SHIELD);
            Ui.fill(g, x - 6, y + 5, 1, 1, SHIELD);
            bar(g, x, y, shield / (float) full, SHIELD);
        }
        if (holds > 0) {
            // And a spark
            Ui.fill(g, x - 5, y + 9, 2, 2, Theme.FIRE_CORE);
            Ui.fill(g, x - 7, y + 11, 4, 1, Theme.FIRE_CORE);
            Ui.fill(g, x - 7, y + 12, 2, 3, Theme.FIRE_CORE);
            float k = charge / (float) holds;
            bar(g, x, y + 9, k, k < 0.12f ? LOW : Theme.FIRE);
        }
    }

    private static void bar(GuiGraphics g, int x, int y, float fill, int color) {
        Ui.fill(g, x, y, BAR, 6, Theme.EDGE);
        Ui.fill(g, x + 1, y + 1, BAR - 2, 4, Theme.WELL);
        int in = Math.round((BAR - 2) * Math.max(0, Math.min(1, fill)));
        if (fill > 0) in = Math.max(1, in);
        Ui.fill(g, x + 1, y + 1, in, 4, color);
        Ui.fill(g, x + 1, y + 1, in, 1, Theme.shade(color, 0.35f));
        Ui.fill(g, x + 1, y + 4, in, 1, Theme.shade(color, -0.3f));
    }

    /** What is loaded, how much of it, and what is left in the bag. {@code now} -1: no end of it. */
    private static void shots(GuiGraphics g, Font font, int x, int y, String item, int now, int more) {
        ItemStack s = ModItems.stack("clamorworks:" + item, 1);
        if (!s.isEmpty()) g.renderItem(s, x, y - 1);
        if (now < 0) {
            g.drawString(font, "\u221E", x + 19, y + 4, Theme.WHITE, true);
            return;
        }
        boolean none = now + more <= 0;
        String n = String.valueOf(now > 0 ? now : 0);
        g.drawString(font, n, x + 19, y + 4, none ? 0xFFFF6A4A : Theme.WHITE, true);
        g.drawString(font, "+" + more, x + 19 + font.width(n) + 4, y + 4, 0xFFAAAAAA, true);
    }

    private static void vehicle(GuiGraphics g, Font font, int x, int y, Vehicle v, boolean guns) {
        if (guns) {
            shots(g, font, x, y, v.gun().loads.get(0).item(), v.shots(false), 0);
            y -= 18;
            if (v.rig == Rig.CRAWLER) {
                shots(g, font, x, y, Gun.LANCE.loads.get(0).item(), v.shots(true), 0);
                y -= 18;
            }
        }
        float h = v.health();
        bar(g, x, y + 9, h, h < 0.25f ? LOW : GOOD);
        int fuel = v.fuelSeconds();
        bar(g, x, y + 1, Math.min(1, fuel / 80f), fuel < 10 ? LOW : Theme.FIRE);
        if (v.ordered()) g.drawString(font, "\u2691", x + BAR + 4, y + 4, Theme.WHITE, true);
    }

    /** Four short strokes round the crosshair; red when something fell. */
    private static void hit(GuiGraphics g, int x, int y, float partial) {
        float age = Feel.hitAge + partial;
        if (age > 5) return;
        int a = (int) (255 * (1 - age / 5)), color = a << 24 | (Feel.hitKilled ? 0xFF5A3A : 0xFFFFFF), out = Feel.hitKilled ? 5 : 4;
        if (a < 8) return;
        for (int i = 0; i < 3; i++) {
            int d = out + i;
            g.fill(x - d - 1, y - d - 1, x - d, y - d, color);
            g.fill(x + d, y - d - 1, x + d + 1, y - d, color);
            g.fill(x - d - 1, y + d, x - d, y + d + 1, color);
            g.fill(x + d, y + d, x + d + 1, y + d + 1, color);
        }
    }

    private GearHud() {}
}
