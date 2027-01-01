package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.PlannerScreen;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.ledger.Ledger;
import io.github.pirut.clamorworks.core.ledger.Span;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.logic.LogicNet;
import io.github.pirut.clamorworks.logic.Names;
import io.github.pirut.clamorworks.logic.Num;
import io.github.pirut.clamorworks.logic.Roster;
import io.github.pirut.clamorworks.machine.Status;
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
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

/** The Works Ledger: what was made and used, how the machines do, the power, and the trouble. A list at the left, more about the picked line at the right. */
public final class LedgerScreen extends Screen {
    private static final int W = 312, H = 206, LIST_X = 8, LIST_Y = 53, LIST_W = 140, ROW = 18, ROWS = 7, GRAPH_X = 156, GRAPH_Y = 56, GRAPH_W = 148, GRAPH_H = 92;
    private static final int GOODS = 0, POWER = 1, TROUBLE = 2, MACHINES = 3;
    /** Under the title's row: what there is to choose on a page, and the headings below that. */
    private static final int CHOICE_Y = 22, HEAD_Y = 42;
    /** The picked line, and the one under the pointer: dark enough for white numbers. */
    private static final int ON = Theme.COPPER_DARK, HOT = Theme.DIM, DRAINS = 0xFFFFB08A;
    /** By how much more has to be used than made before it counts. */
    private static final float MORE = 1.05f;
    private static final int MADE = Theme.COPPER, USED = 0xFF3F6FD0, THIRD = 0xFFE0AE34, GRID = 0xFF45454E;
    private static final int ASK_EVERY = 20;

    /** Kept while the game runs, so the book opens where it was closed. */
    private static int tab = GOODS;
    private static Span span = Span.TEN;
    @Nullable
    private static String picked, pickedKind;
    /** Only goods of which more is used than made. */
    private static boolean drains;

    private record Row(String id, float made, float used, long allMade, long allUsed) {
        boolean drains() {
            return used > made * MORE;
        }
    }

    @Nullable
    private final Screen back;
    private int left, top, first, age;
    private List<Row> rows = List.of(), shown = List.of();
    private ListTag kinds = new ListTag();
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
        if (tab == MACHINES) {
            kinds = tag.getList("machines", Tag.TAG_COMPOUND);
            first = Mth.clamp(first, 0, Math.max(0, kinds.size() - ROWS));
            boolean there = false;
            for (int i = 0; i < kinds.size(); i++) there |= kinds.getCompound(i).getString("id").equals(pickedKind);
            if (!there) pickedKind = kinds.isEmpty() ? null : kinds.getCompound(0).getString("id");
        }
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
        shown = find.isEmpty() && !drains ? rows
                : rows.stream().filter(r -> (!drains || r.drains()) && Names.of(r.id).getString().toLowerCase(Locale.ROOT).contains(find)).toList();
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
        Component[] tabs = {Txt.of("ledger.goods", "Goods"), Txt.of("ledger.machines", "Machines"), Txt.of("ledger.power", "Power"), Txt.of("ledger.trouble", "Trouble")};
        int[] order = {GOODS, MACHINES, POWER, TROUBLE};
        for (int i = 0; i < order.length; i++) {
            int t = order[i];
            pick(92 + 53 * i, 5, 52, tabs[i], tab == t, () -> {
                tab = t;
                first = 0;
            });
        }
        Component[] spans = {Txt.of("span.minute", "1 min"), Txt.of("span.ten", "10 min"), Txt.of("span.hour", "1 h"), Txt.of("span.all", "All")};
        if (tab != MACHINES) for (Span s : Span.values()) pick(GRAPH_X + 37 * s.ordinal(), CHOICE_Y, 36, spans[s.ordinal()], span == s, () -> span = s);
        addRenderableWidget(Button.builder(Txt.of("ledger.map", "Map"), b -> {
            if (tab == MACHINES) MapScreen.show("still");
            minecraft.setScreen(new MapScreen(this));
        }).bounds(left + W - 58, top + H - 23, 50, 16).build());
        // How many machines it takes to make more of the picked thing
        addRenderableWidget(Button.builder(Txt.of("ledger.plan", "Planner"), b -> {
            PlannerScreen to = back instanceof PlannerScreen p ? p : new PlannerScreen(this);
            if (tab == GOODS && picked != null) to.pick(picked);
            minecraft.setScreen(to);
        }).bounds(left + W - 112, top + H - 23, 52, 16).build());
        search = null;
        if (tab == GOODS) {
            search = new EditBox(font, left + LIST_X, top + CHOICE_Y, LIST_W, 15, Txt.of("pick.search", "Search"));
            search.setHint(Txt.of("pick.search_hint", "Search"));
            search.setResponder(s -> filter());
            addRenderableWidget(search);
            addRenderableWidget(Button.builder(which(), b -> {
                drains = !drains;
                b.setMessage(which());
                filter();
            }).bounds(left + LIST_X, top + H - 23, LIST_W, 16).build());
        }
        ask();
    }

    private static Component which() {
        return drains ? Txt.of("ledger.only_short", "Only what runs short") : Txt.of("ledger.everything", "Everything");
    }

    /** Rows of the list of alerts. */
    private static final int ALERT_Y = 37, ALERT_ROW = 13;

    private static Works.Alert alertAt(double mx, double my) {
        int i = Ui.in(mx, my, LIST_X, ALERT_Y, LIST_W, Works.Alert.values().length * ALERT_ROW) ? ((int) my - ALERT_Y) / ALERT_ROW : -1;
        return i < 0 ? null : Works.Alert.values()[i];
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
        Ui.text(g, title, 8, 9, Theme.LABEL);
        switch (tab) {
            case MACHINES -> machines(g, mx, my);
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

    /** The page of machines: which kinds stand still the most, and what for. */
    private void machines(GuiGraphics g, int mx, int my) {
        Ui.text(g, Txt.of("ledger.at_work", "How much they work"), LIST_X, HEAD_Y, Theme.SOFT);
        Ui.sunken(g, LIST_X, LIST_Y - 1, LIST_W, ROWS * ROW + 2, Theme.SLOT);
        if (kinds.isEmpty()) Ui.text(g, Txt.of("ledger.no_machines", "No machines near"), LIST_X + 6, LIST_Y + 6, Theme.WHITE);
        for (int i = 0; i < ROWS && first + i < kinds.size(); i++) {
            CompoundTag t = kinds.getCompound(first + i);
            String id = t.getString("id");
            int y = LIST_Y + i * ROW, n = t.getInt("n");
            boolean hot = Ui.in(mx, my, LIST_X + 1, y, LIST_W - 2, ROW);
            if (id.equals(pickedKind)) Ui.fill(g, LIST_X + 1, y, LIST_W - 2, ROW, ON);
            else if (hot) Ui.fill(g, LIST_X + 1, y, LIST_W - 2, ROW, HOT);
            SignalIcon.draw(g, id, LIST_X + 2, y + 1);
            Ui.clipped(g, Component.literal(n + " ").append(Names.of(id)), LIST_X + 22, y + 1, LIST_W - 25, Theme.WHITE);
            float pace = Mth.clamp(t.getFloat("pace"), 0, 1);
            Ui.fill(g, LIST_X + 22, y + 11, 78, 5, Theme.STONE_DARK);
            Ui.fill(g, LIST_X + 22, y + 11, Math.round(78 * pace), 5, pace < 0.5f ? Roster.Kind.TROUBLE.color : pace < 0.8f ? Roster.Kind.WAITS.color : Roster.Kind.WORKS.color);
            Ui.text(g, Math.round(100 * pace) + "%", LIST_X + 103, y + 10, Theme.WHITE);
        }
        scrollbar(g, kinds.size());
        for (int i = 0; i < kinds.size(); i++) {
            CompoundTag t = kinds.getCompound(i);
            if (!t.getString("id").equals(pickedKind)) continue;
            Ui.clipped(g, Names.of(pickedKind), GRAPH_X, HEAD_Y, GRAPH_W, Theme.LABEL);
            int y = LIST_Y;
            reason(g, y, t.getInt("moving"), Roster.Kind.WORKS.color, Txt.of("status.working", "Working"), mx, my);
            int[] why = t.getIntArray("why");
            for (int k = 0; k + 2 < why.length && y < LIST_Y + ROWS * ROW - 24; k += 3) {
                Status s = Status.byOrdinal(why[k]);
                reason(g, y += 12, why[k + 2], Roster.Kind.of(s).color, s.text(why[k + 1]), mx, my);
            }
            return;
        }
    }

    /** "5  Needs Iron Ingot" with the colour the map has for it. */
    private void reason(GuiGraphics g, int y, int n, int color, Component text, int mx, int my) {
        Ui.fill(g, GRAPH_X, y, 7, 7, Theme.EDGE);
        Ui.fill(g, GRAPH_X + 1, y + 1, 5, 5, color);
        String count = String.valueOf(n);
        Ui.text(g, count, GRAPH_X + 28 - font.width(count), y, Theme.LABEL);
        Ui.clipped(g, text, GRAPH_X + 33, y, GRAPH_W - 33, Theme.SOFT);
        if (font.width(text) > GRAPH_W - 33 && Ui.in(mx, my, GRAPH_X, y - 2, GRAPH_W, 12)) note = List.of(text);
    }

    private void scrollbar(GuiGraphics g, int n) {
        if (n <= ROWS) return;
        int all = ROWS * ROW, size = Math.max(8, all * ROWS / n);
        Ui.fill(g, LIST_X + LIST_W + 1, LIST_Y, 2, all, Theme.STONE_DARK);
        Ui.fill(g, LIST_X + LIST_W + 1, LIST_Y + (all - size) * first / Math.max(1, n - ROWS), 2, size, Theme.STONE_LIGHT);
    }

    private void goods(GuiGraphics g, int mx, int my) {
        // What the two bars and numbers of each line are
        Component made = Txt.of("ledger.made", "Made"), used = Txt.of("ledger.used", "Used");
        Ui.fill(g, LIST_X, HEAD_Y + 1, 6, 6, MADE);
        Ui.text(g, made, LIST_X + 9, HEAD_Y, Theme.SOFT);
        int after = LIST_X + 9 + font.width(made) + 7;
        Ui.fill(g, after, HEAD_Y + 1, 6, 6, USED);
        Ui.text(g, used, after + 9, HEAD_Y, Theme.SOFT);
        Ui.right(g, Txt.of("ledger.per_minute", "a minute"), LIST_X + LIST_W, HEAD_Y, Theme.SOFT);
        Ui.sunken(g, LIST_X, LIST_Y - 1, LIST_W, ROWS * ROW + 2, Theme.SLOT);
        float most = 1e-3f;
        for (Row r : rows) most = Math.max(most, Math.max(r.made, r.used));
        for (int i = 0; i < ROWS && first + i < shown.size(); i++) {
            Row r = shown.get(first + i);
            int y = LIST_Y + i * ROW;
            boolean on = r.id.equals(picked), hot = Ui.in(mx, my, LIST_X + 1, y, LIST_W - 2, ROW);
            if (on) Ui.fill(g, LIST_X + 1, y, LIST_W - 2, ROW, ON);
            else if (hot) Ui.fill(g, LIST_X + 1, y, LIST_W - 2, ROW, HOT);
            SignalIcon.draw(g, r.id, LIST_X + 2, y + 1);
            bar(g, LIST_X + 22, y + 2, r.made, most, MADE, Theme.WHITE);
            bar(g, LIST_X + 22, y + 10, r.used, most, USED, r.drains() ? DRAINS : Theme.WHITE);
            if (hot) {
                note = new ArrayList<>(List.of(Names.of(r.id), Txt.of("ledger.row_made", "Made: %s a minute, %s in all", fine(r.made), all(r.allMade)),
                        Txt.of("ledger.row_used", "Used: %s a minute, %s in all", fine(r.used), all(r.allUsed))));
                if (r.drains()) note.add(Txt.of("ledger.drains", "More is used than made: it will run out"));
                else if (r.made > r.used * MORE) note.add(Txt.of("ledger.grows", "More is made than used: it piles up"));
            }
        }
        if (shown.isEmpty()) {
            Ui.clipped(g, rows.isEmpty() ? Txt.of("ledger.empty", "Nothing made yet") : drains ? Txt.of("ledger.none_short", "Nothing runs short") : Txt.of("ledger.none", "Nothing like it"),
                    LIST_X + 6, LIST_Y + 6, LIST_W - 10, Theme.WHITE);
        }
        scrollbar(g, shown.size());
        if (picked == null) return;
        Ui.clipped(g, Names.of(picked), GRAPH_X, 42, GRAPH_W, Theme.LABEL);
        graph(g, mx, my, new float[][] {line("+" + picked), line("-" + picked)}, new int[] {MADE, USED}, new Component[] {made, used},
                Txt.of("ledger.per_minute", "a minute"));
    }

    private static void bar(GuiGraphics g, int x, int y, float n, float most, int color, int ink) {
        int room = LIST_W - 62, w = n <= 0 ? 0 : Math.max(1, Math.round(room * Mth.sqrt(n / most)));
        Ui.fill(g, x, y, room, 6, Theme.STONE_DARK);
        Ui.fill(g, x, y, w, 6, color);
        Ui.fill(g, x, y, w, 1, Theme.shade(color, 0.35f));
        g.pose().pushPose();
        g.pose().translate(x + room + 3, y - 1, 0);
        Ui.text(g, n <= 0 ? "-" : Num.brief(n), 0, 0, ink);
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
        float want = now(wanted), got = now(used), have = now(made), bank = now(stored), full = now(room);
        Ui.block(g, Txt.of("ledger.can_make", "Could make"), Component.literal(fine(have)), LIST_X, 44, LIST_W, 1, MADE);
        Ui.block(g, Txt.of("ledger.used", "Used"), Txt.of("screen.of", "%s of %s", fine(got), fine(have)), LIST_X, 76, LIST_W, have <= 0 ? 0 : got / have, USED);
        Ui.block(g, Txt.of("ledger.met", "Wanted and given"), want <= 0 ? Component.literal("-") : Component.literal(Math.round(100 * got / want) + "%"), LIST_X, 108, LIST_W,
                want <= 0 ? 0 : got / want, THIRD);
        Ui.block(g, Txt.of("screen.stored", "Stored"), Txt.of("screen.of", "%s of %s", fine(bank), fine(full)), LIST_X, 140, LIST_W, full <= 0 ? 0 : bank / full, Theme.COPPER_LIGHT);
        float[] drones = line(Ledger.POWER_DRONES);
        if (drones != null) {
            Ui.block(g, Txt.of("ledger.drones", "Used by drones"), Txt.of("screen.of", "%s of %s", fine(now(drones)), fine(got)), LIST_X, 172, LIST_W, got <= 0 ? 0 : Math.min(1, now(drones) / got), USED);
        }
        // What would be better off on a belt
        if (!page.contains("habit")) return;
        CompoundTag habit = page.getCompound("habit");
        int y = GRAPH_Y + GRAPH_H + 17;
        Ui.clipped(g, DroneLevel.brief(Item.byId(habit.getInt("item")), habit.getBoolean("far")), GRAPH_X, y, GRAPH_W, Theme.ALERT);
        if (Ui.in(mx, my, GRAPH_X, y, GRAPH_W, 10)) note = DroneLevel.note(habit);
    }

    /** The latest number of a line. */
    private static float now(@Nullable float[] line) {
        return line == null || Float.isNaN(line[line.length - 1]) ? 0 : line[line.length - 1];
    }

    private void trouble(GuiGraphics g, int mx, int my) {
        Ui.text(g, Txt.of("ledger.alerts", "Notes in the corner"), LIST_X, 25, Theme.SOFT);
        for (Works.Alert a : Works.Alert.values()) {
            int y = ALERT_Y + ALERT_ROW * a.ordinal();
            boolean told = !AlertView.muted(a);
            Ui.sunken(g, LIST_X, y, 11, 11, told ? Theme.COPPER : Theme.SLOT);
            if (told) {
                // A tick
                for (int[] p : new int[][] {{3, 5}, {4, 6}, {5, 7}, {6, 6}, {7, 5}, {8, 4}}) Ui.fill(g, LIST_X + p[0], y + p[1] - 1, 1, 2, Theme.WHITE);
            }
            Ui.clipped(g, AlertView.name(a), LIST_X + 16, y + 2, LIST_W - 16, told ? Theme.LABEL : Theme.PLATE_DARK);
            if (alertAt(mx, my) == a) note = List.of(AlertView.name(a), told ? Txt.of("ledger.told", "You are told. Click to stop that") : Txt.of("ledger.muted", "You aren't told. Click to change that"));
        }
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
            Ui.text(g, names[k], x + 8, GRAPH_Y + GRAPH_H + 4, Theme.SOFT);
            x += 8 + font.width(names[k]) + 4;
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
        Works.Alert alert = tab == TROUBLE ? alertAt(x - left, y - top) : null;
        if (alert != null) {
            Ui.click();
            AlertView.mute(alert, !AlertView.muted(alert));
            return true;
        }
        if (tab == MACHINES && Ui.in(x - left, y - top, LIST_X + 1, LIST_Y, LIST_W - 2, ROWS * ROW)) {
            int i = first + ((int) (y - top) - LIST_Y) / ROW;
            if (i < kinds.size()) {
                Ui.click();
                pickedKind = kinds.getCompound(i).getString("id");
                return true;
            }
        }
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
        if (tab != GOODS && tab != MACHINES || dy == 0) return super.mouseScrolled(x, y, dx, dy);
        first = Mth.clamp(first - (int) Math.signum(dy), 0, Math.max(0, (tab == GOODS ? shown.size() : kinds.size()) - ROWS));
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
