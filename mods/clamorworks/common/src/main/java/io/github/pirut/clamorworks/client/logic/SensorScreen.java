package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.logic.Sense;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

final class SensorScreen extends LogicScreen {
    private Sense set;

    SensorScreen(CompoundTag tag) {
        super(tag, 148);
        Sense s = Sense.parse(tag.getString("set"));
        set = s == null ? Sense.NEW : s;
    }

    @Override
    String text() {
        return set.text();
    }

    private static Component name(Sense.Mode m) {
        return switch (m) {
            case ALL -> Txt.of("sense.all", "What is in it");
            case FULL -> Txt.of("sense.full", "How full it is");
            case REDSTONE -> Txt.of("sense.redstone", "Its redstone");
            case PASSING -> Txt.of("sense.passing", "What goes by");
        };
    }

    @Override
    void build() {
        for (Sense.Mode m : Sense.Mode.values()) {
            int i = m.ordinal();
            Button b = button(8 + i % 2 * 81, 30 + i / 2 * 18, 79, name(m), () -> {
                set = new Sense(m, set.as());
                send();
                rebuild();
            });
            b.active = m != set.mode();
        }
        spot(151, 71, PickScreen.SIGNAL | PickScreen.NOTHING, () -> set.as() == null ? null : Term.of(set.as()),
                t -> set = new Sense(set.mode(), t == null ? null : t.signal()), Txt.of("sense.hint_as", "Say it all together as one signal"));
    }

    @Override
    void paint(GuiGraphics g, int mx, int my) {
        Ui.text(g, Txt.of("sense.tells", "Tells the cable"), 8, 19, Theme.SOFT);
        Ui.text(g, set.as() == null ? Txt.of("sense.each", "each thing as itself") : Txt.of("sense.as", "all together as"), 8, 75, Theme.SOFT);
        Ui.text(g, Txt.of("sense.now", "Right now"), 8, 93, Theme.SOFT);
        grid(g, out, 9, 104, 2, mx, my);
    }
}
