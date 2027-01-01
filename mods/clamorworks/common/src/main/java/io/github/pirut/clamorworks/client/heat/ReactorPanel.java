package io.github.pirut.clamorworks.client.heat;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.MachineNet;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The ember reactor: how hot it is beside the heat it wants, cells in and ash out, and its drive in five steps. */
final class ReactorPanel extends HeatPanel {
    private static final int HEAT_X = 8, HEAT_Y = 20, HEAT_W = 14, HEAT_H = 76, SAYS_X = 28;
    private static final int ARROW_X = 94, ARROW_Y = 36, ARROW_W = 24;
    private static final int SONG_X = 74, MAKES_X = 125, GAUGES_Y = 54, GAUGE_W = 44;
    private static final int LESS_X = 74, STEP_X = 92, MORE_X = 153, DRIVE_Y = 84, STEP_W = 11, STEP_GAP = 12, DRIVE_H = 14;
    private static final ItemStack BELL = new ItemStack(Items.BELL);

    private Button less, more;

    ReactorPanel(MachineMenu menu) {
        super(menu);
    }

    private int drive() {
        return menu.dial(0) % Reactor.CUT;
    }

    /** Held down by redstone. */
    private boolean cut() {
        return menu.dial(0) >= Reactor.CUT;
    }

    private boolean cracked() {
        Status s = menu.status();
        return s == Status.CRACKED || s == Status.CRACKED_HOT || s == Status.MENDING;
    }

    @Override
    public void init(Buttons buttons) {
        less = buttons.add(Component.literal("-"), LESS_X, DRIVE_Y, 16, DRIVE_H, () -> MachineNet.turn(menu, drive() - 1));
        more = buttons.add(Component.literal("+"), MORE_X, DRIVE_Y, 16, DRIVE_H, () -> MachineNet.turn(menu, drive() + 1));
    }

    @Override
    public void tick() {
        super.tick();
        less.active = drive() > 0;
        more.active = drive() < Reactor.DRIVES;
    }

    @Override
    void draw(GuiGraphics g) {
        heat(g);
        boolean burning = menu.progress() > 0;
        Ui.arrow(g, ARROW_X, ARROW_Y, ARROW_W, burning ? 1 - menu.progress() : 0);
        if (in(ARROW_X, ARROW_Y - 8, ARROW_W, 16)) {
            note = List.of(burning ? Txt.of("reactor.cell_left", "%s of this cell left", percent(menu.progress())) : Txt.of("reactor.cell_none", "No cell in it"));
        }
        float song = menu.dial(1) / 100f;
        Ui.block(g, Txt.of("screen.song", "In tune"), percent(song), SONG_X, GAUGES_Y, GAUGE_W, song, GREEN);
        if (in(SONG_X, GAUGES_Y, GAUGE_W, 28)) {
            note = List.of(Txt.of("reactor.song", "Grows while its heat stays in the green"), Txt.of("reactor.song_gives", "Cells last longer and come out glowing"),
                    Txt.of("reactor.song_ends", "Changing the drive sets it back"));
        }
        int makes = menu.dial(2);
        Ui.block(g, Txt.of("reactor.heat", "Heat"), Component.literal(String.valueOf(makes)), MAKES_X, GAUGES_Y, GAUGE_W, makes / (float) Reactor.heatAt(Reactor.DRIVES), Theme.FIRE);
        if (in(MAKES_X, GAUGES_Y, GAUGE_W, 28)) note = List.of(Txt.of("reactor.makes", "%s heat a tick", makes), Txt.of("reactor.makes_what", "Turbines can make about as much power of it"));
        drive(g);
        if (menu.status() != Status.CRACKED) return;
        // The slot that wants a frame now
        int[] slot = layout.inputs[1];
        if (ticks / 10 % 2 == 0) Ui.outline(g, slot[0] - 1, slot[1] - 1, 18, 18, Theme.COPPER);
    }

    private static int yOf(double temp) {
        return HEAT_Y + HEAT_H - 1 - (int) Math.round((HEAT_H - 2) * Math.max(0, Math.min(1, temp / Reactor.CRACK)));
    }

    /** The column: the green band is where it is in tune, the red line is the alarm, the top is where it cracks. */
    private void heat(GuiGraphics g) {
        int t = menu.count(), low = yOf(Reactor.SONG_LOW), high = yOf(Reactor.SONG_HIGH), alarm = yOf(Reactor.ALARM), top = yOf(t);
        boolean tuned = t >= Reactor.SONG_LOW && t <= Reactor.SONG_HIGH, hot = t >= Reactor.ALARM, blink = ticks / 6 % 2 == 0;
        Ui.sunken(g, HEAT_X, HEAT_Y, HEAT_W, HEAT_H, Theme.WELL);
        Ui.fill(g, HEAT_X + 1, high, HEAT_W - 2, low - high + 1, GREEN_DARK);
        Ui.fill(g, HEAT_X + 1, HEAT_Y + 1, HEAT_W - 2, alarm - HEAT_Y, 0xFF4A2320);
        column(g, HEAT_X, HEAT_Y, HEAT_W, HEAT_H, top, hot ? RED : tuned ? GREEN : Theme.FIRE);
        Ui.fill(g, HEAT_X + 1, alarm, HEAT_W - 2, 1, RED);
        // The band goes on beside the glass, so it is seen however full that is
        Ui.fill(g, HEAT_X + HEAT_W + 1, high, 2, low - high + 1, GREEN);
        Ui.fill(g, HEAT_X + HEAT_W + 1, high, 4, 1, GREEN);
        Ui.fill(g, HEAT_X + HEAT_W + 1, low, 4, 1, GREEN);
        Ui.fill(g, HEAT_X + HEAT_W + 1, alarm, 4, 1, RED);
        if (cracked()) {
            int x = HEAT_X + 7;
            for (int i = 0; i < 24; i++) Ui.fill(g, x + Math.abs(i % 8 - 4) - 2, HEAT_Y + 3 + 3 * i, 2, 3, Theme.EDGE);
        }
        if (hot && blink) Ui.outline(g, HEAT_X - 1, HEAT_Y - 1, HEAT_W + 2, HEAT_H + 2, RED);

        // How hot, at the height it has got to
        int says = Math.max(HEAT_Y, Math.min(HEAT_Y + 56, top - 4));
        Ui.text(g, degrees(t), SAYS_X, says, hot ? RED : Theme.LABEL);
        if (hot) Ui.item(g, BELL, SAYS_X + 4 + (blink ? 1 : -1), says + 10);
        if (!in(HEAT_X, HEAT_Y, HEAT_W + 6, HEAT_H)) return;
        note = List.of(degrees(t), Txt.of("reactor.band", "In tune from %s to %s", (int) Reactor.SONG_LOW, (int) Reactor.SONG_HIGH),
                Txt.of("reactor.alarm", "Alarm at %s, cracks at %s", (int) Reactor.ALARM, (int) Reactor.CRACK));
    }

    private void drive(GuiGraphics g) {
        Component name = Txt.of("screen.drive", "Drive");
        Ui.right(g, name, LESS_X - 3, DRIVE_Y + 3, Theme.SOFT);
        int drive = drive();
        boolean held = cut() || cracked();
        for (int i = 0; i < Reactor.DRIVES; i++) {
            int x = STEP_X + STEP_GAP * i;
            boolean on = i < drive, lit = on && !held;
            // From here on it can crack
            boolean wild = i >= Reactor.GENTLE;
            Ui.raised(g, x, DRIVE_Y, STEP_W, DRIVE_H, lit ? wild ? RED : Theme.COPPER : on ? Theme.DIM : Theme.PLATE,
                    lit ? wild ? Theme.shade(RED, 0.35f) : Theme.COPPER_LIGHT : on ? Theme.DIM_LIGHT : Theme.PLATE_LIGHT,
                    lit ? wild ? Theme.shade(RED, -0.45f) : Theme.COPPER_DARK : on ? Theme.DIM_DARK : Theme.PLATE_DARK);
            centred(g, Component.literal(String.valueOf(i + 1)), x + STEP_W / 2 + 1, DRIVE_Y + 3, on ? Theme.WHITE : Theme.LABEL);
        }
        int at = stepAt(mx, my);
        if (at > 0) {
            Ui.outline(g, STEP_X + STEP_GAP * (at - 1), DRIVE_Y, STEP_W, DRIVE_H, Theme.WHITE);
            note = List.of(Txt.of("reactor.drive", "Drive %s: %s heat a tick", at, (int) Reactor.heatAt(at)), Txt.of("reactor.drive_cost", "More is louder and gets less out of a cell"),
                    at <= Reactor.GENTLE ? Txt.of("reactor.gentle", "If too little of its heat is used, it holds back") : Txt.of("reactor.wild", "It can't hold back. If too little of its heat is used, it cracks"));
        }
        if (cut() && in(LESS_X, DRIVE_Y, MORE_X + 16 - LESS_X, DRIVE_H)) note = List.of(Txt.of("reactor.cut", "Held off by redstone"));
    }

    /** The drive whose plate is at a point, or 0. */
    private static int stepAt(int x, int y) {
        if (!Ui.in(x, y, STEP_X, DRIVE_Y, STEP_GAP * Reactor.DRIVES, DRIVE_H)) return 0;
        return 1 + (x - STEP_X) / STEP_GAP;
    }

    @Override
    Component status(Status s) {
        int arg = menu.statusArg();
        return s == Status.WORKING && arg < Reactor.SONG_LOW ? Txt.of("reactor.warming", "Too cool to be in tune")
                : s == Status.WORKING && arg > Reactor.SONG_HIGH ? Txt.of("reactor.overheating", "Too hot to be in tune")
                : s == Status.WORKING ? Txt.of("reactor.settling", "Getting in tune")
                : s == Status.SINGING ? Txt.of("reactor.singing", "Cells come out glowing") : s.text(arg);
    }

    @Override
    List<Component> help(Status s) {
        int t = menu.statusArg();
        Component more = Txt.of("reactor.do_use", "Use more power, or add exchangers and turbines"), less = Txt.of("reactor.do_less", "Or turn the drive down");
        return s == Status.HOLDING_BACK ? List.of(Txt.of("reactor.held_why", "Too little of its heat is used, so it makes less"), Txt.of("reactor.held_safe", "That is safe, but it is out of tune"), more, less)
                : s == Status.TOO_HOT ? List.of(Txt.of("reactor.cracks_at", "It cracks at %s degrees", (int) Reactor.CRACK), more, less, Txt.of("reactor.do_cut", "Redstone cuts it off at once"))
                : s == Status.WORKING && t > Reactor.SONG_HIGH ? List.of(more, less)
                : s == Status.WORKING && t < Reactor.SONG_LOW ? List.of(Txt.of("reactor.cool_why", "In tune from %s degrees", (int) Reactor.SONG_LOW), Txt.of("reactor.cool_do", "It warms up slowly. If it stays cool, turn the drive up")) : List.of();
    }

    @Override
    public boolean click(int mouseX, int mouseY) {
        int to = stepAt(mouseX, mouseY);
        if (to == 0) return false;
        if (to != drive()) MachineNet.turn(menu, to);
        return true;
    }
}
