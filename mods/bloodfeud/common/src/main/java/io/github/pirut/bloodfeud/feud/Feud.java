package io.github.pirut.bloodfeud.feud;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import io.github.pirut.bloodfeud.feud.strategy.Grid;
import io.github.pirut.bloodfeud.feud.strategy.Plan;
import io.github.pirut.bloodfeud.feud.strategy.Profile;
import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.strategy.Strategist;
import io.github.pirut.bloodfeud.feud.strategy.Terrain;
import io.github.pirut.bloodfeud.feud.strategy.Tie;
import io.github.pirut.bloodfeud.feud.strategy.Tuning;

/**
 * Every Brute and pack in a world, and the rules for how they rise, band together, fight each other and fall.
 * Pure logic, no game classes, so it can be tested on its own. Things that happen are queued as {@link News}
 * for the game to tell players about ({@link #drainNews}).
 */
public final class Feud {
    public static final long DAY = 24000;
    /** A pack's members stay within this many blocks of its home. */
    public static final int PACK_RANGE = 500;
    /** Packs with homes this close are rivals. */
    public static final int RIVAL_RANGE = 1500;
    /** A King only rules packs this close to its own home. */
    public static final int KING_RANGE = 3000;
    /** Packs and Brutes with no player this close are asleep: they don't grow or fight. */
    public static final int AWAKE_RANGE = 2000;
    /** How far a Brute that is following a player covers in a day, on paper. */
    public static final int TRAVEL_PER_DAY = 2000;
    /** Two lone Brutes this close may meet and form a pack. */
    public static final int MEET_RANGE = 500;
    /** A pack that wakes up after sleeping plays out at most this many of the nights it missed. */
    public static final int CATCH_UP_NIGHTS = 5;
    public static final int MAX_GRUNTS = 24;
    public static final int CLASSIC_MAX_GRUNTS = 16;
    public static final int MAX_MEMBERS = 5;
    /** A Brute that has come back this many times stays dead next time. */
    public static final int MAX_RETURNS = 3;

    public final Map<UUID, Brute> brutes = new LinkedHashMap<>();
    public final Map<UUID, Pack> packs = new LinkedHashMap<>();
    /** The time of the call being played out, for pack chronicles. */
    private long clock;
    public long lastNight;
    /** When false, packs do not automatically advance settlement tiers or emit camp news. */
    public boolean campsEnabled = true;

    /** Maximum grunts per pack: 24 with settlements enabled, classic 16 when disabled. */
    public int maxGrunts() {
        return campsEnabled ? MAX_GRUNTS : CLASSIC_MAX_GRUNTS;
    }
    /**
     * How far a pack that forms withdraws from where it formed (where it fought) before it makes its home, in blocks.
     * Set from the config.
     */
    public int retreatMin = 150, retreatMax = 400;
    /** How far from its home a pack patrols, and can find a player. Set from the config. */
    public int patrolRange = PACK_RANGE;
    /** Packs keep their new homes at least this far from another pack's, where they can. */
    public static final int HOME_SPACING = 96;
    public int maxPacks = 64;
    /**
     * The strategic layer. Null plays the original feud (raids by chance, packs grow by dice). Set, awake packs weigh
     * what to do each night, keep provisions and remember each other; see {@link #strategicPhase}.
     */
    public Strategist strategist;
    public Tuning tuning = Tuning.defaults();
    /** Tonight's crowding: how many awake packs press on each one's ground. Only while a strategist is set. */
    private final Map<UUID, Integer> crowding = new HashMap<>();
    /** What the strategic phase did, by action, since this feud was made (for the lab and the Ledger). */
    public final java.util.EnumMap<Strategist.Action, Integer> strategyStats = new java.util.EnumMap<>(Strategist.Action.class);
    public int maxBrutes = 256;

    private final Random random;

    // Indexes used only while a night is being played out (see night()). Outside of it members() and vassals() scan
    // as before, because callers and tests may write Brute.pack, Brute.alive and Pack.liege directly.
    private boolean indexing;
    private Map<UUID, List<Brute>> aliveByPack;
    private Map<UUID, List<Pack>> vassalsByLiege;

    private void dirty() {
        aliveByPack = null;
        vassalsByLiege = null;
    }

    private Map<UUID, List<Brute>> aliveByPack() {
        if (aliveByPack == null) {
            Map<UUID, List<Brute>> m = new HashMap<>();
            for (Brute b : brutes.values()) if (b.alive && b.pack != null) m.computeIfAbsent(b.pack, k -> new ArrayList<>()).add(b);
            aliveByPack = m;
        }
        return aliveByPack;
    }

    private Map<UUID, List<Pack>> vassalsByLiege() {
        if (vassalsByLiege == null) {
            Map<UUID, List<Pack>> m = new HashMap<>();
            for (Pack q : packs.values()) if (q.liege != null) m.computeIfAbsent(q.liege, k -> new ArrayList<>()).add(q);
            vassalsByLiege = m;
        }
        return vassalsByLiege;
    }
    /** Built settlement left behind by a disbanded pack, waiting to be crumbled into ruins in the world. */
    /** A settlement whose pack is gone: it crumbles off screen. {@code placed} is what the pack had put down there. */
    public record AbandonedSite(UUID packId, Family family, int color, String dimension,
                                int siteX, int siteY, int siteZ, int siteFacing, int builtTier,
                                List<Integer> vassalColors, Set<String> skippedZones, Set<Long> skippedColumns,
                                Map<Long, String> placed) {
        public AbandonedSite(UUID packId, Family family, int color, String dimension, int siteX, int siteY, int siteZ,
                             int siteFacing, int builtTier, List<Integer> vassalColors, Set<String> skippedZones,
                             Set<Long> skippedColumns) {
            this(packId, family, color, dimension, siteX, siteY, siteZ, siteFacing, builtTier, vassalColors,
                    skippedZones, skippedColumns, Map.of());
        }

        public AbandonedSite {
            vassalColors = vassalColors == null ? List.of() : List.copyOf(vassalColors);
            skippedZones = skippedZones == null ? Set.of() : Set.copyOf(skippedZones);
            skippedColumns = skippedColumns == null ? Set.of() : Set.copyOf(skippedColumns);
            placed = placed == null ? Map.of() : Map.copyOf(placed);
        }
    }

    public static final int MAX_ABANDONED_SITES = 64;
    public final List<AbandonedSite> abandonedSites = new ArrayList<>();

    /**
     * Records or updates an abandoned built settlement waiting for automatic ruination.
     * If an entry for the same pack already exists (e.g. from disbanding mid-upgrade), merges the higher tier,
     * vassal banner colors, and skipped-zone sets.
     */
    public void recordAbandonedSite(AbandonedSite site) {
        if (site == null || site.builtTier() <= 0) return;
        for (int i = 0; i < abandonedSites.size(); i++) {
            AbandonedSite cur = abandonedSites.get(i);
            if (cur.packId().equals(site.packId())) {
                int mergedTier = Math.max(cur.builtTier(), site.builtTier());
                List<Integer> mergedVassals = !site.vassalColors().isEmpty() ? site.vassalColors() : cur.vassalColors();
                Set<String> mergedZones = new HashSet<>(cur.skippedZones());
                mergedZones.addAll(site.skippedZones());
                Set<Long> mergedCols = new HashSet<>(cur.skippedColumns());
                mergedCols.addAll(site.skippedColumns());
                Map<Long, String> mergedPlaced = new HashMap<>(cur.placed());
                mergedPlaced.putAll(site.placed());
                abandonedSites.set(i, new AbandonedSite(
                        cur.packId(), cur.family(), cur.color(), cur.dimension(),
                        cur.siteX(), cur.siteY(), cur.siteZ(), cur.siteFacing(), mergedTier,
                        mergedVassals, mergedZones, mergedCols, mergedPlaced));
                return;
            }
        }
        abandonedSites.add(site);
        while (abandonedSites.size() > MAX_ABANDONED_SITES) abandonedSites.remove(0);
    }

    private final List<News> news = new ArrayList<>();

    /** Where a player is right now. */
    public record PlayerSpot(UUID id, String dimension, int x, int z) {
    }

    /** Names the place a pack forms at. */
    public interface Places {
        String name(Random random, String dimension, int x, int z);
    }

    public Feud(Random random) {
        this.random = random;
    }

    public Random random() {
        return random;
    }

    public List<News> drainNews() {
        List<News> out = new ArrayList<>(news);
        news.clear();
        return out;
    }

    // ---------------------------------------------------------------- looking things up

    public Brute brute(UUID id) {
        return id == null ? null : brutes.get(id);
    }

    public Pack pack(UUID id) {
        return id == null ? null : packs.get(id);
    }

    public Pack packOf(Brute b) {
        return b == null ? null : pack(b.pack);
    }

    /** Living Brutes in a pack, its Boss first. */
    public List<Brute> members(Pack p) {
        List<Brute> out = new ArrayList<>();
        Brute boss = brute(p.boss);
        if (boss != null && boss.alive) out.add(boss);
        if (indexing) {
            List<Brute> group = aliveByPack().get(p.id);
            if (group != null) for (Brute b : group) if (!b.id.equals(p.boss)) out.add(b);
            return out;
        }
        for (Brute b : brutes.values()) if (b.alive && p.id.equals(b.pack) && !b.id.equals(p.boss)) out.add(b);
        return out;
    }

    public List<Pack> vassals(Pack p) {
        if (indexing) {
            List<Pack> got = vassalsByLiege().get(p.id);
            return got == null ? new ArrayList<>() : new ArrayList<>(got);
        }
        List<Pack> out = new ArrayList<>();
        for (Pack q : packs.values()) if (p.id.equals(q.liege)) out.add(q);
        return out;
    }

    /** The King's pack at the top of the chain this pack is in (itself if it kneels to no one). */
    public Pack top(Pack p) {
        Pack at = p;
        for (int i = 0; i < 8 && at.liege != null && packs.containsKey(at.liege); i++) at = packs.get(at.liege);
        return at;
    }

    public Rank rank(Brute b) {
        Pack p = packOf(b);
        if (p == null || !b.id.equals(p.boss)) return Rank.BRUTE;
        return vassals(p).isEmpty() ? Rank.BOSS : Rank.KING;
    }

    /** "Brute of the Mossy Ravine Pack", "King of the Rotten of the Bog Pack", "Brute". */
    public String standing(Brute b) {
        Pack p = packOf(b);
        Rank r = rank(b);
        if (p == null) return r.title;
        return r.title + " of " + p.title();
    }

    /** "Boss of the Mossy Ravine Pack", "Chefe do Clã da Ravina Musgosa". */
    public String standing(Brute b, Lang lang) {
        Pack p = packOf(b);
        Rank r = rank(b);
        return p == null ? lang.rank(r) : lang.t("standing.of", lang.rank(r), lang.clan(p));
    }

    public List<Brute> alive(String dimension, double x, double z, double radius) {
        List<Brute> out = new ArrayList<>();
        for (Brute b : brutes.values()) {
            if (b.alive && b.dimension.equals(dimension) && Math.hypot(b.x - x, b.z - z) <= radius) out.add(b);
        }
        return out;
    }

    /** The epithets living Brutes wear, so no two share one. */
    public Set<String> takenEpithets() {
        Set<String> out = new java.util.HashSet<>();
        for (Brute b : brutes.values()) if (b.alive && b.epithet != null) out.add(b.epithet);
        return out;
    }

    public Set<String> takenNames() {
        Set<String> out = new HashSet<>();
        for (Brute b : brutes.values()) if (b.alive) out.add(b.name);
        return out;
    }

    public Brute byName(String name) {
        for (Brute b : brutes.values()) if (b.name.equalsIgnoreCase(name) || b.fullName().equalsIgnoreCase(name)) return b;
        return null;
    }

    /** Odds that {@code a} beats {@code b} in a fight between them. */
    public static double odds(Brute a, Brute b) {
        return 1 / (1 + Math.exp(-(a.power() - b.power()) / 3));
    }

    public double strength(Pack p) {
        double s = p.grunts * 0.5 + kitStrength(p);
        for (Brute b : members(p)) s += b.id.equals(p.boss) ? b.power() * 2 : b.power();
        for (Pack v : vassals(p)) {
            s += v.grunts * 0.25;
            Brute vb = brute(v.boss);
            if (vb != null && vb.alive) s += vb.power();
        }
        return s;
    }

    // ---------------------------------------------------------------- things players do

    /**
     * A plain mob becomes a Brute.
     *
     * @param why      {@link Memory.Kind#ROSE} if it killed the player, {@link Memory.Kind#STOOD_GROUND} if it
     *                 fought the player and lived, or null (a pack grew one, or a command made it)
     * @param packHint the pack it was a grunt of, or null
     */
    public Brute rise(String entityType, Family family, String dimension, int x, int z, UUID player, Memory.Kind why,
                      DeathCause cause, UUID packHint, long now) {
        return rise(entityType, family, dimension, x, z, player, why, cause, packHint, now, true);
    }

    private Brute rise(String entityType, Family family, String dimension, int x, int z, UUID player, Memory.Kind why,
                       DeathCause cause, UUID packHint, long now, boolean announce) {
        clock = now;
        Brute b = new Brute(new UUID(random.nextLong(), random.nextLong()), entityType, family, dimension,
                Names.given(random, takenNames()), now);
        b.epithet = Names.epithet(random, entityType, why == Memory.Kind.ROSE ? cause : null, takenEpithets());
        Random looks = new Random(b.id.getMostSignificantBits() ^ b.name.hashCode()); // kept apart from the feud's dice
        b.size = 0.86f + looks.nextFloat() * 0.3f;
        b.look = looks.nextInt(1 << 16);
        b.level = why == Memory.Kind.ROSE ? 2 + random.nextInt(2) : 1 + random.nextInt(2);
        rollTraits(b);
        b.x = x;
        b.z = z;
        brutes.put(b.id, b);
        if (player != null && why != null) {
            Relation r = b.relation(player);
            r.met = true;
            r.remember(new Memory(why, now, cause == null ? "" : cause.key()));
            if (why == Memory.Kind.ROSE) {
                r.nemesis = true;
                r.killedPlayer++;
                b.hunting = player;
            }
        }
        Pack p = pack(packHint);
        if (p != null && p.family == family && members(p).size() < MAX_MEMBERS) {
            b.pack = p.id;
            dirty();
            p.grunts = Math.max(0, p.grunts - 1);
            if (why == Memory.Kind.ROSE) p.playerKills++;
            if (why == Memory.Kind.SAW_KILLS) felt(p, player, Tie.Event.MASSACRE_WITNESSED);
            if (why == Memory.Kind.ROSE) felt(p, player, Tie.Event.KILLED_THEM);
        }
        if (announce) {
            tell(News.Kind.ROSE, p != null && p.id.equals(b.pack) ? Msg.of("news.rose.in", nb(b), nc(p)) : Msg.of("news.rose", nb(b)), b);
        }
        trim(now, List.of());
        return b;
    }

    /** A Brute killed a player. It levels up and the player is now its Nemesis. */
    public void killedPlayer(UUID bruteId, UUID player, DeathCause cause, long now) {
        clock = now;
        Brute b = brute(bruteId);
        if (b == null) return;
        b.levelUp(1);
        Relation r = b.relation(player);
        r.met = true;
        r.nemesis = true;
        r.killedPlayer++;
        r.remember(new Memory(Memory.Kind.KILLED_PLAYER, now, cause == null ? "" : cause.key()));
        b.hunting = player;
        Pack p = packOf(b);
        if (p != null) {
            p.playerKills++;
            p.grunts = Math.min(maxGrunts(), p.grunts + 2);
            felt(p, player, Tie.Event.KILLED_THEM);
        }
    }

    /**
     * A player killed a Brute.
     *
     * @param finalBlow the kind of kill nothing comes back from (a critical hit with a blade, or lava)
     * @return whether it is dead for good
     */
    public boolean killedByPlayer(UUID bruteId, UUID player, DeathCause cause, boolean finalBlow, long now) {
        clock = now;
        Brute b = brute(bruteId);
        if (b == null || !b.alive) return true;
        if (player != null) {
            Relation r = b.relation(player);
            r.met = true;
            r.killedByPlayer++;
            Pack p = packOf(b);
            if (p != null) felt(p, player, b.id.equals(p.boss) ? Tie.Event.BOSS_KILLED : Tie.Event.MEMBER_KILLED);
        }
        boolean deathless = b.traits.contains(Trait.DEATHLESS);
        boolean fin = !deathless && (finalBlow || b.timesReturned >= MAX_RETURNS);
        die(b, cause, player, fin, now);
        return fin;
    }

    /** Records that a pack lost a grunt in the world and re-checks whether its settlement falls into ruin. */
    /**
     * A player killed the last of a pack's builders, leaving its settlement half built. Every Brute of the pack
     * remembers who did it, and the pack's story says so.
     */
    public void wreckedBuild(Pack p, UUID player, String playerName, String what, long now) {
        if (p == null || player == null) return;
        clock = now;
        for (Brute b : members(p)) {
            Relation r = b.relation(player);
            r.met = true;
            r.remember(new Memory(Memory.Kind.WRECKED_CAMP, now, ""));
        }
        p.met.add(player);
        felt(p, player, Tie.Event.WRECKED_CAMP);
        tellAt(p, News.Kind.RAID, Msg.of("news.wrecked", playerName, nc(p), new Msg.Term("tier." + what)));
    }

    public void gruntKilled(Pack p, long now) {
        if (p == null) return;
        clock = now;
        p.grunts = Math.max(0, p.grunts - 1);
        updateSettlement(p);
    }

    /** The player ran from a fight with this Brute. It gets a little stronger for driving them off. */
    public void playerFled(UUID bruteId, UUID player, long now) {
        clock = now;
        Brute b = brute(bruteId);
        if (b == null) return;
        b.levelUp(1);
        Relation r = b.relation(player);
        r.met = true;
        r.remember(new Memory(Memory.Kind.PLAYER_FLED, now, ""));
        felt(packOf(b), player, Tie.Event.THEY_FLED);
    }

    public void stole(UUID bruteId, UUID player, String item, long now) {
        clock = now;
        Brute b = brute(bruteId);
        if (b == null) return;
        b.relation(player).remember(new Memory(Memory.Kind.STOLE, now, item));
    }

    // ---------------------------------------------------------------- the night

    /**
     * Plays out a night: the dead may come back, lone Brutes band together, packs grow, Brutes challenge their
     * Bosses, rival packs raid each other and Brutes that swore revenge move toward their player. Only what is
     * near a player happens; the rest sleeps and catches up when someone comes back.
     */
    public void night(long now, List<PlayerSpot> players, Places places) {
        indexing = true;
        dirty();
        try {
            playNight(now, players, places);
        } finally {
            indexing = false;
            dirty();
        }
    }

    private void playNight(long now, List<PlayerSpot> players, Places places) {
        clock = now;
        lastNight = now;
        if (!caravans.isEmpty()) caravans(now); // what walked in the day arrives before the night's dealings
        if (pending != null) { // last night's decisions never came back: decide them here before going on
            if (strategist != null) applyStrategy(pending, pending.decide(strategist), now);
            else pending = null;
        }
        if (strategist != null) prepareStrategy(players);
        returns(now, players);
        travel(now, players);
        gather(now, players, places);
        for (Pack p : new ArrayList<>(packs.values())) {
            if (!packs.containsKey(p.id) || !awake(p, players)) continue;
            int nights = (int) Math.max(1, Math.min(CATCH_UP_NIGHTS, (now - p.lastAwake) / DAY));
            for (int i = 0; i < nights; i++) grow(p, now);
            updateSettlement(p);
            p.lastAwake = now;
            challenge(p, now);
        }
        if (strategist != null) strategicPhase(now, players, places);
        else raids(now, players);
        if (territorial()) territoryNight(players);
        for (Pack p : new ArrayList<>(packs.values())) {
            if (packs.containsKey(p.id) && awake(p, players)) updateSettlement(p);
        }
        trim(now, players);
    }

    public boolean awake(Pack p, List<PlayerSpot> players) {
        for (PlayerSpot s : players) if (p.distanceTo(s.dimension(), s.x(), s.z()) <= AWAKE_RANGE) return true;
        return false;
    }

    public boolean awake(Brute b, List<PlayerSpot> players) {
        for (PlayerSpot s : players) {
            if (b.dimension.equals(s.dimension()) && Math.hypot(b.x - s.x(), b.z - s.z()) <= AWAKE_RANGE) return true;
        }
        return false;
    }

    private void returns(long now, List<PlayerSpot> players) {
        for (Brute b : new ArrayList<>(brutes.values())) {
            if (b.alive || b.finalDeath || now - b.diedAt < DAY / 2) continue;
            if (now - b.diedAt > 6 * DAY) {
                b.finalDeath = true;
                continue;
            }
            double chance = (b.traits.contains(Trait.DEATHLESS) ? 0.9 : 0.6) - 0.15 * b.timesReturned + 0.01 * b.level;
            if (random.nextDouble() < chance) comeBack(b, now);
        }
    }

    /** A dead Brute comes back, scarred by how it died, angrier, and looking for whoever did it. */
    public void comeBack(Brute b, long now) {
        clock = now;
        b.alive = true;
        dirty();
        b.timesReturned++;
        Scar scar = (b.lastCause == null ? DeathCause.MELEE : b.lastCause).scar();
        if (!b.scars.contains(scar)) b.scars.add(scar);
        if (scar.hardened != null && random.nextBoolean()) b.addTrait(scar.hardened);
        else if (scar.haunted != null && random.nextBoolean()) b.addTrait(scar.haunted);
        if (random.nextInt(3) < 2) {
            String e = Names.scarEpithet(random, scar, takenEpithets());
            if (e != null) b.epithet = e;
        }
        b.levelUp(1 + random.nextInt(2));
        if (b.killedBy != null) {
            Relation r = b.relation(b.killedBy);
            r.remember(new Memory(Memory.Kind.WAS_KILLED, b.diedAt, b.lastCause == null ? "" : b.lastCause.key()));
            r.remember(new Memory(Memory.Kind.RETURNED, now, ""));
            b.hunting = b.killedBy;
        }
        Pack p = packOf(b);
        if (p == null || members(p).size() >= MAX_MEMBERS) { b.pack = null; dirty(); }
        else if (brute(p.boss) == null || !brute(p.boss).alive) p.boss = b.id;
        tell(News.Kind.RETURNED, Msg.of("news.returned", nb(b)), b);
    }

    private void travel(long now, List<PlayerSpot> players) {
        for (Brute b : new ArrayList<>(brutes.values())) {
            if (!b.alive || b.hunting == null) continue;
            PlayerSpot target = null;
            for (PlayerSpot s : players) if (s.id().equals(b.hunting)) target = s;
            if (target == null || !target.dimension().equals(b.dimension)) continue;
            double d = Math.hypot(target.x() - b.x, target.z() - b.z);
            if (d <= 600) continue;
            Pack p = packOf(b);
            if (p != null && b.id.equals(p.boss) && random.nextInt(3) != 0) continue; // a Boss mostly stays home
            double step = Math.min(d - 150, TRAVEL_PER_DAY);
            b.x += (int) Math.round((target.x() - b.x) / d * step);
            b.z += (int) Math.round((target.z() - b.z) / d * step);
            if (p != null && p.distanceTo(b.dimension, b.x, b.z) > PACK_RANGE) {
                leavePack(b, now);
                tell(News.Kind.HUNTING, Msg.of("news.hunting", nb(b), nc(p)), b);
            }
        }
    }

    private void gather(long now, List<PlayerSpot> players, Places places) {
        for (Brute b : new ArrayList<>(brutes.values())) {
            if (!b.alive || b.pack != null || !awake(b, players)) continue;
            if (b.hunting != null && huntingFar(b, players)) continue;
            Pack near = null;
            double best = PACK_RANGE;
            for (Pack p : packs.values()) {
                double d = p.distanceTo(b.dimension, b.x, b.z);
                if (p.family == b.family && d <= best && members(p).size() < MAX_MEMBERS) {
                    near = p;
                    best = d;
                }
            }
            if (near != null && random.nextDouble() < 0.4) {
                b.pack = near.id;
                dirty();
                b.x = near.campX();
                b.z = near.campZ();
                tell(News.Kind.JOINED, Msg.of("news.joined", nb(b), nc(near)), b);
                continue;
            }
            Brute other = null;
            for (Brute o : brutes.values()) {
                if (o != b && o.alive && o.pack == null && o.family == b.family && o.dimension.equals(b.dimension)
                        && Math.hypot(o.x - b.x, o.z - b.z) <= MEET_RANGE) {
                    other = o;
                    break;
                }
            }
            if (other != null) {
                Brute boss = b.power() >= other.power() ? b : other;
                Brute second = boss == b ? other : b;
                Pack p = form(boss, places, now, 3 + random.nextInt(3));
                second.pack = p.id;
                dirty();
                settleAway(p);
                tell(News.Kind.FORMED, Msg.of("news.formed.two", nb(boss), nb(second), nc(p), boss.name), boss, second);
            } else if (random.nextDouble() < 0.3) {
                Pack p = form(b, places, now, 2 + random.nextInt(3));
                settleAway(p);
                tell(News.Kind.FORMED, Msg.of("news.formed.one", nb(b), nc(p)), b);
            }
        }
    }

    private boolean huntingFar(Brute b, List<PlayerSpot> players) {
        for (PlayerSpot s : players) {
            if (s.id().equals(b.hunting)) {
                return !s.dimension().equals(b.dimension) || Math.hypot(s.x() - b.x, s.z() - b.z) > 600;
            }
        }
        return false;
    }

    /** Starts a pack around a Brute, at the place it stands. */
    public Pack form(Brute boss, Places places, long now, int grunts) {
        clock = now;
        Set<Integer> usedColors = new HashSet<>();
        for (Pack p : packs.values()) if (p.distanceTo(boss.dimension, boss.x, boss.z) <= RIVAL_RANGE) usedColors.add(p.color);
        int color = random.nextInt(16);
        for (int i = 0; i < 16 && usedColors.contains(color); i++) color = (color + 5) % 16;
        String place = places.name(random, boss.dimension, boss.x, boss.z);
        Pack p = new Pack(new UUID(random.nextLong(), random.nextLong()), boss.family, boss.dimension, place, color,
                boss.x, boss.z, now);
        p.boss = boss.id;
        p.grunts = Math.min(maxGrunts(), grunts);
        p.tier = SettlementTier.CAMP;
        p.stores[Resource.FOOD.ordinal()] = tuning.startProvisions;
        p.founder = boss.id;
        boss.pack = p.id;
        dirty();
        for (Map.Entry<UUID, Relation> e : boss.relations.entrySet()) if (e.getValue().met) p.met.add(e.getKey());
        packs.put(p.id, p);
        dirty();
        return p;
    }

    /**
     * A pack that just formed doesn't settle where it formed, which is where it fought: it withdraws
     * {@link #retreatMin} to {@link #retreatMax} blocks and makes its home there, keeping {@link #HOME_SPACING} from
     * other packs' homes where it can. Its members go with it. It stays {@link Pack#settling} until the game has
     * checked the ground there (see {@link #homeCandidates}); nothing is built for it until then.
     */
    public void settleAway(Pack p) {
        p.settleFromX = p.homeX;
        p.settleFromZ = p.homeZ;
        int[] best = null;
        double bestRoom = -1;
        for (int i = 0; i < 8; i++) {
            int[] at = retreatPoint(random, p.settleFromX, p.settleFromZ, Double.NaN, retreatMin, retreatMax);
            double room = roomFromOtherPacks(p, at[0], at[1]);
            if (room >= HOME_SPACING) {
                best = at;
                break;
            }
            if (room > bestRoom) {
                bestRoom = room;
                best = at;
            }
        }
        moveHome(p, best[0], best[1]);
        p.settling = true;
        p.retreatHome = true;
    }

    /** Moves a pack's home, and its members' records with it. */
    public void moveHome(Pack p, int x, int z) {
        p.homeX = x;
        p.homeZ = z;
        p.cells.clear(); // a new home: its ground grows again from there
        p.worksites.clear(); // and what it built on the old ground is left to the world
        caravans.values().removeIf(c -> c.buyer.equals(p.id)); // its caravan doesn't know the way to the new home
        settleTries.remove(p.id);
        for (Brute b : members(p)) {
            b.x = p.campX();
            b.z = p.campZ();
        }
    }

    /** How far {@code (x, z)} is from the nearest other pack's home in {@code p}'s dimension. */
    public double roomFromOtherPacks(Pack p, int x, int z) {
        double room = Double.POSITIVE_INFINITY;
        for (Pack o : packs.values()) {
            if (o == p || !o.dimension.equals(p.dimension)) continue;
            room = Math.min(room, Math.hypot(o.campX() - x, o.campZ() - z));
        }
        return room;
    }

    /**
     * A point between {@code min} and {@code max} blocks from {@code (fromX, fromZ)}: in the direction {@code angle}
     * (radians, give or take 45 degrees), or any direction when it is NaN.
     */
    public static int[] retreatPoint(Random random, int fromX, int fromZ, double angle, int min, int max) {
        int lo = Math.max(0, Math.min(min, max)), hi = Math.max(min, max);
        double a = Double.isNaN(angle) ? random.nextDouble() * Math.PI * 2 : angle + (random.nextDouble() - 0.5) * Math.PI / 2;
        double d = lo + random.nextDouble() * (hi - lo);
        return new int[]{fromX + (int) Math.round(Math.cos(a) * d), fromZ + (int) Math.round(Math.sin(a) * d)};
    }

    /**
     * Places a settling pack could make its home, best first: the one it picked, then others between
     * {@link #retreatMin} and {@link #retreatMax} from where it formed, round the compass. The game takes the first
     * with dry, level ground that no other pack holds. The same pack always gets the same list.
     */
    public List<int[]> homeCandidates(Pack p, int count) {
        List<int[]> out = new ArrayList<>();
        out.add(new int[]{p.homeX, p.homeZ});
        Random r = new Random(p.id.getLeastSignificantBits() ^ 0x5EEDL);
        double start = Math.atan2(p.homeZ - p.settleFromZ, p.homeX - p.settleFromX);
        for (int i = 1; i < count; i++) {
            // Round the compass from the first pick, alternating sides, at a fresh distance each time.
            double a = start + Math.PI * 2 * ((i + 1) / 2) / count * (i % 2 == 0 ? -1 : 1);
            int lo = Math.min(retreatMin, retreatMax), hi = Math.max(retreatMin, retreatMax);
            double d = lo + r.nextDouble() * (hi - lo);
            out.add(new int[]{p.settleFromX + (int) Math.round(Math.cos(a) * d), p.settleFromZ + (int) Math.round(Math.sin(a) * d)});
        }
        return out;
    }

    /** The pack has made its home at {@code (x, z)}: it builds there from now on. */
    public void settle(Pack p, int x, int z) {
        moveHome(p, x, z);
        p.settling = false;
    }

    /** Whether {@code (x, z)} in {@code dimension} is in the ground a pack patrols. */
    public boolean inTerritory(Pack p, String dimension, double x, double z) {
        if (territorial() && p.cells.size() > 1) { // its ground as it holds it (TERRITORY.md)
            return p.dimension.equals(dimension) && p.cells.contains(io.github.pirut.bloodfeud.feud.territory.Territory.key(
                    homeCell((int) Math.floor(x)), homeCell((int) Math.floor(z))));
        }
        return p.distanceTo(dimension, x, z) <= patrolRange;
    }

    /** The pack whose ground holds a place, or null (TERRITORY.md; with territory off, none). */
    public Pack holder(String dimension, double x, double z) {
        if (!territorial()) return null;
        long k = io.github.pirut.bloodfeud.feud.territory.Territory.key(homeCell((int) Math.floor(x)), homeCell((int) Math.floor(z)));
        for (Pack p : packs.values()) if (p.dimension.equals(dimension) && p.cells.contains(k)) return p;
        return null;
    }

    /**
     * The pack whose patrol a hunting Brute comes with: its own, when the player is in that pack's ground (and the
     * pack isn't on the move). Null when it comes on its own. Which pack is nearest the player doesn't matter.
     */
    public Pack patrolFor(Brute hunter, String dimension, double x, double z) {
        Pack p = packOf(hunter);
        if (p == null || p.settling || !inTerritory(p, dimension, x, z)) return null;
        return p;
    }

    /**
     * Who leads a pack's patrol to a player: a Brute hunting that player first, then its Nemesis, then one that has
     * met the player, then the strongest. The Boss stays home unless the pack has no one else.
     *
     * @param free whether a Brute can go out now (not already out, not resting)
     */
    public Brute patrolLeader(Pack p, UUID player, java.util.function.Predicate<Brute> free) {
        Brute best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Brute b : members(p)) {
            if (!b.alive || !free.test(b)) continue;
            Relation r = b.relations.get(player);
            int score = b.level;
            if (player.equals(b.hunting)) score += 1000;
            else if (r != null && r.nemesis) score += 500;
            else if (r != null && r.met) score += 100;
            // The Boss stays home while the pack has someone else, unless it is the one hunting this player.
            if (b.id.equals(p.boss) && !player.equals(b.hunting)) score -= 10_000;
            if (score > bestScore) {
                bestScore = score;
                best = b;
            }
        }
        return best;
    }

    private void grow(Pack p, long now) {
        if (strategist != null) {
            growStrategic(p, now);
            return;
        }
        p.grunts = Math.min(maxGrunts(), p.grunts + 1 + random.nextInt(2));
        if (p.grunts >= 4 && members(p).size() < MAX_MEMBERS && random.nextDouble() < 0.15) {
            Brute boss = brute(p.boss);
            String type = boss != null ? boss.entityType : p.family.defaultType;
            Brute b = rise(type, p.family, p.dimension, p.homeX, p.homeZ, null, null, null, p.id, now, false);
            tell(News.Kind.GREW, Msg.of("news.grew", nc(p), nb(b)), b);
        }
    }

    /** Compatibility alias for {@link #updateSettlement(Pack)}. */
    public boolean advanceSettlement(Pack p) {
        return updateSettlement(p);
    }

    /**
     * Re-evaluates a pack's settlement against its current living roster, grunts, strength, and King rank:
     * advances {@code p.tier} upward when it grows past a threshold, marks {@code p.ruined = true} when its
     * numbers fall below its current tier's threshold, and restores {@code p.ruined = false} once it recovers.
     * Does nothing while {@link #campsEnabled} is false.
     */
    public boolean updateSettlement(Pack p) {
        if (!campsEnabled || p == null) return false;
        if (p.tier == null || p.tier == SettlementTier.NONE) p.tier = SettlementTier.CAMP;
        int living = members(p).size();
        double str = strength(p);
        boolean king = !vassals(p).isEmpty();
        SettlementTier sustained = SettlementTier.forPack(living, p.grunts, str, king);
        if (sustained.level > p.tier.level) {
            // With the strategic layer, numbers open the next level and stone and ore pay for it.
            SettlementTier reach = strategist == null ? sustained : affordUpgrade(p, sustained);
            if (reach.level > p.tier.level) {
                p.tier = reach;
                p.ruined = false;
                tellAt(p, News.Kind.SETTLED, settlementNews(p, reach));
                return true;
            }
        }
        if (!p.ruined) {
            if (!p.tier.sustains(living, p.grunts, str, king)) {
                p.ruined = true;
                if (strategist != null) p.alarmNight = Math.floorDiv(clock, DAY);
                tellAt(p, News.Kind.SETTLED, ruinedNews(p, p.tier));
                return true;
            }
            return false;
        }
        if (sustained.level >= p.tier.level) {
            p.ruined = false;
            tellAt(p, News.Kind.SETTLED, rebuiltNews(p, p.tier));
            return true;
        }
        return false;
    }

    /**
     * Operator helper: ratchets a pack to at least {@code target} tier, clears any ruined state, and ensures
     * its living roster of Brutes and grunts fits that tier so command-spawned settlements have a gang running them.
     */
    public SettlementTier upgradeSettlement(Pack p, SettlementTier target, long now) {
        clock = now;
        if (target == null || target == SettlementTier.NONE) target = SettlementTier.CAMP;
        if (p.tier == null || p.tier == SettlementTier.NONE) p.tier = SettlementTier.CAMP;
        boolean raised = target.level > p.tier.level;
        boolean restored = p.ruined;
        if (raised) p.tier = target;
        p.ruined = false;
        int needBrutes = Math.min(MAX_MEMBERS, Math.max(1, p.tier.minBrutes));
        int needGrunts = Math.min(maxGrunts(), p.tier.minGrunts + 4);
        Brute boss = brute(p.boss);
        String type = boss != null ? boss.entityType : p.family.defaultType;
        while (members(p).size() < needBrutes) {
            Brute b = rise(type, p.family, p.dimension, p.campX(), p.campZ(), null, null, null, p.id, now, false);
            if (p.boss == null) p.boss = b.id;
        }
        p.grunts = Math.max(p.grunts, needGrunts);
        boss = brute(p.boss);
        if (boss != null && boss.alive) {
            int minBossLevel = switch (p.tier) {
                case TOWN -> 10;
                case STRONGHOLD -> 7;
                case OUTPOST -> 4;
                default -> 2;
            };
            if (boss.level < minBossLevel) boss.level = minBossLevel;
        }
        if (raised) tellAt(p, News.Kind.SETTLED, settlementNews(p, p.tier));
        else if (restored) tellAt(p, News.Kind.SETTLED, rebuiltNews(p, p.tier));
        return p.tier;
    }

    /**
     * Operator helper: puts a pack's settlement (at {@code target} tier) into ruins and trims its numbers
     * below that tier's threshold so the ruins persist until the pack recovers.
     */
    public SettlementTier ruinSettlement(Pack p, SettlementTier target, long now) {
        clock = now;
        if (target == null || target == SettlementTier.NONE) {
            target = (p.tier == null || p.tier == SettlementTier.NONE) ? SettlementTier.CAMP : p.tier;
        }
        if (p.tier == null || target.level > p.tier.level) p.tier = target;
        List<Pack> detached = vassals(p);
        if (!detached.isEmpty()) {
            for (Pack v : detached) {
                v.liege = null;
                v.bannersDirty = true;
            }
            dirty();
            p.bannersDirty = true;
        }
        p.grunts = p.tier == SettlementTier.CAMP ? 0 : Math.min(p.grunts, Math.max(1, p.tier.minGrunts / 4));
        // If high-level Brutes would still sustain the tier via raw strength, zero grunts so it stays ruined
        int living = members(p).size();
        double str = strength(p);
        if (p.tier.sustains(living, p.grunts, str, false)
                || SettlementTier.forPack(living, p.grunts, str, false).level >= p.tier.level) {
            p.grunts = 0;
        }
        boolean newlyRuined = !p.ruined;
        p.ruined = true;
        if (newlyRuined) tellAt(p, News.Kind.SETTLED, ruinedNews(p, p.tier));
        return p.tier;
    }

    public static Msg settlementNews(Pack p, SettlementTier tier) {
        return Msg.of(switch (tier) {
            case OUTPOST -> "news.settled.outpost";
            case STRONGHOLD -> "news.settled.stronghold";
            case TOWN -> "news.settled.town";
            default -> "news.settled.camp";
        }, nc(p));
    }

    public static Msg ruinedNews(Pack p, SettlementTier tier) {
        SettlementTier t = tier == null || tier == SettlementTier.NONE ? SettlementTier.CAMP : tier;
        return Msg.of("news.ruined", nc(p), new Msg.Term("tier." + t.key));
    }

    public static Msg rebuiltNews(Pack p, SettlementTier tier) {
        SettlementTier t = tier == null || tier == SettlementTier.NONE ? SettlementTier.CAMP : tier;
        return Msg.of("news.rebuilt", nc(p), new Msg.Term("tier." + t.key));
    }

    private void challenge(Pack p, long now) {
        Brute boss = brute(p.boss);
        if (boss == null || !boss.alive) {
            succession(p, now);
            return;
        }
        Brute challenger = null;
        for (Brute b : members(p)) {
            if (b != boss && b.level >= boss.level + 2 && (challenger == null || b.power() > challenger.power())) challenger = b;
        }
        if (challenger == null || random.nextDouble() < 0.5) return;
        boolean won = random.nextDouble() < odds(challenger, boss);
        Brute winner = won ? challenger : boss;
        Brute loser = won ? boss : challenger;
        winner.levelUp(1);
        if (won) p.boss = winner.id;
        if (random.nextDouble() < 0.6) {
            die(loser, DeathCause.MELEE, null, false, now);
            tell(News.Kind.CHALLENGE, Msg.of("news.challenge.killed", nb(challenger), nb(boss), nc(p), loser.name), winner, loser);
        } else {
            loser.levelUp(-1);
            tell(News.Kind.CHALLENGE, Msg.of("news.challenge.kneels", nb(challenger), nb(boss), nc(p), loser.name, winner.name),
                    winner, loser);
        }
    }

    private void raids(long now, List<PlayerSpot> players) {
        List<Pack> awake = new ArrayList<>();
        for (Pack p : packs.values()) if (awake(p, players)) awake.add(p);
        java.util.Collections.shuffle(awake, random);
        Set<UUID> used = new HashSet<>();
        for (Pack a : awake) {
            if (used.contains(a.id) || !packs.containsKey(a.id)) continue;
            for (Pack b : awake) {
                if (a == b || used.contains(b.id) || !packs.containsKey(b.id)) continue;
                if (a.distanceTo(b) > RIVAL_RANGE || top(a) == top(b)) continue;
                if (random.nextDouble() >= 0.25) continue;
                used.add(a.id);
                used.add(b.id);
                raid(a, b, now);
                break;
            }
        }
    }

    /** One pack raids another. The loser bleeds, and if they are the same family the winner may swallow it. */
    public Pack raid(Pack attacker, Pack defender, long now) {
        clock = now;
        double sa = strength(attacker) * (0.75 + random.nextDouble() * 0.5);
        double sd = strength(defender) * (0.75 + random.nextDouble() * 0.5) * 1.1 * towerDefence(defender); // fighting at home
        Pack winner = sa >= sd ? attacker : defender;
        Pack loser = winner == attacker ? defender : attacker;
        double margin = Math.max(sa, sd) / Math.max(0.1, Math.min(sa, sd));
        loser.grunts = Math.max(0, loser.grunts - Math.max(1, loser.grunts / 2));
        winner.grunts = Math.max(0, winner.grunts - random.nextInt(2));
        List<Msg> text = new ArrayList<>(List.of(Msg.of("news.raid", nc(attacker), nc(defender), nc(winner))));
        List<Brute> losers = members(loser);
        losers.removeIf(x -> x.id.equals(loser.boss));
        if (!losers.isEmpty() && random.nextDouble() < 0.3) {
            Brute fallen = losers.get(random.nextInt(losers.size()));
            die(fallen, DeathCause.MELEE, null, false, now);
            text.add(Msg.of("news.raid.fell", nb(fallen)));
        }
        Brute wb = brute(winner.boss);
        if (wb != null) wb.levelUp(1);
        if (territorial()) groundTaken(territory.conquer(claimant(winner, true), claimant(loser, true), (int) Math.round(tuning.terrRaidCells)));
        boolean decisive = margin > 1.3 || loser.grunts == 0;
        if (decisive && winner.family == loser.family && winner.distanceTo(loser) <= KING_RANGE) {
            Msg told = Msg.join(text.toArray(new Msg[0]));
            loser.remember(clock, told);
            tell(News.Kind.RAID, told, wb);
            swallow(winner, loser);
            return winner;
        }
        if (decisive && winner.family != loser.family && random.nextDouble() < 0.3) {
            Brute lb = brute(loser.boss);
            if (lb != null && lb.alive) {
                die(lb, DeathCause.MELEE, null, false, now);
                text.add(Msg.of("news.raid.slain", nb(lb)));
            }
        }
        Msg told = Msg.join(text.toArray(new Msg[0]));
        loser.remember(clock, told);
        tell(News.Kind.RAID, told, wb);
        return winner;
    }

    /** The winner's King (or the winner, who becomes one) takes the loser and everything that kneels to it. */
    public void swallow(Pack winner, Pack loser) {
        Pack king = top(winner);
        if (king == top(loser)) return;
        boolean crowned = vassals(king).isEmpty();
        Pack oldLiege = loser.liege == null ? null : pack(loser.liege);
        if (oldLiege != null && oldLiege != king) oldLiege.bannersDirty = true;
        for (Pack v : vassals(loser)) {
            v.liege = king.id;
            v.bannersDirty = true;
        }
        dirty();
        loser.liege = king.id;
        dirty();
        loser.bannersDirty = true;
        king.bannersDirty = true;
        Brute kb = brute(king.boss);
        Object kingName = kb != null ? nb(kb) : nc(king);
        tell(News.Kind.SWALLOWED, Msg.of("news.kneels", nc(loser), kingName), kb);
        if (strategist != null) king.fame += tuning.fameSwallow;
        if (crowned && kb != null) tell(News.Kind.CROWNED, Msg.of("news.crowned", nb(kb),
                new Msg.Term("family." + king.family.key()), new Msg.Place(king.place)), kb);
        advanceSettlement(king);
    }

    // ---------------------------------------------------------------- deaths, leaving and keeping it small

    private void die(Brute b, DeathCause cause, UUID killer, boolean fin, long now) {
        b.alive = false;
        dirty();
        b.finalDeath = fin;
        b.diedAt = now;
        b.lastCause = cause;
        b.killedBy = killer;
        Pack p = packOf(b);
        if (p != null && b.id.equals(p.boss)) succession(p, now);
        if (p != null && packs.containsKey(p.id)) updateSettlement(p);
    }

    private void leavePack(Brute b, long now) {
        Pack p = packOf(b);
        b.pack = null;
        dirty();
        if (p != null && b.id.equals(p.boss)) succession(p, now);
        if (p != null && packs.containsKey(p.id)) updateSettlement(p);
    }

    /** The Boss is gone: the strongest Brute takes over, or the pack breaks up. A King's packs go their own way. */
    private void succession(Pack p, long now) {
        List<Pack> vassals = vassals(p);
        List<Integer> prevVassalColors = new ArrayList<>(vassals.size());
        if (!vassals.isEmpty()) {
            for (Pack v : vassals) {
                prevVassalColors.add(v.color);
                v.liege = null;
                v.bannersDirty = true;
            }
            dirty();
            p.bannersDirty = true;
            tellAt(p, News.Kind.SPLIT, Msg.of(vassals.size() == 1 ? "news.hold.one" : "news.hold.many", nc(p), vassals.size()));
        }
        Brute next = null;
        for (Brute b : members(p)) {
            if (b.id.equals(p.boss)) continue;
            if (next == null || b.power() > next.power()) next = b;
        }
        if (next != null) {
            p.boss = next.id;
            tell(News.Kind.CHALLENGE, Msg.of("news.leads", nb(next), nc(p)), next);
            return;
        }
        Brute old = brute(p.boss);
        if (old != null && !old.alive && !old.finalDeath) {
            return; // the pack waits a while for its Boss to come back
        }
        disband(p, true, prevVassalColors);
    }

    private void disband(Pack p, boolean announce) {
        List<Integer> vassalColors = new ArrayList<>();
        for (Pack v : vassals(p)) vassalColors.add(v.color);
        disband(p, announce, vassalColors);
    }

    private void disband(Pack p, boolean announce, List<Integer> vassalColors) {
        // Something to crumble: a built settlement, or blocks a build put down before the pack fell.
        boolean built = p.builtTier > 0 && !p.builtRuined;
        if (campsEnabled && p.siteSet && (built || !p.placed.isEmpty())) {
            int tier = Math.max(p.builtTier, p.works != null ? p.works.toTier : 1);
            recordAbandonedSite(new AbandonedSite(p.id, p.family, p.color, p.dimension,
                    p.siteX, p.siteY, p.siteZ, p.siteFacing, Math.max(1, tier),
                    vassalColors, p.skippedZones, p.skippedColumns, p.placed));
        }
        packs.remove(p.id);
        dirty();
        if (p.liege != null) {
            Pack liege = pack(p.liege);
            if (liege != null) liege.bannersDirty = true;
        }
        for (Pack v : packs.values()) {
            if (p.id.equals(v.liege)) {
                v.liege = null;
                v.bannersDirty = true;
            }
        }
        for (Brute b : brutes.values()) if (p.id.equals(b.pack)) b.pack = null;
        dirty();
        if (announce) tellAt(p, News.Kind.SPLIT, Msg.of("news.scattered", nc(p)));
    }

    private void trim(long now, List<PlayerSpot> players) {
        for (Pack p : new ArrayList<>(packs.values())) {
            Brute boss = brute(p.boss);
            boolean bossGone = boss == null || boss.finalDeath || (!boss.alive && members(p).isEmpty() && now - boss.diedAt > 6 * DAY);
            if (bossGone && members(p).isEmpty()) disband(p, true);
        }
        while (packs.size() > maxPacks) {
            Pack fade = packs.values().stream().filter(p -> !awake(p, players))
                    .min(Comparator.comparing((Pack p) -> !p.met.isEmpty()).thenComparingLong(p -> p.formedAt))
                    .orElse(null);
            if (fade == null) break;
            disband(fade, false);
            tellAt(fade, News.Kind.FADED, Msg.of("news.faded", nc(fade)));
        }
        if (brutes.values().removeIf(b -> b.finalDeath && now - b.diedAt > 10 * DAY)) dirty();
        while (brutes.size() > maxBrutes) {
            Brute drop = brutes.values().stream().filter(b -> !b.alive)
                    .min(Comparator.comparingLong(b -> b.diedAt)).orElse(null);
            if (drop == null) {
                drop = brutes.values().stream().filter(b -> b.pack == null && !awake(b, players))
                        .min(Comparator.comparingLong(b -> b.risenAt)).orElse(null);
            }
            if (drop == null) break;
            brutes.remove(drop.id);
            dirty();
        }
    }

    // ---------------------------------------------------------------- the strategic layer

    /** Reads the ground round each pack's home. {@link Terrain#UNIFORM} unless the game sets one. */
    public Terrain terrain = Terrain.UNIFORM;
    /**
     * The land cell by cell for packs' ground (TERRITORY.md); null leaves territory off (packs keep the old radius).
     * Only used with the strategic layer on.
     */
    public io.github.pirut.bloodfeud.feud.territory.Territory.Ground ground;
    public final io.github.pirut.bloodfeud.feud.territory.Territory territory = new io.github.pirut.bloodfeud.feud.territory.Territory();
    /**
     * When true, a night only takes the strategic snapshot ({@link #pendingStrategy()}); the game decides away from
     * the server thread and hands the decisions back with {@link #applyStrategy}. False decides within the night.
     */
    public boolean deferStrategy;
    private PendingStrategy pending;
    /** The decisions applied at the last strategic phase, in order (dropped ones are not here). */
    public final List<Strategist.Decision> lastDecisions = new ArrayList<>();
    /** Decisions dropped because the world moved on before they could be applied (blueprint AC-21). */
    public int staleDecisions;
    /** Nights of the strategic economy each awake pack played at the last night (catching up counts each one). */
    public final Map<UUID, Integer> nightsPlayed = new HashMap<>();
    /** The most recent splits, oldest first (at most {@link #MAX_SPLITS}). */
    public final List<Split> splits = new ArrayList<>();
    public static final int MAX_SPLITS = 64;

    /** A Brute walked out of {@code from} and founded {@code founded}, driven this far, bonded or not. */
    public record Split(UUID from, UUID founded, UUID brute, double drive, boolean bonded, long night) {
    }

    /**
     * A night's strategic snapshot and the seed its decisions are drawn with. Deciding needs nothing else, so it can
     * run on any thread, and gives the same decisions wherever it runs.
     */
    public record PendingStrategy(Strategist.Snapshot snapshot, long seed, long now) {
        public List<Strategist.Decision> decide(Strategist strategist) {
            return strategist.decide(snapshot, new Random(seed));
        }
    }

    /** The snapshot waiting for its decisions, or null. */
    public PendingStrategy pendingStrategy() {
        return pending;
    }

    /** The pack's character, made from where it came from the first time it is needed. */
    public Profile profile(Pack p) {
        if (p.profile == null) {
            p.profile = Profile.seed(p.family, brute(p.boss), p.playerKills, p.id.getLeastSignificantBits());
            p.profileBoss = p.boss;
        }
        return p.profile;
    }

    /** What {@code from} feels about the pack {@code to} (made empty the first time). */
    public Tie tie(Pack from, UUID to) {
        return from.ties.computeIfAbsent(to, k -> new Tie());
    }

    /** What {@code from} feels about the player {@code player} (made empty the first time). */
    public Tie playerTie(Pack from, UUID player) {
        return from.playerTies.computeIfAbsent(player, k -> new Tie());
    }

    /** A player did something to a pack: with the strategic layer on, the pack remembers it like a deed of a pack. */
    private void felt(Pack p, UUID player, Tie.Event event) {
        if (strategist == null || p == null || player == null) return;
        playerTie(p, player).apply(event);
    }

    /** What the ground round the pack's home gives a night; average ground until the terrain has been read. */
    public double[] yields(Pack p) {
        if (territorial() && p.groundYields != null && !p.cells.isEmpty()) return p.groundYields;
        if (p.yields != null && p.yieldsX == p.homeX && p.yieldsZ == p.homeZ) return p.yields;
        double[] y = terrain == null ? null : terrain.yields(p.dimension, p.homeX, p.homeZ);
        if (y == null || y.length != Resource.COUNT) return Terrain.AVERAGE;
        p.yields = y.clone();
        p.yieldsX = p.homeX;
        p.yieldsZ = p.homeZ;
        return p.yields;
    }

    /** Most of resource {@code r} the pack can keep. */
    public double storeCap(Pack p, int r) {
        double granary = hall(p, Worksite.Kind.GRANARY) ? tuning.granaryCap : 1; // CRAFTS.md
        if (r == Resource.FOOD.ordinal()) return tuning.provisionsCap * granary;
        int level = p.tier == null ? 1 : Math.max(1, p.tier.level);
        return tuning.storeCapPerTier * level * granary;
    }

    /** Puts {@code amount} into a pack's store; what doesn't fit spoils (and is booked as going out). */
    private void credit(Pack p, int r, double amount) {
        if (!(amount > 0)) return;
        p.stores[r] += amount;
        p.inflow[r] += amount;
        double cap = storeCap(p, r);
        if (p.stores[r] > cap) {
            p.outflow[r] += p.stores[r] - cap;
            p.stores[r] = cap;
        }
    }

    // ---------------------------------------------------------------- miners (WORK.md)

    /** The resources that are dug out at the face rather than gathered straight into the stores. */
    private static final int[] DUG = {Resource.STONE.ordinal(), Resource.ORE.ordinal(), Resource.RARE_ORE.ordinal()};
    /** The most a miner carries, all resources together. */
    public static final double LOAD = 1.0;
    /** Less than this at the face is not worth a trip. */
    public static final double DIG_MIN = 0.05;

    /**
     * Whatever nobody carried home from the face, or from its worksites, is brought home off screen. Returns the food
     * its worksites gave since the last night (carried home or not), which is part of what its land feeds it.
     */
    private double settleFace(Pack p) {
        double food = p.worksFood;
        p.worksFood = 0;
        for (int r = 0; r < Resource.COUNT; r++) {
            double v = p.face[r];
            p.face[r] = 0;
            credit(p, r, v);
        }
        for (Worksite w : p.worksites) {
            for (int r = 0; r < Resource.COUNT; r++) {
                double v = w.stock[r];
                w.stock[r] = 0;
                credit(p, r, v);
            }
        }
        return food;
    }

    /** What a pack's miners should dig: what it lacks most, among what lies at its face. Null for nothing. */
    public Resource digFor(Pack p) {
        Resource best = null;
        double bestNeed = -1, bestFace = -1;
        for (int r : DUG) {
            double at = p.face[r];
            if (at < DIG_MIN) continue;
            double want = tuning.want(r);
            double need = want > 0 ? Math.max(0, want - p.stores[r]) / want : 0;
            if (need > bestNeed + 1e-12 || (Math.abs(need - bestNeed) <= 1e-12 && at > bestFace)) {
                best = Resource.values()[r];
                bestNeed = need;
                bestFace = at;
            }
        }
        return best;
    }

    /** Why its miners dig {@code r}, for the pack's mind. */
    public String digWhy(Pack p, Resource r) {
        return digWhy(p, r, Lang.english());
    }

    public String digWhy(Pack p, Resource r, Lang lang) {
        if (r == null) return lang.t("dig.nothing");
        int i = r.ordinal();
        double want = tuning.want(i);
        return p.stores[i] < want ? lang.t("dig.short", lang.resource(r), lang.num(p.stores[i]), lang.num(want))
                : lang.t("dig.most", lang.resource(r));
    }

    private static String fmt(double v) {
        return String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    /**
     * A miner digs: up to {@code amount} of {@code r} moves from the face into its load, as far as the face has it and
     * the load has room. Returns what moved.
     */
    public double dig(Pack p, UUID miner, Resource r, double amount) {
        int i = r.ordinal();
        double[] load = p.loads.computeIfAbsent(miner, k -> new double[Resource.COUNT]);
        double room = LOAD;
        for (double v : load) room -= v;
        double got = Math.max(0, Math.min(Math.min(amount, room), p.face[i]));
        p.face[i] -= got;
        load[i] += got;
        return got;
    }

    /** What a miner carries right now (a copy; zeros for none). */
    public double[] load(Pack p, UUID miner) {
        double[] load = p.loads.get(miner);
        return load == null ? new double[Resource.COUNT] : load.clone();
    }

    /** A miner got home: its load goes into the stores. Returns how much it carried. */
    public double delivered(Pack p, UUID miner) {
        double[] load = p.loads.remove(miner);
        if (load == null) return 0;
        double total = 0;
        for (int r = 0; r < Resource.COUNT; r++) {
            credit(p, r, load[r]);
            total += load[r];
        }
        return total;
    }

    /** A miner died: its load is out of the pack's hands (the game drops it). Returns it. */
    public double[] loadLost(Pack p, UUID miner) {
        double[] load = p.loads.remove(miner);
        if (load == null) return new double[Resource.COUNT];
        for (int r = 0; r < Resource.COUNT; r++) p.outflow[r] += load[r];
        return load;
    }

    /** A worker (WORKSITES.md) takes up to {@code amount} of {@code r} from its worksite's stock into its load. */
    public double take(Pack p, Worksite w, UUID worker, Resource r, double amount) {
        int i = r.ordinal();
        double[] load = p.loads.computeIfAbsent(worker, k -> new double[Resource.COUNT]);
        double room = LOAD;
        for (double v : load) room -= v;
        double got = Math.max(0, Math.min(Math.min(amount, room), w.stock[i]));
        w.stock[i] -= got;
        load[i] += got;
        return got;
    }

    /** A miner (or worker) left without dying: its load goes back to the face, and home with it the next night. */
    public void loadBack(Pack p, UUID miner) {
        double[] load = p.loads.remove(miner);
        if (load == null) return;
        for (int r = 0; r < Resource.COUNT; r++) p.face[r] += load[r];
    }

    /** Everything of {@code r} the pack has: in store, at the face and carried by its miners. */
    public static double held(Pack p, Resource r) {
        int i = r.ordinal();
        double v = p.stores[i] + p.face[i];
        for (Worksite w : p.worksites) v += w.stock[i];
        for (double[] load : p.loads.values()) v += load[i];
        return v;
    }

    /** Takes up to {@code amount} out of a pack's store; returns how much there was to take. */
    private double debit(Pack p, int r, double amount) {
        if (!(amount > 0)) return 0;
        double got = Math.min(Math.max(0, p.stores[r]), amount);
        p.stores[r] -= got;
        p.outflow[r] += got;
        return got;
    }

    private void prepareStrategy(List<PlayerSpot> players) {
        crowding.clear();
        nightsPlayed.clear();
        List<Strategist.PackView> views = new ArrayList<>();
        for (Pack p : packs.values()) {
            if (awake(p, players)) views.add(new Strategist.PackView(p.id, p.family, p.dimension, p.campX(), p.campZ(),
                    0, 0, 0, 0, p.id, null, Map.of(), null, 0, p.boss, false, null, null, 0, bossAlive(p)));
        }
        Grid grid = new Grid(tuning.crowdRange, views);
        for (Strategist.PackView v : views) crowding.put(v.id(), grid.near(v, tuning.crowdRange).size());
    }

    /**
     * One night of a strategic pack: its ground's yield (less tribute to its King), water, upkeep, then growth only as
     * far as its stores reach. Rare ore makes its Boss stronger.
     */
    private void growStrategic(Pack p, long now) {
        Tuning t = tuning;
        nightsPlayed.merge(p.id, 1, Integer::sum);
        int food = Resource.FOOD.ordinal(), water = Resource.WATER.ordinal(), stone = Resource.STONE.ordinal();
        int ore = Resource.ORE.ordinal(), rare = Resource.RARE_ORE.ordinal();
        int living = members(p).size();
        double worksFood = settleFace(p);
        double[] y = yields(p);
        // with territory, the fight for land takes the place of crowding (TERRITORY.md)
        double crowd = territorial() ? 1 : 1 + crowding.getOrDefault(p.id, 0) * t.crowd;
        double[] income = new double[Resource.COUNT];
        income[food] = t.baseIncome * y[food] / crowd;
        income[water] = t.waterIncome * y[water] / crowd;
        income[stone] = t.stoneIncome * y[stone] / crowd;
        income[ore] = t.oreIncome * y[ore] / crowd;
        income[rare] = t.rareIncome * y[rare] / crowd;
        int wood = Resource.WOOD.ordinal();
        income[wood] = t.woodIncome * y[wood] / crowd;
        // water first: short of it, the land gives half its food
        credit(p, water, income[water]);
        double thirst = t.waterPerGrunt * p.grunts + t.waterPerBrute * living;
        if (debit(p, water, thirst) + 1e-9 < thirst) income[food] *= 0.5;
        // a vassal pays its King a share of what its ground gives
        Pack king = p.liege == null ? null : top(p);
        if (king != null && king != p && packs.containsKey(king.id)) {
            double paid = 0;
            for (int r : new int[]{food, stone, ore, rare, wood}) {
                double tax = income[r] * t.tributeShare;
                income[r] -= tax;
                credit(king, r, tax);
                paid += tax;
            }
            if (paid > 0) tie(p, king.id).apply(Tie.Event.TRIBUTE_PAID);
        }
        credit(p, food, income[food]);
        credit(p, wood, income[wood]);
        for (int r : DUG) if (income[r] > 0) p.face[r] += income[r]; // dug out, to be brought home
        if (campsEnabled) { // a settlement wears out stone, ore and wood
            int level = p.tier == null ? 1 : Math.max(1, p.tier.level);
            debit(p, stone, t.stoneWear * level);
            debit(p, ore, t.oreWear * level);
            if (working()) debit(p, wood, t.woodWear * level);
        }
        worksNight(p);
        double upkeep = t.upkeepPerGrunt * p.grunts + t.upkeepPerBrute * living;
        p.netFood = income[food] + worksFood - upkeep;
        double fed = debit(p, food, upkeep);
        if (fed + 1e-9 < upkeep) { // hunger: grunts drift away
            int lost = Math.min(p.grunts, 1 + (int) Math.floor((upkeep - fed) / 2));
            p.grunts -= lost;
            if (king != null && king != p) tie(p, king.id).apply(Tie.Event.TRIBUTE_MISSED);
            return;
        }
        int want = 1 + random.nextInt(2);
        int afford = (int) Math.floor(p.stores[food] / t.costPerGrunt);
        int g = Math.max(0, Math.min(want, Math.min(maxGrunts() - p.grunts, afford)));
        p.grunts += g;
        debit(p, food, g * t.costPerGrunt);
        if (p.grunts >= 4 && living < MAX_MEMBERS && p.stores[food] >= t.broodCost && p.stores[ore] >= t.broodOre
                && random.nextDouble() < 0.15) {
            debit(p, food, t.broodCost);
            debit(p, ore, t.broodOre);
            Brute boss = brute(p.boss);
            String type = boss != null ? boss.entityType : p.family.defaultType;
            Brute b = rise(type, p.family, p.dimension, p.homeX, p.homeZ, null, null, null, p.id, now, false);
            tell(News.Kind.GREW, Msg.of("news.grew", nc(p), nb(b)), b);
        }
        Brute boss = brute(p.boss);
        if (boss != null && boss.alive && boss.level < Math.min(20, t.rareMaxLevel) && p.stores[rare] >= t.rareForLevel) {
            debit(p, rare, t.rareForLevel);
            boss.levelUp(1);
            p.remember(clock, Msg.of("news.rare_ore", nb(boss), nc(p)));
        }
    }

    /**
     * The highest settlement the pack can pay for on its way to {@code target}: each level up needs a food surplus
     * ({@link Tuning#netFoodPerTier} times the levels above a camp) and costs stone and ore
     * ({@link Tuning#stonePerTier}, {@link Tuning#orePerTier} times the level), paid as it climbs.
     */
    private SettlementTier affordUpgrade(Pack p, SettlementTier target) {
        SettlementTier at = p.tier;
        int stone = Resource.STONE.ordinal(), ore = Resource.ORE.ordinal();
        while (at.level < target.level) {
            SettlementTier next = SettlementTier.byLevel(at.level + 1);
            if (p.netFood + 1e-9 < tuning.netFoodPerTier * (next.level - 1)) break; // no surplus to feed the work
            double needStone = tuning.stonePerTier * next.level, needOre = tuning.orePerTier * next.level;
            double needWood = working() ? tuning.woodPerTier * next.level : 0; // wood counts where worksites are
            int wood = Resource.WOOD.ordinal();
            if (p.stores[stone] + 1e-9 < needStone || p.stores[ore] + 1e-9 < needOre || p.stores[wood] + 1e-9 < needWood) break;
            debit(p, stone, needStone);
            debit(p, ore, needOre);
            debit(p, wood, needWood);
            at = next;
        }
        return at;
    }

    /** Tonight's strategic phase: what each awake pack decides, then what comes of it. Replaces {@link #raids}. */
    // ---------------------------------------------------------------- territory (TERRITORY.md)

    /** Whether packs hold ground as cells: the strategic layer is on and the game reads the land. */
    public boolean territorial() {
        return strategist != null && ground != null && territoryOn;
    }

    /** The {@code territory} setting: off keeps packs' ground a radius round home, as before. */
    public boolean territoryOn = true;

    /** How far a pack's power carries over the land, in crossing cost. */
    public double power(Pack p) {
        Tuning t = tuning;
        int level = p.tier == null ? 1 : Math.max(1, p.tier.level);
        return t.terrBase + t.terrPerGrunt * p.grunts + t.terrPerBrute * members(p).size() + t.terrPerTier * (level - 1)
                + t.terrFame * p.fame;
    }

    /** Where a pack's ground grows from: its camp (or its home before it has one), as a chunk. */
    public static int homeCell(int block) {
        return Math.floorDiv(block, 16);
    }

    io.github.pirut.bloodfeud.feud.territory.Territory.Claimant claimant(Pack p, boolean awake) {
        double[] lack = new double[Resource.COUNT];
        for (int r = 0; r < Resource.COUNT; r++) {
            double want = tuning.want(r);
            lack[r] = want > 0 ? Math.max(0, Math.min(1, (want - p.stores[r]) / want)) : 0;
        }
        return new io.github.pirut.bloodfeud.feud.territory.Territory.Claimant(p.id, p.dimension, homeCell(p.campX()),
                homeCell(p.campZ()), power(p), lack, awake, p.cells);
    }

    /** Packs near players grow or give up ground; the rest hold theirs. */
    private void territoryNight(List<PlayerSpot> players) {
        List<io.github.pirut.bloodfeud.feud.territory.Territory.Claimant> all = new ArrayList<>();
        for (Pack p : packs.values()) {
            if (p.settling && !p.siteSet) continue; // on the move: no ground until it has a home
            all.add(claimant(p, awake(p, players)));
        }
        groundTaken(territory.night(ground, all));
        for (Pack p : packs.values()) ground(p);
    }

    /** What a pack's land gives on average, and the yields it makes (TERRITORY.md); null while no cell is known. */
    void ground(Pack p) {
        double[] sum = new double[Resource.COUNT];
        int n = 0;
        for (long k : p.cells) {
            io.github.pirut.bloodfeud.feud.territory.Territory.CellInfo info = territory.info(ground, p.dimension, k);
            if (info == null || info.gives() == null) continue;
            for (int r = 0; r < Math.min(Resource.COUNT, info.gives().length); r++) sum[r] += info.gives()[r];
            n++;
        }
        if (n == 0) {
            p.groundGives = p.groundYields = null;
            return;
        }
        Tuning t = tuning;
        double size = Math.max(t.terrSizeMin, Math.min(t.terrSizeMax, Math.pow(p.cells.size() / t.terrCellsRef, t.terrSizePow)));
        p.groundGives = new double[Resource.COUNT];
        p.groundYields = new double[Resource.COUNT];
        for (int r = 0; r < Resource.COUNT; r++) {
            p.groundGives[r] = sum[r] / n;
            p.groundYields[r] = p.groundGives[r] * size;
        }
    }

    /** For each pack, the packs whose land touches its own. */
    Map<UUID, Set<UUID>> borders() {
        Map<UUID, Set<UUID>> out = new HashMap<>();
        if (!territorial()) return out;
        Map<String, Map<Long, UUID>> holders = new HashMap<>();
        for (Pack p : packs.values()) {
            Map<Long, UUID> m = holders.computeIfAbsent(p.dimension, d -> new HashMap<>());
            for (long k : p.cells) m.putIfAbsent(k, p.id);
        }
        for (Pack p : packs.values()) {
            Map<Long, UUID> m = holders.get(p.dimension);
            Set<UUID> near = new HashSet<>();
            for (long k : p.cells) {
                int x = io.github.pirut.bloodfeud.feud.territory.Territory.cx(k), z = io.github.pirut.bloodfeud.feud.territory.Territory.cz(k);
                for (long nb : new long[]{io.github.pirut.bloodfeud.feud.territory.Territory.key(x + 1, z),
                        io.github.pirut.bloodfeud.feud.territory.Territory.key(x - 1, z),
                        io.github.pirut.bloodfeud.feud.territory.Territory.key(x, z + 1),
                        io.github.pirut.bloodfeud.feud.territory.Territory.key(x, z - 1)}) {
                    UUID o = m.get(nb);
                    if (o != null && !o.equals(p.id)) near.add(o);
                }
            }
            out.put(p.id, near);
        }
        return out;
    }

    /** A new pack (or one from before territory) settles into its first ground in one go, by day: up to this many cells. */
    public static final int SETTLE_IN_CELLS = 40;
    /** Below this many cells a pack hasn't settled into its ground yet. */
    public static final int SETTLED_CELLS = 20;
    /** Packs that tried to settle in, and how often: one hemmed in by water can't, and stops trying after a few. */
    private final Map<UUID, Integer> settleTries = new HashMap<>();

    /**
     * By day: packs near players with next to no ground yet take their first share at once, as far as the land read so
     * far allows (TERRITORY.md), so a pack's ground shows the first day, not a chunk at a time over a week. The rest of
     * the packs hold theirs; nothing is random. Returns whether anything changed.
     */
    public boolean settleIn(List<PlayerSpot> players) {
        if (!territorial()) return false;
        List<io.github.pirut.bloodfeud.feud.territory.Territory.Claimant> all = new ArrayList<>();
        boolean any = false;
        for (Pack p : packs.values()) {
            if (p.settling && !p.siteSet) continue;
            boolean settles = p.cells.size() < SETTLED_CELLS && awake(p, players) && settleTries.getOrDefault(p.id, 0) < 4;
            if (settles) {
                settleTries.merge(p.id, 1, Integer::sum);
                any = true;
            }
            all.add(claimant(p, settles));
        }
        if (!any) return false;
        // ground grows a ring at a time: ring after ring, until it has its share or the land stops it
        boolean changed = false;
        for (int round = 0; round < 8; round++) {
            List<io.github.pirut.bloodfeud.feud.territory.Territory.Change> changes = territory.night(ground, all, SETTLE_IN_CELLS);
            if (changes.isEmpty()) break;
            changed = true;
            groundTaken(changes);
            List<io.github.pirut.bloodfeud.feud.territory.Territory.Claimant> next = new ArrayList<>();
            for (io.github.pirut.bloodfeud.feud.territory.Territory.Claimant c : all) {
                next.add(c.awake() && c.cells().size() >= SETTLE_IN_CELLS
                        ? new io.github.pirut.bloodfeud.feud.territory.Territory.Claimant(c.id(), c.dimension(), c.homeCx(), c.homeCz(), c.power(), c.lack(), false, c.cells())
                        : c);
            }
            all = next;
        }
        for (Pack p : packs.values()) ground(p);
        return changed;
    }

    // ---------------------------------------------------------------- worksites (WORKSITES.md)

    /** The next worksite id: never reused, saved. */
    public long nextWorksite = 1;
    /** How many worksites a pack may have, by settlement level (none without a settlement). */
    static final int[] WORKSITES_BY_LEVEL = {0, 1, 2, 4, 6};
    /** A chunk must suit a kind at least this well to be worth a worksite. */
    public static final double SUITS_MIN = 0.5;
    /** Robbery and wrecks a pack has already taken to heart tonight, by player, worksite and kind of deed. */
    private final Set<String> grievedTonight = new HashSet<>();
    private long grievedNight = Long.MIN_VALUE;

    /** Whether packs build worksites: they hold ground as cells. */
    public boolean working() {
        return territorial();
    }

    public static int maxWorksites(Pack p) {
        int level = p.tier == null ? 0 : Math.max(0, Math.min(WORKSITES_BY_LEVEL.length - 1, p.tier.level));
        return WORKSITES_BY_LEVEL[level];
    }

    /** The worksite with this id, with the pack that holds it, or null. */
    public Object[] worksite(long id) {
        for (Pack p : packs.values()) for (Worksite w : p.worksites) if (w.id == id) return new Object[]{p, w};
        return null;
    }

    /** What a kind of worksite costs to start: wood, stone, food. */
    double[] siteCost(Worksite.Kind k) {
        double[] c = new double[Resource.COUNT];
        c[Resource.STONE.ordinal()] = tuning.siteStone;
        if (k == Worksite.Kind.LUMBER) c[Resource.FOOD.ordinal()] = tuning.lumberFood;
        else c[Resource.WOOD.ordinal()] = tuning.siteWood;
        return c;
    }

    private boolean affords(Pack p, double[] cost) {
        for (int r = 0; r < Resource.COUNT; r++) if (p.stores[r] + 1e-9 < cost[r]) return false;
        return true;
    }

    /** How much a pack lacks what a kind of worksite gives: 0.2 even when it lacks nothing, up to 1.2. */
    double need(Pack p, Worksite.Kind k) {
        double n = lack(p, k.gives.ordinal());
        if (k == Worksite.Kind.FISHERY) n = Math.min(1, n + 0.15 * lack(p, Resource.WATER.ordinal()));
        return 0.2 + n;
    }

    private double lack(Pack p, int r) {
        double want = tuning.want(r);
        return want > 0 ? Math.max(0, Math.min(1, (want - p.stores[r]) / want)) : 0;
    }

    /** How well a chunk suits a kind of worksite, as far as its land is known (0 if not). */
    public double suits(Pack p, long cell, Worksite.Kind k) {
        io.github.pirut.bloodfeud.feud.territory.Territory.CellInfo info = territory.info(ground, p.dimension, cell);
        return info == null ? 0 : info.suits(k.ordinal());
    }

    /** A pack's worksites' night: what they give into their stock, a pen's herd, repairs, building, a new one. */
    private void worksNight(Pack p) {
        if (!working()) return;
        Tuning t = tuning;
        int food = Resource.FOOD.ordinal(), water = Resource.WATER.ordinal(), wood = Resource.WOOD.ordinal();
        fitKit(p);
        for (Worksite w : p.worksites) {
            if (!w.whole()) {
                w.built = Math.min(1, w.built + t.buildPerNight);
                if (w.whole() && w.kind == Worksite.Kind.PEN) w.herd = Math.max(w.herd, Worksite.HERD_START);
                continue;
            }
            double s = suits(p, w.cell, w.kind), c = w.condition < 0.5 ? 0 : w.condition;
            switch (w.kind) {
                case FARM -> give(p, w, food, t.farmYield * s * c);
                case PEN -> {
                    double f = s * c * w.herd / Worksite.HERD;
                    switch (penAnimal(w)) { // cows give hides, sheep wool; pigs and chickens more food (CRAFTS.md)
                        case "cow" -> {
                            give(p, w, food, t.penYield * f);
                            w.stock[Resource.LEATHER.ordinal()] += t.penLeather * f;
                        }
                        case "sheep" -> {
                            give(p, w, food, t.penYield * f);
                            w.stock[Resource.WOOL.ordinal()] += t.penWool * f;
                        }
                        default -> give(p, w, food, t.penYield * t.penFoodOnly * f);
                    }
                    if (w.herd < Worksite.HERD) w.herd++;
                }
                default -> {
                } // halls work on the stores, below
                case FISHERY -> {
                    give(p, w, food, t.fishYield * s * c);
                    w.stock[water] += t.fishWater * s * c;
                }
                case LUMBER -> w.stock[wood] += t.lumberYield * s * c;
            }
            if (w.condition < 1) { // mended as far as the wood goes
                double amount = Math.min(t.repairPerNight, 1 - w.condition), cost = t.repairWood * amount;
                double paid = debit(p, wood, cost);
                w.condition = Math.min(1, w.condition + (cost > 0 ? amount * paid / cost : amount));
            }
        }
        craft(p);
        chooseWork(p);
        chooseHall(p);
    }

    // ---------------------------------------------------------------- crafts (CRAFTS.md)

    /** The animal a pen keeps: the one the game chose, or (in the lab, before the game sites it) by its chunk. */
    public static String penAnimal(Worksite w) {
        if (!w.variant.isEmpty()) return w.variant;
        return Math.floorMod(Long.hashCode(w.cell * 0x9E3779B97F4A7C15L), 4) < 2 ? "cow" : "sheep";
    }

    /** Whether a pack has a hall of this kind standing and at work (whole, and more than half standing). */
    public static boolean hall(Pack p, Worksite.Kind k) {
        return halls(p, k) > 0;
    }

    public static int halls(Pack p, Worksite.Kind k) {
        int n = 0;
        for (Worksite w : p.worksites) if (w.kind == k && w.whole() && w.condition >= 0.5) n++;
        return n;
    }

    /** No grunt has more than one kit of a kind: kit is lost with the grunts who carried it. */
    static void fitKit(Pack p) {
        p.armed = Math.max(0, Math.min(p.armed, p.grunts));
        p.armoured = Math.max(0, Math.min(p.armoured, p.grunts));
        p.plated = Math.max(0, Math.min(p.plated, p.armoured));
    }

    /** The halls' night: the tannery makes armour, the forge weapons and plate, as far as the stores go. */
    private void craft(Pack p) {
        Tuning t = tuning;
        int leather = Resource.LEATHER.ordinal(), wool = Resource.WOOL.ordinal(), ore = Resource.ORE.ordinal(), wood = Resource.WOOD.ordinal();
        int per = (int) Math.round(t.kitsPerNight);
        if (hall(p, Worksite.Kind.TANNERY)) {
            for (int i = 0; i < per && p.armoured < p.grunts; i++) {
                if (p.stores[leather] + 1e-9 < t.armourLeather || p.stores[wool] + 1e-9 < t.armourWool) break;
                debit(p, leather, t.armourLeather);
                debit(p, wool, t.armourWool);
                p.armoured++;
            }
        }
        if (hall(p, Worksite.Kind.FORGE)) {
            for (int i = 0; i < per && p.armed < p.grunts; i++) {
                if (p.stores[ore] + 1e-9 < t.weaponOre || p.stores[wood] + 1e-9 < t.weaponWood) break;
                debit(p, ore, t.weaponOre);
                debit(p, wood, t.weaponWood);
                p.armed++;
            }
            if (p.plated < p.armoured && p.stores[ore] + 1e-9 >= t.plateOre) { // plate over the tannery's armour
                debit(p, ore, t.plateOre);
                p.plated++;
            }
        }
    }

    /** What a grunt's kit adds to its pack's strength (0 without halls: the feud as before). */
    double kitStrength(Pack p) {
        if (p.armed == 0 && p.armoured == 0) return 0;
        int g = Math.max(0, p.grunts);
        return tuning.armedStrength * Math.min(p.armed, g) + tuning.armouredStrength * Math.min(p.armoured, g)
                + tuning.platedStrength * Math.min(p.plated, Math.min(p.armoured, g));
    }

    /** How much stronger a pack is defending at home for its towers. */
    double towerDefence(Pack p) {
        return 1 + tuning.towerDefence * Math.min(4, halls(p, Worksite.Kind.TOWER));
    }

    /** How many halls of a kind a pack may have at its level (CRAFTS.md). */
    public static int maxHalls(Pack p, Worksite.Kind k) {
        int level = p.tier == null ? 0 : p.tier.level;
        return switch (k) {
            case GRANARY -> level >= 1 ? 1 : 0;
            case TANNERY, FORGE -> level >= 2 ? 1 : 0;
            case TOWER -> level >= 3 ? 4 : level >= 2 ? 2 : 0;
            default -> 0;
        };
    }

    double[] hallCost(Worksite.Kind k) {
        Tuning t = tuning;
        double[] c = new double[Resource.COUNT];
        int wood = Resource.WOOD.ordinal(), stone = Resource.STONE.ordinal(), ore = Resource.ORE.ordinal();
        switch (k) {
            case GRANARY -> {
                c[wood] = t.granaryWood;
                c[stone] = t.granaryStone;
            }
            case TANNERY -> {
                c[wood] = t.tanneryWood;
                c[stone] = t.tanneryStone;
            }
            case FORGE -> {
                c[stone] = t.forgeStone;
                c[ore] = t.forgeOre;
                c[wood] = t.forgeWood;
            }
            case TOWER -> {
                c[stone] = t.towerStone;
                c[wood] = t.towerWood;
            }
            default -> {
            }
        }
        return c;
    }

    /** How much a pack wants a hall of this kind now (0: not at all). */
    double hallNeed(Pack p, Worksite.Kind k) {
        int food = Resource.FOOD.ordinal();
        switch (k) {
            case GRANARY -> {
                boolean full = false;
                for (int r = 0; r < Resource.COUNT; r++) if (p.stores[r] >= 0.8 * storeCap(p, r)) full = true;
                return full || lack(p, food) > 0.5 ? 1.0 : 0.3;
            }
            case TANNERY -> {
                boolean hides = p.stores[Resource.LEATHER.ordinal()] >= 1 || p.stores[Resource.WOOL.ordinal()] >= 1;
                for (Worksite w : p.worksites) if (w.kind == Worksite.Kind.PEN && !"pig".equals(penAnimal(w)) && !"chicken".equals(penAnimal(w))) hides = true;
                return hides && p.grunts - p.armoured >= 2 ? 0.9 : 0;
            }
            case FORGE -> {
                return p.stores[Resource.ORE.ordinal()] >= 1 && p.grunts - p.armed >= 2 ? 1.0 : 0;
            }
            case TOWER -> {
                double grudge = 0;
                for (Tie tie : p.ties.values()) grudge = Math.max(grudge, tie.grudge);
                return grudge > 0.5 ? 0.8 : 0.2;
            }
            default -> {
                return 0;
            }
        }
    }

    /**
     * Starts a hall if the pack may have one more of a kind it needs and can pay for, and none is under way: on its own
     * ground within two chunks of its settlement, nearest first (never its home chunk, never a chunk with a worksite).
     */
    private void chooseHall(Pack p) {
        if (p.tier == null || p.tier.level < 1 || p.settling || p.cells.size() < 2) return;
        for (Worksite w : p.worksites) if (w.kind.hall() && !w.whole()) return;
        Worksite.Kind bestKind = null;
        double best = 0;
        for (Worksite.Kind k : Worksite.Kind.values()) {
            if (!k.hall()) continue;
            int have = 0;
            for (Worksite w : p.worksites) if (w.kind == k) have++;
            if (have >= maxHalls(p, k) || !affords(p, hallCost(k))) continue;
            double need = hallNeed(p, k) * Math.pow(0.6, have);
            if (need > best + 1e-12) {
                best = need;
                bestKind = k;
            }
        }
        if (bestKind == null) return;
        Set<Long> used = new HashSet<>();
        for (Worksite w : p.worksites) used.add(w.cell);
        int hx = homeCell(p.campX()), hz = homeCell(p.campZ());
        long home = io.github.pirut.bloodfeud.feud.territory.Territory.key(hx, hz);
        Set<Long> none = p.noRoom.getOrDefault(bestKind.ordinal(), Set.of());
        long bestCell = 0;
        double bestD = Double.MAX_VALUE;
        for (long cell : p.cells) {
            int cx = io.github.pirut.bloodfeud.feud.territory.Territory.cx(cell), cz = io.github.pirut.bloodfeud.feud.territory.Territory.cz(cell);
            int ring = Math.max(Math.abs(cx - hx), Math.abs(cz - hz));
            // three chunks out: a town reaches 29 blocks from its middle, so nearer chunks seldom have room (D-50)
            if (cell == home || used.contains(cell) || none.contains(cell) || ring != 3) continue;
            double d = Math.hypot(cx - hx, cz - hz);
            if (d < bestD - 1e-12 || (Math.abs(d - bestD) <= 1e-12 && cell < bestCell)) {
                bestD = d;
                bestCell = cell;
            }
        }
        if (bestD == Double.MAX_VALUE) return;
        double[] cost = hallCost(bestKind);
        for (int r = 0; r < Resource.COUNT; r++) debit(p, r, cost[r]);
        p.worksites.add(new Worksite(nextWorksite++, bestKind, bestCell));
        dirty();
        p.remember(clock, Msg.of("news.site.start", nc(p), new Msg.Term("site." + bestKind.key())));
    }

    private static void give(Pack p, Worksite w, int r, double amount) {
        w.stock[r] += amount;
        if (r == Resource.FOOD.ordinal()) p.worksFood += amount;
    }

    /**
     * Starts a worksite if the pack may have another, has none under way and can pay: the kind it needs most times how
     * well its best free chunk suits it, on that chunk (nearest home among the best). Deterministic.
     */
    private void chooseWork(Pack p) {
        if (p.tier == null || p.tier.level < 1 || p.settling || p.cells.size() < 2) return;
        int land = 0;
        for (Worksite w : p.worksites) if (!w.kind.hall()) land++;
        if (land >= maxWorksites(p)) return;
        for (Worksite w : p.worksites) if (!w.kind.hall() && !w.whole()) return;
        Set<Long> used = new HashSet<>();
        for (Worksite w : p.worksites) used.add(w.cell);
        int hx = homeCell(p.campX()), hz = homeCell(p.campZ());
        long home = io.github.pirut.bloodfeud.feud.territory.Territory.key(hx, hz);
        Worksite.Kind bestKind = null;
        long bestCell = 0;
        double best = 0, bestD = 0;
        for (Worksite.Kind k : Worksite.Kind.values()) {
            if (k.hall()) continue;
            double[] cost = siteCost(k);
            if (!affords(p, cost)) continue;
            int have = 0;
            for (Worksite w : p.worksites) if (w.kind == k) have++;
            double need = need(p, k) * Math.pow(0.6, have);
            Set<Long> none = p.noRoom.getOrDefault(k.ordinal(), Set.of());
            for (long cell : p.cells) {
                if (cell == home || used.contains(cell) || none.contains(cell)) continue;
                int cx = io.github.pirut.bloodfeud.feud.territory.Territory.cx(cell), cz = io.github.pirut.bloodfeud.feud.territory.Territory.cz(cell);
                if (Math.max(Math.abs(cx - hx), Math.abs(cz - hz)) < 2) continue; // the settlement grows over the chunks round home
                double s = suits(p, cell, k);
                if (s < SUITS_MIN) continue;
                double score = need * s;
                double d = Math.hypot(io.github.pirut.bloodfeud.feud.territory.Territory.cx(cell) - hx,
                        io.github.pirut.bloodfeud.feud.territory.Territory.cz(cell) - hz);
                if (score > best + 1e-12 || (Math.abs(score - best) <= 1e-12 && bestKind != null
                        && (k.ordinal() < bestKind.ordinal() || (k == bestKind && (d < bestD - 1e-12
                        || (Math.abs(d - bestD) <= 1e-12 && cell < bestCell)))))) {
                    best = score;
                    bestKind = k;
                    bestCell = cell;
                    bestD = d;
                }
            }
        }
        if (bestKind == null) return;
        double[] cost = siteCost(bestKind);
        for (int r = 0; r < Resource.COUNT; r++) debit(p, r, cost[r]);
        p.worksites.add(new Worksite(nextWorksite++, bestKind, bestCell));
        dirty();
        p.remember(clock, Msg.of("news.site.start", nc(p), new Msg.Term("site." + bestKind.key())));
    }

    /** Why a pack builds (or would build) a kind of worksite, for its mind. */
    public String workWhy(Pack p, Worksite.Kind k, Lang lang) {
        if (k.hall()) return lang.t("craft.why." + k.key());
        Resource r = k.gives;
        double want = tuning.want(r.ordinal());
        return p.stores[r.ordinal()] < want ? lang.t("dig.short", lang.resource(r), lang.num(p.stores[r.ordinal()]), lang.num(want))
                : lang.t("site.why.land", lang.resource(r));
    }

    /** The game found no room for a worksite on its chunk: it is dropped, paid back, and that chunk is not tried again. */
    public void noRoom(Pack p, Worksite w) {
        if (!p.worksites.remove(w)) return;
        p.noRoom.computeIfAbsent(w.kind.ordinal(), k -> new HashSet<>()).add(w.cell);
        double[] cost = w.kind.hall() ? hallCost(w.kind) : siteCost(w.kind);
        for (int r = 0; r < Resource.COUNT; r++) {
            credit(p, r, cost[r] + w.stock[r]);
        }
        dirty();
    }

    /** The game put a worksite somewhere: where, which way, and what it grows or keeps. */
    public void sited(Worksite w, long pos, int facing, String variant) {
        w.pos = pos;
        w.facing = facing;
        w.variant = variant == null ? "" : variant;
        dirty();
    }

    /** A crew in sight put down blocks: the worksite is built that far (never back). */
    public void building(Worksite w, double built) {
        w.built = Math.max(w.built, Math.min(1, built));
        if (w.whole() && w.kind == Worksite.Kind.PEN) w.herd = Math.max(w.herd, Worksite.HERD_START);
    }

    /**
     * A player took {@code amount} of {@code r} from a worksite (crops, a barrel): it comes out of the stock, as far as
     * the stock has it, and the pack takes it to heart (once a night for a player and a worksite). Returns what it lost.
     */
    public double robbed(Pack p, Worksite w, UUID player, String playerName, Resource r, double amount, long now) {
        clock = now;
        int i = r.ordinal();
        double took;
        if (w.kind.hall()) { // a hall's barrel holds what the pack keeps for the craft: it comes out of the stores
            took = Math.max(0, Math.min(amount, p.stores[i]));
            p.stores[i] -= took;
        } else {
            took = Math.max(0, Math.min(amount, w.stock[i]));
            w.stock[i] -= took;
        }
        p.outflow[i] += took;
        grieve(p, w, player, playerName, "robbed", Tie.Event.ROBBED, now);
        return took;
    }

    /** A player killed or took one of a pen's animals. */
    public void herdLost(Pack p, Worksite w, UUID player, String playerName, long now) {
        clock = now;
        w.herd = Math.max(0, w.herd - 1);
        if (player != null) grieve(p, w, player, playerName, "robbed", Tie.Event.ROBBED, now);
    }

    /** What is left of a worksite after a player (or null: nobody knows who) broke some of it, 0 to 1. */
    public void wrecked(Pack p, Worksite w, UUID player, String playerName, double left, long now) {
        clock = now;
        w.condition = Math.max(0, Math.min(w.condition, left));
        dirty();
        if (player != null) grieve(p, w, player, playerName, "wrecked", Tie.Event.WRECKED_WORKS, now);
    }

    /** The game put back missing blocks: what is standing now. */
    public void mended(Worksite w, double standing) {
        w.condition = Math.max(w.condition, Math.min(1, standing));
    }

    private void grieve(Pack p, Worksite w, UUID player, String playerName, String deed, Tie.Event event, long now) {
        if (player == null) return;
        long night = Math.floorDiv(now, DAY);
        if (night != grievedNight) {
            grievedNight = night;
            grievedTonight.clear();
        }
        if (!grievedTonight.add(player + "/" + w.id + "/" + deed)) return;
        felt(p, player, event);
        p.met.add(player);
        Memory.Kind kind = event == Tie.Event.ROBBED ? Memory.Kind.ROBBED_WORKS : Memory.Kind.WRECKED_WORKS;
        for (Brute b : members(p)) {
            Relation r = b.relation(player);
            r.met = true;
            r.remember(new Memory(kind, now, w.kind.key()));
        }
        tellAt(p, News.Kind.RAID, Msg.of("news.site." + deed, playerName == null ? "?" : playerName, nc(p),
                new Msg.Term("site." + w.kind.key())));
    }

    /** A worksite goes with its chunk: to the pack that took it, or to nobody (left to the world). */
    private void worksiteGoes(io.github.pirut.bloodfeud.feud.territory.Territory.Change c) {
        if (c.loser() == null) return;
        Pack from = pack(c.loser());
        if (from == null) return;
        for (java.util.Iterator<Worksite> it = from.worksites.iterator(); it.hasNext(); ) {
            Worksite w = it.next();
            if (w.cell != c.cell()) continue;
            it.remove();
            Pack to = c.winner() == null ? null : pack(c.winner());
            if (to != null && to.dimension.equals(from.dimension)) {
                to.worksites.add(w);
                to.remember(clock, Msg.of("news.site.taken", nc(to), new Msg.Term("site." + w.kind.key()), nc(from)));
            }
        }
    }

    /** A pack that lost ground to another bears it a grudge and remembers it (once a night per pair). */
    void groundTaken(List<io.github.pirut.bloodfeud.feud.territory.Territory.Change> changes) {
        Set<String> told = new HashSet<>();
        for (io.github.pirut.bloodfeud.feud.territory.Territory.Change c : changes) worksiteGoes(c);
        for (io.github.pirut.bloodfeud.feud.territory.Territory.Change c : changes) {
            if (c.loser() == null || c.winner() == null) continue;
            Pack loser = pack(c.loser()), winner = pack(c.winner());
            if (loser == null || winner == null || !told.add(c.loser() + ">" + c.winner())) continue;
            tie(loser, winner.id).apply(Tie.Event.LOST_GROUND);
            loser.remember(clock, Msg.of("news.ground", nc(winner), nc(loser)));
        }
        if (!changes.isEmpty()) dirty();
    }

    private void strategicPhase(long now, List<PlayerSpot> players, Places places) {
        long night = Math.floorDiv(now, DAY);
        List<Pack> awake = new ArrayList<>();
        for (Pack p : packs.values()) if (awake(p, players)) awake.add(p);
        for (Pack p : awake) {
            fade(p.ties, night);
            fade(p.playerTies, night);
            int level = p.tier == null ? 1 : Math.max(1, p.tier.level);
            p.fame = Math.max(p.fame * (1 - tuning.fameDecay), tuning.fameTier * (level - 1));
            refit(p, night);
        }
        splits(awake, night, now, places);
        List<Strategist.PackView> views = new ArrayList<>(awake.size());
        Map<UUID, Set<UUID>> borders = borders();
        for (Pack p : awake) {
            if (!packs.containsKey(p.id)) continue;
            Map<UUID, Tie> ties = new HashMap<>();
            for (Map.Entry<UUID, Tie> e : p.ties.entrySet()) ties.put(e.getKey(), e.getValue().copy());
            boolean alarmed = p.plan != null && p.alarmNight >= p.plan.since();
            views.add(new Strategist.PackView(p.id, p.family, p.dimension, p.campX(), p.campZ(), strength(p), p.grunts,
                    members(p).size(), p.provisions(), top(p).id, profile(p).copy(), ties, p.plan,
                    crowding.getOrDefault(p.id, 0), p.boss, alarmed, p.stores, yields(p), p.fame, bossAlive(p),
                    p.groundGives, borders.get(p.id)));
        }
        PendingStrategy job = new PendingStrategy(new Strategist.Snapshot(night, views, tuning.copy(), maxGrunts()),
                random.nextLong(), now);
        if (deferStrategy) {
            pending = job;
            return;
        }
        applyStrategy(job, job.decide(strategist), now);
    }

    private boolean bossAlive(Pack p) {
        Brute b = brute(p.boss);
        return b != null && b.alive;
    }

    private void fade(Map<UUID, Tie> ties, long night) {
        for (java.util.Iterator<Map.Entry<UUID, Tie>> it = ties.entrySet().iterator(); it.hasNext(); ) {
            Tie t = it.next().getValue();
            t.decay(tuning.tieDecay);
            if (t.faded() && !t.pact(night)) it.remove();
        }
    }

    /** A new Boss pulls the pack's character toward its own, and the pack thinks its plans over. */
    private void refit(Pack p, long night) {
        Profile prof = profile(p);
        if (p.boss == null || p.boss.equals(p.profileBoss)) return;
        Brute nb = brute(p.boss);
        if (p.profileBoss != null && nb != null) {
            prof.blend(Profile.seed(p.family, nb, p.playerKills, nb.id.getLeastSignificantBits()), tuning.bossBlend);
            p.alarmNight = night;
        }
        p.profileBoss = p.boss;
    }

    /**
     * Applies decisions made on {@code job}'s snapshot. Each is checked against the world first: a pack (or its target)
     * that has gone, changed Boss, or no longer stands apart from the other since the snapshot makes it stale, and it is
     * dropped ({@link #staleDecisions}).
     */
    public void applyStrategy(PendingStrategy job, List<Strategist.Decision> decisions, long now) {
        if (job == null) return;
        if (pending == job) pending = null;
        clock = now;
        long night = job.snapshot().night();
        Map<UUID, Strategist.PackView> seen = new HashMap<>();
        for (Strategist.PackView v : job.snapshot().packs()) seen.put(v.id(), v);
        lastDecisions.clear();
        Set<Pack> touched = new java.util.LinkedHashSet<>();
        for (Strategist.Decision d : decisions == null ? List.<Strategist.Decision>of() : decisions) {
            Pack a = pack(d.pack());
            Strategist.PackView va = seen.get(d.pack());
            if (a == null || va == null || !java.util.Objects.equals(a.boss, va.boss()) || bossAlive(a) != va.bossAlive()) {
                staleDecisions++;
                continue;
            }
            if (d.action() != Strategist.Action.IDLE) {
                Pack b = pack(d.target());
                Strategist.PackView vb = seen.get(d.target());
                if (b == null || vb == null || a == b || !java.util.Objects.equals(b.boss, vb.boss())
                        || bossAlive(b) != vb.bossAlive() || top(a) == top(b)
                        || a.distanceTo(b) > RIVAL_RANGE) {
                    staleDecisions++;
                    continue;
                }
                touched.add(a);
                touched.add(b);
            }
            lastDecisions.add(d);
            apply(d, night, now);
        }
        if (!indexing) { // applied after the night (on a later tick): settle what the decisions changed
            for (Pack p : touched) if (packs.containsKey(p.id)) updateSettlement(p);
        }
    }

    private void apply(Strategist.Decision d, long night, long now) {
        Pack a = pack(d.pack());
        if (a == null) return;
        strategyStats.merge(d.action(), 1, Integer::sum);
        if (d.action() == Strategist.Action.IDLE) {
            if (a.plan != null && !a.plan.active(night)) a.plan = null;
            return;
        }
        Pack b = pack(d.target());
        if (b == null) return;
        boolean samePlan = a.plan != null && a.plan.active(night) && a.plan.action() == d.action() && b.id.equals(a.plan.target());
        if (!samePlan) a.plan = new Plan(d.action(), b.id, night, night + tuning.inertiaNights);
        a.lastWhy = d.why();
        a.remember(clock, Msg.of("news.decision", nc(a), deed(d.action(), b, d), new Msg.Why(d.why())));
        switch (d.action()) {
            case RAID -> {
                if (tie(a, b.id).pact(night)) betray(a, b, night);
                strategicRaid(a, b, now, night);
            }
            case PACT -> {
                for (Pack[] pair : new Pack[][]{{a, b}, {b, a}}) {
                    Tie t = tie(pair[0], pair[1].id);
                    t.pactUntil = night + tuning.pactNights;
                    t.apply(Tie.Event.PACT_SWORN);
                    t.lastNight = night;
                }
                Msg text = Msg.of("news.pact", nc(a), nc(b));
                b.remember(clock, text);
                tellAt(a, News.Kind.PACT, text);
            }
            case SUBMIT -> {
                profile(a).ambition = Math.max(0.05, profile(a).ambition - tuning.eta);
                swallow(b, a);
            }
            case TRADE -> trade(a, b, d, night);
            default -> {
            }
        }
    }

    private static Msg deed(Strategist.Action action, Pack b, Strategist.Decision d) {
        return switch (action) {
            case RAID -> Msg.of("deed.raid", nc(b));
            case PACT -> Msg.of("deed.pact", nc(b));
            case SUBMIT -> Msg.of("deed.submit", nc(b));
            case TRADE -> Msg.of("deed.trade", res(Math.max(0, d.give())), res(Math.max(0, d.take())), nc(b));
            default -> Msg.of("deed.idle");
        };
    }

    /** A Brute and a pack as they are named now, for a message ({@link Msg}). */
    static Msg.BruteName nb(Brute b) {
        return Msg.BruteName.of(b);
    }

    static Msg.Clan nc(Pack p) {
        return Msg.Clan.of(p);
    }

    static Msg.Term res(int r) {
        return new Msg.Term("res." + Resource.values()[r].key());
    }

    /** {@code a} raids {@code b} while sworn to peace with it: the pact is over and {@code b} won't forget. */
    private void betray(Pack a, Pack b, long night) {
        tie(a, b.id).pactUntil = Long.MIN_VALUE;
        Tie theirs = tie(b, a.id);
        theirs.pactUntil = Long.MIN_VALUE;
        theirs.apply(Tie.Event.BETRAYED);
        theirs.betrayedNight = night;
        Profile pa = profile(a);
        pa.honor -= tuning.eta;
        pa.clamp();
        Msg text = Msg.of("news.betrayed", nc(a), nc(b));
        b.remember(clock, text);
        tellAt(a, News.Kind.PACT, text);
    }

    /** A lot of what {@code a} gives for a lot of what it takes; called off if either can't spare it any more. */
    private void trade(Pack a, Pack b, Strategist.Decision d, long night) {
        int give = d.give(), take = d.take();
        if (working() && give >= 0 && take >= 0 && give != take) { // TRADE.md: at a price, by caravan
            sendCaravan(a, b, give, take);
            return;
        }
        double lot = tuning.tradeLot;
        if (give < 0 || take < 0 || give == take || a.stores[give] < lot || b.stores[take] < lot) return;
        credit(b, give, debit(a, give, lot));
        credit(a, take, debit(b, take, lot));
        for (Pack[] pair : new Pack[][]{{a, b}, {b, a}}) {
            Tie t = tie(pair[0], pair[1].id);
            t.apply(Tie.Event.TRADED);
            t.lastNight = night;
        }
        b.remember(clock, Msg.of("news.traded", nc(b), res(take), res(give), nc(a)));
        Msg told = Msg.of("news.traded", nc(a), res(give), res(take), nc(b));
        news.add(new News(News.Kind.TRADE, told.english(), a.dimension, a.campX(), a.campZ(), List.of(), told));
    }

    // ---------------------------------------------------------------- caravans and prices (TRADE.md)

    /** Trades on their way, by id. Saved. */
    public final Map<Long, Caravan> caravans = new LinkedHashMap<>();
    public long nextCaravan = 1;
    /** Caravans sent and come home since the world loaded (for the bridge). Not saved. */
    public int caravansSent, caravansHome;

    /** What one more unit of {@code r} is worth to a pack with these stores (diminishing, a little past what it wants). */
    double unitWorth(double[] stores, int r) {
        double want = Math.max(1e-6, tuning.want(r)), have = Math.max(0, stores[r]);
        if (have >= want) return tuning.surplusWorth * 0.5 / want;
        return 0.5 / Math.sqrt(Math.max(0.25, have) * want);
    }

    /**
     * The terms of a deal, {units of give paid, units of take bought}, or null when no price suits both: the rate (units
     * of give a unit of take costs) lies between the most the buyer would pay and the least the seller would take
     * (their geometric mean, leaning to the greedier side's end); the buyer takes a lot, as far as its stores and the seller's go.
     */
    public double[] terms(Pack buyer, Pack seller, int give, int take) {
        double most = unitWorth(buyer.stores, take) / unitWorth(buyer.stores, give);
        double least = unitWorth(seller.stores, take) / unitWorth(seller.stores, give);
        if (most < least) return null;
        double share = Math.max(0.1, Math.min(0.9, 0.5 + 0.5 * (profile(seller).greed - profile(buyer).greed)));
        // between the two, by ratio: when one side needs it badly and the other hardly at all, the midpoint of the gap
        // would sit at the buyer's end every time; the geometric one meets them halfway (D-52)
        double rate = Math.max(0.2, Math.min(5, Math.pow(least, 1 - share) * Math.pow(most, share)));
        double takeAmount = Math.min(tuning.tradeLot, seller.stores[take]);
        double giveAmount = takeAmount * rate;
        if (giveAmount > buyer.stores[give]) {
            giveAmount = buyer.stores[give];
            takeAmount = giveAmount / rate;
        }
        if (takeAmount < 0.5) return null;
        return new double[]{giveAmount, takeAmount};
    }

    /** The caravan a pack has out, or null. */
    public Caravan caravanOf(Pack p) {
        for (Caravan c : caravans.values()) if (c.buyer.equals(p.id)) return c;
        return null;
    }

    /** A pack buys {@code take} with {@code give}: at the price they settle, its caravan sets out. */
    public void sendCaravan(Pack a, Pack b, int give, int take) {
        if (caravanOf(a) != null || !a.dimension.equals(b.dimension)) return;
        double[] terms = terms(a, b, give, take);
        if (terms == null) return;
        long from = io.github.pirut.bloodfeud.feud.territory.Territory.key(homeCell(a.campX()), homeCell(a.campZ()));
        long to = io.github.pirut.bloodfeud.feud.territory.Territory.key(homeCell(b.campX()), homeCell(b.campZ()));
        long[] route = territory.route(ground, a.dimension, from, to, (int) tuning.routeSearch);
        Caravan c = new Caravan(nextCaravan++, a.id, b.id, a.dimension, give, terms[0], take, terms[1], route,
                io.github.pirut.bloodfeud.feud.territory.Territory.routeLength(route), clock);
        c.load[give] = debit(a, give, terms[0]);
        a.outflow[give] -= c.load[give]; // not gone: on the road
        caravans.put(c.id, c);
        caravansSent++;
        dirty();
        a.remember(clock, Msg.of("news.caravan.out", nc(a), num(terms[1]), res(take), num(terms[0]), res(give), nc(b)));
    }

    /** Units for a message: whole, at least one. */
    private static Long num(double v) {
        return Math.max(1, Math.round(v));
    }

    /** Everything of {@code r} a pack has, its caravan's load included (TRADE.md). */
    public double heldAll(Pack p, Resource r) {
        double v = held(p, r);
        for (Caravan c : caravans.values()) if (c.buyer.equals(p.id)) v += c.load[r.ordinal()];
        return v;
    }

    /** Caravans walk on out of sight, at a walking pace in game time, and arrive. The game moves those in sight itself. */
    public void caravans(long now) {
        clock = Math.max(clock, now);
        for (java.util.Iterator<Caravan> it = caravans.values().iterator(); it.hasNext(); ) {
            Caravan c = it.next();
            Pack a = pack(c.buyer);
            if (a == null) { // the buyer is gone: so is what it sent
                it.remove();
                dirty();
                continue;
            }
            if (c.shown) c.movedAt = Math.max(c.movedAt, now); // the game walks it
            else if (now > c.movedAt) {
                c.progress += tuning.caravanSpeed * (now - c.movedAt) / 1200.0;
                c.movedAt = now;
            }
            if (c.progress >= c.length && arrive(c, a)) it.remove();
        }
    }

    /** The game moved a caravan it shows: how far along this leg it got. */
    public void caravanAt(Caravan c, double progress, long now) {
        c.progress = Math.max(c.progress, Math.min(c.length, progress));
        c.movedAt = Math.max(c.movedAt, now);
    }

    /** A caravan at the end of a leg. True when it is home and done. */
    private boolean arrive(Caravan c, Pack a) {
        dirty();
        if (!c.back) {
            Pack b = pack(c.seller);
            if (b != null) {
                double paid = c.load[c.give];
                c.load[c.give] = 0;
                credit(b, c.give, paid);
                double rate = c.giveAmount / Math.max(1e-9, c.takeAmount);
                double goods = Math.min(paid / Math.max(1e-9, rate), b.stores[c.take]); // the price kept, as far as it has them
                c.load[c.take] += debit(b, c.take, goods);
                b.outflow[c.take] -= c.load[c.take];
                tie(b, a.id).apply(Tie.Event.TRADED);
                b.remember(clock, Msg.of("news.traded", nc(b), res(c.take), res(c.give), nc(a)));
            }
            c.back = true;
            c.progress = 0;
            return false;
        }
        for (int r = 0; r < Resource.COUNT; r++) {
            double v = c.load[r];
            c.load[r] = 0;
            a.inflow[r] -= v; // it was a's all along: back in store, not new
            credit(a, r, v);
            a.inflow[r] += v;
        }
        caravansHome++;
        Pack b = pack(c.seller);
        if (b != null) {
            Tie t = tie(a, b.id);
            t.apply(Tie.Event.TRADED);
            Msg told = Msg.of("news.traded", nc(a), res(c.give), res(c.take), nc(b));
            a.remember(clock, told);
            news.add(new News(News.Kind.TRADE, told.english(), a.dimension, a.campX(), a.campZ(), List.of(), told));
        }
        return true;
    }

    /** A player took {@code share} (0 to 1) of what a caravan carries. Returns what was lost, by resource. */
    public double[] caravanRobbed(Caravan c, UUID player, String playerName, double share, long now) {
        clock = now;
        double[] lost = new double[Resource.COUNT];
        Pack a = pack(c.buyer);
        share = Math.max(0, Math.min(1, share));
        for (int r = 0; r < Resource.COUNT; r++) {
            lost[r] = c.load[r] * share;
            c.load[r] -= lost[r];
            if (a != null) a.outflow[r] += lost[r];
        }
        if (a != null && player != null) {
            felt(a, player, Tie.Event.ROBBED);
            a.met.add(player);
            tellAt(a, News.Kind.RAID, Msg.of("news.caravan.robbed", playerName == null ? "?" : playerName, nc(a)));
        }
        dirty();
        return lost;
    }

    /** A caravan's escort is dead: all it carried is lost to the buyer, and the trade with it. */
    public double[] caravanBroken(Caravan c, UUID player, String playerName, long now) {
        double[] lost = caravanRobbed(c, null, null, 1, now);
        caravans.remove(c.id);
        Pack a = pack(c.buyer);
        if (a != null && player != null) {
            felt(a, player, Tie.Event.WRECKED_WORKS);
            a.met.add(player);
            tellAt(a, News.Kind.RAID, Msg.of("news.caravan.broken", playerName == null ? "?" : playerName, nc(a)));
        }
        return lost;
    }

    private void strategicRaid(Pack a, Pack b, long now, long night) {
        b.alarmNight = night;
        Pack winner = raid(a, b, now);
        Pack loser = winner == a ? b : a;
        if (packs.containsKey(winner.id) && packs.containsKey(loser.id)) {
            for (int r = 0; r < Resource.COUNT; r++) credit(winner, r, debit(loser, r, loser.stores[r] * tuning.lootShare));
        }
        winner.fame += tuning.fameRaidWin;
        learn(a, b, winner == a, night);
    }

    /** Slow learning: one outcome nudges character and feelings a little, never flips them. */
    private void learn(Pack attacker, Pack defender, boolean attackerWon, long night) {
        double eta = tuning.eta;
        Profile pa = profile(attacker), pd = profile(defender);
        Tie ad = tie(attacker, defender.id), da = tie(defender, attacker.id);
        ad.lastNight = night;
        da.lastNight = night;
        if (attackerWon) {
            pa.aggression += eta * (1 - pa.aggression) * 0.5;
            pa.greed += eta * (1 - pa.greed) * 0.3;
            pd.caution += eta * (1 - pd.caution);
            pd.aggression -= eta * 0.3 * pd.aggression;
            da.apply(Tie.Event.BEATEN_BY);
            ad.apply(Tie.Event.BEAT);
        } else {
            pa.caution += eta * (1 - pa.caution);
            pa.aggression -= eta * pa.aggression;
            pd.aggression += eta * (1 - pd.aggression) * 0.3;
            ad.apply(Tie.Event.REPELLED_BY);
            da.apply(Tie.Event.REPELLED);
        }
        pa.clamp();
        pd.clamp();
    }

    /** Whether a Brute has a reason of its own (a player it hunts or is the Nemesis of) to go its own way. */
    public static boolean bonded(Brute b) {
        if (b.hunting != null) return true;
        for (Relation r : b.relations.values()) if (r.nemesis) return true;
        return false;
    }

    /**
     * How hard a Brute pulls to leave its pack: the pack's ambition, more if it is already the Boss's equal, plus the
     * pack's grudge against the player the Brute is bound to.
     */
    public double splitDrive(Pack p, Brute b) {
        Brute boss = brute(p.boss);
        double drive = profile(p).ambition + (boss != null && b.level >= boss.level ? 0.2 : 0);
        double grudge = 0;
        for (Map.Entry<UUID, Relation> e : b.relations.entrySet()) {
            if (!e.getValue().nemesis && !e.getKey().equals(b.hunting)) continue;
            Tie t = p.playerTies.get(e.getKey());
            if (t != null) grudge = Math.max(grudge, t.grudge);
        }
        return drive + grudge;
    }

    /**
     * A driven Brute with a bond of its own (blueprint F5) may walk out of its pack with some of the grunts and found a
     * pack of its own. Never more than one a pack a night, and the new pack always has that Brute as its Boss.
     */
    private void splits(List<Pack> awake, long night, long now, Places places) {
        for (Pack p : awake) {
            if (!packs.containsKey(p.id) || p.grunts < 4) continue;
            List<Brute> ms = members(p);
            if (ms.size() < 3) continue;
            for (Brute b : ms) {
                if (b.id.equals(p.boss) || !bonded(b)) continue;
                double drive = splitDrive(p, b);
                if (drive < tuning.splitThreshold || random.nextDouble() >= tuning.splitChance) continue;
                int take = Math.max(1, p.grunts / 3);
                b.pack = null;
                dirty();
                p.grunts -= take;
                Pack q = form(b, places, now, take);
                q.profile = profile(p).copy();
                q.profile.ambition += 0.1;
                q.profile.clamp();
                q.profileBoss = b.id;
                for (Map.Entry<UUID, Tie> e : p.playerTies.entrySet()) q.playerTies.put(e.getKey(), e.getValue().copy());
                tie(q, p.id).apply(Tie.Event.SPLIT_FROM);
                tie(p, q.id).apply(Tie.Event.SPLIT_FROM);
                settleAway(q);
                splits.add(new Split(p.id, q.id, b.id, drive, true, night));
                while (splits.size() > MAX_SPLITS) splits.remove(0);
                Msg text = Msg.of(take == 1 ? "news.split.one" : "news.split.many", nb(b), nc(p), take, nc(q));
                p.remember(clock, text);
                tell(News.Kind.SPLIT, text, b);
                break;
            }
        }
    }

    // ---------------------------------------------------------------- traits

    void rollTraits(Brute b) {
        List<Trait> good = new ArrayList<>(), bad = new ArrayList<>(), fears = new ArrayList<>();
        for (Trait t : Trait.values()) {
            if (t == Trait.DEATHLESS) continue;
            switch (t.kind) {
                case IMMUNITY, STRENGTH -> good.add(t);
                case WEAKNESS -> bad.add(t);
                case FEAR -> fears.add(t);
            }
        }
        if (random.nextInt(12) == 0) b.addTrait(Trait.DEATHLESS);
        int strengths = 1 + random.nextInt(2);
        for (int i = 0; i < 10 && strengths > 0; i++) if (b.addTrait(good.get(random.nextInt(good.size())))) strengths--;
        for (int i = 0; i < 10; i++) if (b.addTrait(bad.get(random.nextInt(bad.size())))) break;
        if (random.nextDouble() < 0.6) for (int i = 0; i < 10; i++) if (b.addTrait(fears.get(random.nextInt(fears.size())))) break;
    }

    // ---------------------------------------------------------------- news

    private void tell(News.Kind kind, Msg msg, Brute... about) {
        String text = msg.english();
        Brute first = null;
        List<UUID> ids = new ArrayList<>();
        java.util.Set<Pack> chronicled = new java.util.HashSet<>();
        for (Brute b : about) {
            if (b == null) continue;
            if (first == null) first = b;
            ids.add(b.id);
            Pack p = packOf(b);
            if (p != null && chronicled.add(p)) p.remember(clock, msg);
        }
        news.add(new News(kind, text, first == null ? "" : first.dimension, first == null ? 0 : first.x,
                first == null ? 0 : first.z, ids, msg));
    }

    private void tellAt(Pack p, News.Kind kind, Msg msg) {
        p.remember(clock, msg);
        news.add(new News(kind, msg.english(), p.dimension, p.campX(), p.campZ(), List.of(), msg));
    }

    public static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
