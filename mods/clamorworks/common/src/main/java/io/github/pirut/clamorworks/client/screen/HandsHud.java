package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.ClientHands;
import io.github.pirut.clamorworks.core.craft.Bench;
import io.github.pirut.clamorworks.machine.Hands;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** What the hands are busy with, small at the left edge of the view: the line at work with how far it is, and the next few under it. */
public final class HandsHud {
    private static final int BACK = 0x90000000, NEXT = 4, WARN = 0xFFFFB08A;

    public static void render(GuiGraphics g) {
        List<ClientHands.Line> lines = ClientHands.lines();
        Minecraft mc = Minecraft.getInstance();
        if (lines.isEmpty() || mc.options.hideGui) return;
        int first = 0;
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).state == Bench.State.BUSY) first = i;
        ClientHands.Line now = lines.get(first);
        int more = Math.min(NEXT, lines.size() - 1), x = 4, y = Math.max(4, g.guiHeight() / 2 - 12 - 7 * more);
        Ui.fill(g, x - 2, y - 2, 20, 23 + 14 * more + (lines.size() - 1 > more ? 10 : 0), BACK);
        Ui.item(g, ModItems.stack(now.item, 1), x, y);
        if (now.left > 1) Ui.count(g, String.valueOf(now.left), x, y, Theme.WHITE);
        Ui.fill(g, x, y + 17, 16, 2, Theme.WELL);
        Ui.fill(g, x, y + 17, Math.round(16 * now.done()), 2, Theme.COPPER_LIGHT);
        Component trouble = trouble(now);
        if (trouble != null) {
            int w = Math.min(Ui.font().width(trouble), g.guiWidth() / 2 - 40);
            Ui.fill(g, x + 18, y + 3, w + 6, 12, BACK);
            Ui.clipped(g, trouble, x + 21, y + 5, w, WARN);
        }
        y += 22;
        int shown = 0;
        for (int i = 0; i < lines.size() && shown < more; i++) {
            if (i == first) continue;
            shown++;
            g.pose().pushPose();
            g.pose().translate(x + 2, y, 0);
            g.pose().scale(0.75f, 0.75f, 1);
            Ui.item(g, ModItems.stack(lines.get(i).item, 1), 0, 0);
            if (lines.get(i).left > 1) Ui.count(g, String.valueOf(lines.get(i).left), 0, 0, Theme.WHITE);
            g.pose().popPose();
            y += 14;
        }
        if (lines.size() - 1 > more) Ui.text(g, "+" + (lines.size() - 1 - more), x + 2, y, Theme.WHITE);
    }

    /** Why a line doesn't get on, or null. */
    static Component trouble(ClientHands.Line l) {
        return switch (l.state) {
            case SHORT -> l.missing.isEmpty() ? Txt.of("hands.cannot", "That can't be made by hand now") : Txt.of("hands.missing", "Missing: %s", Hands.names(l.missing));
            case FULL -> Txt.of("hands.no_room", "No room in your pockets");
            default -> null;
        };
    }

    private HandsHud() {}
}
