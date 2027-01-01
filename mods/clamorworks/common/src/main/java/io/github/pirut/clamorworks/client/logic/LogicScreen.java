package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.logic.Op;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.logic.LogicNet;
import io.github.pirut.clamorworks.logic.Names;
import io.github.pirut.clamorworks.logic.Num;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/** What the screens of everything on a cable share: a small panel, slots for terms, and what is on the cable right now. */
abstract class LogicScreen extends Screen {
    static final int W = 176;
    /** Signals in a row, and rows that are shown. */
    private static final int ACROSS = 9;
    private static final int ASK_EVERY = 8;

    /** A slot that holds a term: click to choose, turn the wheel for a number. */
    private final class Spot {
        final int x, y, allow;
        final Supplier<Term> get;
        final Consumer<Term> set;
        final Component hint;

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
    boolean met;
    int cables;
    private final List<Spot> spots = new ArrayList<>();
    List<Component> note = List.of();
    private int age;

    LogicScreen(CompoundTag tag, int height) {
        super(LogicView.name(tag));
        pos = BlockPos.of(tag.getLong("pos"));
        h = height;
        live(tag);
    }

    /** Fresh numbers from the server. */
    void live(CompoundTag tag) {
        in = tag.getCompound("in");
        out = tag.getCompound("out");
        met = tag.getBoolean("met");
        cables = tag.getInt("cables");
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

    void spot(int x, int y, int allow, Supplier<Term> get, Consumer<Term> set, Component hint) {
        spots.add(new Spot(x, y, allow, get, set, hint));
    }

    /** A button that goes through the ways to compare. */
    void op(int x, int y, Supplier<Op> get, Consumer<Op> set) {
        Button[] b = new Button[1];
        b[0] = button(x, y, 20, Component.literal(get.get().sign), () -> {
            Op[] all = Op.values();
            set.accept(all[(get.get().ordinal() + (hasShiftDown() ? all.length - 1 : 1)) % all.length]);
            b[0].setMessage(Component.literal(get.get().sign));
            send();
        });
    }

    /** Signals with their numbers, the largest first. Returns the y below them. */
    int grid(GuiGraphics g, CompoundTag signals, int x, int y, int rows, int mx, int my) {
        List<String> keys = LogicView.sorted(signals);
        Ui.sunken(g, x - 2, y - 2, ACROSS * 18 + 2, rows * 18 + 2, Theme.SLOT);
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
            if (Ui.in(mx, my, sx - 1, sy - 1, 18, 18)) note = List.of(Names.of(s), Component.literal(String.format(java.util.Locale.ROOT, "%,d", n)));
        }
        return y + rows * 18;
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

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        for (Spot s : spots) {
            if (!s.at(x - left, y - top)) continue;
            Ui.click();
            if (button == 1 && (s.allow & PickScreen.NOTHING) != 0) {
                s.set.accept(null);
                send();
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

    static Component yes(boolean met) {
        return met ? Txt.of("logic.yes", "Yes, right now").withStyle(ChatFormatting.DARK_GREEN) : Txt.of("logic.no", "Not right now").withStyle(ChatFormatting.DARK_RED);
    }
}
