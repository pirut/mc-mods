package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Bible;
import io.github.pirut.biblestudy.core.Books;
import io.github.pirut.biblestudy.core.Catalog;
import io.github.pirut.biblestudy.core.Passage;
import io.github.pirut.biblestudy.core.Ref;
import io.github.pirut.biblestudy.core.UserData;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

/**
 * The Bible lying open: a chapter set out over two facing pages, turned a spread at a time with a page that flips
 * over the spine. Click a verse to bookmark, highlight, note or copy it. Opened from a plan, it also walks through
 * that day's readings and marks them done.
 */
final class ReaderScreen extends BibleScreen {
    /** Slowed right down for the screenshot run, so a page can be caught mid-turn. */
    private static final String SLOW = "biblestudy.slowAnimations";
    private long turnNanos = 380_000_000L;
    private final long openNanos = Boolean.getBoolean(SLOW) ? 6_000_000_000L : 900_000_000L;
    private static final int LINE = 10;

    private Ref chapter;
    private int focusVerse;
    private int selected;
    private final Assignment assignment;
    private int part;
    private boolean recorded;
    private boolean placePending;
    private boolean lastSpread;
    private Bible shown;

    /** The open book: its outline, the spine down the middle, and where text goes on each page. */
    private int bx, by, bw, bh, gutter, pageW, textTop, perPage;
    private Layout layout;
    private int spread;

    /** The page turning, if one is: what was showing before it, which way, and since when. */
    private Layout turnFrom;
    private int turnFromSpread;
    private int turnDir;
    private long turnStart;
    private long openStart = net.minecraft.Util.getNanos();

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
        placePending = true;
        lastSpread = false;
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

    // ---- layout ---------------------------------------------------------------------------------------------

    /** One line on a page: a verse's line (its number on the first), the chapter's heading, or a link onwards. */
    private record Line(int kind, int verse, FormattedCharSequence text, String plain) {
        static final int VERSE = 0, TITLE = 1, CHAPTER = 2, BLANK = 3, CONTINUE = 4;
    }

    /** A chapter cut into pages of {@code perPage} lines. */
    private record Layout(Ref chapter, List<Line> lines, int perPage) {
        int pages() {
            return Math.max(1, (lines.size() + perPage - 1) / perPage);
        }

        int spreads() {
            return (pages() + 1) / 2;
        }

        int pageOf(int verse) {
            for (int i = 0; i < lines.size(); i++) if (lines.get(i).verse == verse && lines.get(i).kind == Line.VERSE) return i / perPage;
            return 0;
        }
    }

    private Layout layoutFor(Bible bible, Ref ch) {
        Bible.Chapter c = bible.chapter(ch);
        List<Line> lines = new ArrayList<>();
        int textW = pageW - 30;
        String name = Books.display(ch.book()).toUpperCase(Locale.ROOT);
        lines.add(new Line(Line.TITLE, 0, null, name));
        lines.add(new Line(Line.CHAPTER, 0, null, Component.translatable("biblestudy.reader.chapter", ch.chapter()).getString()));
        lines.add(new Line(Line.BLANK, 0, null, ""));
        for (Bible.Verse v : c.verses()) {
            List<FormattedCharSequence> split = wrap(v.text(), textW - 12);
            for (int i = 0; i < split.size(); i++) lines.add(new Line(Line.VERSE, v.number(), split.get(i), i == 0 ? "first" : ""));
        }
        Ref next = bible.next(ch);
        if (next != null) {
            lines.add(new Line(Line.BLANK, 0, null, ""));
            lines.add(new Line(Line.CONTINUE, 0, null, Component.translatable("biblestudy.reader.continue", next.display()).getString()));
        }
        return new Layout(ch, lines, perPage);
    }

    @Override
    protected void init() {
        // The book takes the whole screen but a strip above for its controls and below for the verse's actions.
        bw = Math.min(width - 16, 520);
        bw -= bw % 2;
        bx = (width - bw) / 2;
        by = 26;
        bh = Math.min(height - by - 36, 330);
        gutter = bx + bw / 2;
        pageW = bw / 2;
        textTop = by + 18;
        perPage = Math.max(4, (by + bh - 16 - textTop) / LINE);
        // The panel the other screens draw isn't used here; px/py still place the back button.
        px = bx;
        py = 0;
        pw = bw;
        ph = height - 8;
        list.bounds(0, 0, 0, 0);

        Bible bible = BibleClient.bible();
        shown = bible;
        back();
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
        layout = layoutFor(bible, chapter);
        if (placePending) {
            placePending = false;
            spread = lastSpread ? layout.spreads() - 1 : focusVerse > 0 ? layout.pageOf(focusVerse) / 2 : 0;
        }
        spread = Mth.clamp(spread, 0, layout.spreads() - 1);

        int top = 4;
        addRenderableWidget(Button.builder(Component.literal("◀"), b -> turn(-1)).bounds(px + 24, top, 18, 16)
                .tooltip(Tooltip.create(Component.translatable("biblestudy.reader.previous_page"))).build()).active = canTurn(bible, -1);
        Catalog.Translation t = BibleClient.translation();
        int tw = 40;
        int titleW = Math.min(160, pw - 24 - 22 - 22 - tw - 8 - 4);
        int titleX = px + (pw - titleW) / 2;
        addRenderableWidget(Button.builder(Component.literal(chapter.display()), b -> minecraft.setScreen(new BooksScreen(this, chapter.book())))
                .bounds(titleX, top, titleW, 16).tooltip(Tooltip.create(Component.translatable("biblestudy.books"))).build());
        addRenderableWidget(Button.builder(Component.literal("▶"), b -> turn(1)).bounds(px + pw - 4 - tw - 22, top, 18, 16)
                .tooltip(Tooltip.create(Component.translatable("biblestudy.reader.next_page"))).build()).active = canTurn(bible, 1);
        addRenderableWidget(Button.builder(Component.literal(t == null ? "?" : t.abbr()), b -> minecraft.setScreen(new TranslationsScreen(this)))
                .bounds(px + pw - 4 - tw, top, tw, 16).tooltip(Tooltip.create(Component.translatable("biblestudy.translations"))).build());

        int barY = height - 24;
        if (selected > 0) actionBar(barY);
        else if (assignment != null) assignmentBar(barY);
    }

    private void actionBar(int y) {
        UserData user = BibleClient.user();
        Ref ref = new Ref(chapter.book(), chapter.chapter(), selected);
        int x = bx;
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
        int rest = bx + bw - x;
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
            }).bounds(bx + this.bw - bw, y, bw, 20).build();
        } else {
            boolean done = assignment.done().getAsBoolean();
            b = Button.builder(Component.translatable(done ? "biblestudy.reader.completed" : "biblestudy.reader.complete"), x -> {
                assignment.complete().run();
                onClose();
            }).bounds(bx + this.bw - bw, y, bw, 20).build();
            b.active = !done;
        }
        addRenderableWidget(b);
        if (part > 0) {
            addRenderableWidget(Button.builder(Component.literal("◀"), x -> {
                part--;
                setPlace(assignment.passages().get(part).start());
                rebuildWidgets();
            }).bounds(bx + this.bw - bw - 22, y, 18, 20).build());
        }
    }


    // ---- turning -------------------------------------------------------------------------------------------

    private boolean canTurn(Bible bible, int dir) {
        if (layout == null) return false;
        if (dir > 0) return spread + 1 < layout.spreads() || bible.next(chapter) != null;
        return spread > 0 || bible.previous(chapter) != null;
    }

    private boolean turning() {
        return turnFrom != null && net.minecraft.Util.getNanos() - turnStart < turnNanos;
    }

    /** Turns a page forwards or back, on into the next or previous chapter at either end. */
    private void turn(int dir) {
        Bible bible = BibleClient.bible();
        if (bible == null || layout == null || !canTurn(bible, dir)) return;
        Layout from = layout;
        int fromSpread = spread;
        if (dir > 0 && spread + 1 < layout.spreads()) {
            spread++;
        } else if (dir < 0 && spread > 0) {
            spread--;
        } else {
            Ref to = dir > 0 ? bible.next(chapter) : bible.previous(chapter);
            setPlace(to);
            lastSpread = dir < 0;
        }
        turnFrom = from;
        turnFromSpread = fromSpread;
        turnDir = dir;
        turnStart = net.minecraft.Util.getNanos();
        turnNanos = Boolean.getBoolean(SLOW) ? 6_000_000_000L : 380_000_000L;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F));
        selected = 0;
        rebuildWidgets();
    }

    @Override
    public void tick() {
        Bible now = BibleClient.bible();
        if (now != shown) rebuildWidgets();
    }

    // ---- drawing -------------------------------------------------------------------------------------------

    @Override
    protected void drawPanel(GuiGraphics g) {
        // Shadow, then the leather cover a little larger than the pages. Until the book is open, only the back
        // cover and the pages on it lie to the right of the spine.
        boolean left = !leftHidden();
        int x0 = left ? bx - 9 : gutter - 3;
        g.fill(x0 + 3, by - 2, bx + bw + 12, by + bh + 12, 0x60000000);
        g.fill(x0, by - 7, bx + bw + 9, by + bh + 8, Theme.LEATHER);
        g.renderOutline(x0, by - 7, bx + bw + 9 - x0, bh + 15, Theme.LEATHER_DARK);
        g.fill(gutter - 3, by - 7, gutter + 3, by + bh + 8, Theme.LEATHER_DARK);
        // The block of pages under each top page, thicker towards the outer edges.
        for (int i = 4; i >= 1; i--) {
            int c = i % 2 == 0 ? Theme.PAGE_EDGE : Theme.PAPER_DARK;
            if (left) g.fill(bx - i, by + i / 2, gutter, by + bh + i, c);
            g.fill(gutter, by + i / 2, bx + bw + i, by + bh + i, c);
        }
    }

    @Override
    protected void drawTitle(GuiGraphics g) {
        // The chapter button is the title.
    }

    @Override
    protected void renderPage(GuiGraphics g, int mouseX, int mouseY) {
        if (shown == null || layout == null) {
            if (!leftHidden()) blankPage(g, false);
            blankPage(g, true);
            String s = Component.translatable(BibleClient.bibleFailed() ? "biblestudy.load_failed" : "biblestudy.loading").getString();
            drawWrapped(g, s, gutter + 14, by + bh / 2 - 10, pageW - 28, Theme.MUTED, 4);
            drawOpening(g);
            return;
        }
        if (turning()) {
            float t = (net.minecraft.Util.getNanos() - turnStart) / (float) turnNanos;
            float e = t * t * (3 - 2 * t);
            if (turnDir > 0) {
                // The old right page lifts and swings over to the left, showing the new left page on its back.
                page(g, layout, spread * 2 + 1, true, -1, -1);
                if (e < 0.5f) {
                    page(g, turnFrom, turnFromSpread * 2, false, -1, -1);
                    sheet(g, turnFrom, turnFromSpread * 2 + 1, true, 1 - 2 * e);
                } else {
                    page(g, turnFrom, turnFromSpread * 2, false, -1, -1);
                    sheet(g, layout, spread * 2, false, 2 * e - 1);
                }
            } else {
                page(g, layout, spread * 2, false, -1, -1);
                if (e < 0.5f) {
                    page(g, turnFrom, turnFromSpread * 2 + 1, true, -1, -1);
                    sheet(g, turnFrom, turnFromSpread * 2, false, 1 - 2 * e);
                } else {
                    page(g, turnFrom, turnFromSpread * 2 + 1, true, -1, -1);
                    sheet(g, layout, spread * 2 + 1, true, 2 * e - 1);
                }
            }
        } else {
            turnFrom = null;
            if (!leftHidden()) page(g, layout, spread * 2, false, mouseX, mouseY);
            page(g, layout, spread * 2 + 1, true, mouseX, mouseY);
        }
        drawOpening(g);
        if (assignment != null && selected == 0) {
            String s = assignment.label() + " · " + currentPassage().display();
            g.drawString(font, font.plainSubstrByWidth(s, bw - 140), bx, height - 18, 0xFFE8DCC0, true);
        }
    }

    /** The cover swinging open over the right-hand page the first moment the book is opened. */
    private void drawOpening(GuiGraphics g) {
        float p = openProgress();
        if (p >= 1) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        if (p < SWING_END) {
            // Held shut for a moment, then the front cover swings over the spine to the left.
            float q = Mth.clamp((p - SWING_START) / (SWING_END - SWING_START), 0, 1);
            q = q * q * (3 - 2 * q);
            cover(g, q * Math.PI);
        } else {
            // The cover has landed; the first page fades up over the inside of it.
            int alpha = (int) (255 * (1 - (p - SWING_END) / (1 - SWING_END)));
            g.fill(bx - 9, by - 7, gutter, by + bh + 8, alpha << 24 | (Theme.LEATHER_INSIDE & 0xFFFFFF));
        }
        g.pose().popPose();
    }

    private static final float SWING_START = 0.12f, SWING_END = 0.85f;

    private float openProgress() {
        return Mth.clamp((net.minecraft.Util.getNanos() - openStart) / (float) openNanos, 0, 1);
    }

    /** While the book is still shut or the cover is in the air, nothing lies to the left of the spine. */
    private boolean leftHidden() {
        return openProgress() < SWING_END;
    }

    /**
     * The front cover hinged at the spine and turned {@code theta} radians from shut (0) to lying open on the left
     * (pi). Drawn a pixel column at a time so the edge further from the spine, lifted nearer the eye, looks taller:
     * a cheap perspective. The outside, with its gilt frame and cross, faces up until it passes upright.
     */
    private void cover(GuiGraphics g, double theta) {
        int w = pageW + 9, h = bh + 15;
        float cy = by - 7 + h / 2f;
        double cos = Math.cos(theta), sin = Math.sin(theta);
        int n = Math.max(1, (int) Math.round(w * Math.abs(cos)));
        boolean outside = cos >= 0;
        int dir = outside ? 1 : -1;
        // Lit flat when lying down, darker as it stands on edge.
        float light = 0.55f + 0.45f * (float) Math.abs(cos);
        int leather = shade(outside ? Theme.LEATHER : Theme.LEATHER_INSIDE, light);
        int rim = shade(Theme.LEATHER_DARK, light);
        int gold = shade(Theme.GILT, light);
        float crossU = (pageW / 2f) / w, armU = 17f / w, barU = 3f / w;
        for (int i = 0; i < n; i++) {
            float u = (i + 0.5f) / n;
            float tall = h * (1 + 0.22f * (float) sin * u);
            int top = Math.round(cy - tall / 2), bottom = Math.round(cy + tall / 2);
            int x = gutter + dir * i - (dir < 0 ? 1 : 0);
            boolean edge = u > 1 - 2f / w || i == 0;
            g.fill(x, top, x + 1, bottom, edge ? rim : leather);
            if (!outside || edge) continue;
            // The gilt frame two pixels in, and the cross a little above the middle.
            if (Math.abs(u - 5f / w) < 0.5f / n + 0.5f / w || Math.abs(u - (1 - 5f / w)) < 0.5f / n + 0.5f / w) {
                band(g, x, top, tall, 5f / h, 1 - 5f / h, gold);
            } else if (u > 5f / w && u < 1 - 5f / w) {
                band(g, x, top, tall, 5f / h, 6f / h, gold);
                band(g, x, top, tall, 1 - 6f / h, 1 - 5f / h, gold);
            }
            if (Math.abs(u - crossU) <= barU) band(g, x, top, tall, 0.28f, 0.64f, gold);
            if (Math.abs(u - crossU) <= armU) band(g, x, top, tall, 0.38f, 0.42f, gold);
        }
        // A soft shadow the lifted cover throws on the page under it.
        if (outside && sin > 0.05) {
            int sw = (int) (w * 0.35 * sin);
            for (int i = 0; i < sw; i++) {
                int a = (int) (0x50 * sin * (1 - i / (float) sw));
                g.fill(gutter + n + i, by, gutter + n + i + 1, by + bh, a << 24);
            }
        }
    }

    private static void band(GuiGraphics g, int x, int top, float tall, float v0, float v1, int color) {
        g.fill(x, Math.round(top + v0 * tall), x + 1, Math.max(Math.round(top + v1 * tall), Math.round(top + v0 * tall) + 1), color);
    }

    private static int shade(int argb, float f) {
        int r = (int) (((argb >> 16) & 0xFF) * f), gr = (int) (((argb >> 8) & 0xFF) * f), b = (int) ((argb & 0xFF) * f);
        return 0xFF000000 | r << 16 | gr << 8 | b;
    }

    /** Pushes a squash towards the spine: a page seen edge-on as it turns. Pop it twice (here and the caller). */
    private void flip(GuiGraphics g, boolean right, float scale) {
        g.pose().pushPose();
        g.pose().translate(gutter, 0, 0);
        g.pose().scale(Math.max(0.001f, scale), 1, 1);
        g.pose().translate(-gutter, 0, 0);
    }

    /** A page partway through turning, drawn above the others and darkened as it stands up. */
    private void sheet(GuiGraphics g, Layout l, int index, boolean right, float scale) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 100);
        flip(g, right, scale);
        page(g, l, index, right, -1, -1);
        int x0 = right ? gutter : bx, x1 = right ? bx + bw : gutter;
        g.fill(x0, by, x1, by + bh, (int) ((1 - scale) * 0x60) << 24);
        g.pose().popPose();
        g.pose().popPose();
    }

    private void blankPage(GuiGraphics g, boolean right) {
        int x0 = right ? gutter : bx, x1 = right ? bx + bw : gutter;
        g.fillGradient(x0, by, x1, by + bh, Theme.PAPER, Theme.PAPER_SHADE);
        // The page curves down into the spine: shade the strip next to it.
        for (int i = 0; i < 14; i++) {
            int a = (int) (0x58 * Math.pow(1 - i / 14.0, 2));
            int x = right ? gutter + i : gutter - 1 - i;
            g.fill(x, by, x + 1, by + bh, a << 24 | 0x3A2414);
        }
        // And a softer shade at the outer edge, where the page bends away.
        for (int i = 0; i < 4; i++) {
            int a = 0x14 * (4 - i);
            int x = right ? bx + bw - 1 - i : bx + i;
            g.fill(x, by, x + 1, by + bh, a << 24 | 0x3A2414);
        }
    }

    /** Draws one page of a chapter: its running head, its lines, and its number at the foot. */
    private void page(GuiGraphics g, Layout l, int index, boolean right, int mouseX, int mouseY) {
        blankPage(g, right);
        if (index >= l.pages()) return;
        int x0 = right ? gutter + 16 : bx + 14;
        int textW = pageW - 30;
        UserData user = BibleClient.user();
        Ref ch = l.chapter();
        boolean live = l == layout;
        int hover = live ? verseAt(mouseX, mouseY) : 0;
        if (index > 0) {
            String head = ch.display();
            g.drawString(font, head, x0 + (textW - font.width(head)) / 2, by + 6, Theme.MUTED, false);
        }
        String foot = Integer.toString(index + 1);
        g.drawString(font, foot, x0 + (textW - font.width(foot)) / 2, by + bh - 12, Theme.MUTED, false);
        Passage p = live ? currentPassage() : null;
        int from = index * l.perPage(), to = Math.min(l.lines().size(), from + l.perPage());
        for (int i = from; i < to; i++) {
            Line line = l.lines().get(i);
            int y = textTop + (i - from) * LINE;
            switch (line.kind()) {
                case Line.TITLE -> {
                    g.pose().pushPose();
                    g.pose().translate(x0 + textW / 2f, y - 4, 0);
                    g.pose().scale(1.5f, 1.5f, 1);
                    g.drawString(font, line.plain(), -font.width(line.plain()) / 2, 0, Theme.RED, false);
                    g.pose().popPose();
                }
                case Line.CHAPTER -> g.drawString(font, line.plain(), x0 + (textW - font.width(line.plain())) / 2, y + 2, Theme.INK, false);
                case Line.CONTINUE -> {
                    boolean over = live && mouseX >= x0 && mouseX < x0 + textW && mouseY >= y && mouseY < y + LINE;
                    String s = line.plain() + " ▶";
                    g.drawString(font, s, x0 + (textW - font.width(s)) / 2, y, over ? Theme.RED : Theme.MUTED, false);
                }
                case Line.VERSE -> {
                    Ref ref = new Ref(ch.book(), ch.chapter(), line.verse());
                    UserData.Color hl = user.highlight(ref);
                    if (hl != null) g.fill(x0 + 11, y - 1, x0 + textW, y + LINE - 1, hl.argb);
                    if (live && line.verse() == focusVerse && selected == 0) g.fill(x0 + 11, y - 1, x0 + textW, y + LINE - 1, Theme.SELECT);
                    if (live && line.verse() == selected) g.fill(x0 + 11, y - 1, x0 + textW, y + LINE - 1, 0x40A0703A);
                    else if (line.verse() == hover) g.fill(x0 + 11, y - 1, x0 + textW, y + LINE - 1, Theme.HOVER);
                    if (p != null && !p.wholeChapter() && p.contains(line.verse())) g.fill(x0 + 10, y - 1, x0 + 11, y + LINE - 1, Theme.RED);
                    if (!line.plain().isEmpty()) {
                        String num = Integer.toString(line.verse());
                        g.pose().pushPose();
                        g.pose().translate(x0 + 9 - font.width(num) * 0.75f, y, 0);
                        g.pose().scale(0.75f, 0.75f, 1);
                        g.drawString(font, num, 0, 0, Theme.RED, false);
                        g.pose().popPose();
                        if (user.bookmarked(ref)) {
                            // A ribbon hanging from the top of the page marks the verse.
                            int rx = right ? bx + bw - 10 : bx + 4;
                            g.fill(rx, y - 1, rx + 5, y + 8, Theme.RED);
                        }
                        if (user.note(ref) != null) g.drawString(font, "✎", x0 + textW + 2, y, Theme.MUTED, false);
                    }
                    g.drawString(font, line.text(), x0 + 12, y, Theme.INK, false);
                }
                default -> {
                }
            }
        }
    }

    /** The verse under the mouse on the open spread, or 0. */
    private int verseAt(double mx, double my) {
        Line l = lineAt(mx, my);
        return l != null && l.kind() == Line.VERSE ? l.verse() : 0;
    }

    private Line lineAt(double mx, double my) {
        if (layout == null || turning() || my < textTop || my >= textTop + perPage * LINE) return null;
        boolean right = mx >= gutter;
        int x0 = right ? gutter + 16 : bx + 14;
        if (mx < x0 || mx >= x0 + pageW - 30) return null;
        int index = spread * 2 + (right ? 1 : 0);
        int i = index * layout.perPage() + (int) ((my - textTop) / LINE);
        if (i >= Math.min(layout.lines().size(), (index + 1) * layout.perPage())) return null;
        return layout.lines().get(i);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        Line l = lineAt(mx, my);
        if (l != null && l.kind() == Line.VERSE) {
            selected = selected == l.verse() ? 0 : l.verse();
            rebuildWidgets();
            return true;
        }
        if (l != null && l.kind() == Line.CONTINUE) {
            turn(1);
            return true;
        }
        // The page corners turn the page, as with a real book.
        if (my >= by && my < by + bh) {
            if (mx >= bx + bw - 22 && mx < bx + bw + 9) {
                turn(1);
                return true;
            }
            if (mx >= bx - 9 && mx < bx + 22) {
                turn(-1);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollY != 0 && !turning()) {
            turn(scrollY < 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_PAGE_UP) {
            turn(-1);
            return true;
        }
        if (key == GLFW.GLFW_KEY_RIGHT || key == GLFW.GLFW_KEY_PAGE_DOWN) {
            turn(1);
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
