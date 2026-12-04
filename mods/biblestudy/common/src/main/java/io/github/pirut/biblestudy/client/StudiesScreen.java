package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Library;
import io.github.pirut.biblestudy.core.StudyPacks;
import io.github.pirut.biblestudy.core.UserData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The study books: classic public-domain works by real authors, downloaded on request. Click one to download it or
 * to open it; shift-click a downloaded one to delete it.
 */
final class StudiesScreen extends BibleScreen {
    StudiesScreen(Screen parent) {
        super(Component.translatable("biblestudy.studies"), parent);
    }

    @Override
    protected void init() {
        page(340);
        back();
        int hint = wrap(Component.translatable("biblestudy.studies.hint").getString(), pw - 16).size() * 10 + 4;
        list.bounds(px + 6, contentTop() + hint, pw - 10, py + ph - 6 - contentTop() - hint);
        List<RowList.Row> rows = new ArrayList<>();
        for (StudyPacks.Pack p : StudyPacks.ALL) rows.add(new PackRow(p));
        list.set(rows);
    }

    @Override
    protected void renderPage(GuiGraphics g, int mouseX, int mouseY) {
        drawWrapped(g, Component.translatable("biblestudy.studies.hint").getString(), px + 8, contentTop() + 1, pw - 16, Theme.MUTED, 3);
    }

    static void open(Screen parent, StudyPacks.Pack p, net.minecraft.client.Minecraft mc) {
        if (p.kind() == StudyPacks.Kind.DEVOTIONAL) mc.setScreen(new DevotionalScreen(parent, p, BibleClient.today()));
        else mc.setScreen(new TopicsScreen(parent, p));
    }

    private final class PackRow implements RowList.Row {
        final StudyPacks.Pack p;

        PackRow(StudyPacks.Pack p) {
            this.p = p;
        }

        public int height() {
            return 58;
        }

        public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
            Library.Status st = BibleClient.packs().status(p.id());
            String state = switch (st.state()) {
                case INSTALLED -> Component.translatable(p.kind() == StudyPacks.Kind.DEVOTIONAL ? "biblestudy.studies.today" : "biblestudy.studies.open").getString();
                case DOWNLOADING -> Math.round(st.progress() * 100) + "%";
                case FAILED -> Component.translatable("biblestudy.translations.retry").getString();
                case NOT_INSTALLED -> Component.translatable("biblestudy.studies.download", String.format("%.1f", p.size() / 1_000_000.0)).getString();
            };
            int stateColor = switch (st.state()) {
                case INSTALLED -> Theme.GREEN;
                case FAILED -> Theme.RED;
                default -> Theme.MUTED;
            };
            int sw = font.width(state);
            g.drawString(font, font.plainSubstrByWidth(p.name(), w - sw - 16), x + 4, y + 3, Theme.INK, false);
            g.drawString(font, p.author(), x + 4, y + 14, Theme.RED, false);
            String sub = st.state() == Library.State.FAILED && st.error() != null ? st.error() : p.description();
            drawWrapped(g, sub, x + 4, y + 26, w - 8, Theme.MUTED, 2);
            g.drawString(font, state, x + w - 4 - sw, y + 3, stateColor, false);
            if (st.state() == Library.State.DOWNLOADING) PlansScreen.progressBar(g, x + 4, y + 50, w - 8, st.progress());
            else if (st.state() == Library.State.INSTALLED) {
                UserData user = BibleClient.user();
                int done = user.studiedCount(p.id());
                String prog = Component.translatable(p.kind() == StudyPacks.Kind.DEVOTIONAL ? "biblestudy.studies.readings_read"
                        : "biblestudy.studies.topics_studied", done).getString();
                g.drawString(font, prog, x + w - 4 - font.width(prog), y + 14, Theme.MUTED, false);
            }
        }

        public boolean click(int x, int y, int w, double mx, double my, int button) {
            StudyPacks packs = BibleClient.packs();
            Library.Status st = packs.status(p.id());
            if (st.state() == Library.State.INSTALLED) {
                if (hasShiftDown()) {
                    try {
                        packs.delete(p.id());
                    } catch (java.io.IOException ignored) {
                    }
                    return true;
                }
                open(StudiesScreen.this, p, minecraft);
            } else if (st.state() != Library.State.DOWNLOADING) {
                packs.download(p.id());
            }
            return true;
        }
    }
}
