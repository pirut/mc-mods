package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** A finished tech, in the corner for five seconds. */
public final class TechToast implements Toast {
    /** The game's own. */
    private static final ResourceLocation BACKGROUND = ResourceLocation.withDefaultNamespace("toast/advancement");
    private static final long SHOWN_FOR = 5000;

    private final Tech tech;
    private final ItemStack icon;

    public TechToast(Tech tech) {
        this.tech = tech;
        icon = TechState.icon(tech);
    }

    @Override
    public Visibility render(GuiGraphics g, ToastComponent toasts, long shown) {
        g.blitSprite(BACKGROUND, 0, 0, width(), height());
        Ui.item(g, icon, 8, 8);
        Ui.text(g, Txt.of("toast.researched", "Researched"), 30, 7, Theme.COPPER_LIGHT);
        Ui.clipped(g, Component.literal(tech.name()), 30, 18, width() - 36, Theme.WHITE);
        return shown < SHOWN_FOR * toasts.getNotificationDisplayTimeMultiplier() ? Visibility.SHOW : Visibility.HIDE;
    }
}
