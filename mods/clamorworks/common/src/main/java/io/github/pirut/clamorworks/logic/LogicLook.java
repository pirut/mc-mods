package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.core.logic.Calculator;
import io.github.pirut.clamorworks.core.logic.Comparer;
import io.github.pirut.clamorworks.core.logic.Condition;
import io.github.pirut.clamorworks.core.logic.Constant;
import io.github.pirut.clamorworks.core.logic.Signals;
import io.github.pirut.clamorworks.core.logic.Tie;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** The line about signal cables in the look-at label. */
public final class LogicLook {
    /** @param line what the label says already, or null */
    @Nullable
    public static Component add(ServerLevel level, BlockPos pos, @Nullable Component line) {
        SignalWorld.Knot k = SignalWorld.of(level).knot(pos);
        MutableComponent more = k == null ? null : say(level, k);
        if (more == null) return line;
        return line == null ? more : Component.empty().append(line).append("\n").append(more);
    }

    @Nullable
    private static MutableComponent say(ServerLevel level, SignalWorld.Knot k) {
        switch (k.kind) {
            case TIE -> {
                Condition c = ((Tie) k.node.brain()).set().when();
                if (k.node.cables() == 0) return null;
                if (c == null) return Txt.of("look.now.tied", "On a signal cable");
                return k.tie.met() ? Txt.of("look.now.when_met", "Cable: %s. Yes", Names.of(c)) : Txt.of("look.now.when_not", "Cable: %s. No", Names.of(c));
            }
            case SENSOR -> {
                BlockState s = level.getBlockState(k.pos);
                if (!(s.getBlock() instanceof SensorBlock)) return null;
                Signals words = k.node.next();
                return words.isEmpty() ? Txt.of("look.now.sensor_none", "Sees nothing to tell") : Txt.of("look.now.sensor", "Tells %s", list(words));
            }
            case CALCULATOR -> {
                Calculator c = (Calculator) k.node.brain();
                MutableComponent sum = Component.empty().append(each(c.a().text(), Names.of(c.a()))).append(" " + c.op().sign + " ").append(each(c.b().text(), Names.of(c.b())));
                return k.node.next().isEmpty() ? sum : sum.append(" = ").append(list(k.node.next()));
            }
            case COMPARER -> {
                Comparer c = (Comparer) k.node.brain();
                return c.on() ? Txt.of("look.now.comparer_on", "%s: yes", Names.of(c.set.on())) : Txt.of("look.now.comparer_off", "%s: no", Names.of(c.set.on()));
            }
            default -> {
                Constant c = (Constant) k.node.brain();
                if (!c.on()) return Txt.of("look.now.board_off", "Wiped. Open it to switch it on");
                return c.lines().isEmpty() ? Txt.of("look.now.board_empty", "Open it to write numbers on it") : list(k.node.next());
            }
        }
    }

    private static Component each(String term, Component name) {
        return term.equals("*each") ? Txt.of("term.each_sum", "Each signal") : name;
    }

    /** The first few, and how many more there are. */
    private static MutableComponent list(Signals s) {
        MutableComponent out = Component.empty();
        int n = Math.min(3, s.size());
        for (int i = 0; i < n; i++) out.append(i == 0 ? "" : ", ").append(Num.brief(s.count(i)) + " ").append(Names.of(s.signal(i)));
        return s.size() > n ? out.append(", ").append(Txt.of("look.now.more", "%s more", s.size() - n)) : out;
    }

    private LogicLook() {}
}
