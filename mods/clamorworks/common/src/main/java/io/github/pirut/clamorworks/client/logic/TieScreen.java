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
    private final Ties.Sort sort;
    private final boolean takes;
    /** Where the switch is, and the numbers on the cable. */
    private final int switchY, cableY;
    private boolean send, alarm;
    private Condition when;
    private final List<String> show;

    TieScreen(CompoundTag tag) {
        super(tag, cableY(tag) + 51 + 22);
        sort = sort(tag);
        takes = tag.getBoolean("condition");
        switchY = takes || sort == Ties.Sort.SIGN ? 53 : 21;
        cableY = cableY(tag);
        Tie.Settings s = Tie.Settings.parse(tag.getString("set"));
        send = s != null && s.send();
        alarm = s != null && s.alarm();
        when = s == null ? null : s.when();
        show = new ArrayList<>(s == null ? List.of() : s.show());
    }

    private static Ties.Sort sort(CompoundTag tag) {
        return Ties.Sort.values()[Math.floorMod(tag.getInt("sort"), Ties.Sort.values().length)];
    }

    private static int cableY(CompoundTag tag) {
        Ties.Sort sort = sort(tag);
        return (tag.getBoolean("condition") || sort == Ties.Sort.SIGN ? 53 : 21) + (sort == Ties.Sort.PORT || sort == Ties.Sort.NOTE ? 22 : 0);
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
        if (takes && when != null) {
            rule(31, () -> when, c -> when = c, () -> when = null, Txt.of("logic.drop_rule", "Take this rule away"));
        } else if (takes) {
            button(8, 31, W - 16, Txt.of("logic.add", "Add a rule"), () -> {
                when = new Condition(Term.EACH, Op.MORE, Term.of(0));
                send();
                rebuild();
            });
        }
        if (sort == Ties.Sort.PORT) {
            button(8, switchY, W - 16, onOff(Txt.of("logic.send", "Tells the cable what is in it"), send), () -> {
                send = !send;
                send();
                rebuild();
            });
        } else if (sort == Ties.Sort.NOTE) {
            button(8, switchY, W - 16, onOff(Txt.of("logic.alarm", "Tells all players as well"), alarm), () -> {
                alarm = !alarm;
                send();
                rebuild();
            });
        } else if (sort == Ties.Sort.SIGN) {
            for (int i = 0; i < Tie.Settings.MOST_SHOWN; i++) {
                int k = i;
                spot(9 + 20 * i, 31, PickScreen.SIGNAL | PickScreen.NOTHING, () -> k < show.size() ? Term.of(show.get(k)) : null, t -> {
                    if (k < show.size()) show.remove(k);
                    if (t != null) show.add(Math.min(k, show.size()), t.signal());
                }, Txt.of("logic.hint_line", "A line on the sign. Right-click empties it")).plus = i == show.size();
            }
        }
        if (cables > 0) button(W - 80, h - 22, 72, Txt.of("logic.cut", "Cut cables"), () -> {
            LogicNet.cut(pos);
            onClose();
        });
    }

    @Override
    void paint(GuiGraphics g, int mx, int my) {
        if (takes) {
            Component what = when != null ? switch (sort) {
                case LAMP -> Txt.of("logic.while_lit", "Shines while there is");
                case NOTE -> Txt.of("logic.while_rings", "Rings while there is");
                default -> Txt.of("logic.while_runs", "Runs only while there is");
            } : sort == Ties.Sort.PORT ? Txt.of("logic.free", "Always runs") : Txt.of("logic.idle", "The cable does nothing here yet");
            Ui.text(g, what, 8, 20, Theme.SOFT);
            if (when != null && cables > 0) {
                now(g, when, 31);
                state(g, met, Txt.of("logic.yes", "Yes, right now"), Txt.of("logic.no", "Not right now"));
            }
        } else if (sort == Ties.Sort.SIGN) {
            Ui.text(g, show.isEmpty() ? Txt.of("logic.sign_all", "Shows the largest numbers") : Txt.of("logic.sign", "Shows, line by line"), 8, 20, Theme.SOFT);
        }
        Ui.text(g, Txt.of("logic.on_cable", "On the cable"), 8, cableY, Theme.SOFT);
        grid(g, in, 9, cableY + 11, 2, mx, my, cables == 0 ? Txt.of("logic.no_cable", "No cable yet. Click it with one") : Txt.of("logic.nothing", "Nothing"));
    }
}
