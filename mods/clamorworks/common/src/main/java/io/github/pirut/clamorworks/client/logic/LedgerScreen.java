package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.ledger.Ledger;
import io.github.pirut.clamorworks.core.ledger.Span;
import io.github.pirut.clamorworks.logic.LogicNet;
import io.github.pirut.clamorworks.logic.Names;
import io.github.pirut.clamorworks.logic.Num;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Works;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/** The Works Ledger: what was made and used, the power, and the trouble. A list at the left, the picked line's graph at the right. */
public final class LedgerScreen extends Screen {
    private static final int W = 312, H = 206, LIST_X = 8, LIST_Y = 56, LIST_W = 140, ROW = 18, ROWS = 7, GRAPH_X = 156, GRAPH_Y = 56, GRAPH_W = 148, GRAPH_H = 92;
    private static final int GOODS = 0, POWER = 1, TROUBLE = 2;
    private static final int MADE = Theme.COPPER, USED = 0xFF3F6FD0, THIRD = 0xFFE0AE34, GRID = 0xFF45454E;
    private static final int ASK_EVERY = 20;

    /** Kept while the game runs, so the book opens where it was closed. */
    private static int tab = GOODS;
    private static Span span = Span.TEN;
    @Nullable
    private static String picked;

    private record Row(String id, float made, float used, long allMade, long allUsed) {}

    @Nullable
    private final Screen back;
    private int left, top, first, age;
    private List<Row> rows = List.of(), shown = List.of();
    private CompoundTag page = new CompoundTag();
    private EditBox search;
    private List<Component> note = List.of();

    public LedgerScreen(@Nullable Screen back) {
        super(Txt.of("ledger.title", "Works Ledger"));
        this.back = back;
    }

    // ------------------------------------------------------------------ the server's side of it

    private void ask() {
        CompoundTag t = new CompoundTag();
        t.putByte("tab", (byte) tab);
        t.putByte("span", (byte) span.ordinal());
        if (picked != null) {
            ListTag picks = new ListTag();
            picks.add(StringTag.valueOf(picked));
            t.put("picks", picks);
        }
        LogicNet.askPage(t);
    }

    /** From the server. */
    void page(CompoundTag tag) {
        if (tag.getByte("tab") != tab || tag.getByte("span") != span.ordinal()) return;
        page = tag;
        if (tab != GOODS) return;
        ListTag ids = tag.getList("ids", Tag.TAG_STRING);
        int[] made = tag.getIntArray("made"), used = tag.getIntArray("used");
        long[] allMade = tag.getLongArray("allMade"), allUsed = tag.getLongArray("allUsed");
        List<Row> out = new ArrayList<>();
        for (int i = 0; i < ids.size() && i < made.length && i < used.length && i < allMade.length && i < allUsed.length; i++) {
            out.add(new Row(ids.getString(i), Float.intBitsToFloat(made[i]), Float.intBitsToFloat(used[i]), allMade[i], allUsed[i]));
        }
        rows = out;
        if (picked == null && !rows.isEmpty()) {
            picked = rows.get(0).id;
            ask();
        }
        filter();
    }

    private void filter() {
        String find = search == null ? "" : search.getValue().strip().toLowerCase(Locale.ROOT);
        shown = find.isEmpty() ? rows : rows.stream().filter(r -> Names.of(r.id).getString().toLowerCase(Locale.ROOT).contains(find)).toList();
        first = Mth.clamp(first, 0, Math.max(0, shown.size() - ROWS));
    }

    /** A line of the page's graphs; null if it isn't there. */
    private float[] line(String id) {
        int[] bits = page.getCompound("graphs").getIntArray(id);
        if (bits.length == 0) return null;
        float[] out = new float[bits.length];
        for (int i = 0; i < out.length; i++) out[i] = Float.intBitsToFloat(bits[i]);
        return out;
    }

    @Override
    public void tick() {
        if (++age % ASK_EVERY == 0) ask();
    }

    // ------------------------------------------------------------------ widgets

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = Math.max(0, (height - H) / 2);
        Component[] tabs = {Txt.of("ledger.goods", "Goods"), Txt.of("ledger.power", "Power"), Txt.of("ledger.trouble", "Trouble")};
        for (int i = 0; i < 3; i++) {
            int t = i;
            pick(LIST_X + 47 * i, 20, 46, tabs[i], tab == i, () -> tab = t);
        }
        Component[] spans = {Txt.of("span.minute", "1 min"), Txt.of("span.ten", "10 min"), Txt.of("span.hour", "1 h"), Txt.of("span.all", "All")};
        for (Span s : Span.values()) pick(GRAPH_X + 37 * s.ordinal(), 20, 36, spans[s.ordinal()], span == s, () -> span = s);
        addRenderableWidget(Button.builder(Txt.of("ledger.map", "Map"), b -> minecraft.setScreen(new MapScreen(this))).bounds(left + W - 58, top + H - 23, 50, 16).build());
        search = null;
        if (tab == GOODS) {
            search = new EditBox(font, left + LIST_X, top + 38, LIST_W, 15, Txt.of("pick.search", "Search"));
            search.setHint(Txt.of("pick.search_hint", "Search"));
            search.setResponder(s -> filter());
            addRenderableWidget(search);
        } else if (tab == TROUBLE) {
            for (Works.Alert a : Works.Alert.values()) {
                int i = a.ordinal();
                addRenderableWidget(Button.builder(mute(a), b -> {
                    AlertView.mute(a, !AlertView.muted(a));
                    b.setMessage(mute(a));
                }).bounds(left + LIST_X, top + LIST_Y + 11 + 17 * i, LIST_W, 15).build());
            }
        }
        ask();
    }

    private static Component mute(Works.Alert a) {
        return Component.empty().append(AlertView.name(a)).append(": ").append(AlertView.muted(a) ? Txt.of("ledger.muted", "muted") : Txt.of("ledger.told", "told"));
    }

    private void pick(int x, int y, int w, Component label, boolean chosen, Runnable press) {
        Button b = addRenderableWidget(Button.builder(label, p -> {
            press.run();
            page = new CompoundTag();
            clearWidgets();
            init();
        }).bounds(left + x, top + y, w, 15).build());
        b.active = !chosen;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        int mx = mouseX - left, my = mouseY - top;
        note = List.of();
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, W, H);
        Ui.text(g, title, 8, 7, Theme.LABEL);
        switch (tab) {
            case GOODS -> goods(g, mx, my);
            case POWER -> power(g, mx, my);
            default -> trouble(g, mx, my);
        }
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        Ui.note(g, note, mouseX, mouseY);
    }

    private void goods(GuiGraphics g, int mx, int my) {
        Ui.sunken(g, LIST_X, LIST_Y - 1, LIST_W, ROWS * ROW + 2, Theme.SLOT);
        float most = 1e-3f;
        for (Row r : rows) most = Math.max(most, Math.max(r.made, r.used));
        for (int i = 0; i < ROWS && first + i < shown.size(); i++) {
            Row r = shown.get(first + i);
            int y = LIST_Y + i * ROW;
            boolean on = r.id.equals(picked), hot = Ui.in(mx, my, LIST_X + 1, y, LIST_W - 2, ROW);
            if (on) Ui.fill(g, LIST_X + 1, y, LIST_W - 2, ROW, Theme.PLATE_LIGHT);
            else if (hot) Ui.fill(g, LIST_X + 1, y, LIST_W - 2, ROW, Theme.PLATE);
            SignalIcon.draw(g, r.id, LIST_X + 2, y + 1);
            bar(g, LIST_X + 22, y + 2, r.made, most, MADE);
            bar(g, LIST_X + 22, y + 10, r.used, most, USED);
            if (hot) {
                note = List.of(Names.of(r.id), Txt.of("ledger.row_made", "Made: %s a minute, %s in all", fine(r.made), all(r.allMade)),
                        Txt.of("ledger.row_used", "Used: %s a minute, %s in all", fine(r.used), all(r.allUsed)));
            }
        }
        if (shown.isEmpty()) Ui.text(g, rows.isEmpty() ? Txt.of("ledger.empty", "Nothing made yet") : Txt.of("ledger.none", "Nothing like it"), LIST_X + 6, LIST_Y + 6, Theme.WHITE);
        if (shown.size() > ROWS) {
            int all = ROWS * ROW, size = Math.max(8, all * ROWS / shown.size());
            Ui.fill(g, LIST_X + LIST_W + 1, LIST_Y, 2, all, Theme.STONE_DARK);
            Ui.fill(g, LIST_X + LIST_W + 1, LIST_Y + (all - size) * first / Math.max(1, shown.size() - ROWS), 2, size, Theme.STONE_LIGHT);
        }
        if (picked == null) return;
        Ui.clipped(g, Names.of(picked), GRAPH_X, 42, GRAPH_W, Theme.LABEL);
        graph(g, mx, my, new float[][] {line("+" + picked), line("-" + picked)}, new int[] {MADE, USED}, new Component[] {Txt.of("ledger.made", "Made"), Txt.of("ledger.used", "Used")},
                Txt.of("ledger.per_minute", "a minute"));
    }

    private static void bar(GuiGraphics g, int x, int y, float n, float most, int color) {
        int room = LIST_W - 62, w = n <= 0 ? 0 : Math.max(1, Math.round(room * Mth.sqrt(n / most)));
        Ui.fill(g, x, y, room, 6, Theme.STONE_DARK);
        Ui.fill(g, x, y, w, 6, color);
        Ui.fill(g, x, y, w, 1, Theme.shade(color, 0.35f));
        g.pose().pushPose();
        g.pose().translate(x + room + 3, y - 1, 0);
        Ui.text(g, n <= 0 ? "-" : Num.brief(n), 0, 0, Theme.WHITE);
        g.pose().popPose();
    }

    private void power(GuiGraphics g, int mx, int my) {
        float[] made = line(Ledger.POWER_MADE), wanted = line(Ledger.POWER_WANTED), used = line(Ledger.POWER_USED), stored = line(Ledger.POWER_STORED), room = line(Ledger.POWER_ROOM);
        Ui.text(g, Txt.of("ledger.power_line", "Power a tick"), GRAPH_X, 42, Theme.LABEL);
        graph(g, mx, my, new float[][] {made, used, wanted}, new int[] {MADE, USED, THIRD},
                new Component[] {Txt.of("ledger.can_make", "Could make"), Txt.of("ledger.used", "Used"), Txt.of("ledger.wanted", "Wanted")}, Component.empty());
        if (made == null) {
            Ui.text(g, Txt.of("ledger.no_power", "No power pole yet"), LIST_X, 46, Theme.SOFT);
            return;
        }
        int i = made.length - 1;
        float want = now(wanted), got = now(used), have = now(made), bank = now(stored), full = now(room);
        Ui.block(g, Txt.of("ledger.can_make", "Could make"), Component.literal(fine(have)), LIST_X, 44, LIST_W, 1, MADE);
        Ui.block(g, Txt.of("ledger.used", "Used"), Txt.of("screen.of", "%s of %s", fine(got), fine(have)), LIST_X, 76, LIST_W, have <= 0 ? 0 : got / have, USED);
        Ui.block(g, Txt.of("ledger.met", "Wanted and given"), want <= 0 ? Component.literal("-") : Component.literal(Math.round(100 * got / want) + "%"), LIST_X, 108, LIST_W,
                want <= 0 ? 0 : got / want, THIRD);
        Ui.block(g, Txt.of("screen.stored", "Stored"), Txt.of("screen.of", "%s of %s", fine(bank), fine(full)), LIST_X, 140, LIST_W, full <= 0 ? 0 : bank / full, Theme.COPPER_LIGHT);
    }

    /** The latest number of a line. */
    private static float now(@Nullable float[] line) {
        return line == null || Float.isNaN(line[line.length - 1]) ? 0 : line[line.length - 1];
    }

    private void trouble(GuiGraphics g, int mx, int my) {
        Ui.text(g, Txt.of("ledger.alerts", "Notes in the corner"), LIST_X, LIST_Y, Theme.SOFT);
        Ui.text(g, Txt.of("ledger.noise", "Noise made a minute"), GRAPH_X, 42, Theme.LABEL);
        graph(g, mx, my, new float[][] {line(Ledger.NOISE)}, new int[] {MADE}, new Component[] {Txt.of("ledger.noise_short", "Noise")}, Component.empty());
        Ui.text(g, Txt.of("ledger.lost", "Blocks lost: %s", all((long) page.getDouble("sum " + Ledger.LOST))), GRAPH_X, GRAPH_Y + GRAPH_H + 16, Theme.LABEL);
        Ui.text(g, Txt.of("ledger.felled", "Skarn felled: %s", all((long) page.getDouble("sum " + Ledger.FELLED))), GRAPH_X, GRAPH_Y + GRAPH_H + 27, Theme.LABEL);
    }

    /** Lines over time on a dark slate: names and colours under it, the values where the pointer is. */
    private void graph(GuiGraphics g, int mx, int my, float[][] lines, int[] colors, Component[] names, Component unit) {
        Ui.sunken(g, GRAPH_X, GRAPH_Y, GRAPH_W, GRAPH_H, Theme.WELL);
        float most = 0;
        for (float[] l : lines) if (l != null) for (float n : l) if (!Float.isNaN(n)) most = Math.max(most, n);
        float roof = roof(most);
        int x0 = GRAPH_X + 2, y1 = GRAPH_Y + GRAPH_H - 3, w = GRAPH_W - 4, h = GRAPH_H - 14;
        for (int i = 1; i <= 2; i++) {
            int y = y1 - h * i / 2;
            Ui.fill(g, x0, y, w, 1, GRID);
            Ui.text(g, Num.brief(roof * i / 2), x0 + 1, y - 8, 0xFF8F9098);
        }
        boolean hot = Ui.in(mx, my, x0, GRAPH_Y + 1, w, GRAPH_H - 2);
        int at = hot ? Mth.clamp((mx - x0) * 60 / w, 0, 59) : -1;
        g.drawManaged(() -> {
            if (at >= 0) Ui.fill(g, x0 + at * (w - 1) / 59, GRAPH_Y + 2, 1, GRAPH_H - 4, 0xFF5E5F68);
            for (int k = lines.length - 1; k >= 0; k--) {
                float[] l = lines[k];
                if (l == null) continue;
                int py = -1;
                for (int x = 0; x < w; x++) {
                    // Between the two values on either side
                    float t = x * 59f / (w - 1);
                    int i = Math.min(58, (int) t);
                    float a = l[i], b = l[i + 1];
                    if (Float.isNaN(b)) continue;
                    if (Float.isNaN(a)) a = b;
                    int y = y1 - Math.round(h * Math.min(1, (a + (b - a) * (t - i)) / roof));
                    int from = py < 0 ? y : Math.min(y, py), to = py < 0 ? y : Math.max(y, py);
                    Ui.fill(g, x0 + x, from, 1, Math.max(2, to - from + 1), colors[k]);
                    py = y;
                }
            }
        });
        int x = GRAPH_X;
        for (int k = 0; k < lines.length; k++) {
            Ui.fill(g, x, GRAPH_Y + GRAPH_H + 5, 6, 6, colors[k]);
            Ui.text(g, names[k], x + 9, GRAPH_Y + GRAPH_H + 4, Theme.SOFT);
            x += 9 + font.width(names[k]) + 7;
        }
        if (at < 0) return;
        List<Component> out = new ArrayList<>();
        out.add(when(at));
        for (int k = 0; k < lines.length; k++) {
            float n = lines[k] == null ? Float.NaN : lines[k][at];
            out.add(Component.empty().append(names[k]).append(": " + (Float.isNaN(n) ? "-" : fine(n)) + " ").append(unit));
        }
        note = out;
    }

    /** How long ago a place on the graph is. */
    private Component when(int at) {
        long slot = switch (span) {
            case MINUTE -> 1;
            case TEN -> 10;
            case HOUR -> 60;
            case ALL -> {
                long now = page.getLong("now"), len = 1;
                while (now >= len * 60) len *= 2;
                yield len;
            }
        };
        long s = slot * (59 - at);
        return s < 90 ? Txt.of("ledger.ago_s", "%s seconds ago", s) : s < 5400 ? Txt.of("ledger.ago_min", "%s minutes ago", Math.round(s / 60.0))
                : Txt.of("ledger.ago_h", "%s hours ago", String.format(Locale.ROOT, "%.1f", s / 3600.0));
    }

    /** The next round number: 1, 2 or 5 and noughts. */
    private static float roof(float most) {
        if (most <= 1) return 1;
        double ten = Math.pow(10, Math.floor(Math.log10(most)));
        for (int k : new int[] {1, 2, 5, 10}) if (most <= k * ten) return (float) (k * ten);
        return most;
    }

    private static String fine(float n) {
        return n >= 100 || n == Math.rint(n) ? String.format(Locale.ROOT, "%,d", Math.round((double) n)) : String.format(Locale.ROOT, "%.1f", n);
    }

    private static String all(long n) {
        return String.format(Locale.ROOT, "%,d", n);
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (tab == GOODS && Ui.in(x - left, y - top, LIST_X + 1, LIST_Y, LIST_W - 2, ROWS * ROW)) {
            int i = first + ((int) (y - top) - LIST_Y) / ROW;
            if (i < shown.size()) {
                Ui.click();
                picked = shown.get(i).id;
                ask();
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (tab != GOODS || dy == 0) return super.mouseScrolled(x, y, dx, dy);
        first = Mth.clamp(first - (int) Math.signum(dy), 0, Math.max(0, shown.size() - ROWS));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (super.keyPressed(key, scan, modifiers)) return true;
        if (search != null && search.isFocused()) return false;
        if (!minecraft.options.keyInventory.matches(key, scan) && !AlertView.LEDGER.matches(key, scan)) return false;
        onClose();
        return true;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
