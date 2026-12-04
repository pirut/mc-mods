package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.StudyPacks;
import io.github.pirut.biblestudy.core.Topical;
import io.github.pirut.biblestudy.core.UserData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** A topical Bible's topics, filtered as you type. */
final class TopicsScreen extends BibleScreen {
    private final StudyPacks.Pack pack;
    private String query = "";

    TopicsScreen(Screen parent, StudyPacks.Pack pack) {
        super(Component.literal(pack.name()), parent);
        this.pack = pack;
    }

    @Override
    protected void init() {
        page(340);
        back();
        int top = contentTop();
        EditBox box = new EditBox(font, px + 8, top, pw - 16, 20, Component.translatable("biblestudy.topics.find"));
        box.setMaxLength(60);
        box.setHint(Component.translatable("biblestudy.topics.find"));
        box.setValue(query);
        box.setResponder(s -> {
            query = s;
            list.scrollTo(0);
            fill();
        });
        addRenderableWidget(box);
        setInitialFocus(box);
        list.bounds(px + 6, top + 26, pw - 10, py + ph - 6 - top - 26);
        fill();
    }

    private void fill() {
        Topical t = BibleClient.packs().topical(pack.id());
        List<RowList.Row> rows = new ArrayList<>();
        if (t == null) {
            rows.add(label(Component.translatable("biblestudy.studies.missing").getString(), Theme.MUTED));
        } else {
            List<Topical.Topic> found = t.find(query);
            if (found.isEmpty()) rows.add(label(Component.translatable("biblestudy.topics.none").getString(), Theme.MUTED));
            for (Topical.Topic topic : found) rows.add(new RowList.Row() {
                public int height() {
                    return 22;
                }

                public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
                    UserData user = BibleClient.user();
                    boolean done = user.studied(pack.id(), topic.id());
                    int verses = 0;
                    for (Topical.Entry e : topic.entries()) verses += e.refs().size();
                    String mark = done ? "✔ " : "";
                    g.drawString(font, font.plainSubstrByWidth(mark + topic.name(), w - 8), x + 4, y + 2, done ? Theme.GREEN : Theme.INK, false);
                    String sub = Component.translatable("biblestudy.topics.count", topic.entries().size(), verses).getString();
                    g.drawString(font, sub, x + 4, y + 12, Theme.MUTED, false);
                }

                public boolean click(int x, int y, int w, double mx, double my, int button) {
                    minecraft.setScreen(new TopicScreen(TopicsScreen.this, pack, topic));
                    return true;
                }
            });
        }
        double keep = list.scroll();
        list.set(rows);
        list.scrollTo(keep);
    }
}
