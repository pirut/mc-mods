package io.github.pirut.clamorworks.client.heat;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.machine.MachineLayout;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * What is inside the panel of a reactor, a mast, a pump, an exchanger, a dynamo or a hush post, drawn with {@link Ui}'s parts. The machine screen does the rest:
 * the panel, the title, slots, power, the side panel. All positions are from the panel's corner; the numbers are in tools/mock/SCREENS.md.
 */
public abstract class HeatPanel {
    /** In tune, and what is wrong: the two colours the other screens have no use for. */
    static final int GREEN = 0xFF6FB093, GREEN_DARK = 0xFF2F5446, RED = 0xFFC23A2C;

    /** How the screen makes one of the game's own buttons. */
    public interface Buttons {
        Button add(Component label, int x, int y, int w, int h, Runnable press);
    }

    final MachineMenu menu;
    final MachineLayout layout;
    /** Counts up 20 times a second while the screen is open. */
    int ticks;
    /** The pointer, and what it is on. */
    int mx, my;
    List<Component> note = List.of();

    HeatPanel(MachineMenu menu) {
        this.menu = menu;
        layout = MachineLayout.of(menu.spec);
    }

    /** Null for machines whose screen needs nothing of the kind. */
    @Nullable
    public static HeatPanel of(MachineMenu menu) {
        return switch (menu.spec.category()) {
            case REACTOR -> new ReactorPanel(menu);
            case MAST -> new MastPanel(menu);
            case MOVE -> new PumpPanel(menu);
            case EXCHANGE -> new ExchangePanel(menu);
            case DYNAMO -> new DynamoPanel(menu);
            case HUSH -> new HushPanel(menu);
            default -> null;
        };
    }

    /** The screen was opened, or the window resized. */
    public void init(Buttons buttons) {}

    public void tick() {
        ticks++;
    }

    /** Draws it, and returns what the pointer should say; empty for nothing. */
    public final List<Component> draw(GuiGraphics g, int mouseX, int mouseY) {
        mx = mouseX;
        my = mouseY;
        note = List.of();
        draw(g);
        Status s = menu.status();
        boolean fine = s.moving() || s == Status.IDLE || s == Status.SHUT || s == Status.SWITCHED_OFF || s == Status.MENDING;
        Ui.clipped(g, status(s), 8, layout.statusY, 160, s == Status.TOO_HOT ? RED : fine ? Theme.LABEL : Theme.ALERT);
        if (note.isEmpty() && in(8, layout.statusY - 1, 160, 10)) note = help(s);
        return note;
    }

    abstract void draw(GuiGraphics g);

    /** The line under it all. */
    Component status(Status s) {
        return s.text(menu.statusArg());
    }

    /** What the line under it all means, and what to do about it; empty if it says enough. */
    List<Component> help(Status s) {
        return List.of();
    }

    /** A left click with nothing on the pointer. True if it was for us. */
    public boolean click(int mouseX, int mouseY) {
        return false;
    }

    boolean in(int x, int y, int w, int h) {
        return Ui.in(mx, my, x, y, w, h);
    }

    static Component percent(float f) {
        return Component.literal(Math.round(Math.max(0, Math.min(1, f)) * 100) + "%");
    }

    static Component degrees(int t) {
        return Txt.of("screen.degrees", "%s°", t);
    }

    static void centred(GuiGraphics g, Component s, int x, int y, int color) {
        Ui.text(g, s, x - Ui.font().width(s) / 2, y, color);
    }

    /** A standing glass, filled to {@code top} (a y of the panel) and scored like the lying ones. */
    static void column(GuiGraphics g, int x, int y, int w, int h, int top, int color) {
        int from = Math.max(y + 1, Math.min(y + h - 1, top)), high = y + h - 1 - from;
        Ui.fill(g, x + 1, from, w - 2, high, color);
        Ui.fill(g, x + 1, from, 1, high, Theme.shade(color, 0.35f));
        Ui.fill(g, x + w - 2, from, 1, high, Theme.shade(color, -0.35f));
        for (int i = y + h - 7; i > y; i -= 6) Ui.fill(g, x + 1, i, w - 2, 1, 0x40000000);
    }
}
