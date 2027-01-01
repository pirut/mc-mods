package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.logic.Constant;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.logic.Names;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;

/** Twelve lines in two columns: a signal, its number and its name. */
final class ConstantScreen extends LogicScreen {
    private static final int ROWS = Constant.MOST_LINES / 2, TOP = 32, WIDE = 92;
    private boolean on;
    /** Null where nothing is written. */
    private final Constant.Line[] lines = new Constant.Line[Constant.MOST_LINES];

    ConstantScreen(CompoundTag tag) {
        super(tag, TOP + 20 * ROWS + 26);
        Constant c = Constant.parse(tag.getString("set"));
        on = c == null || c.on();
        if (c != null) for (int i = 0; i < c.lines().size(); i++) lines[i] = c.lines().get(i);
    }

    @Override
    String text() {
        List<Constant.Line> out = new ArrayList<>();
        for (Constant.Line l : lines) if (l != null) out.add(l);
        return new Constant(on, out).text();
    }

    private static int x(int i) {
        return 9 + i / ROWS * WIDE;
    }

    private static int y(int i) {
        return TOP + i % ROWS * 20;
    }

    @Override
    void build() {
        boolean first = true;
        for (int i = 0; i < lines.length; i++) {
            int k = i;
            // Only one plus sign: the next free line
            spot(x(i), y(i), PickScreen.SIGNAL | PickScreen.NOTHING, () -> lines[k] == null ? null : Term.of(lines[k].signal()),
                    t -> lines[k] = t == null ? null : new Constant.Line(t.signal(), lines[k] == null ? 1 : lines[k].count()),
                    lines[i] == null ? Txt.of("board.hint_new", "Click to choose a signal") : Txt.of("board.hint_signal", "Right-click wipes it off")).plus = first && lines[i] == null;
            if (lines[i] == null) {
                first = false;
                continue;
            }
            spot(x(i) + 20, y(i), PickScreen.NUMBER, () -> lines[k] == null ? null : Term.of(lines[k].count()), t -> {
                if (lines[k] != null && t != null) lines[k] = new Constant.Line(lines[k].signal(), t.number());
            }, Txt.of("board.hint_number", "Its number"));
        }
        button(8, h - 22, W - 16, on ? Txt.of("board.on", "On: the cable hears them") : Txt.of("board.off", "Off: the cable hears nothing"), () -> {
            on = !on;
            send();
            rebuild();
        });
    }

    @Override
    void paint(GuiGraphics g, int mx, int my) {
        Ui.text(g, Txt.of("board.what", "Tells the cable these numbers"), 8, 19, on ? Theme.SOFT : Theme.PLATE);
        for (int i = 0; i < lines.length; i++) if (lines[i] != null) Ui.clipped(g, Names.of(lines[i].signal()), x(i) + 40, y(i) + 4, WIDE - 44, on ? Theme.LABEL : Theme.PLATE);
    }
}
