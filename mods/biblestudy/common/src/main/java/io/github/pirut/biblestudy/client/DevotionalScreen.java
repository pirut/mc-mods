package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Devotional;
import io.github.pirut.biblestudy.core.Ref;
import io.github.pirut.biblestudy.core.StudyPacks;
import io.github.pirut.biblestudy.core.UserData;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** A day's morning or evening reading from a devotional, opening on today and on the time of day. */
final class DevotionalScreen extends BibleScreen {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMMM d", Locale.ENGLISH);
    private final StudyPacks.Pack pack;
    private LocalDate date;
    private boolean evening;
    private String shown;

    DevotionalScreen(Screen parent, StudyPacks.Pack pack, LocalDate date) {
        this(parent, pack, date, LocalTime.now().getHour() >= 17);
    }

    DevotionalScreen(Screen parent, StudyPacks.Pack pack, LocalDate date, boolean evening) {
        super(Component.literal(pack.name()), parent);
        this.pack = pack;
        this.date = date;
        this.evening = evening;
    }

    private String item() {
        return Devotional.key(date) + (evening ? " evening" : " morning");
    }

    private Devotional.Reading reading() {
        Devotional d = BibleClient.packs().devotional(pack.id());
        if (d == null) return null;
        Devotional.Day day = d.day(date);
        if (day == null) return null;
        return evening ? day.evening() : day.morning();
    }

    @Override
    protected void init() {
        page(360);
        back();
        int top = contentTop();
        addRenderableWidget(Button.builder(Component.literal("<"), b -> move(-1)).bounds(px + 8, top, 20, 20)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("biblestudy.devotional.previous"))).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> move(1)).bounds(px + pw - 28, top, 20, 20)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("biblestudy.devotional.next"))).build());
        int half = (pw - 16 - 56 - 8) / 2;
        Button morning = addRenderableWidget(Button.builder(Component.translatable("biblestudy.devotional.morning"), b -> {
            evening = false;
            rebuildWidgets();
        }).bounds(px + 32, top + 24, half, 20).build());
        Button eve = addRenderableWidget(Button.builder(Component.translatable("biblestudy.devotional.evening"), b -> {
            evening = true;
            rebuildWidgets();
        }).bounds(px + 32 + half + 8, top + 24, half, 20).build());
        morning.active = evening;
        eve.active = !evening;

        int by = py + ph - 26;
        Devotional.Reading r = reading();
        UserData user = BibleClient.user();
        int bw = (pw - 32) / 3;
        Ref ref = r == null ? null : r.ref();
        Button open = addRenderableWidget(Button.builder(Component.translatable("biblestudy.devotional.open"),
                b -> minecraft.setScreen(new ReaderScreen(this, ref))).bounds(px + 8, by, bw, 20).build());
        open.active = ref != null;
        addRenderableWidget(Button.builder(Component.translatable(user.studyNote(pack.id(), item()).isEmpty() ? "biblestudy.studies.note" : "biblestudy.studies.edit_note"),
                b -> minecraft.setScreen(new NoteScreen(this, Component.literal(DATE.format(date)), user.studyNote(pack.id(), item()),
                        text -> user.setStudyNote(pack.id(), item(), text), r == null ? null : r.verse()))).bounds(px + 16 + bw, by, bw, 20).build())
                .active = r != null;
        boolean done = user.studied(pack.id(), item());
        addRenderableWidget(Button.builder(Component.translatable(done ? "biblestudy.reader.completed" : "biblestudy.reader.complete"), b -> {
            user.setStudied(pack.id(), item(), !user.studied(pack.id(), item()));
            rebuildWidgets();
        }).bounds(px + 24 + 2 * bw, by, bw, 20).build()).active = r != null;

        int listTop = top + 50;
        list.bounds(px + 6, listTop, pw - 10, by - 4 - listTop);
        List<RowList.Row> rows = new ArrayList<>();
        if (r == null) {
            rows.add(label(Component.translatable("biblestudy.studies.missing").getString(), Theme.MUTED));
        } else {
            rows.add(text(r.verse(), Theme.INK, 4));
            if (!r.source().isEmpty()) rows.add(text("— " + r.source(), Theme.RED, 8));
            for (String p : r.paragraphs()) rows.add(text(p, Theme.INK, 6));
        }
        double keep = item().equals(shown) ? list.scroll() : 0;
        shown = item();
        list.set(rows);
        list.scrollTo(keep);
    }

    private void move(int days) {
        date = date.plusDays(days);
        rebuildWidgets();
    }

    private RowList.Row text(String s, int color, int gap) {
        return new RowList.Row() {
            final List<FormattedCharSequence> lines = wrap(s, list.width - 14);

            public int height() {
                return lines.size() * 10 + gap;
            }

            public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
                for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), x + 4, y + i * 10, color, false);
            }

            public boolean hoverable() {
                return false;
            }
        };
    }

    @Override
    protected void renderPage(GuiGraphics g, int mouseX, int mouseY) {
        String d = DATE.format(date);
        if (date.equals(BibleClient.today())) d = Component.translatable("biblestudy.devotional.today", d).getString();
        boolean done = BibleClient.user().studied(pack.id(), item());
        int c = done ? Theme.GREEN : Theme.INK;
        String s = done ? d + "  ✔" : d;
        g.drawString(font, s, px + (pw - font.width(s)) / 2, contentTop() + 6, c, false);
    }
}
