package io.github.pirut.bloodfeud;

import io.github.pirut.bloodfeud.feud.strategy.Tuning;
import io.github.pirut.mcmods.lib.PropertiesFile;

import java.nio.file.Path;
import java.util.Properties;

/** config/bloodfeud.properties. Read at start and updated when toggled in game. */
public final class Config {
    /** Hits a mob has to land on a player itself (after taking one from them, and living through it) to become a Brute. */
    public int hitsToRise = 3;
    /** Seconds after a mob rises because of a player before another can rise because of the same player. */
    public int riseCooldownSeconds = 90;
    /** Seconds between one player's encounters with Brutes, at least. */
    public int encounterCooldownSeconds = 150;
    /** Chance (percent) a lone Brute nearby shows up at each 10-second check once the cooldown is over. */
    public int encounterChancePercent = 25;
    /** No Brute shows up this close to the world spawn. */
    public int spawnSafeRadius = 48;
    /** Most Brute mobs in the world at once, all players together. */
    public int maxActiveBrutes = 12;
    /** Most packs in a world. When there are more, the oldest far-away pack no one has met fades. */
    public int maxPacks = 64;
    /** Tell players what the packs near them did each night. */
    public boolean announceNews = true;
    /** Show a Brute's name across the screen when it finds you or falls. Off says the same in chat. */
    public boolean showTitles = true;
    /**
     * The language Blood Feud talks to players in: auto (each player's own game language: Portuguese for any
     * Portuguese, English otherwise), en_us or pt_pt for everyone.
     */
    public String language = "auto";
    /** Hand each player a Feud Ledger the first time a Brute finds them. */
    public boolean giveLedger = true;
    /** A Brute that kills you takes your weapon and armor, fights with them, and drops them when it dies. */
    public boolean takeGear = true;
    /** Packs automatically build camps that grow into outposts, strongholds and towns as they grow stronger. */
    public boolean buildCamps = true;
    /** Blocks each builder places a minute. A crew of three at 60 puts up about three blocks a second. */
    public int campBlocksPerMinute = 60;
    /** A pack that forms after a fight withdraws this far (in blocks, at least) before it makes its home. */
    public int retreatMinDistance = 150;
    /** ...and at most this far. */
    public int retreatMaxDistance = 400;
    /** How far from its home a pack patrols, and can find you. */
    public int patrolRange = 500;
    /** Chance (percent) a pack's patrol finds you in its ground at each 10-second check once the cooldown is over. */
    public int patrolChancePercent = 20;
    /** Most seconds a mob that just rose as a Brute takes to walk off and be gone. */
    public int risenLeaveSeconds = 20;
    /** Seconds after it is gone before a risen Brute can turn up again. */
    public int risenRestSeconds = 300;

    /**
     * Packs weigh what to do each night (raid, swear a pact, kneel, trade), keep stores and remember each other and
     * you. Off plays the original feud, where raids are drawn by chance.
     */
    public boolean strategy = true;
    /** Work out the packs' decisions away from the server thread and apply them on a later tick. */
    public boolean strategyAsync = false;
    /**
     * Packs hold their ground as chunks that grow over the land, along valleys and coasts, held back by mountains,
     * rivers and stronger neighbours (TERRITORY.md); false keeps a radius round home. Needs the strategy on.
     */
    public boolean territory = true;
    /**
     * Sieges: what a pack sends after a player breaks through the blocks in its way (never containers, never with
     * mobGriefing off), and strong packs send bigger parties, with a creeper. Off unless a world turns it on.
     */
    public boolean sieges = false;
    /** Every number of the strategic layer, by name (config keys tuning.<name>). */
    public final Tuning tuning = Tuning.defaults();

    private Path file;

    static Config load(Path file) {
        Config c = new Config();
        c.file = file;
        Properties p = PropertiesFile.read(file, (f, e) -> BloodFeud.LOG.warn("Couldn't read {}: {}", f, e.toString()));
        c.hitsToRise = Math.max(1, Math.min(50, PropertiesFile.integer(p, "hitsToRise", c.hitsToRise)));
        c.riseCooldownSeconds = Math.max(0, PropertiesFile.integer(p, "riseCooldownSeconds", c.riseCooldownSeconds));
        c.encounterCooldownSeconds = PropertiesFile.integer(p, "encounterCooldownSeconds", c.encounterCooldownSeconds);
        c.encounterChancePercent = PropertiesFile.integer(p, "encounterChancePercent", c.encounterChancePercent);
        c.spawnSafeRadius = PropertiesFile.integer(p, "spawnSafeRadius", c.spawnSafeRadius);
        c.maxActiveBrutes = PropertiesFile.integer(p, "maxActiveBrutes", c.maxActiveBrutes);
        c.maxPacks = Math.max(1, PropertiesFile.integer(p, "maxPacks", c.maxPacks));
        c.announceNews = PropertiesFile.bool(p, "announceNews", c.announceNews);
        c.showTitles = PropertiesFile.bool(p, "showTitles", c.showTitles);
        String lang = p.getProperty("language", c.language).trim().toLowerCase(java.util.Locale.ROOT);
        c.language = lang.equals("en_us") || lang.equals("pt_pt") ? lang : "auto";
        c.giveLedger = PropertiesFile.bool(p, "giveLedger", c.giveLedger);
        c.takeGear = PropertiesFile.bool(p, "takeGear", c.takeGear);
        c.buildCamps = PropertiesFile.bool(p, "buildCamps", c.buildCamps);
        c.campBlocksPerMinute = Math.max(1, Math.min(1200, PropertiesFile.integer(p, "campBlocksPerMinute", c.campBlocksPerMinute)));
        c.retreatMinDistance = Math.max(0, Math.min(1500, PropertiesFile.integer(p, "retreatMinDistance", c.retreatMinDistance)));
        c.retreatMaxDistance = Math.max(c.retreatMinDistance, Math.min(1500, PropertiesFile.integer(p, "retreatMaxDistance", c.retreatMaxDistance)));
        c.patrolRange = Math.max(0, Math.min(2000, PropertiesFile.integer(p, "patrolRange", c.patrolRange)));
        c.patrolChancePercent = Math.max(0, Math.min(100, PropertiesFile.integer(p, "patrolChancePercent", c.patrolChancePercent)));
        c.risenLeaveSeconds = Math.max(3, Math.min(120, PropertiesFile.integer(p, "risenLeaveSeconds", c.risenLeaveSeconds)));
        c.risenRestSeconds = Math.max(0, PropertiesFile.integer(p, "risenRestSeconds", c.risenRestSeconds));
        c.strategy = PropertiesFile.bool(p, "strategy", c.strategy);
        c.strategyAsync = PropertiesFile.bool(p, "strategyAsync", c.strategyAsync);
        c.territory = PropertiesFile.bool(p, "territory", c.territory);
        c.sieges = PropertiesFile.bool(p, "sieges", c.sieges);
        for (String key : p.stringPropertyNames()) {
            if (!key.startsWith("tuning.")) continue;
            String name = key.substring("tuning.".length());
            try {
                if (!c.tuning.set(name, Double.parseDouble(p.getProperty(key).trim()))) {
                    BloodFeud.LOG.warn("Blood Feud: unknown setting {} in {}", key, file);
                }
            } catch (NumberFormatException e) {
                BloodFeud.LOG.warn("Blood Feud: {} in {} is not a number", key, file);
            }
        }
        c.save();
        return c;
    }

    /** Writes current settings back to config/bloodfeud.properties. */
    public void save() {
        if (file == null) return;
        String text = """
                # Blood Feud settings. Delete a line to get its default back.

                # A mob that lands this many hits on you, takes a hit from you, and is still standing 10 seconds later
                # rises as a Brute (1 to 50). Only its own fight counts. (Replaces killsToRise.)
                hitsToRise=%d
                # Seconds after a mob rises because of you before another can (keeps busy nights from flooding the world).
                riseCooldownSeconds=%d
                # Seconds between one player's encounters with Brutes, at least.
                encounterCooldownSeconds=%d
                # Chance (percent) a lone Brute nearby shows up at each 10-second check once the cooldown is over.
                encounterChancePercent=%d
                # No Brute shows up this close (in blocks) to the world spawn.
                spawnSafeRadius=%d
                # Most Brute mobs in the world at once, all players together.
                maxActiveBrutes=%d
                # Most packs in a world. When there are more, the oldest far-away pack no one has met fades.
                maxPacks=%d
                # Tell players what the packs near them did each night.
                announceNews=%b
                # Show a Brute's name across the middle of the screen when it finds you or falls.
                # false keeps the screen clear and says the same in chat.
                showTitles=%b
                # The language Blood Feud speaks: auto (each player's game language; Portuguese for any Portuguese,
                # English for the rest), en_us or pt_pt for everyone.
                language=%s
                # Hand each player a Feud Ledger (a book about the packs they know) the first time a Brute finds them.
                giveLedger=%b
                # A Brute that kills you takes your best weapon and your armor, fights with them, and drops them when you kill it.
                # (Not with the keepInventory game rule.)
                takeGear=%b
                # Packs build camps that grow into outposts, strongholds and towns as they grow stronger.
                buildCamps=%b
                # Pack mobs build their settlements in front of you (out of sight, they're built off screen).
                # Blocks each builder places a minute (1 to 1200).
                campBlocksPerMinute=%d
                # A pack doesn't settle where you fought it: it withdraws this many blocks (from the min to the max)
                # and makes its home and camp there. Packs that already have a home keep it.
                retreatMinDistance=%d
                retreatMaxDistance=%d
                # How far from its home (in blocks) a pack patrols. A patrol can find you anywhere in that ground.
                patrolRange=%d
                # Chance (percent) a pack's patrol finds you in its ground at each 10-second check once the cooldown is
                # over. A patrol with a Brute that is hunting you always does.
                patrolChancePercent=%d
                # A mob that rises as a Brute walks off and is gone within this many seconds (3 to 120).
                risenLeaveSeconds=%d
                # Seconds after it is gone before it can turn up again.
                risenRestSeconds=%d

                # Packs weigh what to do each night (raid, swear a pact, kneel, trade), keep stores of food, water,
                # stone and ore from their ground, and remember each other and you. false plays the original feud.
                strategy=%b
                # Work the packs' decisions out away from the server thread (applied a tick later).
                strategyAsync=%b
                # Packs hold their ground as chunks that grow over the land, along valleys and coasts, held back by
                # mountains, rivers and stronger neighbours, with markers at their borders. false keeps a radius.
                territory=%b
                # Sieges (off unless you turn them on). The mobs a pack sends after you break through the blocks in
                # their way when they can't reach you: wood, glass and stone for a camp's pack, deepslate for an
                # Outpost's, iron for a Stronghold's, anything short of obsidian for a Town's. Blocks drop as if mined. They never
                # break chests or anything else that holds something, and do nothing with the mobGriefing game rule
                # off. Stronger packs also send bigger patrols, and from a Stronghold up a creeper comes along and
                # blows itself up at your wall (an explosion does break chests, and spills what was in them).
                sieges=%b

                # Strategic layer tuning (advanced). Every number the packs decide by; see the Blood Feud README.
                """.formatted(hitsToRise, riseCooldownSeconds, encounterCooldownSeconds, encounterChancePercent, spawnSafeRadius,
                maxActiveBrutes, maxPacks, announceNews, showTitles, language, giveLedger, takeGear, buildCamps, campBlocksPerMinute,
                retreatMinDistance, retreatMaxDistance, patrolRange, patrolChancePercent, risenLeaveSeconds, risenRestSeconds,
                strategy, strategyAsync, territory, sieges);
        StringBuilder tuned = new StringBuilder(text);
        for (java.util.Map.Entry<String, Double> e : tuning.values().entrySet()) {
            double v = e.getValue();
            tuned.append("tuning.").append(e.getKey()).append('=')
                    .append(v == Math.rint(v) && Math.abs(v) < 1e9 ? Long.toString((long) v) : Double.toString(v)).append('\n');
        }
        text = tuned.toString();
        PropertiesFile.writeText(file, text, (f, e) -> BloodFeud.LOG.warn("Couldn't write {}: {}", f, e.toString()));
    }
}
