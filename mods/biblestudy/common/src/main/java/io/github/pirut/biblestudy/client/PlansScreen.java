package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Plans;
import io.github.pirut.biblestudy.core.UserData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The reading plans, with how far along each one is. */
final class PlansScreen extends BibleScreen {
    PlansScreen(Screen parent) {
        super(Component.translatable("biblestudy.plans"), parent);
    }

    @Override
    protected void init() {
        page(320);
        back();
        list.bounds(px + 6, contentTop(), pw - 10, py + ph - 6 - contentTop());
        List<RowList.Row> rows = new ArrayList<>();
        for (Plans.Plan p : Plans.ALL) rows.add(new RowList.Row() {
            public int height() {
                return 36;
            }

            public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
                UserData user = BibleClient.user();
                int done = user.planDaysDone(p.id());
                boolean active = p.id().equals(user.activePlan());
                g.drawString(font, p.name(), x + 4, y + 3, active ? Theme.GREEN : Theme.INK, false);
                g.drawString(font, font.plainSubstrByWidth(p.description(), w - 8), x + 4, y + 14, Theme.MUTED, false);
                String prog = Component.translatable("biblestudy.plans.progress", done, p.length()).getString();
                g.drawString(font, prog, x + w - 4 - font.width(prog), y + 3, Theme.MUTED, false);
                progressBar(g, x + 4, y + 27, w - 8, (double) done / p.length());
            }

            public boolean click(int x, int y, int w, double mx, double my, int button) {
                minecraft.setScreen(new PlanScreen(PlansScreen.this, p));
                return true;
            }
        });
        list.set(rows);
    }

    static void progressBar(GuiGraphics g, int x, int y, int w, double f) {
        g.fill(x, y, x + w, y + 3, 0x25000000);
        g.fill(x, y, x + (int) (w * Math.min(1, f)), y + 3, Theme.GREEN);
    }
}
