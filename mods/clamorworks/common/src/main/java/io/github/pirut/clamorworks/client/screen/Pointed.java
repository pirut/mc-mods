package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

/**
 * Which item or fluid of our own screens the pointer is on, for the key that opens its page. {@link Ui} notes it while it draws, so
 * every picture of an item on every screen of ours counts without the screen knowing. Vanilla slots are looked up by {@link Handbook}.
 */
final class Pointed {
    /** The frame and the screen it was noted in. Each frame has a GuiGraphics of its own. */
    private static GuiGraphics frame;
    private static Screen screen;
    private static String at;
    private static double x, y;

    /** What was under the pointer when this screen was last drawn: an item's or a fluid's id (core.Ways), or null. */
    static String on(Screen s) {
        return s == screen ? at : null;
    }

    private static void begin(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        frame = g;
        screen = mc.screen;
        at = null;
        if (screen == null) return;
        x = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
        y = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
    }

    /** A 16 x 16 picture is being drawn. What is drawn last lies on top. */
    static void item(GuiGraphics g, ItemStack stack, int px, int py) {
        if (over(g, px, py)) at = ModItems.id(stack);
    }

    static void thing(GuiGraphics g, String id, int px, int py) {
        if (over(g, px, py)) at = id;
    }

    /** For what is no picture: a tank's gauge, say. The caller has looked where the pointer is. */
    static void note(GuiGraphics g, String id) {
        if (g != frame) begin(g);
        at = id;
    }

    private static boolean over(GuiGraphics g, int px, int py) {
        if (g != frame) begin(g);
        if (screen == null) return false;
        // Screens move and scale what they draw, but never turn it
        Matrix4f m = g.pose().last().pose();
        double x0 = m.m30() + px * m.m00(), y0 = m.m31() + py * m.m11();
        return x >= x0 && x < x0 + 16 * m.m00() && y >= y0 && y < y0 + 16 * m.m11();
    }

    private Pointed() {}
}
