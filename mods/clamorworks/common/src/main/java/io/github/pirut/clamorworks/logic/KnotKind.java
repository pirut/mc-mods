package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.core.logic.Calculator;
import io.github.pirut.clamorworks.core.logic.Comparer;
import io.github.pirut.clamorworks.core.logic.Constant;
import io.github.pirut.clamorworks.core.logic.Sense;
import io.github.pirut.clamorworks.core.logic.Tie;
import java.util.List;

/** What a cable can be tied to. How each is set is a line of text, the same in saved worlds, in plans and on the way to the screens. */
public enum KnotKind {
    /** Any block with a {@link io.github.pirut.clamorworks.world.SignalPort}, lamps, signs, note blocks. */
    TIE, SENSOR, CALCULATOR, COMPARER, CONSTANT;

    private static final KnotKind[] ALL = values();

    static KnotKind byId(int i) {
        return i >= 0 && i < ALL.length ? ALL[i] : TIE;
    }

    /** True if numbers go in on one side and come out on the other. */
    public boolean split() {
        return this == CALCULATOR || this == COMPARER;
    }

    /** How a new one is set. */
    String fresh() {
        return switch (this) {
            case TIE -> new Tie.Settings(true, null, List.of(), false).text();
            case SENSOR -> Sense.NEW.text();
            case CALCULATOR -> Calculator.NEW.text();
            case COMPARER -> Comparer.Settings.NEW.text();
            case CONSTANT -> Constant.NEW.text();
        };
    }

    boolean good(String set) {
        return switch (this) {
            case TIE -> Tie.Settings.parse(set) != null;
            case SENSOR -> Sense.parse(set) != null;
            case CALCULATOR -> Calculator.parse(set) != null;
            case COMPARER -> Comparer.Settings.parse(set) != null;
            case CONSTANT -> Constant.parse(set) != null;
        };
    }
}
