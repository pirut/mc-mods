package io.github.pirut.clamorworks.client.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.works.Planner;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/** The parts every screen is made of, drawn in the manner of the game's own containers. Positions are {@code x, y, width, height}. */
public final class Ui {
    /** Our flame, 14 x 14: rim, fire, core, heart. */
    private static final String[] FLAME = {
            "......aa......",
            "......aaa.....",
            ".....aabaa....",
            ".a...abba..a..",
            ".aa.aabba.aa..",
            ".abaabcbaaba..",
            "aabbabccbabba.",
            "abbbbccccbbbaa",
            "abbcbccccbcbba",
            "abbcccddcccbba",
            "aabccddddccbaa",
            ".abbcddddcbba.",
            ".aabbcddcbbaa.",
            "...aabbbbaa...",
    };

    // ------------------------------------------------------------------ plates and wells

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

    /** A container's panel: black edge with the corners knocked off, lit from the top left. */
    public static void panel(GuiGraphics g, int w, int h) {
        fill(g, 2, 0, w - 4, h, Theme.EDGE);
        fill(g, 0, 2, w, h - 4, Theme.EDGE);
        fill(g, 1, 1, w - 2, h - 2, Theme.EDGE);
        fill(g, 2, 1, w - 4, h - 2, Theme.STONE);
        fill(g, 1, 2, w - 2, h - 4, Theme.STONE);
        fill(g, 2, 1, w - 5, 2, Theme.STONE_LIGHT);
        fill(g, 1, 2, 2, h - 5, Theme.STONE_LIGHT);
        fill(g, 3, 3, 1, 1, Theme.STONE_LIGHT);
        fill(g, 3, h - 3, w - 5, 2, Theme.STONE_DARK);
        fill(g, w - 3, 3, 2, h - 5, Theme.STONE_DARK);
        fill(g, w - 4, h - 4, 1, 1, Theme.STONE_DARK);
    }

    /** Something sunk into the panel: its frame is part of the rectangle. */
    public static void sunken(GuiGraphics g, int x, int y, int w, int h, int inside) {
        fill(g, x, y, w - 1, 1, Theme.SLOT_DARK);
        fill(g, x, y + 1, 1, h - 2, Theme.SLOT_DARK);
        fill(g, x + 1, y + h - 1, w - 1, 1, Theme.SLOT_LIGHT);
        fill(g, x + w - 1, y + 1, 1, h - 2, Theme.SLOT_LIGHT);
        fill(g, x + w - 1, y, 1, 1, inside);
        fill(g, x, y + h - 1, 1, 1, inside);
        fill(g, x + 1, y + 1, w - 2, h - 2, inside);
    }

    /** Something standing up from it. */
    public static void raised(GuiGraphics g, int x, int y, int w, int h, int face, int light, int dark) {
        fill(g, x, y, w, h, face);
        fill(g, x, y, w - 1, 1, light);
        fill(g, x, y + 1, 1, h - 2, light);
        fill(g, x + 1, y + h - 1, w - 1, 1, dark);
        fill(g, x + w - 1, y + 1, 1, h - 2, dark);
    }

    /** A small plate to click, 15 high, copper while what it stands for is on. */
    public static void tab(GuiGraphics g, int x, int y, int w, boolean on) {
        raised(g, x, y, w, 15, on ? Theme.COPPER : Theme.PLATE, on ? Theme.COPPER_LIGHT : Theme.PLATE_LIGHT, on ? Theme.COPPER_DARK : Theme.PLATE_DARK);
    }

    /** A picture on such a plate, at three quarters of its size. */
    public static void tabIcon(GuiGraphics g, ItemStack icon, int x, int y, int w) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(x + (w - 12) / 2f, y + 1.5f, 0);
        ps.scale(0.75f, 0.75f, 0.75f);
        if (!icon.isEmpty()) g.renderItem(icon, 0, 0);
        ps.popPose();
    }

    /** A sign on such a plate, 9 x 9, a row of bits a line: {@link #LENS}, {@link #ASK}, {@link #BACK}. */
    public static void tabSign(GuiGraphics g, int[] sign, int x, int y, int w) {
        for (int row = 0; row < 9; row++) {
            for (int i = 0; i < 9; i++) if ((sign[row] >> 8 - i & 1) != 0) fill(g, x + (w - 9) / 2 + i, y + 3 + row, 1, 1, Theme.LABEL);
        }
    }

    /** A magnifying glass, a question mark, a tree lying on its side, a list, an arrow back. */
    public static final int[] LENS = {0b001110000, 0b010001000, 0b100000100, 0b100000100, 0b100000100, 0b010001000, 0b001111100, 0b000000110, 0b000000011},
            ASK = {0b001111100, 0b011000110, 0b000000110, 0b000001100, 0b000011000, 0b000110000, 0b000110000, 0b000000000, 0b000110000},
            PLAN = {0b111000000, 0b111000000, 0b010000000, 0b011110111, 0b010000111, 0b010000000, 0b011110111, 0b000000111, 0b000000000},
            LINES = {0b110111111, 0b110111111, 0b000000000, 0b110111111, 0b110111111, 0b000000000, 0b110111111, 0b110111111, 0b000000000},
            BACK = {0b000010000, 0b000110000, 0b001110000, 0b011111111, 0b111111111, 0b011111111, 0b001110000, 0b000110000, 0b000010000};

    /** A line scored into the panel. */
    public static void groove(GuiGraphics g, int x, int y, int w) {
        fill(g, x, y, w, 1, Theme.SLOT);
        fill(g, x, y + 1, w, 1, Theme.STONE_LIGHT);
    }

    /** The 18 x 18 slot of an item at {@code x, y}. */
    public static void slot(GuiGraphics g, int x, int y) {
        sunken(g, x - 1, y - 1, 18, 18, Theme.SLOT);
    }

    /** The 26 x 26 slot of a result at {@code x, y}. */
    public static void bigSlot(GuiGraphics g, int x, int y) {
        sunken(g, x - 5, y - 5, 26, 26, Theme.SLOT);
    }

    // ------------------------------------------------------------------ gauges

    /** A name, a value, and a gauge under them. {@code fill} 0..1. */
    public static void block(GuiGraphics g, Component name, Component value, int x, int y, int w, float fill, int color) {
        clipped(g, name, x, y, w + 2, Theme.SOFT);
        clipped(g, value, x, y + 10, w + 2, Theme.LABEL);
        gauge(g, x, y + 20, w, 8, fill, color);
    }

    /** A framed, sunken bar, filled from the left and scored every few pixels. */
    public static void gauge(GuiGraphics g, int x, int y, int w, int h, float fill, int color) {
        sunken(g, x, y, w, h, Theme.WELL);
        int in = Math.round((w - 2) * Math.max(0, Math.min(1, fill)));
        if (fill > 0) in = Math.max(1, in);
        fill(g, x + 1, y + 1, in, h - 2, color);
        fill(g, x + 1, y + 1, in, 1, Theme.shade(color, 0.35f));
        fill(g, x + 1, y + h - 2, in, 1, Theme.shade(color, -0.35f));
        for (int i = 5; i < w - 2; i += 6) fill(g, x + 1 + i, y + 1, 1, h - 2, 0x40000000);
    }

    /** A fat arrow pointing right from {@code x} to {@code x + w}, its middle at {@code y}; the finished part is copper. */
    public static void arrow(GuiGraphics g, int x, int y, int w, float done) {
        int lit = Math.round(w * Math.max(0, Math.min(1, done)));
        int shaft = Math.max(0, w - 8);
        arrowPart(g, x, y, 0, shaft, 6, lit);
        for (int i = 0; i < 4; i++) arrowPart(g, x, y, shaft + 2 * i, 2, 14 - 4 * i, lit);
    }

    private static void arrowPart(GuiGraphics g, int x, int y, int from, int w, int h, int lit) {
        int top = y - h / 2;
        fill(g, x + from, top, w, h, Theme.SLOT);
        fill(g, x + from, top, w, 1, Theme.STONE_DARK);
        int in = Math.min(w, lit - from);
        fill(g, x + from, top, in, h, Theme.COPPER);
        fill(g, x + from, top, in, 1, Theme.COPPER_LIGHT);
        fill(g, x + from, top + h - 1, in, 1, Theme.COPPER_DARK);
    }

    /** A 14 x 14 flame that burns down from the top; what is out is a dent in the panel. */
    public static void flame(GuiGraphics g, int x, int y, float left) {
        int out = FLAME.length - (left <= 0 ? 0 : Math.max(1, Math.round(FLAME.length * Math.min(1, left))));
        for (int row = 0; row < FLAME.length; row++) {
            String s = FLAME[row];
            for (int i = 0; i < s.length(); ) {
                char c = s.charAt(i);
                int n = i + 1;
                while (n < s.length() && (row < out ? s.charAt(n) == '.' == (c == '.') : s.charAt(n) == c)) n++;
                if (c != '.') {
                    int color = row < out ? Theme.SLOT : switch (c) {
                        case 'a' -> Theme.FIRE_RIM;
                        case 'b' -> Theme.FIRE;
                        case 'c' -> Theme.FIRE_CORE;
                        default -> Theme.FIRE_HEART;
                    };
                    fill(g, x + i, y + row, n - i, 1, color);
                }
                i = n;
            }
        }
    }

    /** Our drop, 16 x 16 like an item: for what has no item. */
    private static final int[][] DROP = {{2, 7, 2}, {3, 7, 2}, {4, 6, 4}, {5, 6, 4}, {6, 5, 6}, {7, 4, 8}, {8, 3, 10}, {9, 3, 10}, {10, 3, 10}, {11, 3, 10}, {12, 4, 8}, {13, 5, 6}};

    public static void drop(GuiGraphics g, int x, int y, int color) {
        int rim = Theme.shade(color, -0.55f), lit = Theme.shade(color, 0.4f);
        for (int[] row : DROP) {
            fill(g, x + row[1], y + row[0], row[2], 1, rim);
            if (row[0] > 3 && row[0] < 13) fill(g, x + row[1] + 1, y + row[0], row[2] - 2, 1, color);
        }
        fill(g, x + 5, y + 8, 2, 3, lit);
    }

    // ------------------------------------------------------------------ text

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

    // ------------------------------------------------------------------ items

    /** An item without its count. */
    public static void item(GuiGraphics g, ItemStack stack, int x, int y) {
        if (stack.isEmpty()) return;
        g.renderItem(stack, x, y);
        Pointed.item(g, stack, x, y);
    }

    /** An item or a fluid by its id in core.Ways. */
    public static void thing(GuiGraphics g, String id, int x, int y) {
        Fluid f = Ways.fluid(id);
        if (f != null) fluid(g, f, x, y);
        else if (id.equals(Planner.HEAT)) flame(g, x + 1, y + 1, 1);
        else if (id.equals(Planner.POWER)) bolt(g, x, y);
        else item(g, ModItems.stack(id, 1), x, y);
    }

    /** Power, which is no item either: a spark, 16 x 16. */
    private static final int[][] BOLT = {{1, 8, 5}, {2, 7, 5}, {3, 7, 4}, {4, 6, 4}, {5, 5, 5}, {6, 5, 7}, {7, 4, 7}, {8, 7, 3}, {9, 7, 3}, {10, 6, 3}, {11, 6, 2}, {12, 5, 2}, {13, 5, 1}};

    private static void bolt(GuiGraphics g, int x, int y) {
        for (int[] r : BOLT) fill(g, x + r[1] - 1, y + r[0], r[2] + 2, 1, Theme.COPPER_DARK);
        for (int[] r : BOLT) fill(g, x + r[1], y + r[0], r[2], 1, Theme.FIRE_CORE);
    }

    /** A fluid as a drop of it. */
    public static void fluid(GuiGraphics g, Fluid f, int x, int y) {
        drop(g, x, y, f.color());
        Pointed.thing(g, Ways.id(f), x, y);
    }

    /** An item behind a veil: wanted, or not to be had yet. */
    public static void faint(GuiGraphics g, ItemStack stack, int x, int y, int veil) {
        item(g, stack, x, y);
        over(g, () -> fill(g, x, y, 16, 16, veil));
    }

    /** A number in an item's corner, as the game writes counts. */
    public static void count(GuiGraphics g, String n, int x, int y, int color) {
        over(g, () -> g.drawString(font(), n, x + 17 - font().width(n), y + 9, color, true));
    }

    /** Draws above item pictures, which stand out from the screen by some way. */
    public static void over(GuiGraphics g, Runnable draw) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(0, 0, 200);
        draw.run();
        ps.popPose();
    }

    // ------------------------------------------------------------------ the pointer

    /** Longer lines in a tooltip are broken. */
    private static final int WIDEST = 220;

    /** The game's own tooltip, with every line but the first in grey. Coordinates are the whole screen's. */
    public static void note(GuiGraphics g, List<Component> lines, int mx, int my) {
        if (lines.isEmpty()) return;
        List<FormattedCharSequence> out = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) out.addAll(font().split(i == 0 ? lines.get(i) : lines.get(i).copy().withStyle(ChatFormatting.GRAY), WIDEST));
        g.renderTooltip(font(), out, mx, my);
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
