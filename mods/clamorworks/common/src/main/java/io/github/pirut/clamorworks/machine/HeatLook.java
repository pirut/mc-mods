package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.core.plate.Tuning;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/** How masts, pumps, reactors, exchangers and turbines are doing, in one line: {@link Look}'s part for heavy industry. */
final class HeatLook {
    /** Null for other machines, and for what every machine says alike (no power, needs water). */
    @Nullable
    static Component now(ServerLevel level, MachineBlockEntity m) {
        Status s = m.status();
        int arg = m.statusArg();
        return switch (s) {
            case NO_PLATES -> todo(Txt.of("look.now.no_plates", "Empty. Open it and put tuning plates in"));
            case SWITCHED_OFF -> Txt.of("look.now.switched_off", "Switched off by redstone");
            case SHUT -> Txt.of("look.now.shut", "Switched off. Open it to switch it on");
            case VALVE -> Txt.of("look.now.valve", "No power: lets %s run through by itself, one way", Status.fluid(arg));
            case NO_PIPE_BEHIND -> todo(Txt.of("look.now.no_pipe_behind", "Put a pipe or a tank behind it"));
            case NO_PIPE_AHEAD -> todo(Txt.of("look.now.no_pipe_ahead", "Put a pipe or a tank in front of it"));
            case TOO_HOT -> Txt.of("look.now.too_hot", "%s degrees! Cool it, or cut it off with redstone. It cracks at %s", arg, (int) Reactor.CRACK).withStyle(net.minecraft.ChatFormatting.RED);
            case TOO_COLD -> todo(Txt.of("look.now.too_cold", "%s degrees. Too cold to make steam", arg));
            case SINGING -> Txt.of("look.now.singing", "In tune at %s degrees. Cells last longer and come out glowing", arg);
            case CRACKED_HOT -> todo(Txt.of("look.now.cracked_hot", "Cracked. Let it cool to %s degrees, now %s", (int) Reactor.COOL, arg));
            case CRACKED -> todo(Txt.of("look.now.cracked", "Cracked. Put a frame in to mend it"));
            case MENDING -> Txt.of("look.now.mending", "Mending: %s%%", arg);
            case FLUID_FULL -> m.spec().category() != Category.MOVE ? null
                    : todo(Txt.of("look.now.pump_full", "The pipe in front is full, or has something other than %s in it", Status.fluid(arg)));
            case WORKING -> working(m, arg);
            case IDLE -> switch (m.spec().category()) {
                case MOVE -> Txt.of("look.now.pump_idle", "Nothing to pump");
                case REACTOR -> todo(Txt.of("look.now.drive_off", "Off. Open it and turn it up"));
                case TURBINE -> Txt.of("look.now.engine_idle", "Ready. Nothing needs its power");
                default -> null;
            };
            default -> null;
        };
    }

    @Nullable
    private static Component working(MachineBlockEntity m, int arg) {
        return switch (m.spec().category()) {
            case MAST -> m.work().count() == 0 ? todo(Txt.of("look.now.mast_alone", "No machine that takes plates within %s blocks", Tuning.REACH))
                    : Txt.of("look.now.mast", "Tuning %s machines", m.work().count());
            case MOVE -> Txt.of("look.now.pumping", "Pumping %s", Status.fluid(arg));
            case REACTOR -> arg < Reactor.SONG_LOW ? Txt.of("look.now.reactor_cold", "%s degrees. In tune from %s: less cooling, or more drive", arg, (int) Reactor.SONG_LOW)
                    : arg > Reactor.SONG_HIGH ? Txt.of("look.now.reactor_hot", "%s degrees. In tune up to %s: more cooling, or less drive", arg, (int) Reactor.SONG_HIGH)
                    : Txt.of("look.now.reactor", "%s degrees. Finding its note", arg);
            case EXCHANGE -> Txt.of("look.now.exchange", "Making dry steam at %s degrees", arg);
            case TURBINE -> Txt.of("look.now.power", "Making %s of %s power", Math.round(m.used() * m.spec().powerMake()), Math.round(m.spec().powerMake()));
            default -> null;
        };
    }

    /** For a heat pipe. */
    @Nullable
    static Component degrees(@Nullable Double temp) {
        return temp == null ? null : Txt.of("look.now.degrees", "%s degrees", Math.round(temp));
    }

    private static MutableComponent todo(MutableComponent line) {
        return Look.todo(line);
    }

    private HeatLook() {}
}
