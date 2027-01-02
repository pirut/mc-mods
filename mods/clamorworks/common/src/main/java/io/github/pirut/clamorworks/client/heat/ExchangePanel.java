package io.github.pirut.clamorworks.client.heat;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.heat.Exchange;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** The heat exchanger: two kinds of water on the left, heat in the middle, dry steam on the right. */
final class ExchangePanel extends HeatPanel {
    private static final int WATER_X = 60, WATER_W = 32, WATER_Y = 28, HEAT_X = 99, HEAT_Y = 20, HEAT_W = 12, HEAT_H = 42, STEAM_X = 118, STEAM_W = 51;
    /** Degrees at the top of the glass. */
    private static final int TOP = 900;

    ExchangePanel(MachineMenu menu) {
        super(menu);
    }

    @Override
    void draw(GuiGraphics g) {
        water(g, 0, Fluid.WATER, WATER_Y, Txt.of("exchange.cold", "Takes %s heat for each steam", (int) Exchange.FROM_COLD));
        water(g, 1, Fluid.HOT_WATER, WATER_Y + 14, Txt.of("exchange.hot", "Back from a turbine: takes only %s", (int) Exchange.FROM_HOT));

        int t = menu.count(), room = menu.spec.tank(), have = menu.amount(2);
        Ui.sunken(g, HEAT_X, HEAT_Y, HEAT_W, HEAT_H, Theme.WELL);
        column(g, HEAT_X, HEAT_Y, HEAT_W, HEAT_H, yOf(t), t < Exchange.LOW ? Theme.PLATE : Theme.FIRE);
        // From the first mark there is steam, from the second it runs at full pace
        for (double mark : new double[] {Exchange.LOW, Exchange.HIGH}) Ui.fill(g, HEAT_X + HEAT_W + 1, yOf(mark), 3, 1, Theme.LABEL);
        if (in(HEAT_X, HEAT_Y, HEAT_W + 5, HEAT_H)) {
            note = List.of(degrees(t), Txt.of("exchange.band", "Steam from %s, full pace at %s", (int) Exchange.LOW, (int) Exchange.HIGH));
        }

        Ui.block(g, Status.fluidTitle(Fluid.DRY_STEAM), Component.literal(String.valueOf(have)), STEAM_X, WATER_Y, STEAM_W, have / (float) room, Fluid.DRY_STEAM.color());
        if (in(STEAM_X, WATER_Y, STEAM_W, 28)) note = List.of(Status.fluidTitle(Fluid.DRY_STEAM), Txt.of("screen.of", "%s of %s", have, room));
    }

    private static int yOf(double temp) {
        return HEAT_Y + HEAT_H - 1 - (int) Math.round((HEAT_H - 2) * Math.max(0, Math.min(1, temp / TOP)));
    }

    private void water(GuiGraphics g, int tank, Fluid fluid, int y, Component cost) {
        int have = menu.amount(tank), room = menu.spec.tank();
        Ui.text(g, Status.fluidTitle(fluid), 8, y, Theme.SOFT);
        Ui.gauge(g, WATER_X, y, WATER_W, 8, have / (float) room, fluid.color());
        if (in(8, y, WATER_X + WATER_W - 8, 9)) note = List.of(Status.fluidTitle(fluid), Txt.of("screen.of", "%s of %s", have, room), cost);
    }

    @Override
    List<Component> help(Status s) {
        return s == Status.FLUID_FULL ? List.of(Txt.of("exchange.unused_why", "Its turbines have all they need"), Txt.of("exchange.unused_do", "Use more power, add turbines, or turn the reactor down"))
                : s == Status.TOO_COLD ? List.of(Txt.of("exchange.cold_do", "Put it close to the reactor, or turn that up")) : List.of();
    }

    @Override
    Component status(Status s) {
        int t = menu.count();
        return s == Status.WORKING ? Txt.of("exchange.status", "%s°, at %s of full pace", t, percent((float) Exchange.pace(t)))
                : s == Status.FLUID_FULL ? Txt.of("exchange.unused", "Nobody uses its steam")
                : s == Status.TOO_COLD ? Txt.of("exchange.too_cold", "%s°. Steam from %s°", t, (int) Exchange.LOW) : super.status(s);
    }
}
