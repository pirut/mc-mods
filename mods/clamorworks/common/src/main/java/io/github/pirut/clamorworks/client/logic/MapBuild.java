package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.Turn;
import io.github.pirut.clamorworks.logic.MapPlans;
import io.github.pirut.clamorworks.logic.Num;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.plan.PlanContent;
import io.github.pirut.clamorworks.plan.PlanRef;
import io.github.pirut.clamorworks.plan.Remote;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Building from the map: a small panel in the map's corner with four tools. A plan hangs on the pointer and is set down with a click; for
 * the others a box is dragged and then confirmed. What would come of it is asked of the server while the pointer moves.
 */
final class MapBuild {
    enum Tool { PLAN, TAKE_DOWN, UPGRADE, ERASE }

    private static final int W = 128, INNER = W - 8, LINE = 10;
    private static final int COPY = 0xFF8FC8FF, DOWN = 0xFFD0563A, UP = 0xFF6FB093, ERASE = 0xFFE6E6E6, BAD = 0xFFE0442A;
    private static final int GOOD_TEXT = 0xFF2F6B3A, WARN_TEXT = 0xFF8A5A10;
    /** Ticks between two questions at most, and after which the same one is asked again. */
    private static final int ASK_EVERY = 3, AGAIN = 30;

    // Kept while the game runs, or until another world is entered
    @Nullable
    private static Chosen plan;
    private static Turn turn = Turn.NONE;
    private static int lift;
    private static boolean clear;
    private static Remote.Kind step = Remote.Kind.UP;

    /** That of the map that was opened last. */
    @Nullable
    private static MapBuild now;

    private final MapScreen map;
    private boolean open;
    private Tool tool = Tool.PLAN;
    /** Two corners in blocks, while one is dragged and after. */
    private int ax, az, bx, bz;
    private boolean boxed, dragging;
    /** The button went down on the map, and not on a screen that was there before. */
    private boolean down;

    /** The last question, its number, and the answer to it. */
    private String asked = "", answered = "";
    private int seq, age, askedAt = -AGAIN;
    @Nullable
    private CompoundTag forecast;
    private Component said = Component.empty();
    private int saidFor;

    MapBuild(MapScreen map) {
        this.map = map;
        now = this;
    }

    static void forget() {
        plan = null;
        lift = 0;
    }

    static Component read(CompoundTag t, String key) {
        Component c = t.getString(key).isEmpty() ? null : Component.Serializer.fromJson(t.getString(key), RegistryAccess.EMPTY);
        return c == null ? Component.empty() : c;
    }

    // ------------------------------------------------------------------ switching

    boolean open() {
        return open;
    }

    void toggle() {
        open = !open;
        boxed = dragging = false;
    }

    /** Starts with what the player has in hand, if that is for building. */
    void hand(ItemStack s) {
        PlanRef r = PlanRef.of(s);
        if (r != null) choose(Chosen.of(r));
        else if (s.is(PlanContent.TAKE_DOWN.get())) start(Tool.TAKE_DOWN);
        else if (s.is(PlanContent.UPGRADE.get())) start(Tool.UPGRADE);
    }

    void choose(Chosen c) {
        plan = c;
        clear = c.clear;
        lift = 0;
        start(Tool.PLAN);
    }

    private void start(Tool t) {
        open = true;
        tool = t;
        boxed = dragging = false;
        forecast = null;
        asked = "";
    }

    private boolean box() {
        return open && tool != Tool.PLAN;
    }

    private Remote.Kind kind() {
        return switch (tool) {
            case PLAN -> Remote.Kind.PASTE;
            case TAKE_DOWN -> Remote.Kind.TAKE_DOWN;
            case UPGRADE -> step;
            case ERASE -> Remote.Kind.ERASE;
        };
    }

    private int color() {
        return switch (tool) {
            case PLAN -> COPY;
            case TAKE_DOWN -> DOWN;
            case UPGRADE -> UP;
            case ERASE -> ERASE;
        };
    }

    // ------------------------------------------------------------------ asking

    /** What would be ordered right now; null if there is nothing to order. */
    @Nullable
    private CompoundTag order(double mx, double my) {
        if (!open || MapStore.shown.isEmpty()) return null;
        CompoundTag t = new CompoundTag();
        t.putString("world", MapStore.shown);
        t.putInt("kind", kind().ordinal());
        if (tool == Tool.PLAN) {
            if (plan == null || plan.id() == 0 || plan.shape() == null || !map.onMap(mx, my) || covers(mx, my)) return null;
            t.putLong("plan", plan.id());
            t.putString("name", plan.name);
            t.putInt("x0", Mth.floor(map.blockX(mx)));
            t.putInt("z0", Mth.floor(map.blockZ(my)));
            t.putInt("turn", turn.code());
            t.putBoolean("clear", clear);
            t.putInt("lift", lift);
        } else {
            if (!boxed || dragging) return null;
            t.putInt("x0", Math.min(ax, bx));
            t.putInt("z0", Math.min(az, bz));
            t.putInt("x1", Math.max(ax, bx));
            t.putInt("z1", Math.max(az, bz));
        }
        return t;
    }

    void tick(double mx, double my) {
        age++;
        if (saidFor > 0 && --saidFor == 0) said = Component.empty();
        if (!open) return;
        if (tool == Tool.PLAN && plan != null) plan.tick();
        CompoundTag t = order(mx, my);
        if (t == null || age - askedAt < ASK_EVERY) return;
        String key = t.toString();
        if (key.equals(asked) && age - askedAt < AGAIN) return;
        asked = key;
        askedAt = age;
        t.putInt("seq", ++seq);
        MapPlans.ask("look", t);
    }

    static void look(CompoundTag t) {
        MapBuild b = now;
        if (b == null || t.getInt("seq") != b.seq) return;
        b.forecast = t;
        b.answered = b.asked;
    }

    static void said(Component c) {
        if (now == null) return;
        now.said = c;
        now.saidFor = 120;
        // Something changed out there: ask again
        now.askedAt = now.age - AGAIN;
    }

    private void go(double mx, double my) {
        CompoundTag t = order(mx, my);
        if (t == null) return;
        if (t.toString().equals(answered) && forecast != null) {
            if (forecast.contains("no")) {
                said(read(forecast, "no"));
                return;
            }
            // Exactly where it was shown, even if somebody digs there meanwhile
            if (tool == Tool.PLAN && forecast.contains("y")) {
                t.putInt("y", forecast.getInt("y"));
                t.putInt("lift", 0);
            }
        }
        Ui.click();
        MapPlans.ask("order", t);
        boxed = false;
    }

    // ------------------------------------------------------------------ on the map

    /** Under the panel, clipped to the map. */
    void draw(GuiGraphics g, double mx, double my) {
        if (!open) return;
        if (tool == Tool.PLAN) {
            PlanShape shape = plan == null ? null : plan.shape();
            if (shape == null || !map.onMap(mx, my) || covers(mx, my)) return;
            Footprint f = Footprint.of(shape, turn);
            int x = Mth.floor(map.blockX(mx)) - (f.width() - 1) / 2, z = Mth.floor(map.blockZ(my)) - (f.depth() - 1) / 2;
            f.draw(g, map.screenX(x), map.screenY(z), (float) map.scale());
            frame(g, x, z, x + f.width(), z + f.depth(), forecast != null && forecast.contains("no") ? BAD : COPY);
        } else if (boxed) {
            int x0 = Math.min(ax, bx), z0 = Math.min(az, bz), x1 = Math.max(ax, bx) + 1, z1 = Math.max(az, bz) + 1, c = color();
            int sx = Mth.floor(map.screenX(x0)), sy = Mth.floor(map.screenY(z0));
            Ui.fill(g, sx, sy, Mth.floor(map.screenX(x1)) - sx, Mth.floor(map.screenY(z1)) - sy, c & 0xFFFFFF | 0x38000000);
            frame(g, x0, z0, x1, z1, c);
            Ui.over(g, () -> g.drawString(Ui.font(), (x1 - x0) + " x " + (z1 - z0), sx + 3, sy + 3, Theme.WHITE, true));
        }
    }

    /** Around blocks, just outside of them, so that what is small stays to be seen. */
    private void frame(GuiGraphics g, int x0, int z0, int x1, int z1, int color) {
        int sx = Mth.floor(map.screenX(x0)) - 1, sy = Mth.floor(map.screenY(z0)) - 1, ex = Mth.ceil(map.screenX(x1)) + 1, ey = Mth.ceil(map.screenY(z1)) + 1;
        Ui.outline(g, sx - 1, sy - 1, ex - sx + 2, ey - sy + 2, Theme.EDGE);
        Ui.outline(g, sx, sy, ex - sx, ey - sy, color);
    }

    // ------------------------------------------------------------------ the panel

    private record Hit(int x, int y, int w, int h, Runnable act, List<Component> note) {}

    private List<Hit> hits = new ArrayList<>();
    private int panelH = 60;

    private int left() {
        return map.mapX() + 3;
    }

    private int top() {
        return map.mapY() + 3;
    }

    /** Whether a place on the screen is the panel's. */
    boolean covers(double mx, double my) {
        return open && Ui.in(mx, my, left() - 1, top() - 1, W + 2, panelH + 2);
    }

    private void button(GuiGraphics g, Component text, int x, int y, int w, boolean on, int mx, int my, Runnable act, Component... note) {
        boolean here = Ui.in(mx, my, x, y, w, 14), lit = on || here;
        Ui.raised(g, x, y, w, 14, lit ? Theme.COPPER : Theme.DIM, lit ? Theme.COPPER_LIGHT : Theme.DIM_LIGHT, lit ? Theme.COPPER_DARK : Theme.DIM_DARK);
        String s = Ui.font().plainSubstrByWidth(text.getString(), w - 4);
        Ui.text(g, s, x + (w - Ui.font().width(s)) / 2, y + 3, Theme.WHITE);
        hits.add(new Hit(x, y, w, 14, act, List.of(note)));
    }

    private void icon(GuiGraphics g, ItemStack s, int x, int y, Tool t, Component name, Component what) {
        boolean on = tool == t;
        Ui.raised(g, x, y, 18, 18, on ? Theme.COPPER : Theme.DIM, on ? Theme.COPPER_LIGHT : Theme.DIM_LIGHT, on ? Theme.COPPER_DARK : Theme.DIM_DARK);
        Ui.item(g, s, x + 1, y + 1);
        hits.add(new Hit(x, y, 18, 18, () -> start(t), List.of(name, what)));
    }

    private int line(GuiGraphics g, Component text, int y, int color) {
        for (FormattedCharSequence s : Ui.font().split(text, INNER)) {
            g.drawString(Ui.font(), s, left() + 4, y, color, false);
            y += LINE;
        }
        return y;
    }

    /** Above everything else on the map. Returns what to say about the thing under the pointer. */
    List<Component> panel(GuiGraphics g, int mx, int my) {
        if (!open) return List.of();
        hits = new ArrayList<>();
        int x = left(), y = top();
        // As high as it came out the last time; what is in it changes slowly
        Ui.fill(g, x - 1, y - 1, W + 2, panelH + 2, Theme.EDGE);
        Ui.raised(g, x, y, W, panelH, Theme.STONE, Theme.STONE_LIGHT, Theme.STONE_DARK);
        int in = x + 4, at = y + 4;
        icon(g, new ItemStack(PlanContent.PLAN.get()), in, at, Tool.PLAN, Txt.of("mapplan.plan", "Place a plan"), Txt.of("mapplan.plan_how", "Click on the map to set it down"));
        icon(g, new ItemStack(PlanContent.TAKE_DOWN.get()), in + 20, at, Tool.TAKE_DOWN, Txt.of("mapplan.down", "Take down"), Txt.of("mapplan.box_how", "Drag a box on the map"));
        icon(g, new ItemStack(PlanContent.UPGRADE.get()), in + 40, at, Tool.UPGRADE, Txt.of("mapplan.up", "Upgrade"), Txt.of("mapplan.box_how", "Drag a box on the map"));
        icon(g, ModItems.stack("minecraft:sponge", 1), in + 60, at, Tool.ERASE, Txt.of("mapplan.erase", "Forget plans and marks"), Txt.of("mapplan.box_how", "Drag a box on the map"));
        button(g, Txt.of("mapplan.undo", "Undo"), in + 84, at + 2, 36, false, mx, my, () -> MapPlans.ask("undo", new CompoundTag()), Txt.of("mapplan.undo_what", "Takes back what you planned last"));
        at += 23;
        at = tool == Tool.PLAN ? planPart(g, in, at, mx, my) : boxPart(g, in, at, mx, my);
        if (!said.getString().isEmpty()) at = line(g, said, at + 2, Theme.LABEL);
        panelH = at - y + 3;
        for (Hit h : hits) if (Ui.in(mx, my, h.x, h.y, h.w, h.h)) return h.note;
        return List.of();
    }

    private int planPart(GuiGraphics g, int x, int y, int mx, int my) {
        boolean here = Ui.in(mx, my, x, y, INNER, 20);
        Ui.raised(g, x, y, INNER, 20, here ? Theme.STONE_LIGHT : Theme.PLATE, Theme.PLATE_LIGHT, Theme.PLATE_DARK);
        Ui.item(g, plan == null || plan.icon.isEmpty() ? new ItemStack(PlanContent.PLAN.get()) : ModItems.stack(plan.icon, 1), x + 2, y + 2);
        Ui.clipped(g, plan == null ? Txt.of("mapplan.choose", "Choose a plan") : plan.title(), x + 22, y + 6, INNER - 25, Theme.LABEL);
        hits.add(new Hit(x, y, INNER, 20, () -> Minecraft.getInstance().setScreen(new LibraryScreen(map)),
                List.of(Txt.of("mapplan.choose", "Choose a plan"), Txt.of("mapplan.choose_from", "From your library, the plans you carry and your plan books"))));
        y += 23;
        if (plan == null) return y;
        int half = (INNER - 2) / 2;
        button(g, Txt.of("plan.turn", "Turn"), x, y, half, false, mx, my, () -> turn = turn.clockwise());
        button(g, Txt.of("plan.flip", "Mirror"), x + half + 2, y, half, false, mx, my, () -> turn = turn.flipped(true));
        y += 16;
        Ui.text(g, Txt.of("mapplan.height", "Height"), x + 1, y + 3, Theme.LABEL);
        Component how = Txt.of("mapplan.height_how", "From the ground. Also with Shift and the wheel");
        button(g, Component.literal("-"), x + 62, y, 14, false, mx, my, () -> lift(-1), how);
        String s = lift > 0 ? "+" + lift : String.valueOf(lift);
        Ui.text(g, s, x + 91 - Ui.font().width(s) / 2, y + 3, Theme.LABEL);
        button(g, Component.literal("+"), x + INNER - 14, y, 14, false, mx, my, () -> lift(1), how);
        y += 16;
        button(g, clear ? Txt.of("plan.way_clear", "In the way: take down") : Txt.of("plan.way_skip", "In the way: leave it"), x, y, INNER, false, mx, my, () -> clear = !clear);
        y += 18;
        Component trouble = plan.trouble();
        if (trouble != null) return line(g, trouble, y, Theme.ALERT);
        if (plan.id() == 0 || plan.shape() == null) return line(g, Txt.of("plan.loading", "Reading ..."), y, Theme.SOFT);
        return forecast(g, x, y, mx, my);
    }

    private int boxPart(GuiGraphics g, int x, int y, int mx, int my) {
        if (tool == Tool.UPGRADE) {
            button(g, switch (step) {
                case TOP -> Txt.of("mapplan.to_top", "To the best tier");
                case LOWER -> Txt.of("mapplan.to_lower", "One tier lower");
                default -> Txt.of("mapplan.to_next", "To the next tier");
            }, x, y, INNER, false, mx, my, () -> {
                step = step == Remote.Kind.UP ? Remote.Kind.TOP : step == Remote.Kind.TOP ? Remote.Kind.LOWER : Remote.Kind.UP;
                forecast = null;
            });
            y += 18;
        }
        if (!boxed) {
            return line(g, switch (tool) {
                case TAKE_DOWN -> Txt.of("mapplan.drag_down", "Drag a box over what is to go");
                case UPGRADE -> Txt.of("mapplan.drag_up", "Drag a box over what is to be changed");
                default -> Txt.of("mapplan.drag_erase", "Drag a box. What is planned or marked in it is forgotten");
            }, y, Theme.SOFT);
        }
        y = forecast(g, x, y, mx, my);
        if (forecast != null && !forecast.contains("no")) {
            button(g, switch (tool) {
                case TAKE_DOWN -> Txt.of("mapplan.do_down", "Take it down");
                case UPGRADE -> Txt.of("mapplan.do_up", "Change it");
                default -> Txt.of("mapplan.do_erase", "Forget it");
            }, x, y + 1, INNER, true, mx, my, () -> go(0, 0));
            y += 17;
        }
        return y;
    }

    /** What the server said would come of it. */
    private int forecast(GuiGraphics g, int x, int y, int mx, int my) {
        CompoundTag f = forecast;
        if (f == null) {
            return line(g, tool == Tool.PLAN ? Txt.of("mapplan.point", "Point at a place on the map") : Txt.of("mapplan.asking", "Looking ..."), y, Theme.SOFT);
        }
        if (f.contains("no")) return line(g, read(f, "no"), y, Theme.ALERT);
        int blocks = f.getInt("blocks"), reached = f.getInt("reached");
        if (tool == Tool.PLAN && f.contains("y")) y = line(g, Txt.of("mapplan.at", "%s blocks, from height %s", blocks, f.getInt("y")), y, Theme.LABEL);
        else if (blocks >= 0) y = line(g, Txt.of("mapplan.count", "%s blocks", blocks), y, Theme.LABEL);
        if (f.getInt("there") > 0) y = line(g, Txt.of("mapplan.there", "%s are there already", f.getInt("there")), y, Theme.SOFT);
        if (f.getInt("blocked") > 0) y = line(g, Txt.of("mapplan.blocked", "%s have no room", f.getInt("blocked")), y, WARN_TEXT);
        if (tool == Tool.ERASE || blocks == 0) return y;
        if (reached <= 0) y = line(g, Txt.of("mapplan.no_tower", "No drone tower reaches it"), y, Theme.ALERT);
        else if (blocks < 0 ? reached < 100 : reached < blocks) {
            y = line(g, blocks < 0 ? Txt.of("mapplan.part_percent", "Drone towers reach %s%% of it", reached) : Txt.of("mapplan.part", "Drone towers reach %s of them", reached), y, WARN_TEXT);
        } else y = line(g, Txt.of("mapplan.reached", "A drone tower reaches it"), y, GOOD_TEXT);
        if (reached > 0) {
            int n = f.getInt("builders");
            y = line(g, n == 0 ? Txt.of("mapplan.no_builders", "No builder drones there") : Txt.of("mapplan.builders", "%s builder drones", n), y, n == 0 ? Theme.ALERT : Theme.LABEL);
        }
        if (f.getDouble("power") > 0) y = line(g, Txt.of("mapplan.power", "Power for all of it: %s", Num.brief(f.getDouble("power"))), y, Theme.SOFT);
        return missing(g, f, x, y, mx, my);
    }

    private int missing(GuiGraphics g, CompoundTag f, int x, int y, int mx, int my) {
        ListTag items = f.getList("missing", Tag.TAG_STRING);
        int[] n = f.getIntArray("counts");
        if (items.isEmpty()) return y;
        y = line(g, Txt.of("mapplan.missing", "Not in stock:"), y, WARN_TEXT);
        int across = INNER / 20;
        for (int i = 0; i < Math.min(n.length, items.size()); i++) {
            int sx = x + i % across * 20, sy = y + i / across * 18;
            ItemStack s = ModItems.stack(items.getString(i), 1);
            Ui.item(g, s, sx, sy);
            Ui.count(g, Num.brief(n[i]), sx, sy, 0xFFFFB0A0);
            hits.add(new Hit(sx, sy, 18, 17, () -> {}, List.of(s.getHoverName(), Txt.of("mapplan.lacks", "%s too few", n[i]))));
        }
        y += Mth.positiveCeilDiv(items.size(), across) * 18 + 1;
        return f.getInt("more") > 0 ? line(g, Txt.of("mapplan.more", "and %s other kinds", f.getInt("more")), y, WARN_TEXT) : y;
    }

    // ------------------------------------------------------------------ input

    private void lift(int by) {
        lift = Mth.clamp(lift + by, -MapPlans.MOST_LIFT, MapPlans.MOST_LIFT);
    }

    /** True if the click was the panel's, or begins a box. */
    boolean pressed(double mx, double my, int button) {
        if (!open) return false;
        down = map.onMap(mx, my) && !covers(mx, my);
        if (covers(mx, my)) {
            for (Hit h : List.copyOf(hits)) {
                if (button != 0 || !Ui.in(mx, my, h.x, h.y, h.w, h.h)) continue;
                Ui.click();
                h.act.run();
                break;
            }
            return true;
        }
        if (!box() || button != 0 || !map.onMap(mx, my)) return false;
        ax = bx = Mth.floor(map.blockX(mx));
        az = bz = Mth.floor(map.blockZ(my));
        boxed = dragging = true;
        forecast = null;
        return true;
    }

    /** True while a box is drawn. */
    boolean dragged(double mx, double my) {
        if (!dragging) return false;
        int most = Remote.WIDEST - 1;
        bx = Mth.clamp(Mth.floor(map.blockX(mx)), ax - most, ax + most);
        bz = Mth.clamp(Mth.floor(map.blockZ(my)), az - most, az + most);
        return true;
    }

    /** @param still the mouse wasn't moved while the button was down */
    boolean released(double mx, double my, int button, boolean still) {
        if (dragging && button == 0) {
            dragging = false;
            return true;
        }
        boolean here = down;
        down = false;
        if (!open || !here || !still || covers(mx, my) || !map.onMap(mx, my)) return false;
        if (button == 0 && tool == Tool.PLAN && plan != null) {
            go(mx, my);
            return true;
        }
        if (button == 1) {
            // First the box goes, then the tool
            if (boxed) boxed = false;
            else open = false;
            return true;
        }
        return false;
    }

    boolean scrolled(double mx, double my, double by) {
        if (!open) return false;
        if (covers(mx, my)) return true;
        if (tool != Tool.PLAN || plan == null || !Screen.hasShiftDown()) return false;
        lift((int) Math.signum(by));
        return true;
    }

    /** The same keys as with a plan in hand. */
    boolean key(int key, int scan) {
        if (!open) return false;
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (boxed) boxed = dragging = false;
            else open = false;
            return true;
        }
        if (is("key.clamorworks.plan_undo", key, scan)) {
            MapPlans.ask("undo", new CompoundTag());
            return true;
        }
        if (tool != Tool.PLAN || plan == null) return false;
        if (is("key.clamorworks.plan_turn", key, scan)) turn = Screen.hasShiftDown() ? turn.counterClockwise() : turn.clockwise();
        else if (is("key.clamorworks.plan_flip", key, scan)) turn = turn.flipped(true);
        else return false;
        return true;
    }

    private static boolean is(String name, int key, int scan) {
        for (KeyMapping k : Minecraft.getInstance().options.keyMappings) if (k.getName().equals(name)) return k.matches(key, scan);
        return false;
    }
}
