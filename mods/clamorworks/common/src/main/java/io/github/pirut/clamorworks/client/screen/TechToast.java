package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** A finished tech, in the corner for five seconds. */
public final class TechToast implements Toast {
    private static final long SHOWN_FOR = 5000;

    private final Tech tech;
    private final ItemStack icon;

    public TechToast(Tech tech) {
        this.tech = tech;
        icon = TechState.icon(tech);
    }

    @Override
    public Visibility render(GuiGraphics g, ToastComponent toasts, long shown) {
        Ui.outline(g, 0, 0, width(), height(), Theme.INK);
        Ui.fill(g, 1, 1, width() - 2, height() - 2, Theme.PAPER);
        Ui.item(g, icon, 8, 8);
        Ui.text(g, Txt.of("toast.researched", "Researched"), 32, 7, Theme.MID);
        Ui.clipped(g, Component.literal(tech.name()), 32, 18, width() - 36, Theme.INK);
        return shown < SHOWN_FOR * toasts.getNotificationDisplayTimeMultiplier() ? Visibility.SHOW : Visibility.HIDE;
    }
}
