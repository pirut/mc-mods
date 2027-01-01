package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.logic.Calculator;
import io.github.pirut.clamorworks.core.logic.Condition;
import io.github.pirut.clamorworks.core.logic.Sense;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Signals, terms and conditions in words. */
public final class Names {
    /** The item a signal is, or AIR if it isn't one. */
    public static Item item(String signal) {
        if (Sig.named(signal)) return Items.AIR;
        ResourceLocation id = ResourceLocation.tryParse(signal);
        return id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
    }

    /** Null if it is no fluid signal. */
    public static Fluid fluid(String signal) {
        return signal.startsWith(Sig.FLUID) ? Fluid.byId(signal.substring(Sig.FLUID.length())) : null;
    }

    public static MutableComponent of(String signal) {
        if (signal.startsWith(Sig.LETTER)) return Component.literal(signal.substring(Sig.LETTER.length()).toUpperCase(Locale.ROOT));
        if (signal.startsWith(Sig.NAME)) return Component.literal(signal.substring(Sig.NAME.length()));
        if (signal.startsWith(Sig.COLOR)) return Component.translatable("color.minecraft." + signal.substring(Sig.COLOR.length()));
        if (signal.startsWith(Sig.STAT)) return stat(signal);
        Fluid f = fluid(signal);
        if (f != null) return Status.fluidTitle(f).copy();
        Item item = item(signal);
        return item == Items.AIR ? Component.literal(signal) : Component.empty().append(item.getDescription());
    }

    private static MutableComponent stat(String s) {
        return switch (s) {
            case Sig.REDSTONE -> Txt.of("stat.redstone", "Redstone strength");
            case Sig.FULL -> Txt.of("stat.full", "Percent full");
            case Sig.WORKING -> Txt.of("stat.working", "Working");
            case Sig.PROGRESS -> Txt.of("stat.progress", "Percent done");
            case Sig.POWER_MADE -> Txt.of("stat.power_made", "Power made");
            case Sig.POWER_WANTED -> Txt.of("stat.power_wanted", "Power wanted");
            case Sig.POWER_STORED -> Txt.of("stat.power_stored", "Power stored");
            case Sig.POWER_ROOM -> Txt.of("stat.power_room", "Room for power");
            case Sig.POWER_GOT -> Txt.of("stat.power_got", "Percent of power met");
            case Sig.TRAINS -> Txt.of("stat.trains", "Trains");
            case Sig.DRONES -> Txt.of("stat.drones", "Drones");
            case Sig.DRONES_FREE -> Txt.of("stat.drones_free", "Free drones");
            case Sig.SHOTS -> Txt.of("stat.shots", "Shots left");
            case Sig.NOISE -> Txt.of("stat.noise", "Noise");
            case Sig.HEAT -> Txt.of("stat.heat", "Heat");
            case Sig.DAYTIME -> Txt.of("stat.daytime", "Time of day");
            default -> {
                String n = s.substring(Sig.STAT.length()).replace('_', ' ');
                yield Component.literal(n.isEmpty() ? s : Character.toUpperCase(n.charAt(0)) + n.substring(1));
            }
        };
    }

    public static MutableComponent of(Term t) {
        return switch (t.kind()) {
            case NUMBER -> Component.literal(String.valueOf(t.number()));
            case SIGNAL -> of(t.signal());
            case EACH -> Txt.of("term.each", "Any signal");
            case ALL -> Txt.of("term.all", "Every signal");
            case SUM -> Txt.of("term.sum", "All together");
            case KINDS -> Txt.of("term.kinds", "Number of signals");
            case MOST -> Txt.of("term.most", "The largest");
            case LEAST -> Txt.of("term.least", "The smallest");
        };
    }

    /** What a sensor looks at. */
    public static MutableComponent of(Sense.Mode m) {
        return switch (m) {
            case ALL -> Txt.of("sense.all", "What is in it");
            case FULL -> Txt.of("sense.full", "How full it is");
            case REDSTONE -> Txt.of("sense.redstone", "Its redstone");
            case PASSING -> Txt.of("sense.passing", "What goes by");
        };
    }

    /** "Wanted - Iron Ingot" */
    public static MutableComponent of(Calculator c) {
        return Component.empty().append(side(c.a())).append(" " + c.op().sign + " ").append(side(c.b()));
    }

    /** In a sum "any signal" means each of them by itself. */
    private static MutableComponent side(Term t) {
        return t.is(Term.Kind.EACH) ? Txt.of("term.each_sum", "Each signal") : of(t);
    }

    /** "Iron Ingot < 200" */
    public static MutableComponent of(Condition c) {
        return Component.empty().append(of(c.a())).append(" " + c.op().sign + " ").append(of(c.b()));
    }

    private Names() {}
}
