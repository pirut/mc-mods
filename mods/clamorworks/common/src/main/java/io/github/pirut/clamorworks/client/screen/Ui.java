package io.github.pirut.clamorworks.client.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/** The few flat parts every screen is made of (tools/mock/SCREENS.md, section 2). Positions are {@code x, y, width, height}. */
public final class Ui {
    public static void fill(GuiGraphics g, int x, int y, int w, int h, int color) {
        if (w > 0 && h > 0) g.fill(x, y, x + w, y + h, color);
    }

    /** A 1 px frame just inside the rectangle. */
    public static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        fill(g, x, y, w, 1, color);
        fill(g, x, y + h - 1, w, 1, color);
        fill(g, x, y + 1, 1, h - 2, color);
        fill(g, x + w - 1, y + 1, 1, h - 2, color);
    }

    public static void panel(GuiGraphics g, int w, int h) {
        fill(g, 0, 0, w, h, Theme.INK);
        fill(g, 1, 1, w - 2, h - 2, Theme.PAPER);
        fill(g, 0, 18, w, 1, Theme.INK);
    }

    public static void text(GuiGraphics g, Component s, int x, int y, int color) {
        g.drawString(font(), s, x, y, color, false);
    }

    public static void text(GuiGraphics g, String s, int x, int y, int color) {
        g.drawString(font(), s, x, y, color, false);
    }

    /** Ends at {@code x}. */
    public static void right(GuiGraphics g, Component s, int x, int y, int color) {
        text(g, s, x - font().width(s), y, color);
    }

    /** At most {@code width} wide; what doesn't fit is left off. */
    public static void clipped(GuiGraphics g, Component s, int x, int y, int width, int color) {
        if (font().width(s) <= width) text(g, s, x, y, color);
        else text(g, font().plainSubstrByWidth(s.getString(), width), x, y, color);
    }

    /** The frame of a slot whose item goes at {@code x, y}. Neighbours 18 px apart share a line. */
    public static void cell(GuiGraphics g, int x, int y) {
        outline(g, x - 1, y - 1, 19, 19, Theme.INK);
    }

    /** A name, a value, and a bar on a rule. {@code fill} 0..1. */
    public static void block(GuiGraphics g, Component name, Component value, int x, int y, int w, float fill, int color) {
        clipped(g, name, x, y, w + 2, Theme.MID);
        clipped(g, value, x, y + 10, w + 2, Theme.INK);
        bar(g, x, y + 22, w, 5, fill, color);
    }

    /** A bar {@code h} high standing on a 1 px rule. */
    public static void bar(GuiGraphics g, int x, int y, int w, int h, float fill, int color) {
        fill(g, x, y, Math.round(w * Math.max(0, Math.min(1, fill))), h, color);
        fill(g, x, y + h, w, 1, Theme.INK);
    }

    /** 16 px high. */
    public static void button(GuiGraphics g, Component label, int x, int y, int w, boolean on, boolean hot) {
        if (on) fill(g, x, y, w, 16, Theme.INK);
        else outline(g, x, y, w, 16, Theme.GREY);
        text(g, label, x + (w - font().width(label)) / 2, y + 4, on && !hot ? Theme.PAPER : Theme.GREY);
    }

    /** An item without its count. */
    public static void item(GuiGraphics g, ItemStack stack, int x, int y) {
        if (!stack.isEmpty()) g.renderItem(stack, x, y);
    }

    /** An item behind a sheet of paper. */
    public static void faint(GuiGraphics g, ItemStack stack, int x, int y, int veil) {
        item(g, stack, x, y);
        over(g, () -> fill(g, x, y, 16, 16, veil));
    }

    /** A number in an item's corner, in black on a scrap of paper. */
    public static void count(GuiGraphics g, String n, int x, int y, int color) {
        int w = font().width(n);
        over(g, () -> {
            fill(g, x + 16 - w, y + 8, w + 1, 9, Theme.PAPER);
            text(g, n, x + 17 - w, y + 9, color);
        });
    }

    /** Draws above item pictures, which stand out from the screen by some way. */
    public static void over(GuiGraphics g, Runnable draw) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(0, 0, 200);
        draw.run();
        ps.popPose();
    }

    /** A flat note beside the pointer, kept on the screen. Coordinates are the whole screen's. */
    public static void note(GuiGraphics g, List<Component> lines, int mx, int my) {
        if (lines.isEmpty()) return;
        List<FormattedCharSequence> rows = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        int w = 0;
        for (int i = 0; i < lines.size(); i++) {
            for (FormattedCharSequence s : font().split(lines.get(i), 190)) {
                rows.add(s);
                colors.add(i == 0 ? Theme.INK : Theme.MID);
                w = Math.max(w, font().width(s));
            }
        }
        int h = rows.size() * 10 + 7, boxW = w + 9;
        int x = mx + 10 + boxW > g.guiWidth() ? Math.max(0, mx - 10 - boxW) : mx + 10, y = Math.max(0, Math.min(my - 6, g.guiHeight() - h));
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(0, 0, 400);
        fill(g, x, y, boxW, h, Theme.INK);
        fill(g, x + 1, y + 1, boxW - 2, h - 2, Theme.PAPER);
        for (int i = 0; i < rows.size(); i++) g.drawString(font(), rows.get(i), x + 5, y + 4 + 10 * i, colors.get(i), false);
        ps.popPose();
    }

    public static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    public static void click() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
    }

    public static Font font() {
        return Minecraft.getInstance().font;
    }

    private Ui() {}
}
