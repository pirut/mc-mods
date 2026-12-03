package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Bible;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

/** Finds verses by words ("love one another") or goes straight to a reference ("John 3:16", "ps 23"). */
final class SearchScreen extends BibleScreen {
    private static final int LIMIT = 300;
    private String query = "";
    private List<Bible.Hit> hits;
    private EditBox box;

    SearchScreen(Screen parent) {
        this(parent, "");
    }

    SearchScreen(Screen parent, String query) {
        super(Component.translatable("biblestudy.search"), parent);
        this.query = query;
    }

    @Override
    protected void init() {
        page(340);
        back();
        int top = contentTop();
        box = new EditBox(font, px + 8, top, pw - 16 - 64, 20, Component.translatable("biblestudy.search"));
        box.setMaxLength(100);
        box.setHint(Component.translatable("biblestudy.search.hint"));
        box.setValue(query);
        box.setResponder(s -> query = s);
        addRenderableWidget(box);
        addRenderableWidget(Button.builder(Component.translatable("biblestudy.search.go"), b -> run()).bounds(px + pw - 8 - 60, top, 60, 20).build());
        setInitialFocus(box);
        list.bounds(px + 6, top + 26, pw - 10, py + ph - 6 - top - 26);
        if (hits == null && !query.isBlank()) run();
        fill();
    }

    private void run() {
        Bible bible = BibleClient.bible();
        if (bible == null || query.isBlank()) return;
        hits = bible.search(query, LIMIT);
        list.scrollTo(0);
        fill();
    }

    private void fill() {
        List<RowList.Row> rows = new ArrayList<>();
        if (hits != null) {
            String count = hits.size() >= LIMIT ? Component.translatable("biblestudy.search.many", LIMIT).getString()
                    : Component.translatable("biblestudy.search.count", hits.size()).getString();
            rows.add(label(count, Theme.MUTED));
            for (Bible.Hit h : hits) rows.add(new RowList.Row() {
                final List<FormattedCharSequence> lines = wrap(h.text(), list.width - 20);

                public int height() {
                    return 14 + Math.min(3, lines.size()) * 10 + 4;
                }

                public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
                    g.drawString(font, h.ref().display(), x + 4, y + 3, Theme.RED, false);
                    for (int i = 0; i < Math.min(3, lines.size()); i++) g.drawString(font, lines.get(i), x + 8, y + 14 + i * 10, Theme.INK, false);
                }

                public boolean click(int x, int y, int w, double mx, double my, int button) {
                    minecraft.setScreen(new ReaderScreen(SearchScreen.this, h.ref()));
                    return true;
                }
            });
        }
        double keep = list.scroll();
        list.set(rows);
        list.scrollTo(keep);
    }

    @Override
    public void tick() {
        if (hits == null && !query.isBlank() && BibleClient.bible() != null) run();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && box.isFocused()) {
            run();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
}
