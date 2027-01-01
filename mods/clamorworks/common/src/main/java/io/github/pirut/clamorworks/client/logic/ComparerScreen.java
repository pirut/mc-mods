package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.logic.Comparer;
import io.github.pirut.clamorworks.core.logic.Condition;
import io.github.pirut.clamorworks.core.logic.Op;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;

final class ComparerScreen extends LogicScreen {
    private static final int LEFT = PickScreen.SIGNAL | PickScreen.EACH | PickScreen.ALL | PickScreen.TOTALS,
            RIGHT = PickScreen.SIGNAL | PickScreen.NUMBER | PickScreen.TOTALS;
    private Condition on, off;
    private Term say, red;
    private Integer as;

    ComparerScreen(CompoundTag tag) {
        super(tag, 190);
        Comparer.Settings s = Comparer.Settings.parse(tag.getString("set"));
        if (s == null) s = Comparer.Settings.NEW;
        on = s.on();
        off = s.off();
        say = s.say();
        as = s.as();
        red = s.red();
    }

    @Override
    String text() {
        return new Comparer.Settings(on, off, say, as, red).text();
    }

    @Override
    void build() {
        spot(61, 21, LEFT, () -> on.a(), t -> on = new Condition(t, on.op(), on.b()), Txt.of("logic.hint_left", "What to look at"));
        op(82, 21, () -> on.op(), o -> on = new Condition(on.a(), o, on.b()));
        spot(106, 21, RIGHT, () -> on.b(), t -> on = new Condition(on.a(), on.op(), t), Txt.of("logic.hint_right", "What to measure it by"));
        if (off == null) {
            button(60, 41, 108, Txt.of("comparer.at_once", "as soon as it isn't"), () -> {
                off = new Condition(on.a().is(Term.Kind.EACH) ? Term.SUM : on.a(), on.op() == Op.LESS || on.op() == Op.AT_MOST ? Op.MORE : Op.LESS, on.b());
                send();
                rebuild();
            });
        } else {
            spot(61, 41, LEFT, () -> off.a(), t -> off = new Condition(t, off.op(), off.b()), Txt.of("logic.hint_left", "What to look at"));
            op(82, 41, () -> off.op(), o -> off = new Condition(off.a(), o, off.b()));
            spot(106, 41, RIGHT, () -> off.b(), t -> off = new Condition(off.a(), off.op(), t), Txt.of("logic.hint_right", "What to measure it by"));
            button(128, 41, 40, Txt.of("comparer.at_once_short", "At once"), () -> {
                off = null;
                send();
                rebuild();
            });
        }
        spot(61, 61, PickScreen.SIGNAL | PickScreen.EACH | PickScreen.NOTHING, () -> say, t -> say = t, Txt.of("comparer.hint_say", "The signal it says. \"Any signal\" says all that pass"));
        spot(106, 61, PickScreen.NUMBER | PickScreen.NOTHING, () -> as == null ? null : Term.of(as), t -> as = t == null ? null : t.number(),
                Txt.of("comparer.hint_as", "How much of it. Empty: as much as there is on the cable"));
        spot(61, 81, PickScreen.SIGNAL | PickScreen.NUMBER | PickScreen.TOTALS, () -> red, t -> red = t, Txt.of("comparer.hint_red", "How strong the redstone in front is, up to 15"));
    }

    @Override
    void paint(GuiGraphics g, int mx, int my) {
        Ui.text(g, Txt.of("comparer.on", "On while"), 8, 25, Theme.SOFT);
        Ui.text(g, Txt.of("comparer.off", "Off"), 8, 45, Theme.SOFT);
        Ui.text(g, Txt.of("comparer.says", "Says"), 8, 65, Theme.SOFT);
        if (say != null) Ui.text(g, as == null ? Txt.of("comparer.its_count", "x all") : Txt.of("comparer.times", "x"), 84, 65, Theme.SOFT);
        Ui.text(g, Txt.of("comparer.red", "Redstone"), 8, 85, Theme.SOFT);
        Ui.right(g, yes(met), W - 8, 85, Theme.SOFT);
        Ui.text(g, Txt.of("logic.hears", "Hears"), 8, 103, Theme.SOFT);
        grid(g, in, 9, 114, 2, mx, my);
        Ui.text(g, Txt.of("logic.says", "Says"), 8, 153, Theme.SOFT);
        grid(g, out, 9, 164, 1, mx, my);
    }
}
