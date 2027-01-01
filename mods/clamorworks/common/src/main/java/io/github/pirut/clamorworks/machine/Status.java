package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Fluid;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;

/** What a machine is doing, or what it is waiting for. Sent to the open screen with one number: an item's or a fluid's. */
public enum Status {
    WORKING, IDLE, NO_WIRE, NO_POWER, NEEDS_ITEM, NEEDS_FLUID, NO_FUEL, FULL, FLUID_FULL, CHOOSE, LOCKED, NO_LODE, NO_WATER, NO_SEEP,
    NO_TECH, DARK, BELL_CASTS, BELL_TUNING, BELL_READY, BELL_RINGING,
    NO_PLATES, SWITCHED_OFF, SHUT, VALVE, NO_PIPE_BEHIND, NO_PIPE_AHEAD, SINGING, TOO_HOT, TOO_COLD, CRACKED_HOT, CRACKED, MENDING,
    /** A reactor too little of whose heat is used; a still with no room for its tar (0) or for its fluid (its number and one). */
    HOLDING_BACK, FLARING,
    /** A pump at lava that is no lake yet, with how many blocks it takes; a hush post with all quiet around it. */
    NO_LAKE, QUIET,
    /** A deep drill that doesn't stand over bedrock. */
    NO_FLOOR,
    /** By its condition on a signal cable. */
    HELD;

    private static final Status[] ALL = values();

    public static Status byOrdinal(int i) {
        return i >= 0 && i < ALL.length ? ALL[i] : IDLE;
    }

    /** True for states in which the machine moves. */
    public boolean moving() {
        return this == WORKING || this == BELL_TUNING || this == BELL_RINGING || this == VALVE || this == SINGING || this == HOLDING_BACK || this == FLARING;
    }

    public Component text(int arg) {
        return switch (this) {
            case WORKING -> Txt.of("status.working", "Working");
            case IDLE -> Txt.of("status.idle", "Idle");
            case NO_WIRE -> Txt.of("status.no_wire", "No wire");
            case NO_POWER -> Txt.of("status.no_power", "No power");
            case NEEDS_ITEM -> Txt.of("status.needs_item", "Needs %s", Item.byId(arg).getDescription());
            case NEEDS_FLUID -> Txt.of("status.needs_fluid", "Needs %s", fluid(arg));
            case NO_FUEL -> Txt.of("status.no_fuel", "No fuel");
            case FULL -> arg == 0 ? Txt.of("status.full", "Result is full") : Txt.of("status.full_of", "No room for %s", Item.byId(arg).getDescription());
            case FLUID_FULL -> Txt.of("status.fluid_full", "No room for %s", fluid(arg));
            case CHOOSE -> Txt.of("status.choose", "Choose a recipe");
            case LOCKED -> Txt.of("status.locked", "Not researched");
            case NO_LODE -> Txt.of("status.no_lode", "No lode below");
            case NO_WATER -> Txt.of("status.no_water", "No water beside it");
            case NO_LAKE -> Txt.of("status.no_lake", "Too little lava beside it");
            case QUIET -> Txt.of("status.quiet", "All quiet here");
            case NO_FLOOR -> Txt.of("status.no_floor", "No bedrock below it");
            case NO_SEEP -> Txt.of("status.no_seep", "No oil seep below");
            case NO_TECH -> Txt.of("status.no_tech", "Nothing to research");
            case DARK -> Txt.of("status.dark", "No sun");
            case BELL_CASTS -> Txt.of("status.bell_casts", "Needs %s castings", arg);
            case BELL_TUNING -> Txt.of("status.bell_tuning", "Tuning");
            case BELL_READY -> Txt.of("status.bell_ready", "Ready to ring");
            case BELL_RINGING -> Txt.of("status.bell_ringing", "Ringing");
            case NO_PLATES -> Txt.of("status.no_plates", "Put tuning plates in");
            case SWITCHED_OFF -> Txt.of("status.switched_off", "Off: redstone");
            case SHUT -> Txt.of("status.shut", "Switched off");
            case VALVE -> Txt.of("status.valve", "Runs by itself");
            case NO_PIPE_BEHIND -> Txt.of("status.no_pipe_behind", "No pipe behind it");
            case NO_PIPE_AHEAD -> Txt.of("status.no_pipe_ahead", "No pipe in front");
            case HOLDING_BACK -> Txt.of("status.holding_back", "Holds back: heat isn't used");
            case FLARING -> arg == 0 ? Txt.of("status.flaring", "Burns off tar: no room") : Txt.of("status.flaring_fluid", "Burns off %s: no room", fluid(arg - 1));
            case SINGING -> Txt.of("status.singing", "In tune");
            case TOO_HOT -> Txt.of("status.too_hot", "Too hot! Cool it or cut it off");
            case TOO_COLD -> Txt.of("status.too_cold", "Too cold");
            case CRACKED_HOT -> Txt.of("status.cracked_hot", "Cracked. Still %s degrees", arg);
            case CRACKED -> Txt.of("status.cracked", "Cracked. Put a frame in");
            case HELD -> Txt.of("status.held", "Held by its signal cable");
            case MENDING -> Txt.of("status.mending", "Mending: %s%%", arg);
        };
    }

    /** A fluid's name in the middle of a sentence. */
    public static Component fluid(int ordinal) {
        Fluid[] all = Fluid.values();
        return ordinal < 0 || ordinal >= all.length ? Component.empty() : fluid(all[ordinal]);
    }

    public static Component fluid(Fluid f) {
        return switch (f) {
            case WATER -> Txt.of("fluid.water", "water");
            case STEAM -> Txt.of("fluid.steam", "steam");
            case CRUDE -> Txt.of("fluid.crude", "oil");
            case VAPOR -> Txt.of("fluid.vapor", "vapor");
            case ACID -> Txt.of("fluid.acid", "acid");
            case HEAVY -> Txt.of("fluid.heavy", "heavy oil");
            case LIGHT -> Txt.of("fluid.light", "light oil");
            case GREASE -> Txt.of("fluid.grease", "grease");
            case DRY_STEAM -> Txt.of("fluid.dry_steam", "dry steam");
            case HOT_WATER -> Txt.of("fluid.hot_water", "hot water");
            case LAVA -> Txt.of("fluid.lava", "lava");
        };
    }

    /** A fluid's name by itself. */
    public static Component fluidTitle(Fluid f) {
        return switch (f) {
            case WATER -> Txt.of("fluid.water.title", "Water");
            case STEAM -> Txt.of("fluid.steam.title", "Steam");
            case CRUDE -> Txt.of("fluid.crude.title", "Oil");
            case VAPOR -> Txt.of("fluid.vapor.title", "Vapor");
            case ACID -> Txt.of("fluid.acid.title", "Acid");
            case HEAVY -> Txt.of("fluid.heavy.title", "Heavy oil");
            case LIGHT -> Txt.of("fluid.light.title", "Light oil");
            case GREASE -> Txt.of("fluid.grease.title", "Grease");
            case DRY_STEAM -> Txt.of("fluid.dry_steam.title", "Dry steam");
            case HOT_WATER -> Txt.of("fluid.hot_water.title", "Hot water");
            case LAVA -> Txt.of("fluid.lava.title", "Lava");
        };
    }
}
