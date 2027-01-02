package io.github.pirut.clamorworks.client.rail;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.rail.CarEntity;
import io.github.pirut.clamorworks.rail.TrainView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** How fast the train goes, for who rides on it: in the middle, above the hotbar and all that the game shows there. Nothing while it stands. */
public final class SpeedHud {
    private static final int BAR = 92, FAST = 0xFF5FD8CE, GREY = 0xFFD0D0D0;

    /** Over the game's own HUD, every frame. */
    public static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.options.hideGui || !(mc.player.getVehicle() instanceof CarEntity car)) return;
        TrainView view = TrainView.of(car.trainId());
        double speed = view == null ? 0 : view.perSecond();
        if (speed < 0.5) return;
        // Above hearts and armour, and the line that says what one holds or what just happened
        int mid = g.guiWidth() / 2, y = g.guiHeight() - (mc.gameMode.canHurtPlayer() ? 97 : 62);
        int color = car.onFastRail() ? FAST : Theme.COPPER_LIGHT, full = BAR - 2, in = (int) Math.round(full * Math.min(1, speed / (Train.FAST_MOST * 20)));
        String n = String.valueOf(Math.round(speed));
        Component unit = Txt.of("train.per_second", "blocks/s");
        int w = mc.font.width(n) * 2 + 3 + mc.font.width(unit), x = mid - w / 2;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(2, 2, 1);
        g.drawString(mc.font, n, 0, 0, color, true);
        g.pose().popPose();
        g.drawString(mc.font, unit, x + mc.font.width(n) * 2 + 3, y + 7, GREY, true);
        int left = mid - BAR / 2, top = y + 17;
        Ui.fill(g, left, top, BAR, 5, Theme.EDGE);
        Ui.fill(g, left + 1, top + 1, full, 3, Theme.WELL);
        if (in <= 0) return;
        Ui.fill(g, left + 1, top + 1, in, 3, color);
        Ui.fill(g, left + 1, top + 1, in, 1, Theme.shade(color, 0.35f));
    }

    private SpeedHud() {}
}
