package io.github.pirut.clamorworks.client.heat;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.MachineNet;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** The pump: the pipe behind it, the pipe in front, what runs from one to the other, and its switch. */
final class PumpPanel extends HeatPanel {
    private static final int FROM_X = 8, TO_X = 88, ROW_Y = 28, GAUGE_W = 44, ARROW_X = 56, ARROW_Y = 46, ARROW_W = 28;

    private Button power;

    PumpPanel(MachineMenu menu) {
        super(menu);
    }

    @Override
    public void init(Buttons buttons) {
        power = buttons.add(Component.empty(), 126, 4, 43, 14, () -> MachineNet.turn(menu, menu.status() == Status.SHUT ? 1 : 0));
        refresh();
    }

    @Override
    public void tick() {
        super.tick();
        refresh();
    }

    private void refresh() {
        Status s = menu.status();
        power.setMessage(s == Status.SHUT || s == Status.SWITCHED_OFF ? Txt.of("screen.off", "Off") : Txt.of("screen.on", "On"));
        // While redstone holds it, the switch here would change nothing to be seen
        power.active = s != Status.SWITCHED_OFF;
    }

    @Override
    void draw(GuiGraphics g) {
        Status s = menu.status();
        int f = menu.dial(0) - 1, flow = menu.dial(1), levels = Math.max(0, menu.dial(2));
        Fluid fluid = f < 0 || f >= Fluid.values().length ? null : Fluid.values()[f];
        int color = fluid == null ? Theme.PLATE : fluid.color();
        MachineBlockEntity m = menu.machine();
        Direction front = m == null ? null : m.facing();
        pipe(g, FROM_X, front == null ? null : front.getOpposite(), s == Status.NO_PIPE_BEHIND, levels % 101 / 100f, color, true);
        pipe(g, TO_X, front, s == Status.NO_PIPE_AHEAD, levels / 101 / 100f, color, false);

        boolean off = s == Status.SHUT || s == Status.SWITCHED_OFF;
        centred(g, off ? Txt.of("screen.off", "Off") : Txt.of("pump.flow", "%s/s", flow), ARROW_X + ARROW_W / 2, ROW_Y, off ? Theme.ALERT : Theme.LABEL);
        Ui.arrow(g, ARROW_X, ARROW_Y, ARROW_W, flow > 0 ? 1 : 0);
        if (flow > 0) {
            // What runs through, in its own colour: three drops on their way
            for (int i = 0; i < 3; i++) Ui.fill(g, ARROW_X + 1 + (ticks + 7 * i) % 21, ARROW_Y - 1, 3, 2, Theme.shade(color, 0.25f));
        }
        if (off) Ui.raised(g, ARROW_X + 8, ARROW_Y - 8, 5, 16, Theme.DIM, Theme.DIM_LIGHT, Theme.DIM_DARK);
        if (in(ARROW_X - 2, ROW_Y, ARROW_W + 4, 28)) {
            note = fluid == null ? List.of(Txt.of("screen.nothing", "Nothing")) : List.of(Status.fluidTitle(fluid), Txt.of("pump.flow_long", "%s a second", flow));
        }
        if (in(126, 4, 43, 14)) {
            note = s == Status.SWITCHED_OFF ? List.of(Txt.of("pump.redstone", "Redstone holds it shut")) : List.of(Txt.of("pump.switch", "Click to switch it on or off"),
                    Txt.of("pump.switch_redstone", "Redstone shuts it too"));
        }
    }

    /** One end: the side of the world it is on, and how full the pipe or tank there is. */
    private void pipe(GuiGraphics g, int x, @Nullable Direction side, boolean missing, float level, int color, boolean from) {
        Component name = side == null ? from ? Txt.of("pump.from", "From") : Txt.of("pump.to", "To") : side(side);
        Ui.block(g, name, missing ? Txt.of("pump.no_pipe", "No pipe") : percent(level), x, ROW_Y, GAUGE_W, missing ? 0 : level, color);
        if (!in(x, ROW_Y, GAUGE_W, 28)) return;
        note = List.of(from ? Txt.of("pump.takes", "Takes from here: %s", name) : Txt.of("pump.gives", "Pushes to here: %s", name),
                missing ? Txt.of("pump.put_pipe", "Put a pipe or a tank there") : Txt.of("pump.full", "%s full", percent(level)));
    }

    private static Component side(Direction d) {
        return switch (d) {
            case NORTH -> Txt.of("side.north", "North");
            case EAST -> Txt.of("side.east", "East");
            case SOUTH -> Txt.of("side.south", "South");
            case WEST -> Txt.of("side.west", "West");
            case UP -> Txt.of("side.up", "Above");
            case DOWN -> Txt.of("side.down", "Below");
        };
    }

    @Override
    Component status(Status s) {
        int arg = menu.statusArg();
        return s == Status.WORKING ? Txt.of("pump.pumping", "Pumping %s", Status.fluid(arg)) : s == Status.VALVE ? Txt.of("pump.valve", "No power: %s runs by itself", Status.fluid(arg))
                : s == Status.SWITCHED_OFF ? Txt.of("pump.redstone", "Redstone holds it shut") : s == Status.IDLE ? Txt.of("look.now.pump_idle", "Nothing to pump") : s.text(arg);
    }
}
