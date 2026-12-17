package io.github.pirut.microcosm;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

/**
 * What Microcosm adds that the game itself has nothing like. Each has its own switch in
 * {@code config/microcosm.properties}, and {@code vanilla_friendly=true} turns them all off at once. Shrinking, the
 * small ground with its seas and cliffs, and everything being the right size are not extras: they are always there.
 *
 * <p>What changes the small world itself is the server's to say, and a client is told with the terrain's seed, so
 * that both make the same small world. What lives in it is the server's too. What is only seen and heard is each
 * player's own choice.
 */
public enum Extras {
    VILLAGES(true, true, "villages of small houses round a well (server)"),
    CASTLES(true, true, "castles (server)"),
    PYRAMIDS(true, true, "stepped pyramids (server)"),
    TOWERS(true, true, "watchtowers with a stair inside (server)"),
    RUINS(true, true, "ruined halls (server)"),
    CAMPS(true, true, "camps of tents round a fire (server)"),
    STANDING_STONES(true, true, "rings of standing stones (server)"),
    GIANT_SWORDS(true, true, "a giant's sword stuck in the ground (server)"),
    GROWN_PLANTS(true, "the game's grass, flowers and mushrooms grown tall in small blocks; off, they stay flat and huge (server)"),
    ANIMALS(false, "small sheep, cows, pigs and chickens near small players (server)"),
    MONSTERS(false, "small zombies and spiders near small players in the dark (server)"),
    VILLAGERS(false, true, "small villagers who trade, in the villages (server)"),
    SMALL_ITEMS(true, "dropped items, arrows, snowballs and loot of a small player's own size (server)"),
    SMALL_SOUNDS(false, "ray activation, travel chimes and shorter sound range for small players (server)"),
    SMALL_RAIN(false, "large raindrops and splashes for a small player (client)"),
    FISH(false, "small fish in the small seas, only seen (client)"),
    BEES(false, "small bees over the small ground, only seen (client)"),
    GIANT_STEPS(false, "full-size creatures' steps thud and shake the ground for a small player (client)"),
    NIGHT_GLOW(false, true, "villages, camps and the rest glow warm at night (client)"),
    SHADOWS(false, "a small player's shadow on the small ground (client)"),
    SMALL_FALLS(false, "a small player is hurt by falls measured in small blocks: a fall off a block's edge kills; off, only full-size falls hurt (server)"),
    DEEP_SHADE(false, "under a roof of the normal world the small world lies in deeper shade than the game's own light gives a block there; off, it is exactly as bright as the normal world is (server)"),
    MACRO_FOCUS(false, "a small eye sees as through a macro lens: sharp close up, the giant world far behind it soft; what is looked at comes into focus (client)"),
    WIDE_LENS(false, "a small eye's view is wider, so what is near stands taller (client)"),
    LOOMING_HAZE(false, "big things pale into the air with distance for a small eye, and loom (client)"),
    DUST_MOTES(false, "motes of dust drift past a small eye (client)"),
    LENS_EDGES(false, false, false, "the edges of a small eye's picture bend and darken as a lens's do; starts off (client)");

    /** Whether client and server must agree on it: a client goes by what its server says. */
    private final boolean shared;
    /**
     * Taken out for now: never on, and not in the settings file. The things somebody "built long ago" in the small worlds
     * (villages, castles, towers and the rest, with their villagers and lamplight) are out of the first release at JR's
     * word (2026-12-10): the small worlds are the land itself. The code is kept, should they come back.
     */
    private final boolean retired;
    /** Whether it is on until the settings file says otherwise. */
    private final boolean startsOn;
    private final String note;

    Extras(boolean shared, String note) { this(shared, false, note); }

    Extras(boolean shared, boolean retired, String note) { this(shared, retired, true, note); }

    Extras(boolean shared, boolean retired, boolean startsOn, String note) {
        this.shared = shared;
        this.retired = retired;
        this.startsOn = startsOn;
        this.note = note;
    }

    private String key() { return name().toLowerCase(Locale.ROOT); }

    private static final int OWN = load();
    /** What the server a client is on has on, once it has said; less than nothing before that. */
    private static volatile int told = -1;

    private static int load() {
        Path file = Path.of("config", "microcosm.properties");
        Properties properties = new Properties();
        boolean read = false;
        try {
            if (Files.isRegularFile(file)) {
                try (Reader in = Files.newBufferedReader(file)) {
                    properties.load(in);
                    read = true;
                }
            }
        } catch (IOException | RuntimeException failure) {
            Microcosm.LOGGER.warn("Microcosm's settings in {} cannot be read; everything is on", file, failure);
        }
        boolean plain = Boolean.parseBoolean(properties.getProperty("vanilla_friendly", "false").trim());
        int flags = 0;
        boolean complete = read;
        for (Extras extra : values()) {
            if (extra.retired) continue;
            String set = properties.getProperty(extra.key());
            if (set == null) complete = false;
            if (!plain && (set == null ? extra.startsOn : Boolean.parseBoolean(set.trim()))) flags |= 1 << extra.ordinal();
        }
        if (!complete) {
            // Written afresh with what was set kept, so that a switch added in a later version shows up in the file.
            try {
                if (file.getParent() != null) Files.createDirectories(file.getParent());
                StringBuilder text = new StringBuilder("# Microcosm: what it adds that the game itself has nothing like. Read when the game starts.\n");
                text.append("# vanilla_friendly=true turns all of these off at once, whatever they say.\n");
                text.append("vanilla_friendly=").append(plain).append("\n\n");
                for (Extras extra : values()) {
                    if (extra.retired) continue;
                    String set = properties.getProperty(extra.key());
                    text.append("# ").append(extra.note).append('\n');
                    text.append(extra.key()).append('=').append(set == null ? extra.startsOn : Boolean.parseBoolean(set.trim())).append('\n');
                }
                try (Writer out = Files.newBufferedWriter(file)) {
                    out.write(text.toString());
                }
            } catch (IOException | RuntimeException failure) {
                Microcosm.LOGGER.debug("Microcosm's settings could not be written to {}", file, failure);
            }
        }
        return flags;
    }

    /** What this game has on, for a server to tell its players. */
    public static int flags() { return OWN; }

    /** A client was told what its server has on. */
    public static void told(int flags) { told = flags; }

    /** Whether this is on here. */
    public boolean on() {
        if (retired) return false;
        int flags = shared ? told : -1;
        return ((flags < 0 ? OWN : flags) & 1 << ordinal()) != 0;
    }
}
