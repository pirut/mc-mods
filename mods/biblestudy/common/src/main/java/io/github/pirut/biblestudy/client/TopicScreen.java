package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.StudyPacks;
import io.github.pirut.biblestudy.core.Topical;
import io.github.pirut.biblestudy.core.UserData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * One topic: each point the author makes, with the verses that teach it as links into the reader, then the topics
 * it points on to. Tick it off when studied and keep notes on it.
 */
final class TopicScreen extends BibleScreen {
    private final StudyPacks.Pack pack;
    private final Topical.Topic topic;

    TopicScreen(Screen parent, StudyPacks.Pack pack, Topical.Topic topic) {
        super(Component.literal(topic.name()), parent);
        this.pack = pack;
        this.topic = topic;
    }

    @Override
    protected void drawTitle(GuiGraphics g) {
        String t = font.plainSubstrByWidth(topic.name(), pw - 48);
        g.drawString(font, t, px + (pw - font.width(t)) / 2, py + 8, Theme.INK, false);
    }

    @Override
    protected void init() {
        page(360);
        back();
        UserData user = BibleClient.user();
        int by = py + ph - 26;
        int bw = (pw - 24) / 2;
        boolean done = user.studied(pack.id(), topic.id());
        addRenderableWidget(Button.builder(Component.translatable(user.studyNote(pack.id(), topic.id()).isEmpty() ? "biblestudy.studies.note" : "biblestudy.studies.edit_note"),
                b -> minecraft.setScreen(new NoteScreen(this, Component.literal(topic.name()), user.studyNote(pack.id(), topic.id()),
                        text -> user.setStudyNote(pack.id(), topic.id(), text)))).bounds(px + 8, by, bw, 20).build());
        addRenderableWidget(Button.builder(Component.translatable(done ? "biblestudy.topics.studied" : "biblestudy.topics.mark"), b -> {
            user.setStudied(pack.id(), topic.id(), !user.studied(pack.id(), topic.id()));
            rebuildWidgets();
        }).bounds(px + 16 + bw, by, bw, 20).build());

        list.bounds(px + 6, contentTop(), pw - 10, by - 4 - contentTop());
        List<RowList.Row> rows = new ArrayList<>();
        rows.add(label(pack.author(), Theme.MUTED));
        for (Topical.Entry e : topic.entries()) rows.add(new EntryRow(e.text(), links(e.refs())));
        if (!topic.seeAlso().isEmpty()) {
            Topical t = BibleClient.packs().topical(pack.id());
            List<Link> also = new ArrayList<>();
            for (String name : topic.seeAlso()) {
                Topical.Topic other = t == null ? null : t.named(name);
                also.add(new Link(other == null ? name : other.name(), other == null ? null
                        : () -> minecraft.setScreen(new TopicScreen(this, pack, other))));
            }
            rows.add(new EntryRow(Component.translatable("biblestudy.topics.see_also").getString(), also));
        }
        double keep = list.scroll();
        list.set(rows);
        list.scrollTo(keep);
    }

    private List<Link> links(List<Topical.Link> refs) {
        List<Link> out = new ArrayList<>();
        for (Topical.Link l : refs) out.add(new Link(l.label(), () -> minecraft.setScreen(new ReaderScreen(this, l.ref()))));
        return out;
    }

    /** A piece of text that opens something when clicked; null action means plain text. */
    private record Link(String label, Runnable action) {}

    /** A point's words, then its links flowing on as many lines as they need. */
    private final class EntryRow implements RowList.Row {
        final List<FormattedCharSequence> lines;
        final List<Link> links;
        final int[] lx, ly;
        final int linksHeight;

        EntryRow(String text, List<Link> links) {
            this.lines = text.isEmpty() ? List.of() : wrap(text, list.width - 16);
            this.links = links;
            lx = new int[links.size()];
            ly = new int[links.size()];
            int width = list.width - 22, x = 0, y = 0;
            String sep = ", ";
            for (int i = 0; i < links.size(); i++) {
                int w = font.width(links.get(i).label());
                if (x > 0 && x + w > width) {
                    x = 0;
                    y += 11;
                }
                lx[i] = x;
                ly[i] = y;
                x += w + font.width(sep);
            }
            linksHeight = links.isEmpty() ? 0 : y + 11;
        }

        public int height() {
            return 3 + lines.size() * 10 + linksHeight + 5;
        }

        private int linksTop(int y) {
            return y + 3 + lines.size() * 10;
        }

        public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
            // A point with no verses of its own heads the points under it.
            int color = links.isEmpty() ? Theme.RED : Theme.INK;
            for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), x + 4, y + 3 + i * 10, color, false);
            int top = linksTop(y);
            for (int i = 0; i < links.size(); i++) {
                Link l = links.get(i);
                int ax = x + 12 + lx[i], ay = top + ly[i];
                int lw = font.width(l.label());
                boolean over = l.action() != null && mx >= ax && mx < ax + lw && my >= ay - 1 && my < ay + 10;
                int c = l.action() == null ? Theme.MUTED : over ? Theme.RED : Theme.EDGE;
                g.drawString(font, l.label(), ax, ay, c, false);
                if (over) g.fill(ax, ay + 9, ax + lw, ay + 10, c);
                if (i < links.size() - 1) g.drawString(font, ",", ax + lw, ay, Theme.MUTED, false);
            }
        }

        public boolean click(int x, int y, int w, double mx, double my, int button) {
            int top = linksTop(y);
            for (int i = 0; i < links.size(); i++) {
                Link l = links.get(i);
                int ax = x + 12 + lx[i], ay = top + ly[i];
                if (l.action() != null && mx >= ax && mx < ax + font.width(l.label()) && my >= ay - 1 && my < ay + 10) {
                    l.action().run();
                    return true;
                }
            }
            return false;
        }

        public boolean hoverable() {
            return false;
        }
    }
}
