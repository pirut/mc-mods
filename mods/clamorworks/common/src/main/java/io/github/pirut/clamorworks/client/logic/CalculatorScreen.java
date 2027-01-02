package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.logic.Calculator;
import io.github.pirut.clamorworks.core.logic.Sum;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.logic.Names;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/** One sum, with the numbers that are on the cable right now. */
final class CalculatorScreen extends LogicScreen {
    private static final int TERM = PickScreen.SIGNAL | PickScreen.NUMBER | PickScreen.EACH | PickScreen.TOTALS;
    private Calculator set;

    CalculatorScreen(CompoundTag tag) {
        super(tag, 173);
        Calculator c = Calculator.parse(tag.getString("set"));
        set = c == null ? Calculator.NEW : c;
    }

    @Override
    String text() {
        return set.text();
    }

    private static Component name(Sum s) {
        return switch (s) {
            case ADD -> Txt.of("sum.add", "plus");
            case TAKE -> Txt.of("sum.take", "minus");
            case TIMES -> Txt.of("sum.times", "times");
            case OVER -> Txt.of("sum.over", "divided by");
            case REST -> Txt.of("sum.rest", "remainder of");
            case LOW -> Txt.of("sum.low", "the less of");
            case HIGH -> Txt.of("sum.high", "the more of");
            case AND -> Txt.of("sum.and", "and (bits)");
            case OR -> Txt.of("sum.or", "or (bits)");
            case XOR -> Txt.of("sum.xor", "xor (bits)");
        };
    }

    @Override
    void build() {
        spot(9, 31, TERM, () -> set.a(), t -> set = new Calculator(t, set.op(), set.b(), set.out()), Txt.of("logic.hint_first", "The first number"));
        Button[] b = new Button[1];
        b[0] = button(30, 31, 70, name(set.op()), () -> {
            Sum[] all = Sum.values();
            set = new Calculator(set.a(), all[(set.op().ordinal() + (hasShiftDown() ? all.length - 1 : 1)) % all.length], set.b(), set.out());
            b[0].setMessage(name(set.op()));
            send();
        });
        b[0].setTooltip(Tooltip.create(Txt.of("sum.hint", "Click for the next kind of sum, with Shift for the last one")));
        spot(105, 31, TERM, () -> set.b(), t -> set = new Calculator(set.a(), set.op(), t, set.out()), Txt.of("logic.hint_second", "The second number"));
        spot(W - 25, 31, PickScreen.SIGNAL | PickScreen.NOTHING, () -> set.out() == null ? null : Term.of(set.out()),
                t -> set = new Calculator(set.a(), set.op(), set.b(), t == null ? null : t.signal()),
                Txt.of("logic.hint_out", "What to call the result. With \"any signal\" it may stay empty: then each keeps its own name"));
    }

    @Override
    void paint(GuiGraphics g, int mx, int my) {
        Ui.text(g, Txt.of("logic.sum", "The sum"), 8, 20, Theme.SOFT);
        Ui.right(g, Txt.of("logic.called", "its name"), W - 8, 20, Theme.SOFT);
        Ui.arrow(g, 130, 39, 34, 0);
        if (set.each()) {
            Ui.clipped(g, set.out() == null ? Txt.of("logic.for_each", "For each signal on the cable") : Txt.of("logic.for_all", "For each signal, all added up"), 8, 54, W - 16, Theme.LABEL);
        } else if (set.out() == null) {
            Ui.clipped(g, Txt.of("logic.needs_out", "Click the last slot to name it"), 8, 54, W - 16, Theme.ALERT);
        } else {
            int a = set.a().value(heard()), b = set.b().value(heard());
            String sum = switch (set.op()) {
                case REST -> a + " % " + b;
                case LOW, HIGH, AND, OR, XOR -> set.op().sign + "(" + a + ", " + b + ")";
                default -> a + " " + set.op().sign + " " + b;
            };
            Ui.clipped(g, Component.literal(sum + " = " + set.op().of(a, b) + " ").append(Names.of(set.out())), 8, 54, W - 16, Theme.LABEL);
        }
        Ui.text(g, Txt.of("logic.on_cable", "On the cable"), 8, 67, Theme.SOFT);
        grid(g, in, 9, 78, 2, mx, my, Txt.of("logic.nothing_in", "Nothing. Tie something to this side"));
        Ui.text(g, Txt.of("logic.says", "It says"), 8, 118, Theme.SOFT);
        grid(g, out, 9, 129, 2, mx, my, Txt.of("logic.nothing", "Nothing"));
    }
}
