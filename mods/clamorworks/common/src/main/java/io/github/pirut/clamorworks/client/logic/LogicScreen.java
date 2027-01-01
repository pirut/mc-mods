package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.Takes;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.logic.Condition;
import io.github.pirut.clamorworks.core.logic.In;
import io.github.pirut.clamorworks.core.logic.Op;
import io.github.pirut.clamorworks.core.logic.Signals;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.logic.LogicNet;
import io.github.pirut.clamorworks.logic.Names;
import io.github.pirut.clamorworks.logic.Num;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/** What the screens of everything on a cable share: a small panel, slots for terms, and what is on the cable right now. */
public abstract class LogicScreen extends Screen implements Takes {
    static final int W = 198;
    /** Signals in a row. */
    private static final int ACROSS = 10;
    /** Where the parts of a rule stand: what is looked at, how, by what it is measured, how that is right now, and a cross to take it away. */
    private static final int RULE_A = 9, RULE_OP = 30, OP_W = 58, RULE_B = 93, RULE_NOW = 115, RULE_X = W - 24;
    static final int GOOD = 0xFF2E7D32, BAD = 0xFF9C2F22, PALE = 0xFFEDECE7;
    private static final int ASK_EVERY = 8;

    /** A slot that holds a term: click to choose, turn the wheel for a number. */
    final class Spot {
        final int x, y, allow;
        final Supplier<Term> get;
        final Consumer<Term> set;
        final Component hint;
        /** A plus sign while it is empty. */
        boolean plus = true;

        Spot(int x, int y, int allow, Supplier<Term> get, Consumer<Term> set, Component hint) {
            this.x = x;
            this.y = y;
            this.allow = allow;
            this.get = get;
            this.set = set;
            this.hint = hint;
        }

        boolean at(double mx, double my) {
            return Ui.in(mx, my, x - 1, y - 1, 18, 18);
        }
    }

    final BlockPos pos;
    @Nullable
    Screen back;
    final int h;
    int left, top;
    /** What is heard and said, as of the last answer. */
    CompoundTag in = new CompoundTag(), out = new CompoundTag();
    /** The same as {@link #in}, to try rules and sums on. */
    private In heard = In.of(Signals.NONE);
    boolean met;
    int cables;
    private final List<Spot> spots = new ArrayList<>();
    List<Component> note = List.of();
    private int age;

    LogicScreen(CompoundTag tag, int height) {
        super(LogicView.name(tag));
        // By its whole name: a Spot is something else in here
        pos = io.github.pirut.clamorworks.world.Spot.get(tag, "pos");
        h = height;
        live(tag);
    }

    /** Fresh numbers from the server. */
    void live(CompoundTag tag) {
        in = tag.getCompound("in");
        out = tag.getCompound("out");
        met = tag.getBoolean("met");
        cables = tag.getInt("cables");
        In.Pad pad = new In.Pad();
        for (String s : in.getAllKeys()) pad.add(s, in.getInt(s));
        heard = In.of(pad.done());
    }

    In heard() {
        return heard;
    }

    /** The settings as they are on the screen now. */
    abstract String text();

    void send() {
        LogicNet.set(pos, text());
    }

    /** Adds the widgets; called again after every change that moves any. */
    abstract void build();

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - h) / 2;
        spots.clear();
        build();
    }

    void rebuild() {
        clearWidgets();
        init();
    }

    @Override
    public void tick() {
        if (++age % ASK_EVERY == 0) LogicNet.ask(pos);
    }

    // ------------------------------------------------------------------ parts

    Button button(int x, int y, int w, Component label, Runnable press) {
        return addRenderableWidget(Button.builder(label, b -> press.run()).bounds(left + x, top + y, w, 16).build());
    }

    Spot spot(int x, int y, int allow, Supplier<Term> get, Consumer<Term> set, Component hint) {
        Spot s = new Spot(x, y, allow, get, set, hint);
        spots.add(s);
        return s;
    }

    static final int LEFT_TERMS = PickScreen.SIGNAL | PickScreen.EACH | PickScreen.ALL | PickScreen.TOTALS, RIGHT_TERMS = PickScreen.SIGNAL | PickScreen.NUMBER | PickScreen.TOTALS;

    private static Component word(Op o) {
        return switch (o) {
            case LESS -> Txt.of("op.less", "less than");
            case AT_MOST -> Txt.of("op.at_most", "at most");
            case SAME -> Txt.of("op.same", "exactly");
            case OTHER -> Txt.of("op.other", "not");
            case AT_LEAST -> Txt.of("op.at_least", "at least");
            case MORE -> Txt.of("op.more", "more than");
        };
    }

    /** A rule in a row: "Iron Ingot", "at least", "12". {@code drop}: what the cross at its end does, and a hint for it; null for none. */
    void rule(int y, Supplier<Condition> get, Consumer<Condition> set, @Nullable Runnable drop, @Nullable Component dropHint) {
        spot(RULE_A, y, LEFT_TERMS, () -> get.get().a(), t -> set.accept(new Condition(t, get.get().op(), get.get().b())), Txt.of("logic.hint_left", "What to look at"));
        spot(RULE_B, y, RIGHT_TERMS, () -> get.get().b(), t -> set.accept(new Condition(get.get().a(), get.get().op(), t)), Txt.of("logic.hint_right", "What to measure it by"));
        Button[] b = new Button[1];
        b[0] = button(RULE_OP, y, OP_W, word(get.get().op()), () -> {
            Op[] all = Op.values();
            Op next = all[(get.get().op().ordinal() + (hasShiftDown() ? all.length - 1 : 1)) % all.length];
            set.accept(new Condition(get.get().a(), next, get.get().b()));
            b[0].setMessage(word(next));
            send();
        });
        if (drop != null) button(RULE_X, y, 16, Component.literal("x"), () -> {
            drop.run();
            send();
            rebuild();
        }).setTooltip(Tooltip.create(dropHint));
    }

    /** Behind a rule: how much there is of it right now, green if that will do. */
    void now(GuiGraphics g, Condition c, int y) {
        boolean so = c.test(heard);
        Component text = c.a().is(Term.Kind.EACH) || c.a().is(Term.Kind.ALL) ? so ? Txt.of("logic.so", "is so now") : Txt.of("logic.not_so", "not now")
                : Txt.of("logic.now", "now %s", Num.brief(c.a().value(heard)));
        Ui.clipped(g, text, RULE_NOW, y + 4, RULE_X - RULE_NOW - 2, so ? GOOD : BAD);
    }

    /** Signals with their numbers, the largest first: by name as long as there are few. {@code none} says why there are none. */
    void grid(GuiGraphics g, CompoundTag signals, int x, int y, int rows, int mx, int my, Component none) {
        List<String> keys = LogicView.sorted(signals);
        Ui.sunken(g, x - 2, y - 2, ACROSS * 18 + 2, rows * 18 + 2, Theme.SLOT);
        if (keys.isEmpty()) {
            Ui.clipped(g, none, x + 2, y + 4, ACROSS * 18 - 6, PALE);
            return;
        }
        int wide = ACROSS * 18 / 2;
        if (keys.size() <= 2 * rows) {
            for (int i = 0; i < keys.size(); i++) {
                String s = keys.get(i);
                int sx = x + i % 2 * wide, sy = y + i / 2 * 18, n = signals.getInt(s);
                SignalIcon.draw(g, s, sx, sy);
                Ui.clipped(g, Names.of(s), sx + 19, sy, wide - 21, PALE);
                Ui.text(g, n > -100_000 && n < 100_000 ? String.valueOf(n) : Num.brief(n), sx + 19, sy + 9, n < 0 ? Theme.COPPER_LIGHT : Theme.WHITE);
                if (Ui.in(mx, my, sx - 1, sy - 1, wide, 18)) note = List.of(Names.of(s), Component.literal(String.format(Locale.ROOT, "%,d", n)));
            }
            return;
        }
        for (int i = 0; i < Math.min(keys.size(), ACROSS * rows); i++) {
            String s = keys.get(i);
            int sx = x + i % ACROSS * 18, sy = y + i / ACROSS * 18, n = signals.getInt(s);
            boolean more = i == ACROSS * rows - 1 && keys.size() > ACROSS * rows;
            if (more) {
                Ui.text(g, "+" + (keys.size() - i), sx, sy + 4, Theme.WHITE);
                break;
            }
            SignalIcon.draw(g, s, sx, sy);
            Ui.count(g, Num.brief(n), sx, sy, n < 0 ? Theme.COPPER_LIGHT : Theme.WHITE);
            if (Ui.in(mx, my, sx - 1, sy - 1, 18, 18)) note = List.of(Names.of(s), Component.literal(String.format(Locale.ROOT, "%,d", n)));
        }
    }

    // ------------------------------------------------------------------ drawing

    /** What the panel shows, from its corner; the pointer likewise. */
    abstract void paint(GuiGraphics g, int mx, int my);

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        int mx = mouseX - left, my = mouseY - top;
        note = List.of();
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, W, h);
        Ui.clipped(g, title, 8, 7, W - 16, Theme.LABEL);
        paint(g, mx, my);
        for (Spot s : spots) {
            Ui.slot(g, s.x, s.y);
            SignalIcon.draw(g, s.get.get(), s.x, s.y);
            if (s.plus && s.get.get() == null) {
                Ui.fill(g, s.x + 4, s.y + 7, 8, 2, Theme.STONE);
                Ui.fill(g, s.x + 7, s.y + 4, 2, 8, Theme.STONE);
            }
            if (!s.at(mx, my)) continue;
            Ui.over(g, () -> Ui.fill(g, s.x, s.y, 16, 16, 0x50FFFFFF));
            Term t = s.get.get();
            note = new ArrayList<>();
            note.add(t == null ? s.hint : Names.of(t));
            if (t != null) note.add(s.hint);
            if (t != null && t.is(Term.Kind.NUMBER)) note.add(Txt.of("logic.wheel", "Turn the wheel to change it; with Shift by 10, with Ctrl by 100"));
        }
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        Ui.note(g, note, mouseX, mouseY);
    }

    // ------------------------------------------------------------------ dragged here out of another mod's list

    @Override
    public List<Place> places(String id) {
        List<Place> out = new ArrayList<>();
        for (Spot s : spots) {
            if ((s.allow & PickScreen.SIGNAL) == 0) continue;
            out.add(new Place(left + s.x, top + s.y, 16, 16, () -> {
                s.set.accept(Term.of(id));
                send();
                rebuild();
            }));
        }
        return out;
    }

    @Override
    public int[] panel() {
        return new int[] {left, top, W, h};
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        for (Spot s : spots) {
            if (!s.at(x - left, y - top)) continue;
            Ui.click();
            if (button == 1 && (s.allow & PickScreen.NOTHING) != 0) {
                s.set.accept(null);
                send();
                rebuild();
            } else {
                minecraft.setScreen(new PickScreen(this, s.hint, s.allow, s.get.get(), LogicView.sorted(in), t -> {
                    s.set.accept(t);
                    send();
                }));
            }
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        for (Spot s : spots) {
            Term t = s.get.get();
            if (dy == 0 || !s.at(x - left, y - top) || t == null || !t.is(Term.Kind.NUMBER)) continue;
            long step = hasControlDown() ? 100 : hasShiftDown() ? 10 : 1;
            s.set.accept(Term.of((int) Mth.clamp(t.number() + step * (long) Math.signum(dy), -2_000_000_000L, 2_000_000_000L)));
            send();
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (super.keyPressed(key, scan, modifiers)) return true;
        if (getFocused() instanceof net.minecraft.client.gui.components.EditBox || !minecraft.options.keyInventory.matches(key, scan)) return false;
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

    /** In the title's row: whether it is so right now. */
    void state(GuiGraphics g, boolean so, Component yes, Component no) {
        Ui.right(g, so ? yes : no, W - 8, 7, so ? GOOD : BAD);
    }
}
