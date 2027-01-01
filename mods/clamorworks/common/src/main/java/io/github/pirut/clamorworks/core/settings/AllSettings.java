package io.github.pirut.clamorworks.core.settings;

import io.github.pirut.clamorworks.core.settings.Setting.Choice;
import io.github.pirut.clamorworks.core.settings.Setting.Holds;
import io.github.pirut.clamorworks.core.settings.Setting.Side;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Every setting there is, in the order the screen and the files show them. A new one is a row here and nothing else: the settings screen, the
 * command, the file with its comments and the check on what players send all come from it. Ask it with {@code AllSettings.SWARM.number()}.
 *
 * <p>Texts are plain English sentences without a full stop at the end; {@code tools/gen/data.py} collects them for the language file, so
 * each row has to keep its id, name and line as plain strings in this order.
 */
public final class AllSettings {
    private static final Map<String, Setting> ALL = new LinkedHashMap<>();
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

    // ---- the world's: the Skarn

    public static final Setting SKARN = add(Setting.onOff(Side.WORLD, Holds.AT_ONCE,
            "skarn", "Skarn", "Loud works wake the Skarn. Without them there are no new nests, and the old ones never wake", true));
    public static final Setting SWARM = add(Setting.number(Side.WORLD, Holds.AT_ONCE,
            "swarm", "Size of attacks", "How many Skarn come, compared to normal: 0.5 is half as many, 2 twice as many", 1, 0, 5, 0.1));
    public static final Setting SWARM_CAP = add(Setting.whole(Side.WORLD, Holds.AT_ONCE,
            "swarm_cap", "Most Skarn at once", "The most Skarn that are out for an attack at any one time. Lower it if the server can't keep up", 800, 0, 3000, 50));

    public static final Setting COLOSSUS = add(Setting.number(Side.WORLD, Holds.AT_ONCE,
            "colossus", "Strength of the Colossus", "How much the Colossus of a Mother Seam stands and how hard he hits, compared to normal", 1, 0.25, 4, 0.25));
    public static final Setting SEAM_DAYS = add(Setting.whole(Side.WORLD, Holds.AT_ONCE,
            "seam_days", "Days until the next Mother Seam", "After a Colossus has fallen, the Nether grows a new Mother Seam in that region after so many days of the game", 20, 1, 1000, 1));
    public static final Setting STONE_GUARDS = add(Setting.whole(Side.WORLD, Holds.AT_ONCE,
            "stone_guards", "Stone Guards of a team", "The most Stone Guards a team can have awake at one time. A Monolith counts as three", 12, 0, 200, 1));

    // ---- machines

    public static final Setting REACTOR_BLAST = add(Setting.onOff(Side.WORLD, Holds.AT_ONCE,
            "reactor_blast", "Reactors blow up", "An ember reactor that cracks blows up what is built round it. Else it only burns who stands near", false));

    // ---- trains

    public static final Setting TRAIN_CHUNKS = add(Setting.choice(Side.WORLD, Holds.AT_ONCE,
            "train_chunks", "Land kept loaded for trains", "Where trains keep the land loaded. They run on either way", "stations",
            new Choice("never", "Never", "nowhere"),
            new Choice("stations", "At stations", "where one is loading or about to arrive"),
            new Choice("always", "Always", "all along its way")));
    public static final Setting TRAIN_CHUNK_CAP = add(Setting.whole(Side.WORLD, Holds.AT_ONCE,
            "train_chunk_cap", "Most land for trains", "The most chunks kept loaded for trains in each dimension. A station takes 25 to 40", 400, 0, 2000, 10));

    // ---- drones

    public static final Setting DRONE_CHUNK_CAP = add(Setting.whole(Side.WORLD, Holds.AT_ONCE,
            "drone_chunk_cap", "Most land for drones", "The most chunks kept loaded in each dimension while drones build what was planned from the map. One tower takes 49", 200, 0, 2000, 10));

    // ---- each player's own: sound

    public static final Setting HUM = add(Setting.number(Side.OWN, Holds.AT_ONCE,
            "hum", "Loudness of what runs", "How loud machines, belts, trains and drones hum, compared to normal. 0 is silent. The game's own sliders count as well", 1, 0, 1, 0.05));
    public static final Setting HUM_VOICES = add(Setting.whole(Side.OWN, Holds.AT_ONCE,
            "hum_voices", "Most running sounds", "The most machines, or groups of the same machine, that are heard at once. The nearest and loudest come first", 32, 4, 32, 2));

    // ---- each player's own: which alerts they hear of. "tell_" and the kind of alert, see world.Works

    static {
        tell("tell_attacked", "Note: under attack", "A note in the corner when something of yours is attacked");
        tell("tell_destroyed", "Note: destroyed", "A note in the corner when something of yours is destroyed");
        tell("tell_no_power", "Note: too little power", "A note in the corner when a power network has been short for a while");
        tell("tell_no_ammo", "Note: out of ammunition", "A note in the corner when a turret has nothing left to fire");
        tell("tell_no_fuel", "Note: out of fuel", "A note in the corner when a train or a boiler has run out of fuel");
        tell("tell_train_stuck", "Note: train stuck", "A note in the corner when a train can't go on");
        tell("tell_alarm", "Note: alarms", "A note in the corner when an alarm you have built goes off");
        tell("tell_train_attacked", "Note: train under attack", "A note in the corner when Skarn are at one of your trains");
        tell("tell_badly_hurt", "Note: about to break", "A note in the corner when something of yours is so badly hurt that it will break soon");
        tell("tell_at_portal", "Note: waiting at a portal", "A note in the corner when a train waits long to go through a portal");
        tell("tell_drones_short", "Note: drones can't find", "A note in the corner when drones look for something that nobody has");
    }

    /** A group of values that fit together. What it doesn't name it leaves alone. */
    public record Preset(String id, String name, String line, Map<String, String> values) {
        /** Whether everything is as it says; {@code now} by id. */
        public boolean fits(Map<String, String> now) {
            return values.entrySet().stream().allMatch(e -> e.getValue().equals(now.get(e.getKey())));
        }
    }

    public static final List<Preset> PRESETS = List.of(
            preset("peaceful", "Peaceful", "A factory and nothing else: no Skarn at all", false, 1, 800, false),
            preset("calm", "Calm", "Half as many Skarn, and never very many at once", true, 0.5, 300, false),
            preset("normal", "Normal", "As it is meant to be played", true, 1, 800, false),
            preset("brutal", "Brutal", "Nearly twice as many, and reactors blow up", true, 1.8, 1500, true),
            preset("swarm", "Swarm", "Three times as many, up to three thousand at once. For strong walls and strong computers", true, 3, 3000, true));

    private static Preset preset(String id, String name, String line, boolean skarn, double swarm, int cap, boolean blast) {
        return new Preset(id, name, line, Map.of(SKARN.id, SKARN.from(skarn ? 1 : 0), SWARM.id, SWARM.from(swarm), SWARM_CAP.id, SWARM_CAP.from(cap), REACTOR_BLAST.id, REACTOR_BLAST.from(blast ? 1 : 0)));
    }

    private static void tell(String id, String name, String line) {
        add(Setting.onOff(Side.OWN, Holds.AT_ONCE, id, name, line, true));
    }

    private static Setting add(Setting s) {
        if (ALL.putIfAbsent(s.id, s) != null) throw new IllegalStateException("two settings called " + s.id);
        return s;
    }

    /** All of one side, in order. */
    public static List<Setting> of(Side side) {
        List<Setting> out = new ArrayList<>();
        for (Setting s : ALL.values()) if (s.side == side) out.add(s);
        return out;
    }

    /** Null if there is none of that name. */
    public static Setting find(String id) {
        return ALL.get(id);
    }

    public static Preset preset(String id) {
        for (Preset p : PRESETS) if (p.id.equals(id)) return p;
        return null;
    }

    /** Called after any change, on the thread that made it: for what has to do something about one. Values can be asked for at any time without. */
    public static void listen(Runnable listener) {
        LISTENERS.add(listener);
    }

    /**
     * Takes new values, by id, as far as they are settings of this side and make sense.
     *
     * @return what really is different now; the rest is left out
     */
    public static List<Setting> change(Side side, Map<String, String> to) {
        List<Setting> changed = new ArrayList<>();
        // By the table, not by what was sent: that may be anything
        for (Setting s : of(side)) {
            String text = s.read(to.get(s.id));
            if (text != null && s.put(text)) changed.add(s);
        }
        if (!changed.isEmpty()) for (Runnable r : LISTENERS) r.run();
        return changed;
    }

    /** What all of one side are now, by id. */
    public static Map<String, String> now(Side side) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Setting s : of(side)) out.put(s.id, s.value());
        return out;
    }

    private AllSettings() {}
}
