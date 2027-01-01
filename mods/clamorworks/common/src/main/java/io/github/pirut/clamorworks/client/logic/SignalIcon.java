package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.logic.Names;
import io.github.pirut.clamorworks.logic.Num;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/** Pictures of signals and terms, 16 x 16 like an item. */
final class SignalIcon {
    private static final int BLUE = 0xFF3F6FD0, INK = 0xFF2B2B31;
    private static final Map<String, ItemStack> STACKS = new HashMap<>();

    static void draw(GuiGraphics g, String signal, int x, int y) {
        if (signal.startsWith(Sig.LETTER)) {
            tile(g, x, y, BLUE, signal.substring(Sig.LETTER.length()).toUpperCase(Locale.ROOT), Theme.WHITE);
        } else if (signal.startsWith(Sig.COLOR)) {
            tile(g, x, y, 0xFF000000 | DyeColor.byName(signal.substring(Sig.COLOR.length()), DyeColor.WHITE).getMapColor().col, "", Theme.WHITE);
        } else if (signal.startsWith(Sig.NAME)) {
            String n = signal.substring(Sig.NAME.length());
            tile(g, x, y, 0xFFE0CFA0, n.substring(0, Math.min(2, n.length())), INK);
        } else {
            Fluid f = Names.fluid(signal);
            if (f != null) Ui.drop(g, x, y, f.color());
            else Ui.item(g, stack(signal), x, y);
        }
    }

    private static ItemStack stack(String signal) {
        return STACKS.computeIfAbsent(signal, s -> new ItemStack(s.startsWith(Sig.STAT) ? stat(s) : item(s)));
    }

    private static Item item(String signal) {
        Item i = Names.item(signal);
        return i == Items.AIR ? Items.BARRIER : i;
    }

    /** What a stat makes one think of. */
    private static Item stat(String s) {
        return switch (s) {
            case Sig.REDSTONE -> Items.REDSTONE;
            case Sig.FULL -> Items.CHEST;
            case Sig.WORKING -> Items.PISTON;
            case Sig.PROGRESS -> Items.CLOCK;
            case Sig.POWER_MADE -> Items.LIGHTNING_ROD;
            case Sig.POWER_WANTED -> Items.REDSTONE_LAMP;
            case Sig.POWER_STORED -> Items.REDSTONE_BLOCK;
            case Sig.POWER_ROOM -> Items.GLASS;
            case Sig.POWER_GOT -> Items.COMPARATOR;
            case Sig.TRAINS -> Items.MINECART;
            case Sig.DRONES, Sig.DRONES_FREE -> Items.FEATHER;
            case Sig.SHOTS -> Items.ARROW;
            case Sig.NOISE -> Items.BELL;
            case Sig.HEAT -> Items.BLAZE_POWDER;
            case Sig.DAYTIME -> Items.DAYLIGHT_DETECTOR;
            default -> Items.PAPER;
        };
    }

    /** A little enamel sign. */
    private static void tile(GuiGraphics g, int x, int y, int color, String text, int ink) {
        Ui.raised(g, x + 1, y + 1, 14, 14, color, Theme.shade(color, 0.4f), Theme.shade(color, -0.4f));
        if (text.isEmpty()) return;
        Font f = Ui.font();
        g.drawString(f, text, x + 8 - (f.width(text) - 1) / 2, y + 4, ink, false);
    }

    /** A term: a signal, a number, or a sign for what it says about all of them. Null draws nothing. */
    static void draw(GuiGraphics g, @Nullable Term t, int x, int y) {
        if (t == null) return;
        switch (t.kind()) {
            case SIGNAL -> draw(g, t.signal(), x, y);
            case NUMBER -> {
                String n = Num.brief(t.number());
                Font f = Ui.font();
                g.drawString(f, n, x + 8 - f.width(n) / 2, y + 4, Theme.WHITE, true);
            }
            case EACH -> tile(g, x, y, Theme.COPPER, "1", Theme.WHITE);
            case ALL -> tile(g, x, y, Theme.COPPER, "All", Theme.WHITE);
            case SUM -> tile(g, x, y, Theme.COPPER, "+", Theme.WHITE);
            case KINDS -> tile(g, x, y, Theme.COPPER, "#", Theme.WHITE);
            case MOST -> tile(g, x, y, Theme.COPPER, "\u25b2", Theme.WHITE);
            case LEAST -> tile(g, x, y, Theme.COPPER, "\u25bc", Theme.WHITE);
        }
    }

    private SignalIcon() {}
}
