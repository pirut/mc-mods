package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.logic.Calculator;
import io.github.pirut.clamorworks.core.logic.Sum;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

final class CalculatorScreen extends LogicScreen {
    private static final int TERM = PickScreen.SIGNAL | PickScreen.NUMBER | PickScreen.EACH | PickScreen.TOTALS;
    private Calculator set;

    CalculatorScreen(CompoundTag tag) {
        super(tag, 172);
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
            case REST -> Txt.of("sum.rest", "rest of");
            case LOW -> Txt.of("sum.low", "the less");
            case HIGH -> Txt.of("sum.high", "the more");
            case AND -> Txt.of("sum.and", "and (bits)");
            case OR -> Txt.of("sum.or", "or (bits)");
            case XOR -> Txt.of("sum.xor", "xor (bits)");
        };
    }

    @Override
    void build() {
        spot(9, 24, TERM, () -> set.a(), t -> set = new Calculator(t, set.op(), set.b(), set.out()), Txt.of("logic.hint_first", "The first number"));
        Button[] b = new Button[1];
        b[0] = button(30, 24, 64, name(set.op()), () -> {
            Sum[] all = Sum.values();
            set = new Calculator(set.a(), all[(set.op().ordinal() + (hasShiftDown() ? all.length - 1 : 1)) % all.length], set.b(), set.out());
            b[0].setMessage(name(set.op()));
            send();
        });
        spot(98, 24, TERM, () -> set.b(), t -> set = new Calculator(set.a(), set.op(), t, set.out()), Txt.of("logic.hint_second", "The second number"));
        spot(151, 24, PickScreen.SIGNAL | PickScreen.NOTHING, () -> set.out() == null ? null : Term.of(set.out()),
                t -> set = new Calculator(set.a(), set.op(), set.b(), t == null ? null : t.signal()),
                Txt.of("logic.hint_out", "What to call the result. With \"any signal\" it may stay empty: then each keeps its own name"));
    }

    @Override
    void paint(GuiGraphics g, int mx, int my) {
        Ui.arrow(g, 120, 32, 26, 0);
        Component help = set.out() == null && !set.each() ? Txt.of("logic.needs_out", "Choose a signal for the result")
                : set.each() ? Txt.of("logic.for_each", "Done for every signal on the cable") : Component.empty();
        Ui.clipped(g, help, 8, 46, W - 16, set.out() == null && !set.each() ? Theme.ALERT : Theme.SOFT);
        Ui.text(g, Txt.of("logic.hears", "Hears"), 8, 59, Theme.SOFT);
        grid(g, in, 9, 70, 2, mx, my);
        Ui.text(g, Txt.of("logic.says", "Says"), 8, 114, Theme.SOFT);
        grid(g, out, 9, 125, 2, mx, my);
    }
}
