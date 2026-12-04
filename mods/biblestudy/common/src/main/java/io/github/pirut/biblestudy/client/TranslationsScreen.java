package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Catalog;
import io.github.pirut.biblestudy.core.Library;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Every public-domain translation, by language, with the game's language first. Click one to download it (about
 * 8 MB, kept as about 1.3 MB) or to read from it; shift-click a downloaded one to delete it.
 */
final class TranslationsScreen extends BibleScreen {
    TranslationsScreen(Screen parent) {
        super(Component.translatable("biblestudy.translations"), parent);
    }

    @Override
    protected void init() {
        page(340);
        back();
        int hint = wrap(Component.translatable("biblestudy.translations.hint").getString(), pw - 16).size() * 10 + 4;
        list.bounds(px + 6, contentTop() + hint, pw - 10, py + ph - 6 - contentTop() - hint);
        Library lib = BibleClient.library();
        Catalog catalog = lib.catalog();
        List<RowList.Row> rows = new ArrayList<>();
        String gameLang = minecraft.getLanguageManager().getSelected();
        for (String language : catalog.languages(gameLang)) {
            rows.add(label(language, Theme.RED));
            for (Catalog.Translation t : catalog.all()) if (t.language().equals(language)) rows.add(new TranslationRow(t));
        }
        double keep = list.scroll();
        list.set(rows);
        list.scrollTo(keep);
    }

    @Override
    protected void renderPage(GuiGraphics g, int mouseX, int mouseY) {
        String s = Component.translatable("biblestudy.translations.hint").getString();
        drawWrapped(g, s, px + 8, contentTop() + 1, pw - 16, Theme.MUTED, 3);
    }

    private final class TranslationRow implements RowList.Row {
        final Catalog.Translation t;

        TranslationRow(Catalog.Translation t) {
            this.t = t;
        }

        public int height() {
            return 22;
        }

        public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
            Library.Status st = BibleClient.library().status(t.id());
            boolean current = t.id().equals(BibleClient.user().translation());
            String state = switch (st.state()) {
                case INSTALLED -> Component.translatable(current ? "biblestudy.translations.reading" : "biblestudy.translations.use").getString();
                case DOWNLOADING -> Math.round(st.progress() * 100) + "%";
                case FAILED -> Component.translatable("biblestudy.translations.retry").getString();
                case NOT_INSTALLED -> Component.translatable("biblestudy.translations.download").getString();
            };
            int stateColor = switch (st.state()) {
                case INSTALLED -> current ? Theme.GREEN : Theme.INK;
                case FAILED -> Theme.RED;
                default -> Theme.MUTED;
            };
            int sw = font.width(state);
            g.drawString(font, font.plainSubstrByWidth(t.abbr(), 40), x + 4, y + 2, current ? Theme.GREEN : Theme.INK, false);
            int nameX = x + 48;
            g.drawString(font, font.plainSubstrByWidth(t.name(), x + w - sw - 10 - nameX), nameX, y + 2, Theme.INK, false);
            String sub = st.state() == Library.State.FAILED && st.error() != null ? st.error() : t.license();
            g.drawString(font, font.plainSubstrByWidth(sub, x + w - sw - 10 - nameX), nameX, y + 12, Theme.MUTED, false);
            g.drawString(font, state, x + w - 4 - sw, y + 7, stateColor, false);
            if (st.state() == Library.State.DOWNLOADING) {
                g.fill(x + w - 4 - 40, y + 17, x + w - 4, y + 19, 0x30000000);
                g.fill(x + w - 4 - 40, y + 17, x + w - 4 - 40 + (int) (40 * st.progress()), y + 19, Theme.GREEN);
            }
        }

        public boolean click(int x, int y, int w, double mx, double my, int button) {
            Library lib = BibleClient.library();
            Library.Status st = lib.status(t.id());
            if (st.state() == Library.State.INSTALLED) {
                if (hasShiftDown()) {
                    try {
                        lib.delete(t.id());
                    } catch (java.io.IOException ignored) {
                    }
                    if (t.id().equals(BibleClient.user().translation())) BibleClient.useTranslation(lib.anyInstalled());
                    return true;
                }
                BibleClient.useTranslation(t.id());
                onClose();
            } else if (st.state() != Library.State.DOWNLOADING) {
                lib.download(t.id());
            }
            return true;
        }
    }

    @Override
    public void tick() {
        // The first download becomes the translation you read.
        if (BibleClient.user().translation() == null) {
            String any = BibleClient.library().anyInstalled();
            if (any != null) BibleClient.useTranslation(any);
        }
    }
}
