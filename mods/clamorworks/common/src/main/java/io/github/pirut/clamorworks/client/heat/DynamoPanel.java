package io.github.pirut.clamorworks.client.heat;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** The din dynamo: how loud it is, what that is worth, and what it makes. */
final class DynamoPanel extends HeatPanel {
    private static final int X = 8, Y = 28, W = 104;

    DynamoPanel(MachineMenu menu) {
        super(menu);
    }

    @Override
    void draw(GuiGraphics g) {
        int loud = Math.max(0, menu.dial(0)), others = Math.max(0, menu.dial(2));
        double full = menu.spec.powerMake();
        Ui.block(g, Txt.of("echo.noise", "Noise here"), Component.literal(String.valueOf(loud)), X, Y, W, menu.dial(1) / 100f, Theme.COPPER);
        if (!in(X, Y, W, 28)) return;
        note = List.of(Txt.of("dynamo.worth", "%s noise is worth %s power", loud, Math.round(full * menu.dial(1) / 100)),
                loud >= Echo.FULL ? Txt.of("dynamo.loudest", "More noise gives no more")
                        : Txt.of("dynamo.twice", "Twice as loud: %s", Math.round(full * Echo.hum(Math.max(1, loud) * 2, others + 1))),
                others > 0 ? Txt.of("dynamo.shares", "Hears the same noise as %s more within %s blocks, so they share it", others, Echo.DYNAMO_APART)
                        : Txt.of("dynamo.alone", "Two within %s blocks would share it", Echo.DYNAMO_APART));
    }

    @Override
    Component status(Status s) {
        return s == Status.WORKING ? menu.statusArg() > 0 ? Txt.of("dynamo.status_shared", "Shares the noise with %s more", menu.statusArg()) : Txt.of("dynamo.status", "Listening")
                : s == Status.IDLE ? Txt.of("look.now.engine_idle", "Ready. Nothing needs its power") : super.status(s);
    }
}
