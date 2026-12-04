package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Bible;
import io.github.pirut.biblestudy.core.Books;
import io.github.pirut.biblestudy.core.Ref;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Pick a book, then a chapter. */
final class BooksScreen extends BibleScreen {
    private String book;

    BooksScreen(Screen parent) {
        this(parent, null);
    }

    BooksScreen(Screen parent, String book) {
        super(Component.translatable("biblestudy.books"), parent);
        this.book = book;
    }

    @Override
    public Component getTitle() {
        return book == null ? super.getTitle() : Component.literal(Books.display(book));
    }

    @Override
    protected void init() {
        page(320);
        back();
        list.bounds(px + 6, contentTop(), pw - 10, py + ph - 6 - contentTop());
        Bible bible = BibleClient.bible();
        if (bible == null) return;
        List<RowList.Row> rows = new ArrayList<>();
        if (book == null || bible.book(book) == null) {
            book = null;
            List<String> ot = new ArrayList<>(), nt = new ArrayList<>(), other = new ArrayList<>();
            for (Bible.Book b : bible.books()) {
                if (!Books.inCanon(b.key())) other.add(b.key());
                else if (Books.newTestament(b.key())) nt.add(b.key());
                else ot.add(b.key());
            }
            addSection(rows, "biblestudy.books.old", ot);
            addSection(rows, "biblestudy.books.new", nt);
            addSection(rows, "biblestudy.books.other", other);
        } else {
            List<Cell> cells = new ArrayList<>();
            for (Bible.Chapter c : bible.book(book).chapters()) {
                int n = c.number();
                cells.add(new Cell(Integer.toString(n), () -> open(Ref.chapter(book, n))));
            }
            grid(rows, cells, 28);
        }
        list.set(rows);
    }

    private void addSection(List<RowList.Row> rows, String key, List<String> books) {
        if (books.isEmpty()) return;
        rows.add(label(Component.translatable(key).getString(), Theme.RED));
        List<Cell> cells = new ArrayList<>();
        for (String b : books) cells.add(new Cell(Books.display(b), () -> {
            Bible bible = BibleClient.bible();
            if (bible != null && bible.book(b).chapters().size() == 1) {
                open(Ref.chapter(b, bible.book(b).chapters().get(0).number()));
            } else {
                book = b;
                rebuildWidgets();
            }
        }));
        grid(rows, cells, (list.width - 6) / 3);
    }

    private void open(Ref ref) {
        // Back from the reader goes to wherever the books were opened from.
        Screen to = parent instanceof ReaderScreen ? ((ReaderScreen) parent).parentScreen() : parent;
        minecraft.setScreen(new ReaderScreen(to, ref));
    }

    @Override
    public void onClose() {
        if (book != null && !(parent instanceof ReaderScreen)) {
            book = null;
            rebuildWidgets();
            return;
        }
        super.onClose();
    }

    record Cell(String text, Runnable action) {}

    /** Lays cells out in rows of equal-width boxes. */
    private void grid(List<RowList.Row> rows, List<Cell> cells, int cellW) {
        int perRow = Math.max(1, (list.width - 6) / cellW);
        for (int i = 0; i < cells.size(); i += perRow) {
            List<Cell> line = cells.subList(i, Math.min(cells.size(), i + perRow));
            rows.add(new RowList.Row() {
                public int height() {
                    return 20;
                }

                public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
                    int cw = w / perRow;
                    for (int j = 0; j < line.size(); j++) {
                        int cx = x + j * cw;
                        boolean over = hovered && mx >= cx && mx < cx + cw;
                        g.fill(cx + 1, y + 1, cx + cw - 1, y + 19, over ? Theme.PAPER_DARK : 0x10000000);
                        String t = font.plainSubstrByWidth(line.get(j).text(), cw - 6);
                        g.drawString(font, t, cx + (cw - font.width(t)) / 2, y + 6, Theme.INK, false);
                    }
                }

                public boolean click(int x, int y, int w, double mx, double my, int button) {
                    int j = (int) ((mx - x) / (w / perRow));
                    if (j >= 0 && j < line.size()) line.get(j).action().run();
                    return true;
                }

                public boolean hoverable() {
                    return false;
                }
            });
        }
    }
}
