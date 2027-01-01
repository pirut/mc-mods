package io.github.pirut.clamorworks.client.rail;

import io.github.pirut.clamorworks.client.SkarnClient;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.gear.GunItem;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.rail.CarEntity;
import io.github.pirut.clamorworks.rail.TrainView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** How fast the train goes, for who rides on it: right of the hotbar, where other vehicles show theirs. */
public final class SpeedHud {
    private static final int BAR = 62, FAST = 0xFF5FD8CE;

    /** Over the game's own HUD, every frame. */
    public static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || !(mc.player.getVehicle() instanceof CarEntity car)) return;
        TrainView view = TrainView.of(car.trainId());
        if (view == null) return;
        int x = g.guiWidth() / 2 + 91 + 28, y = g.guiHeight() - (SkarnClient.waveSeconds() < 10 ? 38 : 18);
        if (GunItem.of(mc.player.getMainHandItem()) != null) y -= 20;
        boolean fast = car.onFastRail();
        double speed = view.perSecond();
        int color = fast ? FAST : Theme.COPPER, full = BAR - 2;
        int in = (int) Math.round(full * Math.min(1, speed / (Train.FAST_MOST * 20)));
        g.drawString(mc.font, Txt.of("vehicle.speed", "%s blocks/s", Math.round(speed)), x, y - 1, Theme.WHITE, true);
        Ui.fill(g, x, y + 9, BAR, 6, Theme.EDGE);
        Ui.fill(g, x + 1, y + 10, full, 4, Theme.WELL);
        if (in <= 0) return;
        Ui.fill(g, x + 1, y + 10, in, 4, color);
        Ui.fill(g, x + 1, y + 10, in, 1, Theme.shade(color, 0.35f));
        Ui.fill(g, x + 1, y + 13, in, 1, Theme.shade(color, -0.3f));
    }

    private SpeedHud() {}
}
