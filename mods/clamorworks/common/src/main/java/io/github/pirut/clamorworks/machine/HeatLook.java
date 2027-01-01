package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.core.plate.Tuning;
import io.github.pirut.clamorworks.logistics.FluidGrid;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/** How masts, pumps, reactors, exchangers and turbines are doing, in one line: {@link Look}'s part for heavy industry. */
final class HeatLook {
    /** Null for other machines, and for what every machine says alike (no power). */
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
            case FLUID_FULL -> m.spec().category() != Category.MOVE ? full(level, m, arg)
                    : todo(Txt.of("look.now.pump_full", "The pipe in front is full, or has something other than %s in it", Status.fluid(arg)));
            case NEEDS_FLUID -> needs(level, m, arg);
            case HOLDING_BACK -> todo(Txt.of("look.now.holding_back", "Holds back at %s degrees: too little of its heat is used. Use more power, or turn it down", arg));
            case FLARING -> flaring(level, m, arg);
            case NO_LAKE -> todo(Txt.of("look.now.no_lake", "Too little lava. Put it at a lake of at least %s blocks", Echo.LAKE));
            case NO_FLOOR -> todo(Txt.of("look.now.no_floor", "Put it down at the very bottom of the world, on bedrock"));
            case QUIET -> m.spec().category() == Category.DYNAMO ? todo(Txt.of("look.now.dynamo_quiet", "Too quiet here. Put it among loud machines"))
                    : Txt.of("look.now.hush_quiet", "All quiet. Waiting for noise");
            case WORKING -> working(m, arg);
            case IDLE -> switch (m.spec().category()) {
                case MOVE -> Txt.of("look.now.pump_idle", "Nothing to pump");
                case REACTOR -> todo(Txt.of("look.now.drive_off", "Off. Open it and turn it up"));
                case TURBINE, LAVA, DYNAMO -> Txt.of("look.now.engine_idle", "Ready. Nothing needs its power");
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
            case TURBINE, ENGINE -> arg == Work.SHORT ? Txt.of("look.now.power_short", "Making %s of %s power. With more steam it would make more", power(m), full(m))
                    : Txt.of("look.now.power_enough", "Making %s of %s power: all that is wanted", power(m), full(m));
            case LAVA -> arg == Work.SHORT ? Txt.of("look.now.lava_short", "Making %s of %s power. With more lava it would make more", power(m), full(m))
                    : Txt.of("look.now.power_enough", "Making %s of %s power: all that is wanted", power(m), full(m));
            case DYNAMO -> arg > 0 ? Txt.of("look.now.dynamo_shared", "Making %s power from %s noise, shared with %s other dynamos close by", power(m), m.work().dial(0), arg)
                    : Txt.of("look.now.dynamo", "Making %s power from %s noise", power(m), m.work().dial(0));
            case HUSH -> Txt.of("look.now.hush", "Swallowing %s noise a second", m.work().count());
            // While it works by what it hears, that is what matters most about it
            case ECHO -> m.work().dial(2) == 0 ? todo(Txt.of("look.now.echo_none", "Very slow: there is no echo here. Put it in the Nether"))
                    : Txt.of("look.now.echo", "Making %s: %s%%. At %s noise it works at %s%% pace", m.work().product().getHoverName(), (int) (100 * m.work().progress()),
                    m.work().dial(0), m.work().dial(1));
            default -> null;
        };
    }

    private static long power(MachineBlockEntity m) {
        return Math.round(m.making());
    }

    private static long full(MachineBlockEntity m) {
        return Math.round(m.spec().powerMake());
    }

    private static Fluid fluid(int arg) {
        return Fluid.values()[Math.floorMod(arg, Fluid.values().length)];
    }

    /** It can't get rid of something: because nobody uses it, or because there is no pipe for it. */
    private static Component full(ServerLevel level, MachineBlockEntity m, int arg) {
        Component f = Status.fluid(arg);
        boolean piped = FluidGrid.of(level).held(m.getBlockPos(), fluid(arg)) != null;
        // A still only stops when there is no room for tar either
        if (m.spec().category() == Category.REFINE) return todo(Txt.of("look.now.still_full", "Full. Take the tar out, or use some %s", f));
        if (piped && m.spec().category() == Category.EXCHANGE) return todo(Txt.of("look.now.steam_full", "Nobody uses its steam. Add a turbine, or use more power"));
        return todo(piped ? Txt.of("look.now.pipe_full", "No room for %s: the pipe is full too. Use some, or add a tank", f)
                : Txt.of("look.now.fluid_full", "Full of %s. Give it a pipe of its own", f));
    }

    /** A still that burns one of its products off: what it is, and what would stop that. */
    private static Component flaring(ServerLevel level, MachineBlockEntity m, int arg) {
        if (arg == 0) return todo(Txt.of("look.now.flaring", "Burns off tar, loudly, because nobody takes it out"));
        Component f = Status.fluid(arg - 1);
        return todo(FluidGrid.of(level).held(m.getBlockPos(), fluid(arg - 1)) != null
                ? Txt.of("look.now.flaring_fluid", "Burns off %s, loudly: its pipe is full. Use some, add a tank, or stop the still with a signal cable", f)
                : Txt.of("look.now.flaring_no_pipe", "Burns off %s, loudly: it has no pipe of its own", f));
    }

    /** It waits for a fluid: because there is none, or because the pipes at it are for something else. */
    private static Component needs(ServerLevel level, MachineBlockEntity m, int arg) {
        FluidGrid grid = FluidGrid.of(level);
        Component f = Status.fluid(arg);
        if (grid.held(m.getBlockPos(), fluid(arg)) != null) return todo(Txt.of("look.now.pipe_dry", "Waiting for %s. Its pipe has too little", f));
        Fluid other = grid.instead(m.getBlockPos(), fluid(arg));
        return todo(other == null ? Txt.of("look.now.needs_fluid", "Needs %s from a pipe", f) : Txt.of("look.now.needs_other", "Needs %s from a pipe. This one is for %s", f, Status.fluid(other)));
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
