package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.rail.Mood;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.machine.Txt;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.Level;

/** What trains and posts have to say, in plain words. What the player should see to is yellow. */
final class RailWords {
    /** First names for stations, so a new one can be told from the others before the player thinks of something. */
    private static final String[] NAMES = {"Mill Bend", "Coal Yard", "Long Platform", "Copper End", "Three Oaks", "Old Quarry", "Ferry Lane", "High Bank",
            "Sand Pits", "Kiln Street", "North Gate", "Low Field", "Tin Market", "Hollow Hill", "Bridge Foot", "Lamp Corner", "Goat Crossing", "Salt Shed",
            "Wheel House", "Clay Banks", "Far Side", "Stone Steps", "Barrel Row", "Windy Gap", "Mossy Wall", "Frog Pond", "Iron Arch", "Short Stop",
            "Beacon View", "Potter's Halt", "Dry Well", "Ash Lane"};

    static String name(BlockPos pos) {
        long h = pos.asLong() * 0x9E3779B97F4A7C15L;
        return NAMES[(int) ((h >>> 40) % NAMES.length)];
    }

    /** Which world a train is in, for somebody in another one. */
    static MutableComponent in(@Nullable RailWorld w) {
        if (w == null) return Txt.of("train.in_none", "In a world that is not there any more");
        if (w.level.dimension() == Level.NETHER) return Txt.of("train.in_nether", "In the Nether");
        if (w.level.dimension() == Level.OVERWORLD) return Txt.of("train.in_overworld", "In the Overworld");
        return Txt.of("train.in_other", "In another world: %s", w.level.dimension().location().getPath().replace('_', ' '));
    }

    /** What a train is doing. */
    static MutableComponent status(Train t) {
        String to = t.stops().isEmpty() ? "" : t.stops().get(Math.min(t.stop(), t.stops().size() - 1)).station;
        Mood m = t.mood();
        String who = t.behind() == null ? "" : t.behind().name;
        return switch (m) {
            case PARKED -> Txt.of("train.parked", "Parked");
            case DRIVEN -> Txt.of("train.driven", "Somebody is driving");
            case ROLLING -> Txt.of("train.rolling", "On the way to %s", to);
            case LOADING -> leaves(t);
            case TRACK_TAKEN -> who.isEmpty() ? Txt.of("train.taken_track", "Waiting for the track ahead") : Txt.of("train.taken_by", "Waiting for %s to clear the track", who);
            case LETTING_BY -> Txt.of("train.letting", "Waiting: another train has to get by first");
            case HELD -> Txt.of("train.held", "Held by a signal that is switched to red");
            case STATION_FULL -> Txt.of("train.full", "Waiting for a free place at %s", to);
            case NO_STATION -> todo(Txt.of("train.no_station", "There is no station called %s", to));
            case NO_WAY -> todo(Txt.of("train.no_way", "No way to %s. Look for gaps, signals that only show the other way, and which way its post faces", to));
            case NO_ROUTE -> todo(Txt.of("train.no_route", "Has no route yet"));
            case NO_ENGINE -> todo(Txt.of("train.no_engine", "Needs an engine"));
            case NO_FUEL -> todo(Txt.of("train.no_fuel", "Out of fuel. It crawls to %s", to));
            case BROKEN_TRACK -> todo(Txt.of("train.broken", "A rail under it is missing"));
            case TOO_LONG -> todo(Txt.of("train.too_long", "Too long for this loop"));
        };
    }

    private static MutableComponent leaves(Train t) {
        if (t.stops().isEmpty() || t.stops().size() == 1) return Txt.of("train.loading", "At the station");
        Stop s = t.stops().get(Math.min(t.stop(), t.stops().size() - 1));
        return switch (s.leave) {
            case FULL -> Txt.of("train.until_full", "Loading until it is full");
            case EMPTY -> Txt.of("train.until_empty", "Unloading until it is empty");
            case TIME -> Txt.of("train.until_time", "Stopping for %s seconds", s.seconds);
            case QUIET -> Txt.of("train.until_quiet", "Loading. Leaves %s seconds after the last item", s.seconds);
            case SIGNAL -> Txt.of("train.until_signal", "Waiting for a signal at the post");
        };
    }

    static Component station(RailGraph.Station s) {
        if (s == null || s.cell() == null) return todo(Txt.of("post.no_rail", "Needs a rail right beside it"));
        if (s.cell().junction()) return todo(Txt.of("post.junction", "Trains can't stop where tracks meet. Move it along the track"));
        if (s.here() != null) return Txt.of("post.here", "%s: %s", s.here().name, status(s.here()));
        int n = s.booked().size();
        return n == 0 ? Txt.of("post.free", "%s. No train on its way", s.name) : Txt.of("post.coming", "%s. %s on the way: %s", s.name, n, s.booked().get(0).name);
    }

    static Component signal(RailGraph.Signal s) {
        if (s == null || s.cell() == null) return todo(Txt.of("post.no_rail", "Needs a rail right beside it"));
        if (s.shut) return Txt.of("signal.shut", "Switched to red");
        String who = s.section() == null || s.section().trains().isEmpty() ? "" : s.section().trains().get(0).name;
        return switch (s.light) {
            case GREEN -> Txt.of("signal.green", "Green: the track behind it is free");
            case AMBER -> who.isEmpty() ? Txt.of("signal.amber", "Amber: free, but not every way out is") : Txt.of("signal.claimed", "Amber: kept free for %s", who);
            case RED -> who.isEmpty() ? Txt.of("signal.red", "Red: a train couldn't get out again") : Txt.of("signal.red_by", "Red: %s is there", who);
        };
    }

    private static MutableComponent todo(MutableComponent c) {
        return c.withStyle(ChatFormatting.YELLOW);
    }

    private RailWords() {}
}
