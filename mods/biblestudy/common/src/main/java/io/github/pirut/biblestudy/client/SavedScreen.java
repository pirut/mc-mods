package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Bible;
import io.github.pirut.biblestudy.core.Ref;
import io.github.pirut.biblestudy.core.UserData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Bookmarks, highlights and notes, each in a tab. Click one to go to the verse; the x removes it. */
final class SavedScreen extends BibleScreen {
    private enum Tab { BOOKMARKS, HIGHLIGHTS, NOTES }

    private Tab tab = Tab.BOOKMARKS;

    SavedScreen(Screen parent) {
        this(parent, 0);
    }

    SavedScreen(Screen parent, int tab) {
        super(Component.translatable("biblestudy.saved"), parent);
        this.tab = Tab.values()[Math.max(0, Math.min(2, tab))];
    }

    @Override
    protected void init() {
        page(340);
        back();
        int bw = (pw - 24) / 3;
        int x = px + 8;
        for (Tab t : Tab.values()) {
            Button b = addRenderableWidget(Button.builder(Component.translatable("biblestudy.saved." + t.name().toLowerCase(java.util.Locale.ROOT)),
                    btn -> {
                        tab = t;
                        list.scrollTo(0);
                        rebuildWidgets();
                    }).bounds(x, contentTop(), bw, 20).build());
            b.active = t != tab;
            x += bw + 4;
        }
        list.bounds(px + 6, contentTop() + 24, pw - 10, py + ph - 6 - contentTop() - 24);
        UserData user = BibleClient.user();
        Bible bible = BibleClient.bible();
        List<RowList.Row> rows = new ArrayList<>();
        switch (tab) {
            case BOOKMARKS -> {
                for (Ref r : user.bookmarks()) rows.add(new Item(r, text(bible, r), null, 0, () -> user.toggleBookmark(r)));
            }
            case HIGHLIGHTS -> {
                List<Map.Entry<Ref, UserData.Color>> hs = new ArrayList<>(user.highlights().entrySet());
                hs.sort(Map.Entry.comparingByKey());
                for (var e : hs) rows.add(new Item(e.getKey(), text(bible, e.getKey()), null, e.getValue().argb, () -> user.setHighlight(e.getKey(), null)));
            }
            case NOTES -> {
                for (var e : user.notes().entrySet())
                    rows.add(new Item(e.getKey(), text(bible, e.getKey()), e.getValue(), 0, () -> user.setNote(e.getKey(), null)));
            }
        }
        if (rows.isEmpty()) rows.add(label(Component.translatable("biblestudy.saved.empty." + tab.name().toLowerCase(java.util.Locale.ROOT)).getString(), Theme.MUTED));
        double keep = list.scroll();
        list.set(rows);
        list.scrollTo(keep);
    }

    private static String text(Bible bible, Ref r) {
        if (bible == null) return "";
        String t = bible.text(r);
        return t == null ? "" : t;
    }

    private final class Item implements RowList.Row {
        final Ref ref;
        final List<FormattedCharSequence> verse;
        final List<FormattedCharSequence> note;
        final int color;
        final Runnable remove;

        Item(Ref ref, String verse, String note, int color, Runnable remove) {
            this.ref = ref;
            this.verse = cap(wrap(verse, list.width - 30), 2);
            this.note = note == null ? List.of() : cap(wrap(note, list.width - 30), 3);
            this.color = color;
            this.remove = remove;
        }

        private static List<FormattedCharSequence> cap(List<FormattedCharSequence> l, int n) {
            return l.size() > n ? l.subList(0, n) : l;
        }

        public int height() {
            return 16 + verse.size() * 10 + note.size() * 10 + 4;
        }

        public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
            if (color != 0) g.fill(x + 2, y + 2, x + 5, y + height() - 2, 0xFF000000 | (color & 0xFFFFFF));
            g.drawString(font, ref.display(), x + 10, y + 4, Theme.RED, false);
            int ly = y + 15;
            for (FormattedCharSequence l : verse) {
                g.drawString(font, l, x + 10, ly, Theme.INK, false);
                ly += 10;
            }
            for (FormattedCharSequence l : note) {
                g.drawString(font, l, x + 14, ly, Theme.EDGE, false);
                ly += 10;
            }
            boolean overX = mx >= x + w - 14 && mx < x + w - 2 && my >= y + 2 && my < y + 14;
            g.drawString(font, "✖", x + w - 12, y + 4, overX ? Theme.RED : Theme.MUTED, false);
        }

        public boolean click(int x, int y, int w, double mx, double my, int button) {
            if (mx >= x + w - 14 && my < y + 14) {
                remove.run();
                rebuildWidgets();
            } else {
                minecraft.setScreen(new ReaderScreen(SavedScreen.this, ref));
            }
            return true;
        }
    }
}
