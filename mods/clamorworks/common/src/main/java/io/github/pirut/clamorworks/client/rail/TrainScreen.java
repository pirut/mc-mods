package io.github.pirut.clamorworks.client.rail;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.rail.RailMsg;
import io.github.pirut.clamorworks.rail.TrainMenu;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/** A train's route, stop by stop, with its name, what it is doing, its fuel and how full it is. */
public final class TrainScreen extends AbstractContainerScreen<TrainMenu> {
    private static final int ROWS = 5, ROW_Y = 24, ROW_H = 20, LIST_W = 112, LIST_ROWS = 8, LINE = 12;
    private static final int STEP = 5, BIG_STEP = 30, NAME_X = 44, NAME_W = 64;

    /** What is being edited: the server's route, until something is changed here. */
    private final List<Stop> stops = new ArrayList<>();
    private int edits, firstRow;
    private EditBox name;
    private boolean named;
    private Button go, add;
    private final List<Row> rows = new ArrayList<>();
    /** The stop a station is being picked for, or -1. */
    private int picking = -1, firstName;

    private record Row(Button index, Button when, Button station, Button rule, Button less, Button more, Button up, Button gone) {
        List<Button> all() {
            return List.of(index, when, station, rule, less, more, up, gone);
        }
    }

    public TrainScreen(TrainMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = TrainMenu.WIDTH;
        imageHeight = TrainMenu.HEIGHT;
    }

    @Override
    protected void init() {
        super.init();
        String was = name == null ? title.getString() : name.getValue();
        name = addRenderableWidget(new EditBox(font, leftPos + 8, topPos + 5, 150, 14, Txt.of("train.name", "Name")));
        name.setMaxLength(24);
        name.setValue(was);
        name.setResponder(s -> named = true);
        go = button(Component.empty(), 178, 4, 62, 16, () -> send(t -> t.putBoolean("go", !menu.info.auto)));
        add = button(Txt.of("train.add", "Add a stop"), 8, ROW_Y + ROWS * ROW_H, 84, 16, this::addStop);
        rows.clear();
        for (int r = 0; r < ROWS; r++) {
            int y = ROW_Y + r * ROW_H, row = r;
            rows.add(new Row(
                    button(Component.empty(), 8, y, 16, 18, () -> send(t -> t.putInt("send", firstRow + row))),
                    button(Component.empty(), 26, y, 16, 18, () -> nextWhen(at(row))),
                    button(Component.empty(), NAME_X, y, NAME_W, 18, () -> pick(firstRow + row)),
                    button(Component.empty(), 110, y, 58, 18, () -> nextRule(at(row))),
                    button(Component.literal("-"), 170, y, 11, 18, () -> count(at(row), -1)),
                    button(Component.literal("+"), 208, y, 11, 18, () -> count(at(row), 1)),
                    button(Component.literal("^"), 220, y, 10, 18, () -> up(firstRow + row)),
                    button(Component.literal("x"), 231, y, 10, 18, () -> {
                        stops.remove(firstRow + row);
                        changed();
                    })));
        }
        refresh();
    }

    private Button button(Component label, int x, int y, int w, int h, Runnable press) {
        return addRenderableWidget(Button.builder(label, b -> press.run()).bounds(leftPos + x, topPos + y, w, h).build());
    }

    // ------------------------------------------------------------------ changing the route

    private Stop at(int row) {
        return stops.get(firstRow + row);
    }

    private void addStop() {
        if (stops.size() >= TrainMenu.MOST_STOPS) return;
        // A name that isn't in the route yet, if there is one
        String next = menu.info.stations.stream().filter(n -> stops.stream().noneMatch(s -> s.station.equals(n))).findFirst()
                .orElse(menu.info.stations.isEmpty() ? null : menu.info.stations.get(0));
        if (next == null) return;
        stops.add(new Stop(next, Stop.Leave.QUIET, 5, 0));
        firstRow = Math.max(0, stops.size() - ROWS);
        changed();
        pick(stops.size() - 1);
    }

    private void pick(int stop) {
        picking = picking == stop || menu.info.stations.isEmpty() ? -1 : stop;
        firstName = 0;
    }

    private void nextRule(Stop s) {
        Stop.Leave[] all = Stop.Leave.values();
        s.leave = all[(s.leave.ordinal() + (hasShiftDown() ? all.length - 1 : 1)) % all.length];
        if (timed(s) && s.seconds == 0) s.seconds = s.leave == Stop.Leave.TIME ? 20 : 5;
        changed();
    }

    private void nextWhen(Stop s) {
        Stop.When[] all = Stop.When.values();
        s.when = all[(s.when.ordinal() + (hasShiftDown() ? all.length - 1 : 1)) % all.length];
        changed();
    }

    /** Whether the number of a stop is part of its rule; else it is the longest it waits. */
    private static boolean timed(Stop s) {
        return s.leave == Stop.Leave.TIME || s.leave == Stop.Leave.QUIET;
    }

    private void count(Stop s, int way) {
        int by = way * (hasShiftDown() ? BIG_STEP : hasControlDown() ? 1 : STEP);
        if (timed(s)) s.seconds = Mth.clamp(s.seconds + by, 1, Stop.LONGEST);
        else s.atMost = Mth.clamp(s.atMost + by, 0, Stop.LONGEST);
        changed();
    }

    private void up(int i) {
        if (i <= 0) return;
        stops.add(i - 1, stops.remove(i));
        changed();
    }

    private void changed() {
        send(t -> t.put("stops", TrainMenu.stops(stops)));
        refresh();
    }

    private void send(java.util.function.Consumer<CompoundTag> what) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("menu", menu.containerId);
        tag.putInt("edit", ++edits);
        what.accept(tag);
        RailMsg.edit(tag);
    }

    // ------------------------------------------------------------------ keeping up

    @Override
    protected void containerTick() {
        super.containerTick();
        if (menu.info.known && menu.info.edit >= edits) {
            stops.clear();
            for (Stop s : menu.info.stops) stops.add(s.copy());
            if (!named && !name.isFocused() && !name.getValue().equals(menu.info.name)) {
                name.setValue(menu.info.name);
                named = false;
            }
        }
        refresh();
    }

    private void refresh() {
        firstRow = Mth.clamp(firstRow, 0, Math.max(0, stops.size() - ROWS));
        if (picking >= stops.size()) picking = -1;
        go.setMessage(menu.info.auto ? Txt.of("train.stop", "Stop") : Txt.of("train.go", "Go"));
        go.active = menu.info.auto || !stops.isEmpty();
        add.active = !menu.info.stations.isEmpty() && stops.size() < TrainMenu.MOST_STOPS;
        for (int r = 0; r < ROWS; r++) {
            Row row = rows.get(r);
            boolean there = firstRow + r < stops.size();
            for (Button b : row.all()) b.visible = there;
            if (!there) continue;
            Stop s = at(r);
            boolean now = firstRow + r == menu.info.stop;
            row.index.setMessage(Component.literal(now ? ">" : String.valueOf(firstRow + r + 1)));
            row.index.active = !now || !menu.info.auto;
            row.station.setMessage(Component.literal(font.plainSubstrByWidth(s.station, NAME_W - 6)));
            row.rule.setMessage(rule(s.leave));
            row.up.active = firstRow + r > 0;
            boolean none = !timed(s) && s.atMost == 0;
            row.less.active = !none;
        }
    }

    private static Component rule(Stop.Leave l) {
        return switch (l) {
            case FULL -> Txt.of("stop.full", "until full");
            case EMPTY -> Txt.of("stop.empty", "until empty");
            case TIME -> Txt.of("stop.time", "for");
            case QUIET -> Txt.of("stop.quiet", "until quiet");
            case SIGNAL -> Txt.of("stop.signal", "on signal");
        };
    }

    private static Component when(Stop s) {
        return switch (s.when) {
            case ALWAYS -> Txt.of("stop.always", "Goes here every time");
            case LOW_FUEL -> Txt.of("stop.low_fuel", "Goes here only when its engines are low on fuel");
            case SIGNAL -> Txt.of("stop.if_signal", "Goes here only while a post of this name gets redstone or a signal");
        };
    }

    private static Component explain(Stop s) {
        return switch (s.leave) {
            case FULL -> Txt.of("stop.full.tip", "Leaves when every car is full");
            case EMPTY -> Txt.of("stop.empty.tip", "Leaves when every car is empty. Pipes at the post empty tank cars");
            case TIME -> Txt.of("stop.time.tip", "Leaves after %s seconds", s.seconds);
            case QUIET -> Txt.of("stop.quiet.tip", "Leaves when nothing went in or out for %s seconds", s.seconds);
            case SIGNAL -> Txt.of("stop.signal.tip", "Leaves when its post gets redstone, or the condition on its cable is met");
        };
    }

    // ------------------------------------------------------------------ input

    /** The name takes the letters while it is being written, the inventory key too. */
    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (picking >= 0 && key == InputConstants.KEY_ESCAPE) {
            picking = -1;
            return true;
        }
        if (name.isFocused() && key != InputConstants.KEY_ESCAPE) {
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                rename();
                setFocused(null);
                return true;
            }
            return name.keyPressed(key, scan, modifiers) || name.canConsumeInput() || super.keyPressed(key, scan, modifiers);
        }
        return super.keyPressed(key, scan, modifiers);
    }

    private void rename() {
        if (named && !name.getValue().isBlank()) send(t -> t.putString("name", name.getValue()));
        named = false;
    }

    @Override
    public void removed() {
        rename();
        super.removed();
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (picking >= 0) {
            int i = nameAt(x, y);
            if (i >= 0) {
                stops.get(picking).station = menu.info.stations.get(i);
                Ui.click();
                picking = -1;
                changed();
                return true;
            }
            picking = -1;
            return true;
        }
        boolean was = name.isFocused();
        boolean done = super.mouseClicked(x, y, button);
        if (was && !name.isFocused()) rename();
        return done;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (picking >= 0) {
            firstName = Mth.clamp(firstName - (int) Math.signum(dy), 0, Math.max(0, menu.info.stations.size() - LIST_ROWS));
            return true;
        }
        if (Ui.in(x - leftPos, y - topPos, 8, ROW_Y, 232, ROWS * ROW_H)) {
            firstRow -= (int) Math.signum(dy);
            refresh();
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    // The list of stations hangs under the button that opened it

    private int listTop() {
        return topPos + ROW_Y + (picking - firstRow) * ROW_H + 18;
    }

    private int listRows() {
        return Math.min(LIST_ROWS, menu.info.stations.size());
    }

    private int nameAt(double x, double y) {
        int row = (int) Math.floor((y - listTop() - 2) / LINE);
        if (x < leftPos + NAME_X || x >= leftPos + NAME_X + LIST_W || row < 0 || row >= listRows()) return -1;
        int i = firstName + row;
        return i < menu.info.stations.size() ? i : -1;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        if (picking >= 0) {
            Ui.over(g, () -> list(g, mx, my));
            return;
        }
        renderTooltip(g, mx, my);
        int row = (my - topPos - ROW_Y) / ROW_H;
        if (my >= topPos + ROW_Y && row < ROWS && firstRow + row < stops.size()) {
            Stop s = at(row);
            int x = mx - leftPos;
            if (x >= 8 && x < 24) Ui.note(g, List.of(Txt.of("stop.send", "Send it there now")), mx, my);
            else if (x >= 26 && x < 42) Ui.note(g, List.of(when(s)), mx, my);
            else if (x >= NAME_X && x < NAME_X + NAME_W && font.width(s.station) > NAME_W - 6) Ui.note(g, List.of(Component.literal(s.station)), mx, my);
            else if (x >= 110 && x < 168) Ui.note(g, List.of(explain(s)), mx, my);
            else if (x >= 170 && x < 219 && !timed(s)) Ui.note(g, List.of(s.atMost == 0 ? Txt.of("stop.no_most", "Waits as long as it takes")
                    : Txt.of("stop.most", "Leaves after %s seconds at the latest", s.atMost)), mx, my);
        }
        if (Ui.in(mx - leftPos, my - topPos, 96, ROW_Y + ROWS * ROW_H, 146, 16)) Ui.note(g, List.of(menu.info.status), mx, my);
    }

    private void list(GuiGraphics g, int mx, int my) {
        int x = leftPos + NAME_X, y = listTop(), h = listRows() * LINE + 4;
        Ui.fill(g, x, y, LIST_W, h, Theme.EDGE);
        Ui.fill(g, x + 1, y + 1, LIST_W - 2, h - 2, Theme.STONE);
        int on = nameAt(mx, my);
        for (int r = 0; r < listRows(); r++) {
            int i = firstName + r;
            if (i >= menu.info.stations.size()) break;
            if (i == on) Ui.fill(g, x + 1, y + 2 + r * LINE, LIST_W - 2, LINE, Theme.COPPER);
            Ui.text(g, font.plainSubstrByWidth(menu.info.stations.get(i), LIST_W - 8), x + 4, y + 4 + r * LINE, i == on ? Theme.WHITE : Theme.LABEL);
        }
        if (menu.info.stations.size() > LIST_ROWS) {
            int all = menu.info.stations.size(), bar = Math.max(6, (h - 4) * LIST_ROWS / all);
            Ui.fill(g, x + LIST_W - 4, y + 2 + (h - 4 - bar) * firstName / Math.max(1, all - LIST_ROWS), 2, bar, Theme.STONE_DARK);
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        g.pose().pushPose();
        g.pose().translate(leftPos, topPos, 0);
        Ui.panel(g, imageWidth, imageHeight);
        for (Slot s : menu.slots) Ui.slot(g, s.x, s.y);
        for (int r = 0; r < ROWS; r++) {
            int y = ROW_Y + r * ROW_H;
            if (firstRow + r >= stops.size()) {
                Ui.sunken(g, 8, y, 233, 18, Theme.PLATE);
                continue;
            }
            Stop s = at(r);
            String n = timed(s) ? s.seconds + "s" : s.atMost == 0 ? "-" : "<" + s.atMost + "s";
            Ui.sunken(g, 181, y, 27, 18, Theme.PLATE);
            Ui.text(g, n, 195 - font.width(n) / 2, y + 5, Theme.LABEL);
        }
        g.pose().popPose();
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {
        TrainMenu.Info i = menu.info;
        int y = ROW_Y + ROWS * ROW_H;
        Ui.clipped(g, i.status, 96, y + 4, 146, i.trouble ? Theme.ALERT : Theme.LABEL);
        for (int r = 0; r < ROWS && firstRow + r < stops.size(); r++) {
            int ix = 28, iy = ROW_Y + r * ROW_H + 3;
            switch (at(r).when) {
                case ALWAYS -> {
                    // An arrow: on to here
                    Ui.fill(g, ix + 2, iy + 5, 5, 2, Theme.WHITE);
                    for (int k = 0; k < 4; k++) Ui.fill(g, ix + 6 + k, iy + 2 + k, 1, 8 - 2 * k, Theme.WHITE);
                }
                case LOW_FUEL -> Ui.flame(g, ix, iy - 1, 1);
                case SIGNAL -> {
                    Ui.fill(g, ix + 3, iy + 2, 6, 8, 0xFF5A1208);
                    Ui.fill(g, ix + 2, iy + 3, 8, 6, 0xFF5A1208);
                    Ui.fill(g, ix + 3, iy + 3, 6, 6, 0xFFE8301C);
                    Ui.fill(g, ix + 4, iy + 4, 2, 2, 0xFFFFB0A0);
                }
            }
        }
        if (stops.isEmpty()) {
            Component hint = i.stations.isEmpty() ? Txt.of("train.hint_post", "Put up a Station Post beside the track first") : Txt.of("train.hint_add", "Add the stations it should go to, in order");
            Ui.clipped(g, hint, 14, ROW_Y + 5, 220, Theme.SOFT);
        }
        Ui.text(g, Txt.of("train.fuel", "Fuel"), TrainMenu.FUEL_X, TrainMenu.FUEL_Y - 12, Theme.LABEL);
        Ui.flame(g, 222, TrainMenu.FUEL_Y - 15, i.heat);
        int at = TrainMenu.FUEL_Y + 22;
        Ui.text(g, Txt.of("train.cars", "Cars: %s", i.cars), TrainMenu.FUEL_X, at, Theme.SOFT);
        if (i.cargo >= 0) Ui.text(g, Txt.of("train.cargo", "Cargo: %s%%", Math.round(i.cargo * 100)), TrainMenu.FUEL_X, at += 11, Theme.SOFT);
        if (i.tanks >= 0) Ui.text(g, Txt.of("train.tanks", "Tanks: %s%%", Math.round(i.tanks * 100)), TrainMenu.FUEL_X, at += 11, Theme.SOFT);
        if (i.health < 0.995f) Ui.text(g, Txt.of("train.health", "Hurt: %s%% left", Math.max(1, Math.round(i.health * 100))), TrainMenu.FUEL_X, at += 11, i.health < 0.5f ? Theme.ALERT : Theme.SOFT);
        if (i.engine && !i.near) Ui.text(g, Txt.of("train.far", "Far away"), TrainMenu.FUEL_X, at + 11, Theme.SOFT);
    }
}
