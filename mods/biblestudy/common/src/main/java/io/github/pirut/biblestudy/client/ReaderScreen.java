package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Bible;
import io.github.pirut.biblestudy.core.Catalog;
import io.github.pirut.biblestudy.core.Passage;
import io.github.pirut.biblestudy.core.Ref;
import io.github.pirut.biblestudy.core.UserData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

/**
 * Reads one chapter at a time, a verse per paragraph. Click a verse to bookmark, highlight, note or copy it. Opened
 * from a plan or study, it also walks through that day's readings and marks them done.
 */
final class ReaderScreen extends BibleScreen {
    private Ref chapter;
    private int focusVerse;
    private int selected;
    private final Assignment assignment;
    private int part;
    private boolean recorded;
    private boolean scrollPending;
    private Bible shown;

    ReaderScreen(Screen parent, Ref where) {
        this(parent, where, null, 0);
    }

    ReaderScreen(Screen parent, Ref where, Assignment assignment, int part) {
        super(Component.translatable("biblestudy.title"), parent);
        this.assignment = assignment;
        this.part = part;
        if (assignment != null) where = assignment.passages().get(part).start();
        setPlace(where);
    }

    private void setPlace(Ref where) {
        chapter = where == null ? null : where.withoutVerse();
        focusVerse = where == null ? 0 : where.verse();
        selected = 0;
        recorded = false;
        scrollPending = true;
        list.scrollTo(0);
    }

    void select(int verse) {
        selected = verse;
    }

    Screen parentScreen() {
        return parent;
    }

    private Passage currentPassage() {
        return assignment == null ? null : assignment.passages().get(part);
    }

    @Override
    protected void init() {
        page(340);
        Bible bible = BibleClient.bible();
        shown = bible;
        if (bible == null) return;
        if (chapter == null || bible.chapter(chapter) == null) {
            Ref fallback = chapter != null && bible.book(chapter.book()) != null
                    ? Ref.chapter(chapter.book(), bible.book(chapter.book()).chapters().get(0).number()) : bible.first();
            chapter = fallback;
        }
        if (!recorded) {
            BibleClient.user().read(chapter, BibleClient.today());
            recorded = true;
        }

        int top = py + 4;
        back();
        addRenderableWidget(Button.builder(Component.literal("◀"), b -> step(-1)).bounds(px + 24, top, 18, 16)
                .tooltip(Tooltip.create(Component.translatable("biblestudy.reader.previous"))).build()).active = bible.previous(chapter) != null;
        Catalog.Translation t = BibleClient.translation();
        int tw = 40;
        int titleW = pw - 24 - 22 - 22 - tw - 8 - 4;
        addRenderableWidget(Button.builder(Component.literal(chapter.display()), b -> minecraft.setScreen(new BooksScreen(this, chapter.book())))
                .bounds(px + 46, top, titleW, 16).tooltip(Tooltip.create(Component.translatable("biblestudy.books"))).build());
        addRenderableWidget(Button.builder(Component.literal("▶"), b -> step(1)).bounds(px + 46 + titleW + 4, top, 18, 16)
                .tooltip(Tooltip.create(Component.translatable("biblestudy.reader.next"))).build()).active = bible.next(chapter) != null;
        addRenderableWidget(Button.builder(Component.literal(t == null ? "?" : t.abbr()), b -> minecraft.setScreen(new TranslationsScreen(this)))
                .bounds(px + pw - 4 - tw, top, tw, 16).tooltip(Tooltip.create(Component.translatable("biblestudy.translations"))).build());

        int bottom = py + ph - 4;
        int barY = bottom - 20;
        if (selected > 0) {
            actionBar(barY);
        } else if (assignment != null) {
            assignmentBar(barY);
        } else {
            barY = bottom;
        }
        list.bounds(px + 6, contentTop(), pw - 10, barY - 4 - contentTop());
        layout(bible);
    }

    private void actionBar(int y) {
        UserData user = BibleClient.user();
        Ref ref = new Ref(chapter.book(), chapter.chapter(), selected);
        int x = px + 6;
        addRenderableWidget(Button.builder(Component.literal(user.bookmarked(ref) ? "★" : "☆"), b -> {
            user.toggleBookmark(ref);
            rebuildWidgets();
        }).bounds(x, y, 20, 20).tooltip(Tooltip.create(Component.translatable(user.bookmarked(ref) ? "biblestudy.reader.unbookmark"
                : "biblestudy.reader.bookmark"))).build());
        x += 24;
        for (UserData.Color c : UserData.Color.values()) {
            addRenderableWidget(new Swatch(x, y, c, user.highlight(ref) == c, () -> {
                user.setHighlight(ref, user.highlight(ref) == c ? null : c);
                rebuildWidgets();
            }));
            x += 18;
        }
        x += 4;
        int rest = px + pw - 6 - x;
        int bw = (rest - 8) / 3;
        addRenderableWidget(Button.builder(Component.translatable("biblestudy.reader.note"), b -> minecraft.setScreen(new NoteScreen(this,
                Component.literal(ref.display()), user.note(ref), s -> user.setNote(ref, s)))).bounds(x, y, bw, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("biblestudy.reader.copy"), b -> {
            Bible bible = BibleClient.bible();
            if (bible == null) return;
            Catalog.Translation t = BibleClient.translation();
            minecraft.keyboardHandler.setClipboard("\"" + bible.text(ref) + "\" " + ref.display() + (t == null ? "" : " " + t.abbr()));
            b.setMessage(Component.translatable("biblestudy.reader.copied"));
        }).bounds(x + bw + 4, y, bw, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> {
            selected = 0;
            rebuildWidgets();
        }).bounds(x + 2 * (bw + 4), y, bw, 20).build());
    }

    private void assignmentBar(int y) {
        int n = assignment.passages().size();
        boolean last = part == n - 1;
        int bw = 110;
        Button b;
        if (!last) {
            b = Button.builder(Component.translatable("biblestudy.reader.next_reading", part + 2, n), x -> {
                part++;
                setPlace(assignment.passages().get(part).start());
                rebuildWidgets();
            }).bounds(px + pw - 6 - bw, y, bw, 20).build();
        } else {
            boolean done = assignment.done().getAsBoolean();
            b = Button.builder(Component.translatable(done ? "biblestudy.reader.completed" : "biblestudy.reader.complete"), x -> {
                assignment.complete().run();
                onClose();
            }).bounds(px + pw - 6 - bw, y, bw, 20).build();
            b.active = !done;
        }
        addRenderableWidget(b);
        if (part > 0) {
            addRenderableWidget(Button.builder(Component.literal("◀"), x -> {
                part--;
                setPlace(assignment.passages().get(part).start());
                rebuildWidgets();
            }).bounds(px + pw - 6 - bw - 22, y, 18, 20).build());
        }
    }

    /** One verse's paragraph in the list. */
    private final class VerseRow implements RowList.Row {
        final int number;
        final List<FormattedCharSequence> lines;
        final String num;

        VerseRow(int number, String text, int width) {
            this.number = number;
            this.num = Integer.toString(number);
            this.lines = wrap(text, width - 22);
        }

        public int height() {
            return lines.size() * (font.lineHeight + 1) + 4;
        }

        public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
            UserData user = BibleClient.user();
            Ref ref = new Ref(chapter.book(), chapter.chapter(), number);
            UserData.Color hl = user.highlight(ref);
            if (number == focusVerse) g.fill(x + 16, y, x + w, y + height() - 1, Theme.SELECT);
            if (hl != null) g.fill(x + 18, y, x + w, y + height() - 1, hl.argb);
            Passage p = currentPassage();
            if (p != null && !p.wholeChapter() && p.contains(number)) g.fill(x + 15, y, x + 16, y + height() - 1, Theme.RED);
            if (number == selected) g.renderOutline(x + 16, y - 1, w - 16, height() + 1, Theme.EDGE);
            g.drawString(font, num, x + 14 - font.width(num), y + 2, Theme.RED, false);
            int ly = y + 2;
            for (FormattedCharSequence line : lines) {
                g.drawString(font, line, x + 20, ly, Theme.INK, false);
                ly += font.lineHeight + 1;
            }
            if (user.bookmarked(ref)) g.fill(x + w - 5, y, x + w - 1, y + 7, Theme.RED);
            if (user.note(ref) != null) g.drawString(font, "✎", x + w - 9, y + height() - font.lineHeight - 1, Theme.MUTED, false);
        }

        public boolean click(int x, int y, int w, double mx, double my, int button) {
            selected = selected == number ? 0 : number;
            double keep = list.scroll();
            rebuildWidgets();
            list.scrollTo(keep);
            return true;
        }
    }

    private void layout(Bible bible) {
        double keep = list.scroll();
        Bible.Chapter c = bible.chapter(chapter);
        List<RowList.Row> rows = new ArrayList<>();
        int w = list.width - 6;
        int focusIndex = -1;
        for (Bible.Verse v : c.verses()) {
            if (v.number() == focusVerse) focusIndex = rows.size();
            rows.add(new VerseRow(v.number(), v.text(), w));
        }
        Ref next = bible.next(chapter);
        if (next != null) rows.add(new RowList.Row() {
            public int height() {
                return 24;
            }

            public void render(GuiGraphics g, int x, int y, int ww, int mx, int my, boolean hovered) {
                String s = Component.translatable("biblestudy.reader.continue", next.display()).getString();
                g.drawString(font, s, x + (ww - font.width(s)) / 2, y + 8, Theme.MUTED, false);
            }

            public boolean click(int x, int y, int ww, double mx, double my, int button) {
                step(1);
                return true;
            }
        });
        list.set(rows);
        if (scrollPending) {
            scrollPending = false;
            if (focusIndex > 0) list.scrollToRow(focusIndex);
        } else {
            list.scrollTo(keep);
        }
    }

    private void step(int dir) {
        Bible bible = BibleClient.bible();
        if (bible == null) return;
        Ref to = dir > 0 ? bible.next(chapter) : bible.previous(chapter);
        if (to == null) return;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F));
        setPlace(to);
        rebuildWidgets();
    }

    @Override
    public void tick() {
        Bible now = BibleClient.bible();
        if (now != shown) rebuildWidgets();
    }

    @Override
    protected void drawTitle(GuiGraphics g) {
        // The chapter button is the title.
    }

    @Override
    protected void renderPage(GuiGraphics g, int mouseX, int mouseY) {
        if (shown == null) {
            String s = Component.translatable(BibleClient.bibleFailed() ? "biblestudy.load_failed" : "biblestudy.loading").getString();
            g.drawString(font, s, px + (pw - font.width(s)) / 2, py + ph / 2, Theme.MUTED, false);
            return;
        }
        if (assignment != null && selected == 0) {
            String s = assignment.label() + " · " + currentPassage().display();
            g.drawString(font, font.plainSubstrByWidth(s, pw - 150), px + 8, py + ph - 4 - 14, Theme.MUTED, false);
        }
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_LEFT) {
            step(-1);
            return true;
        }
        if (key == GLFW.GLFW_KEY_RIGHT) {
            step(1);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    /** A colour square for highlighting; outlined when it's the verse's colour. */
    private static final class Swatch extends Button {
        private final UserData.Color color;
        private final boolean on;

        Swatch(int x, int y, UserData.Color color, boolean on, Runnable press) {
            super(x, y, 16, 20, Component.translatable("biblestudy.color." + color.name().toLowerCase(java.util.Locale.ROOT)),
                    b -> press.run(), DEFAULT_NARRATION);
            this.color = color;
            this.on = on;
            setTooltip(Tooltip.create(Component.translatable("biblestudy.reader.highlight", getMessage())));
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int solid = 0xFF000000 | (color.argb & 0xFFFFFF);
            g.fill(getX() + 1, getY() + 3, getX() + width - 1, getY() + height - 3, solid);
            if (on || isHoveredOrFocused()) g.renderOutline(getX(), getY() + 2, width, height - 4, on ? Theme.INK : Theme.MUTED);
        }
    }
}
