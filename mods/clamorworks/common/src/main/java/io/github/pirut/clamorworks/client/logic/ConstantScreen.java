package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.logic.Constant;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;

/** Twelve lines in three columns: a signal and its number. */
final class ConstantScreen extends LogicScreen {
    private boolean on;
    /** Null where nothing is written. */
    private final Constant.Line[] lines = new Constant.Line[Constant.MOST_LINES];

    ConstantScreen(CompoundTag tag) {
        super(tag, 128);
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

    @Override
    void build() {
        for (int i = 0; i < lines.length; i++) {
            int k = i, x = 9 + i % 3 * 55, y = 24 + i / 3 * 20;
            spot(x, y, PickScreen.SIGNAL | PickScreen.NOTHING, () -> lines[k] == null ? null : Term.of(lines[k].signal()),
                    t -> lines[k] = t == null ? null : new Constant.Line(t.signal(), lines[k] == null ? 1 : lines[k].count()), Txt.of("board.hint_signal", "A signal. Right-click wipes it off"));
            spot(x + 20, y, PickScreen.NUMBER, () -> lines[k] == null ? null : Term.of(lines[k].count()), t -> {
                if (lines[k] != null && t != null) lines[k] = new Constant.Line(lines[k].signal(), t.number());
            }, Txt.of("board.hint_number", "Its number"));
        }
        button(8, 106, 160, on ? Txt.of("board.on", "Written: the cable hears it") : Txt.of("board.off", "Wiped: the cable hears nothing"), () -> {
            on = !on;
            send();
            rebuild();
        });
    }

    @Override
    void paint(GuiGraphics g, int mx, int my) {
        if (!on) for (int i = 0; i < 4; i++) Ui.fill(g, 6, 32 + 20 * i, W - 12, 1, Theme.SLOT);
    }
}
