package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Bible;
import io.github.pirut.biblestudy.core.Catalog;
import io.github.pirut.biblestudy.core.Plans;
import io.github.pirut.biblestudy.core.Ref;
import io.github.pirut.biblestudy.core.UserData;
import io.github.pirut.biblestudy.core.VerseOfTheDay;
import com.mojang.math.Axis;
import io.github.pirut.biblestudy.BibleStudy;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** The Bible's front page: verse of the day, today's plan reading, streak, and the ways in. */
final class HomeScreen extends BibleScreen {
    private int votdTop, votdBottom;
    private boolean waiting;
    private int buttonsTop;

    HomeScreen() {
        super(Component.translatable("biblestudy.title"), null);
    }

    @Override
    protected void init() {
        page(300);
        UserData user = BibleClient.user();
        Catalog.Translation t = BibleClient.translation();
        addRenderableWidget(Button.builder(Component.literal(t == null ? "+" : t.abbr()), b -> minecraft.setScreen(new TranslationsScreen(this)))
                .bounds(px + pw - 4 - 44, py + 4, 44, 16)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("biblestudy.translations"))).build());
        if (t == null) {
            int bw = Math.min(200, pw - 20);
            addRenderableWidget(Button.builder(Component.translatable("biblestudy.home.choose"), b -> minecraft.setScreen(new TranslationsScreen(this)))
                    .bounds(px + (pw - bw) / 2, py + ph / 2 + 30, bw, 20).build());
            return;
        }
        votdTop = contentTop() + 4;
        votdBottom = votdTop + 70;
        int bw = (pw - 30) / 2;
        int y = py + ph - 4 - 24 * 3;
        buttonsTop = y;
        Ref last = user.lastRead();
        Plans.Plan plan = user.activePlan() == null ? null : Plans.get(user.activePlan());
        if (plan != null) {
            int day = PlanScreen.nextDay(plan);
            if (day >= 0) {
                y -= 24;
                buttonsTop = y;
                addRenderableWidget(Button.builder(Component.translatable("biblestudy.home.today", day + 1, plan.summary(day)),
                        b -> PlanScreen.openDay(this, plan, day)).bounds(px + 10, y, pw - 20, 20).build());
                y += 24;
            }
        }
        addRenderableWidget(Button.builder(last == null ? Component.translatable("biblestudy.home.start")
                        : Component.translatable("biblestudy.home.continue", last.display()),
                b -> minecraft.setScreen(new ReaderScreen(this, last))).bounds(px + 10, y, bw, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("biblestudy.books"), b -> minecraft.setScreen(new BooksScreen(this)))
                .bounds(px + 20 + bw, y, bw, 20).build());
        y += 24;
        addRenderableWidget(Button.builder(Component.translatable("biblestudy.plans"), b -> minecraft.setScreen(new PlansScreen(this)))
                .bounds(px + 10, y, bw, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("biblestudy.studies"), b -> minecraft.setScreen(new StudiesScreen(this)))
                .bounds(px + 20 + bw, y, bw, 20).build());
        y += 24;
        addRenderableWidget(Button.builder(Component.translatable("biblestudy.saved"), b -> minecraft.setScreen(new SavedScreen(this)))
                .bounds(px + 10, y, bw, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("biblestudy.search"), b -> minecraft.setScreen(new SearchScreen(this)))
                .bounds(px + 20 + bw, y, bw, 20).build());
    }

    @Override
    public void tick() {
        // Rebuild once the translation has loaded, so the page fills in.
        if (waiting && BibleClient.bible() != null) {
            waiting = false;
            rebuildWidgets();
        }
    }

    @Override
    protected void renderPage(GuiGraphics g, int mouseX, int mouseY) {
        Catalog.Translation t = BibleClient.translation();
        if (t == null) {
            int y = py + ph / 2 - 30;
            for (String key : new String[] {"biblestudy.home.welcome1", "biblestudy.home.welcome2"}) {
                y += drawCentered(g, Component.translatable(key).getString(), y, Theme.INK) + 4;
            }
            return;
        }
        Bible bible = BibleClient.bible();
        Ref ref = VerseOfTheDay.forDate(BibleClient.today());
        boolean hover = mouseX >= px + 10 && mouseX < px + pw - 10 && mouseY >= votdTop && mouseY < votdBottom;
        g.fill(px + 10, votdTop, px + pw - 10, votdBottom, hover ? 0xFFEADFC4 : Theme.PAPER_DARK);
        g.fill(px + 10, votdTop, px + 12, votdBottom, Theme.RED);
        g.drawString(font, Component.translatable("biblestudy.home.votd").getString(), px + 18, votdTop + 5, Theme.RED, false);
        String text;
        if (bible == null) {
            waiting = true;
            text = Component.translatable(BibleClient.bibleFailed() ? "biblestudy.load_failed" : "biblestudy.loading").getString();
        } else {
            text = bible.text(ref);
            if (text == null) text = "";
        }
        int y = votdTop + 18;
        y += drawWrapped(g, text, px + 18, y, pw - 36, Theme.INK, 4);
        String r = ref.display() + " (" + t.abbr() + ")";
        g.drawString(font, r, px + pw - 16 - font.width(r), votdBottom - 12, Theme.MUTED, false);

        UserData user = BibleClient.user();
        int streak = user.streak(BibleClient.today());
        String s = streak > 0 ? Component.translatable(streak == 1 ? "biblestudy.home.streak1" : "biblestudy.home.streak", streak).getString()
                : Component.translatable("biblestudy.home.nostreak").getString();
        int y2 = votdBottom + 8;
        y2 += drawCentered(g, s, y2, Theme.MUTED) + 8;

        // The plan you follow, and what you've kept.
        Plans.Plan plan = user.activePlan() == null ? null : Plans.get(user.activePlan());
        if (plan != null) {
            int done = user.planDaysDone(plan.id());
            g.drawString(font, plan.name(), px + 14, y2, Theme.INK, false);
            String prog = Component.translatable("biblestudy.plans.progress", done, plan.length()).getString();
            g.drawString(font, prog, px + pw - 14 - font.width(prog), y2, Theme.MUTED, false);
            PlansScreen.progressBar(g, px + 14, y2 + 11, pw - 28, (double) done / plan.length());
            y2 += 22;
        }
        String kept = Component.translatable("biblestudy.home.kept", user.bookmarks().size(), user.highlights().size(), user.notes().size()).getString();
        y2 += drawCentered(g, kept, y2, Theme.MUTED);
        // The Bible itself, turning gently, in whatever room is left above the buttons.
        int room = buttonsTop - 6 - y2;
        if (room >= 28) bible3d(g, px + pw / 2, y2 + room / 2, Math.min(room - 4, 72));
    }

    /** Draws the 3D Bible item {@code size} pixels high, rocking a little from side to side. */
    private void bible3d(GuiGraphics g, int cx, int cy, int size) {
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(BibleStudy.MOD_ID, "bible"));
        if (item == Items.AIR) return;
        float angle = (float) Math.sin((net.minecraft.Util.getMillis() % 6283L) / 1000.0) * 30f;
        g.pose().pushPose();
        g.pose().translate(cx, cy, 100);
        g.pose().scale(size / 16f, size / 16f, size / 16f);
        g.pose().mulPose(Axis.YP.rotationDegrees(angle));
        // renderItem centres the item at (8, 8) and lifts it by 150; undo both so it turns about its own middle.
        g.pose().translate(-8, -8, -150);
        g.renderItem(new ItemStack(item), 0, 0);
        g.pose().popPose();
    }

    private int drawCentered(GuiGraphics g, String text, int y, int color) {
        int h = 0;
        for (var line : wrap(text, pw - 30)) {
            g.drawString(font, line, px + (pw - font.width(line)) / 2, y + h, color, false);
            h += font.lineHeight + 2;
        }
        return h;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (BibleClient.translation() != null && mx >= px + 10 && mx < px + pw - 10 && my >= votdTop && my < votdBottom) {
            minecraft.setScreen(new ReaderScreen(this, VerseOfTheDay.forDate(BibleClient.today())));
            return true;
        }
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(null);
    }
}
