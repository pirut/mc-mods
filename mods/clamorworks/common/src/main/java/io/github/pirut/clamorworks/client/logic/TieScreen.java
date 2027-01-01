package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.logic.Condition;
import io.github.pirut.clamorworks.core.logic.Op;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.core.logic.Tie;
import io.github.pirut.clamorworks.logic.LogicNet;
import io.github.pirut.clamorworks.logic.Ties;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** What an ordinary block does on a cable: runs, lights or rings while something is so; tells what it holds; shows numbers. */
final class TieScreen extends LogicScreen {
    private static final int LEFT = PickScreen.SIGNAL | PickScreen.EACH | PickScreen.ALL | PickScreen.TOTALS,
            RIGHT = PickScreen.SIGNAL | PickScreen.NUMBER | PickScreen.TOTALS;

    private final Ties.Sort sort;
    private final boolean takes;
    private boolean send, alarm;
    private Condition when;
    private final List<String> show;

    TieScreen(CompoundTag tag) {
        super(tag, 150);
        sort = Ties.Sort.values()[Math.floorMod(tag.getInt("sort"), Ties.Sort.values().length)];
        takes = tag.getBoolean("condition");
        Tie.Settings s = Tie.Settings.parse(tag.getString("set"));
        send = s != null && s.send();
        alarm = s != null && s.alarm();
        when = s == null ? null : s.when();
        show = new ArrayList<>(s == null ? List.of() : s.show());
    }

    @Override
    String text() {
        return new Tie.Settings(send, when, List.copyOf(show), alarm).text();
    }

    private static Component onOff(MutableComponent what, boolean on) {
        return what.append(": ").append(on ? Txt.of("logic.on", "on") : Txt.of("logic.off", "off"));
    }

    @Override
    void build() {
        if (takes) {
            if (when != null) {
                spot(9, 34, LEFT, () -> when.a(), t -> when = new Condition(t, when.op(), when.b()), Txt.of("logic.hint_left", "What to look at"));
                op(30, 34, () -> when.op(), o -> when = new Condition(when.a(), o, when.b()));
                spot(54, 34, RIGHT, () -> when.b(), t -> when = new Condition(when.a(), when.op(), t), Txt.of("logic.hint_right", "What to measure it by"));
            }
            button(104, 34, 64, when == null ? Txt.of("logic.add", "Set one") : Txt.of("logic.always", "Always"), () -> {
                when = when == null ? new Condition(Term.EACH, Op.MORE, Term.of(0)) : null;
                send();
                rebuild();
            });
        }
        if (sort == Ties.Sort.PORT) {
            button(8, 58, 160, onOff(Txt.of("logic.send", "Tell the cable what is in it"), send), () -> {
                send = !send;
                send();
                rebuild();
            });
        } else if (sort == Ties.Sort.NOTE) {
            button(8, 58, 160, onOff(Txt.of("logic.alarm", "Tell all players as well"), alarm), () -> {
                alarm = !alarm;
                send();
                rebuild();
            });
        } else if (sort == Ties.Sort.SIGN) {
            for (int i = 0; i < Tie.Settings.MOST_SHOWN; i++) {
                int k = i;
                spot(9 + 20 * i, 34, PickScreen.SIGNAL | PickScreen.NOTHING, () -> k < show.size() ? Term.of(show.get(k)) : null, t -> {
                    if (k < show.size()) show.remove(k);
                    if (t != null) show.add(Math.min(k, show.size()), t.signal());
                }, Txt.of("logic.hint_line", "A line on the sign. Right-click empties it"));
            }
        }
        if (cables > 0) button(104, 128, 64, Txt.of("logic.cut", "Cut cables"), () -> {
            LogicNet.cut(pos);
            onClose();
        });
    }

    @Override
    void paint(GuiGraphics g, int mx, int my) {
        if (takes) {
            Component what = when == null ? Txt.of("logic.free", "Always runs") : switch (sort) {
                case LAMP -> Txt.of("logic.while_lit", "Shines while");
                case NOTE -> Txt.of("logic.while_rings", "Rings while");
                default -> Txt.of("logic.while_runs", "Runs while");
            };
            if (when == null && sort != Ties.Sort.PORT) what = Txt.of("logic.idle", "The cable does nothing here");
            Ui.text(g, what, 8, 21, Theme.SOFT);
            if (when != null && cables > 0) Ui.right(g, yes(met), W - 8, 21, Theme.SOFT);
        } else if (sort == Ties.Sort.SIGN) {
            Ui.text(g, show.isEmpty() ? Txt.of("logic.sign_all", "Shows the largest numbers") : Txt.of("logic.sign", "Shows"), 8, 21, Theme.SOFT);
        }
        if (cables == 0) {
            Ui.text(g, Txt.of("logic.no_cable", "No cable here yet."), 8, 84, Theme.ALERT);
            Ui.text(g, Txt.of("logic.no_cable_2", "Click it with a signal cable."), 8, 95, Theme.ALERT);
            return;
        }
        Ui.text(g, Txt.of("logic.on_cable", "On the cable"), 8, 79, Theme.SOFT);
        grid(g, in, 9, 90, 2, mx, my);
    }
}
