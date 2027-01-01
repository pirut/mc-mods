package io.github.pirut.clamorworks.client.heat;

import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.book.NetherBook;
import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** The echo chamber's own line: how loud it is around it, how fast that makes it, and, under the pointer, what louder would give. */
public final class EchoLine {
    private static final int Y = 130, GAUGE_X = 74, GAUGE_W = 62;

    /** Draws it, and returns what the pointer should say; empty for nothing. */
    public static List<Component> draw(GuiGraphics g, MachineMenu menu, int mx, int my) {
        int loud = Math.max(0, menu.dial(0));
        double pace = menu.dial(1) / 100.0, more = 1 + ClientTech.research().bonus(NetherBook.ECHO);
        boolean echoes = menu.dial(2) != 0;
        Ui.clipped(g, echoes ? Txt.of("echo.noise_n", "Noise %s", loud) : Txt.of("echo.none", "No echo here"), 8, Y, GAUGE_X - 10, echoes ? Theme.LABEL : Theme.ALERT);
        // Each doubling of the pace is a quarter of the glass
        float fill = (float) (Math.log(Math.max(Echo.SLOWEST, pace / more) / Echo.SLOWEST) / Math.log(Echo.FASTEST / Echo.SLOWEST));
        Ui.gauge(g, GAUGE_X, Y, GAUGE_W, 8, Math.max(0.03f, fill), 0xFF8FF0DF);
        Ui.right(g, times(pace), 168, Y, Theme.LABEL);
        if (!Ui.in(mx, my, 8, Y - 1, 160, 10)) return List.of();
        if (!echoes) return List.of(Txt.of("echo.none_why", "Only the Nether throws noise back"), Txt.of("echo.none_pace", "Anywhere else it works at a quarter of its pace, however loud it is"));
        return List.of(Txt.of("echo.now", "%s noise: works %s as fast", loud, times(pace)),
                loud >= Echo.FULL ? Txt.of("echo.full", "It can't go any faster")
                        : Txt.of("echo.twice", "Twice as loud: %s", times(Echo.pace(Math.max(Echo.SILENT, loud) * 2, true) * more)),
                Txt.of("echo.hint", "Put it where drills, engines and fabricators are"));
    }

    private static Component times(double pace) {
        return Component.literal(String.format(Locale.ROOT, pace < 1 ? "%.2fx" : "%.1fx", pace));
    }

    private EchoLine() {}
}
