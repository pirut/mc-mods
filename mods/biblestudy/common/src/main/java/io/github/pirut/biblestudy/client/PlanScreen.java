package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Plans;
import io.github.pirut.biblestudy.core.UserData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** One plan's days: tick them off, or open a day to read it. */
final class PlanScreen extends BibleScreen {
    private final Plans.Plan plan;

    PlanScreen(Screen parent, Plans.Plan plan) {
        super(Component.literal(plan.name()), parent);
        this.plan = plan;
    }

    /** The first day not yet done, or -1 when the plan is finished. */
    static int nextDay(Plans.Plan plan) {
        UserData user = BibleClient.user();
        for (int d = 0; d < plan.length(); d++) if (!user.planDayDone(plan.id(), d)) return d;
        return -1;
    }

    static void openDay(Screen parent, Plans.Plan plan, int day) {
        net.minecraft.client.Minecraft.getInstance().setScreen(dayScreen(parent, plan, day));
    }

    static Screen dayScreen(Screen parent, Plans.Plan plan, int day) {
        UserData user = BibleClient.user();
        String label = Component.translatable("biblestudy.plans.day", day + 1).getString();
        Assignment a = new Assignment(plan.name() + " · " + label, plan.days().get(day),
                () -> user.planDayDone(plan.id(), day), () -> user.setPlanDay(plan.id(), day, true));
        return new ReaderScreen(parent, null, a, 0);
    }

    @Override
    protected void init() {
        page(320);
        back();
        UserData user = BibleClient.user();
        boolean active = plan.id().equals(user.activePlan());
        int bw = (pw - 24) / 2;
        int by = py + ph - 26;
        addRenderableWidget(Button.builder(Component.translatable(active ? "biblestudy.plans.stop" : "biblestudy.plans.start"), b -> {
            user.setActivePlan(active ? null : plan.id());
            rebuildWidgets();
        }).bounds(px + 8, by, bw, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("biblestudy.plans.reset"), b -> {
            if (hasShiftDown()) {
                user.resetPlan(plan.id());
                rebuildWidgets();
            }
        }).tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("biblestudy.plans.reset.hint")))
                .bounds(px + 16 + bw, by, bw, 20).build());

        list.bounds(px + 6, contentTop() + 14, pw - 10, by - 4 - contentTop() - 14);
        List<RowList.Row> rows = new ArrayList<>();
        for (int d = 0; d < plan.length(); d++) {
            int day = d;
            rows.add(new RowList.Row() {
                public int height() {
                    return 18;
                }

                public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
                    boolean done = user.planDayDone(plan.id(), day);
                    g.renderOutline(x + 4, y + 4, 10, 10, Theme.EDGE);
                    if (done) g.drawString(font, "✔", x + 5, y + 5, Theme.GREEN, false);
                    String dl = Component.translatable("biblestudy.plans.day", day + 1).getString();
                    g.drawString(font, dl, x + 20, y + 5, done ? Theme.MUTED : Theme.RED, false);
                    g.drawString(font, font.plainSubstrByWidth(plan.summary(day), w - 80), x + 72, y + 5, done ? Theme.MUTED : Theme.INK, false);
                }

                public boolean click(int x, int y, int w, double mx, double my, int button) {
                    if (mx < x + 18) {
                        user.setPlanDay(plan.id(), day, !user.planDayDone(plan.id(), day));
                    } else {
                        if (user.activePlan() == null) user.setActivePlan(plan.id());
                        openDay(PlanScreen.this, plan, day);
                    }
                    return true;
                }
            });
        }
        double keep = list.scroll();
        list.set(rows);
        if (keep == 0) {
            int next = nextDay(plan);
            if (next > 2) list.scrollToRow(next - 2);
        } else {
            list.scrollTo(keep);
        }
    }

    @Override
    protected void renderPage(GuiGraphics g, int mouseX, int mouseY) {
        String s = plan.description();
        g.drawString(font, font.plainSubstrByWidth(s, pw - 16), px + 8, contentTop() + 1, Theme.MUTED, false);
    }
}
