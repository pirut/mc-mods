package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.logic.Comparer;
import io.github.pirut.clamorworks.core.logic.Condition;
import io.github.pirut.clamorworks.core.logic.Op;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.nbt.CompoundTag;

/** When it goes on, when it goes off, and what it does while it is on; each with how that is right now. */
final class ComparerScreen extends LogicScreen {
    private Condition on, off;
    private Term say, red;
    private Integer as;

    ComparerScreen(CompoundTag tag) {
        super(tag, 205);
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
        rule(31, () -> on, c -> on = c, null, null);
        if (off == null) {
            button(8, 63, W - 16, Txt.of("comparer.at_once", "as soon as that is over"), () -> {
                off = new Condition(on.a().is(Term.Kind.EACH) ? Term.SUM : on.a(), on.op() == Op.LESS || on.op() == Op.AT_MOST ? Op.MORE : Op.LESS, on.b());
                send();
                rebuild();
            }).setTooltip(Tooltip.create(Txt.of("comparer.at_once_hint", "Click to give it a number of its own, so it doesn't go on and off all the time")));
        } else {
            rule(63, () -> off, c -> off = c, () -> off = null, Txt.of("comparer.at_once_back", "Off as soon as the rule above is over"));
        }
        spot(45, 95, PickScreen.SIGNAL | PickScreen.EACH | PickScreen.NOTHING, () -> say, t -> say = t, Txt.of("comparer.hint_say", "The signal it says. \"Any signal\" says all that pass"));
        spot(76, 95, PickScreen.NUMBER | PickScreen.NOTHING, () -> as == null ? null : Term.of(as), t -> as = t == null ? null : t.number(),
                Txt.of("comparer.hint_as", "How much of it. Empty: as much as there is on the cable"));
        spot(160, 95, PickScreen.SIGNAL | PickScreen.NUMBER | PickScreen.TOTALS, () -> red, t -> red = t, Txt.of("comparer.hint_red", "How strong the redstone in front is, up to 15"));
    }

    @Override
    void paint(GuiGraphics g, int mx, int my) {
        state(g, met, Txt.of("comparer.is_on", "On"), Txt.of("comparer.is_off", "Off"));
        Ui.text(g, Txt.of("comparer.on", "Goes on when there is"), 8, 20, Theme.SOFT);
        now(g, on, 31);
        Ui.text(g, Txt.of("comparer.off", "Goes off"), 8, 52, Theme.SOFT);
        if (off != null) now(g, off, 63);
        Ui.text(g, Txt.of("comparer.while_on", "While it is on"), 8, 84, Theme.SOFT);
        Ui.text(g, Txt.of("comparer.says", "it says"), 8, 99, Theme.LABEL);
        if (say != null) Ui.text(g, "x", 67, 99, Theme.LABEL);
        Ui.text(g, Txt.of("comparer.red", "redstone"), 110, 99, Theme.LABEL);
        Ui.text(g, Txt.of("logic.on_cable", "On the cable"), 8, 117, Theme.SOFT);
        grid(g, in, 9, 128, 2, mx, my, Txt.of("logic.nothing_in", "Nothing. Tie something to this side"));
        Ui.text(g, Txt.of("logic.says", "It says"), 8, 168, Theme.SOFT);
        grid(g, out, 9, 179, 1, mx, my, Txt.of("logic.nothing", "Nothing"));
    }
}
