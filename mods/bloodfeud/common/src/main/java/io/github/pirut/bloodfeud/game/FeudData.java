package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.BloodFeud;
import io.github.pirut.bloodfeud.feud.Brute;
import io.github.pirut.bloodfeud.feud.DeathCause;
import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Memory;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.Relation;
import io.github.pirut.bloodfeud.feud.Scar;
import io.github.pirut.bloodfeud.feud.SettlementTier;
import io.github.pirut.bloodfeud.feud.Trait;
import io.github.pirut.bloodfeud.feud.strategy.Plan;
import io.github.pirut.bloodfeud.feud.strategy.Profile;
import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.strategy.Strategist;
import io.github.pirut.bloodfeud.feud.strategy.Tie;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import io.github.pirut.lib.Stores;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Every Brute and pack, saved with the world (data/bloodfeud.dat in the overworld's folder). */
public final class FeudData extends SavedData {
    static final String NAME = "bloodfeud";
    /**
     * 2: settlements on the Earth are only recorded once their blocks were really written. 3: packs keep their strategic
     * state (character, feelings about packs and players, stores, plan, fame, founder) under "strategy"; packs saved
     * before have none and get it fresh the first time the strategic layer needs it.
     */
    private static final int VERSION = 3;

    public final Feud feud = new Feud(new Random());
    /** Items Brutes have taken from players, dropped when the Brute dies. */
    public final Map<UUID, List<ItemStack>> stolen = new HashMap<>();
    /** Border markers standing in the world, by dimension and chunk (TERRITORY.md, T3). */
    final Map<String, Map<Long, Markers.Marker>> markers = new HashMap<>();
    /** What the game put down for each worksite, by its id (WORKSITES.md, W2). */
    final Map<Long, Works.Placed> worksBuilt = new HashMap<>();
    /** Players who have been handed a Feud Ledger, so they get one only once. */
    public final java.util.Set<UUID> ledgerGiven = new java.util.HashSet<>();

    public static FeudData get(MinecraftServer server) {
        FeudData d = Stores.get(server, NAME, FeudData::new, FeudData::load);
        d.feud.maxPacks = BloodFeud.config().maxPacks;
        return d;
    }

    public void changed() {
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("version", VERSION);
        tag.putLong("lastNight", feud.lastNight);
        tag.putLong("nextWorksite", feud.nextWorksite);
        tag.putLong("nextCaravan", feud.nextCaravan);
        if (!feud.caravans.isEmpty()) tag.put("caravans", saveCaravans(feud)); // trades on their way (TRADE.md)
        ListTag brutes = new ListTag();
        for (Brute b : feud.brutes.values()) brutes.add(saveBrute(b, registries));
        tag.put("brutes", brutes);
        ListTag packs = new ListTag();
        for (Pack p : feud.packs.values()) packs.add(savePack(p));
        tag.put("packs", packs);
        if (!markers.isEmpty()) tag.put("markers", Markers.save(markers));
        if (!worksBuilt.isEmpty()) tag.put("worksBuilt", Works.save(worksBuilt));
        ListTag abandoned = new ListTag();
        for (Feud.AbandonedSite s : feud.abandonedSites) {
            CompoundTag st = new CompoundTag();
            st.putUUID("id", s.packId());
            st.putString("family", s.family().key());
            st.putInt("color", s.color());
            st.putString("dimension", s.dimension());
            st.putInt("siteX", s.siteX());
            st.putInt("siteY", s.siteY());
            st.putInt("siteZ", s.siteZ());
            st.putInt("siteFacing", s.siteFacing());
            st.putInt("builtTier", s.builtTier());
            if (!s.vassalColors().isEmpty()) {
                int[] vc = new int[s.vassalColors().size()];
                for (int i = 0; i < vc.length; i++) vc[i] = s.vassalColors().get(i);
                st.putIntArray("vassalColors", vc);
            }
            if (!s.skippedZones().isEmpty()) {
                st.put("skippedZones", strings(new ArrayList<>(s.skippedZones())));
            }
            if (!s.skippedColumns().isEmpty()) {
                long[] cols = new long[s.skippedColumns().size()];
                int idx = 0;
                for (Long c : s.skippedColumns()) cols[idx++] = c;
                st.putLongArray("skippedColumns", cols);
            }
            savePlaced(st, s.placed());
            abandoned.add(st);
        }
        tag.put("abandonedSites", abandoned);
        ListTag given = new ListTag();
        for (UUID u : ledgerGiven) given.add(StringTag.valueOf(u.toString()));
        tag.put("ledgerGiven", given);
        return tag;
    }

    private CompoundTag saveBrute(Brute b, HolderLookup.Provider registries) {
        CompoundTag t = new CompoundTag();
        t.putUUID("id", b.id);
        t.putString("type", b.entityType);
        t.putString("family", b.family.key());
        t.putString("dimension", b.dimension);
        t.putString("name", b.name);
        t.putString("epithet", b.epithet == null ? "" : b.epithet);
        t.putInt("level", b.level);
        t.putFloat("size", b.size);
        t.putInt("look", b.look);
        t.put("traits", strings(b.traits.stream().map(Trait::key).toList()));
        t.put("scars", strings(b.scars.stream().map(Scar::key).toList()));
        if (b.pack != null) t.putUUID("pack", b.pack);
        t.putInt("x", b.x);
        t.putInt("z", b.z);
        t.putBoolean("alive", b.alive);
        t.putBoolean("finalDeath", b.finalDeath);
        t.putLong("diedAt", b.diedAt);
        if (b.lastCause != null) t.putString("lastCause", b.lastCause.key());
        if (b.killedBy != null) t.putUUID("killedBy", b.killedBy);
        t.putInt("timesReturned", b.timesReturned);
        t.putLong("risenAt", b.risenAt);
        if (b.hunting != null) t.putUUID("hunting", b.hunting);
        if (b.restUntil > 0) t.putLong("restUntil", b.restUntil);
        ListTag rels = new ListTag();
        for (Map.Entry<UUID, Relation> e : b.relations.entrySet()) {
            Relation r = e.getValue();
            CompoundTag rt = new CompoundTag();
            rt.putUUID("player", e.getKey());
            rt.putBoolean("nemesis", r.nemesis);
            rt.putBoolean("met", r.met);
            rt.putInt("killedPlayer", r.killedPlayer);
            rt.putInt("killedByPlayer", r.killedByPlayer);
            rt.put("known", strings(r.known.stream().map(Trait::key).toList()));
            ListTag mems = new ListTag();
            for (Memory m : r.memories) {
                CompoundTag mt = new CompoundTag();
                mt.putString("kind", m.kind().key());
                mt.putLong("time", m.time());
                mt.putString("detail", m.detail());
                mems.add(mt);
            }
            rt.put("memories", mems);
            rels.add(rt);
        }
        t.put("relations", rels);
        List<ItemStack> items = stolen.get(b.id);
        if (items != null && !items.isEmpty()) {
            ListTag it = new ListTag();
            for (ItemStack s : items) if (!s.isEmpty()) it.add(s.save(registries));
            t.put("stolen", it);
        }
        return t;
    }

    /** Saves a placed map compactly: the positions, and for each an index into a list of the block ids used. */
    private static void savePlaced(CompoundTag t, Map<Long, String> placed) {
        if (placed.isEmpty()) return;
        List<String> palette = new ArrayList<>();
        Map<String, Integer> index = new HashMap<>();
        long[] at = new long[placed.size()];
        int[] what = new int[placed.size()];
        int i = 0;
        for (Map.Entry<Long, String> e : placed.entrySet()) {
            at[i] = e.getKey();
            what[i] = index.computeIfAbsent(e.getValue(), k -> {
                palette.add(k);
                return palette.size() - 1;
            });
            i++;
        }
        CompoundTag p = new CompoundTag();
        p.putLongArray("at", at);
        p.putIntArray("block", what);
        p.put("palette", strings(palette));
        t.put("placed", p);
    }

    private static void loadPlaced(CompoundTag t, Map<Long, String> into) {
        if (!t.contains("placed", Tag.TAG_COMPOUND)) return;
        CompoundTag p = t.getCompound("placed");
        long[] at = p.getLongArray("at");
        int[] what = p.getIntArray("block");
        ListTag palette = p.getList("palette", Tag.TAG_STRING);
        for (int i = 0; i < Math.min(at.length, what.length); i++) {
            if (what[i] >= 0 && what[i] < palette.size()) into.put(at[i], palette.getString(what[i]));
        }
    }

    /** Works saves older than this kept no record of what they placed, and start over. */
    private static final int WORKS_VERSION = 3;

    private static CompoundTag saveWorks(Pack.Works w) {
        CompoundTag t = new CompoundTag();
        t.putBoolean("repair", w.repair);
        t.putInt("from", w.fromTier);
        t.putInt("to", w.toTier);
        t.putInt("color", w.color);
        t.putIntArray("vassalColors", w.vassalColors.stream().mapToInt(Integer::intValue).toArray());
        t.put("skipZones", strings(new ArrayList<>(w.skipZones)));
        t.putLongArray("skipColumns", w.skipColumns.stream().mapToLong(Long::longValue).toArray());
        t.putInt("done", w.done);
        t.putInt("total", w.total);
        t.putInt("v", WORKS_VERSION);
        t.putInt("placedCount", w.placedCount);
        t.putIntArray("deferred", w.deferred.stream().mapToInt(Integer::intValue).toArray());
        t.putLong("stalledUntil", w.stalledUntil);
        if (w.wreckedBy != null) t.putUUID("wreckedBy", w.wreckedBy);
        return t;
    }

    private static Pack.Works loadWorks(CompoundTag t) {
        List<Integer> vassals = new ArrayList<>();
        for (int c : t.getIntArray("vassalColors")) vassals.add(c);
        java.util.Set<String> zones = new java.util.HashSet<>();
        for (Tag s : t.getList("skipZones", Tag.TAG_STRING)) zones.add(s.getAsString());
        java.util.Set<Long> cols = new java.util.HashSet<>();
        for (long c : t.getLongArray("skipColumns")) cols.add(c);
        int from = Math.max(0, Math.min(SettlementTier.TOWN.level, t.getInt("from")));
        int to = Math.max(1, Math.min(SettlementTier.TOWN.level, t.getInt("to")));
        Pack.Works w = new Pack.Works(t.getBoolean("repair"), from, Math.max(from, to), t.getInt("color"), vassals, zones, cols);
        w.done = Math.max(0, t.getInt("done"));
        w.total = Math.max(0, t.getInt("total"));
        if (t.getInt("v") < WORKS_VERSION) {
            // Saved by a build that kept no record of what it placed: start again from the first step, which passes
            // over whatever already stands and never touches a player's block.
            BloodFeud.LOG.info("Blood Feud: a settlement build saved by an older version starts over from its first step");
            w.done = 0;
            return w;
        }
        w.placedCount = Math.max(0, t.getInt("placedCount"));
        for (int i : t.getIntArray("deferred")) if (i >= 0) w.deferred.add(i);
        w.stalledUntil = t.getLong("stalledUntil");
        if (t.hasUUID("wreckedBy")) w.wreckedBy = t.getUUID("wreckedBy");
        return w;
    }

    static CompoundTag savePack(Pack p) {
        CompoundTag t = new CompoundTag();
        t.putUUID("id", p.id);
        t.putString("family", p.family.key());
        t.putString("dimension", p.dimension);
        t.putString("place", p.place);
        t.putInt("color", p.color);
        t.putInt("homeX", p.homeX);
        t.putInt("homeZ", p.homeZ);
        if (p.retreatHome) t.putBoolean("retreatHome", true);
        if (p.settling) {
            t.putBoolean("settling", true);
            t.putInt("settleFromX", p.settleFromX);
            t.putInt("settleFromZ", p.settleFromZ);
        }
        if (p.boss != null) t.putUUID("boss", p.boss);
        if (p.liege != null) t.putUUID("liege", p.liege);
        t.putInt("grunts", p.grunts);
        t.putLong("formedAt", p.formedAt);
        t.putLong("lastAwake", p.lastAwake);
        t.putInt("playerKills", p.playerKills);
        t.putString("tier", (p.tier == null ? SettlementTier.CAMP : p.tier).key);
        t.putInt("builtTier", p.builtTier);
        t.putBoolean("ruined", p.ruined);
        t.putBoolean("builtRuined", p.builtRuined);
        t.putBoolean("siteSet", p.siteSet);
        if (p.siteSet) {
            t.putInt("siteX", p.siteX);
            t.putInt("siteY", p.siteY);
            t.putInt("siteZ", p.siteZ);
            t.putInt("siteFacing", p.siteFacing);
        }
        if (p.bannersDirty) t.putBoolean("bannersDirty", true);
        if (p.buildStarted) t.putBoolean("buildStarted", true);
        if (!p.skippedZones.isEmpty()) {
            t.put("skippedZones", strings(new ArrayList<>(p.skippedZones)));
        }
        if (!p.skippedColumns.isEmpty()) {
            long[] cols = new long[p.skippedColumns.size()];
            int idx = 0;
            for (Long c : p.skippedColumns) cols[idx++] = c;
            t.putLongArray("skippedColumns", cols);
        }
        ListTag met = new ListTag();
        for (UUID u : p.met) met.add(StringTag.valueOf(u.toString()));
        t.put("met", met);
        if (p.works != null) t.put("works", saveWorks(p.works));
        savePlaced(t, p.placed);
        ListTag chronicle = new ListTag();
        for (Pack.Event e : p.chronicle) {
            CompoundTag c = new CompoundTag();
            c.putLong("t", e.time());
            c.putString("s", e.stored());
            chronicle.add(c);
        }
        t.put("chronicle", chronicle);
        if (p.founder != null) t.putUUID("founder", p.founder);
        t.put("strategy", saveStrategy(p));
        return t;
    }

    // ---------------------------------------------------------------- the strategic layer (version 3)

    private static CompoundTag saveStrategy(Pack p) {
        CompoundTag t = new CompoundTag();
        if (p.profile != null) {
            CompoundTag pr = new CompoundTag();
            pr.putDouble("aggression", p.profile.aggression);
            pr.putDouble("caution", p.profile.caution);
            pr.putDouble("greed", p.profile.greed);
            pr.putDouble("honor", p.profile.honor);
            pr.putDouble("ambition", p.profile.ambition);
            t.put("profile", pr);
        }
        if (p.profileBoss != null) t.putUUID("profileBoss", p.profileBoss);
        CompoundTag stores = new CompoundTag();
        for (Resource r : Resource.values()) stores.putDouble(r.key(), p.stores[r.ordinal()]);
        t.put("stores", stores);
        // no miner outlives a restart, so what they carry is saved back at the face
        CompoundTag face = new CompoundTag();
        for (Resource r : Resource.values()) {
            double v = p.face[r.ordinal()];
            for (double[] load : p.loads.values()) v += load[r.ordinal()];
            if (v > 0) face.putDouble(r.key(), v);
        }
        if (!face.isEmpty()) t.put("face", face);
        if (!p.cells.isEmpty()) { // its ground (TERRITORY.md), in a stable order
            long[] cells = p.cells.stream().mapToLong(Long::longValue).sorted().toArray();
            t.putLongArray("cells", cells);
        }
        if (!p.worksites.isEmpty()) t.put("worksites", saveWorksites(p));
        if (p.armed > 0) t.putInt("armed", p.armed); // its grunts' kit (CRAFTS.md)
        if (p.armoured > 0) t.putInt("armoured", p.armoured);
        if (p.plated > 0) t.putInt("plated", p.plated);
        if (!p.noRoom.isEmpty()) {
            CompoundTag nr = new CompoundTag();
            for (Map.Entry<Integer, java.util.Set<Long>> e : p.noRoom.entrySet()) {
                io.github.pirut.bloodfeud.feud.Worksite.Kind k = io.github.pirut.bloodfeud.feud.Worksite.Kind.values()[e.getKey()];
                nr.putLongArray(k.key(), e.getValue().stream().mapToLong(Long::longValue).sorted().toArray());
            }
            t.put("noRoom", nr);
        }
        t.put("ties", saveTies(p.ties));
        t.put("playerTies", saveTies(p.playerTies));
        if (p.plan != null) {
            CompoundTag pl = new CompoundTag();
            pl.putString("action", p.plan.action().name());
            if (p.plan.target() != null) pl.putUUID("target", p.plan.target());
            pl.putLong("since", p.plan.since());
            pl.putLong("until", p.plan.until());
            t.put("plan", pl);
        }
        t.putDouble("fame", p.fame);
        t.putLong("alarmNight", p.alarmNight);
        if (!p.lastWhy.isEmpty()) t.putString("lastWhy", p.lastWhy);
        return t;
    }

    /** A pack's worksites (WORKSITES.md); what workers carry is already back at the face (see "face"). */
    private static ListTag saveWorksites(Pack p) {
        ListTag l = new ListTag();
        for (io.github.pirut.bloodfeud.feud.Worksite w : p.worksites) {
            CompoundTag c = new CompoundTag();
            c.putLong("id", w.id);
            c.putString("kind", w.kind.key());
            c.putLong("cell", w.cell);
            c.putDouble("built", w.built);
            c.putDouble("condition", w.condition);
            c.putInt("herd", w.herd);
            if (w.pos != io.github.pirut.bloodfeud.feud.Worksite.NOWHERE) {
                c.putLong("pos", w.pos);
                c.putInt("facing", w.facing);
            }
            if (!w.variant.isEmpty()) c.putString("variant", w.variant);
            CompoundTag stock = new CompoundTag();
            for (Resource r : Resource.values()) if (w.stock[r.ordinal()] > 0) stock.putDouble(r.key(), w.stock[r.ordinal()]);
            if (!stock.isEmpty()) c.put("stock", stock);
            l.add(c);
        }
        return l;
    }

    private static ListTag saveCaravans(Feud f) {
        ListTag l = new ListTag();
        for (io.github.pirut.bloodfeud.feud.Caravan c : f.caravans.values()) {
            CompoundTag t = new CompoundTag();
            t.putLong("id", c.id);
            t.putUUID("buyer", c.buyer);
            t.putUUID("seller", c.seller);
            t.putString("dim", c.dimension);
            t.putString("give", Resource.values()[c.give].key());
            t.putDouble("giveAmount", c.giveAmount);
            t.putString("take", Resource.values()[c.take].key());
            t.putDouble("takeAmount", c.takeAmount);
            t.putLongArray("route", c.route);
            t.putDouble("length", c.length);
            t.putBoolean("back", c.back);
            t.putDouble("progress", c.progress);
            t.putLong("movedAt", c.movedAt);
            CompoundTag load = new CompoundTag();
            for (Resource r : Resource.values()) if (c.load[r.ordinal()] > 0) load.putDouble(r.key(), c.load[r.ordinal()]);
            t.put("load", load);
            l.add(t);
        }
        return l;
    }

    static void loadCaravans(ListTag list, Feud f) {
        for (Tag raw : list) {
            CompoundTag t = (CompoundTag) raw;
            Resource give = Resource.byKey(t.getString("give")), take = Resource.byKey(t.getString("take"));
            if (give == null || take == null || !t.hasUUID("buyer") || !t.hasUUID("seller")) continue;
            io.github.pirut.bloodfeud.feud.Caravan c = new io.github.pirut.bloodfeud.feud.Caravan(t.getLong("id"), t.getUUID("buyer"),
                    t.getUUID("seller"), t.getString("dim"), give.ordinal(), finite(t.getDouble("giveAmount")), take.ordinal(),
                    finite(t.getDouble("takeAmount")), t.getLongArray("route"), finite(t.getDouble("length")), t.getLong("movedAt"));
            c.back = t.getBoolean("back");
            c.progress = Math.max(0, finite(t.getDouble("progress")));
            CompoundTag load = t.getCompound("load");
            for (Resource r : Resource.values()) if (load.contains(r.key())) c.load[r.ordinal()] = Math.max(0, finite(load.getDouble(r.key())));
            f.caravans.put(c.id, c);
        }
    }

    static void loadWorksites(ListTag list, Pack p) {
        for (Tag raw : list) {
            CompoundTag c = (CompoundTag) raw;
            io.github.pirut.bloodfeud.feud.Worksite.Kind k = io.github.pirut.bloodfeud.feud.Worksite.Kind.byKey(c.getString("kind"));
            if (k == null) continue;
            io.github.pirut.bloodfeud.feud.Worksite w = new io.github.pirut.bloodfeud.feud.Worksite(c.getLong("id"), k, c.getLong("cell"));
            w.built = Math.max(0, Math.min(1, finite(c.getDouble("built"))));
            w.condition = c.contains("condition") ? Math.max(0, Math.min(1, finite(c.getDouble("condition")))) : 1;
            w.herd = Math.max(0, Math.min(io.github.pirut.bloodfeud.feud.Worksite.HERD, c.getInt("herd")));
            if (c.contains("pos")) {
                w.pos = c.getLong("pos");
                w.facing = c.getInt("facing") & 3;
            }
            w.variant = c.getString("variant");
            CompoundTag st = c.getCompound("stock");
            for (Resource r : Resource.values()) if (st.contains(r.key())) w.stock[r.ordinal()] = Math.max(0, finite(st.getDouble(r.key())));
            p.worksites.add(w);
        }
    }

    private static ListTag saveTies(Map<UUID, Tie> ties) {
        ListTag l = new ListTag();
        for (Map.Entry<UUID, Tie> e : ties.entrySet()) {
            Tie tie = e.getValue();
            CompoundTag c = new CompoundTag();
            c.putUUID("id", e.getKey());
            c.putDouble("grudge", tie.grudge);
            c.putDouble("trust", tie.trust);
            c.putDouble("fear", tie.fear);
            c.putLong("pactUntil", tie.pactUntil);
            c.putLong("lastNight", tie.lastNight);
            c.putLong("betrayedNight", tie.betrayedNight);
            l.add(c);
        }
        return l;
    }

    /** Every field is optional: a pack saved before version 3 (or by hand) loads with the defaults it was born with. */
    static void loadStrategy(CompoundTag pack, Pack p) {
        if (pack.hasUUID("founder")) p.founder = pack.getUUID("founder");
        if (!pack.contains("strategy", Tag.TAG_COMPOUND)) return;
        CompoundTag t = pack.getCompound("strategy");
        if (t.contains("profile", Tag.TAG_COMPOUND)) {
            CompoundTag pr = t.getCompound("profile");
            Profile prof = new Profile();
            prof.aggression = pr.getDouble("aggression");
            prof.caution = pr.getDouble("caution");
            prof.greed = pr.getDouble("greed");
            prof.honor = pr.getDouble("honor");
            prof.ambition = pr.getDouble("ambition");
            prof.clamp();
            p.profile = prof;
        }
        if (t.hasUUID("profileBoss")) p.profileBoss = t.getUUID("profileBoss");
        if (t.contains("stores", Tag.TAG_COMPOUND)) {
            CompoundTag st = t.getCompound("stores");
            for (Resource r : Resource.values()) {
                if (st.contains(r.key())) p.stores[r.ordinal()] = Math.max(0, finite(st.getDouble(r.key())));
            }
        }
        if (t.contains("face", Tag.TAG_COMPOUND)) {
            CompoundTag f = t.getCompound("face");
            for (Resource r : Resource.values()) {
                if (f.contains(r.key())) p.face[r.ordinal()] = Math.max(0, finite(f.getDouble(r.key())));
            }
        }
        for (long k : t.getLongArray("cells")) p.cells.add(k);
        loadWorksites(t.getList("worksites", Tag.TAG_COMPOUND), p);
        p.armed = Math.max(0, t.getInt("armed"));
        p.armoured = Math.max(0, t.getInt("armoured"));
        p.plated = Math.max(0, t.getInt("plated"));
        CompoundTag nr = t.getCompound("noRoom");
        for (io.github.pirut.bloodfeud.feud.Worksite.Kind k : io.github.pirut.bloodfeud.feud.Worksite.Kind.values()) {
            long[] cells = nr.getLongArray(k.key());
            if (cells.length == 0) continue;
            java.util.Set<Long> s = p.noRoom.computeIfAbsent(k.ordinal(), kk -> new java.util.HashSet<>());
            for (long cell : cells) s.add(cell);
        }
        loadTies(t.getList("ties", Tag.TAG_COMPOUND), p.ties);
        loadTies(t.getList("playerTies", Tag.TAG_COMPOUND), p.playerTies);
        if (t.contains("plan", Tag.TAG_COMPOUND)) {
            CompoundTag pl = t.getCompound("plan");
            try {
                Strategist.Action a = Strategist.Action.valueOf(pl.getString("action"));
                p.plan = new Plan(a, pl.hasUUID("target") ? pl.getUUID("target") : null, pl.getLong("since"), pl.getLong("until"));
            } catch (IllegalArgumentException ignored) {
                // an action this version doesn't know: the pack just makes a new plan
            }
        }
        p.fame = Math.max(0, finite(t.getDouble("fame")));
        if (t.contains("alarmNight")) p.alarmNight = t.getLong("alarmNight");
        p.lastWhy = t.getString("lastWhy");
    }

    private static void loadTies(ListTag list, Map<UUID, Tie> into) {
        for (Tag raw : list) {
            CompoundTag c = (CompoundTag) raw;
            if (!c.hasUUID("id")) continue;
            Tie tie = new Tie();
            tie.grudge = finite(c.getDouble("grudge"));
            tie.trust = finite(c.getDouble("trust"));
            tie.fear = finite(c.getDouble("fear"));
            tie.pactUntil = c.contains("pactUntil") ? c.getLong("pactUntil") : Long.MIN_VALUE;
            tie.lastNight = c.contains("lastNight") ? c.getLong("lastNight") : Long.MIN_VALUE;
            tie.betrayedNight = c.contains("betrayedNight") ? c.getLong("betrayedNight") : Long.MIN_VALUE;
            tie.clamp();
            into.put(c.getUUID("id"), tie);
        }
    }

    private static double finite(double v) {
        return Double.isFinite(v) ? v : 0;
    }

    static FeudData load(CompoundTag tag, HolderLookup.Provider registries) {
        FeudData d = new FeudData();
        Feud f = d.feud;
        f.lastNight = tag.getLong("lastNight");
        Markers.load(tag.getList("markers", Tag.TAG_COMPOUND), d.markers);
        Works.load(tag.getList("worksBuilt", Tag.TAG_COMPOUND), d.worksBuilt);
        for (Tag u : tag.getList("ledgerGiven", Tag.TAG_STRING)) d.ledgerGiven.add(UUID.fromString(u.getAsString()));
        for (Tag raw : tag.getList("brutes", Tag.TAG_COMPOUND)) {
            try {
                CompoundTag t = (CompoundTag) raw;
                Family family = Family.byKey(t.getString("family"));
                if (family == null) continue;
                Brute b = new Brute(t.getUUID("id"), t.getString("type"), family, t.getString("dimension"),
                        t.getString("name"), t.getLong("risenAt"));
                b.epithet = t.getString("epithet");
                b.level = t.getInt("level");
                b.size = t.contains("size") ? t.getFloat("size") : 0.86f + (b.id.hashCode() & 0xFF) / 255f * 0.3f;
                b.look = t.contains("look") ? t.getInt("look") : b.id.hashCode() & 0xFFFF;
                for (Tag s : t.getList("traits", Tag.TAG_STRING)) {
                    Trait tr = Trait.byKey(s.getAsString());
                    if (tr != null) b.traits.add(tr);
                }
                for (Tag s : t.getList("scars", Tag.TAG_STRING)) {
                    Scar sc = Scar.byKey(s.getAsString());
                    if (sc != null) b.scars.add(sc);
                }
                if (t.hasUUID("pack")) b.pack = t.getUUID("pack");
                b.x = t.getInt("x");
                b.z = t.getInt("z");
                b.alive = t.getBoolean("alive");
                b.finalDeath = t.getBoolean("finalDeath");
                b.diedAt = t.getLong("diedAt");
                if (t.contains("lastCause")) b.lastCause = DeathCause.byKey(t.getString("lastCause"));
                if (t.hasUUID("killedBy")) b.killedBy = t.getUUID("killedBy");
                b.timesReturned = t.getInt("timesReturned");
                if (t.hasUUID("hunting")) b.hunting = t.getUUID("hunting");
                b.restUntil = t.getLong("restUntil");
                for (Tag rr : t.getList("relations", Tag.TAG_COMPOUND)) {
                    CompoundTag rt = (CompoundTag) rr;
                    Relation r = b.relation(rt.getUUID("player"));
                    r.nemesis = rt.getBoolean("nemesis");
                    r.met = rt.getBoolean("met");
                    r.killedPlayer = rt.getInt("killedPlayer");
                    r.killedByPlayer = rt.getInt("killedByPlayer");
                    for (Tag s : rt.getList("known", Tag.TAG_STRING)) {
                        Trait tr = Trait.byKey(s.getAsString());
                        if (tr != null) r.known.add(tr);
                    }
                    for (Tag mm : rt.getList("memories", Tag.TAG_COMPOUND)) {
                        CompoundTag mt = (CompoundTag) mm;
                        Memory.Kind k = Memory.Kind.byKey(mt.getString("kind"));
                        if (k != null) r.remember(new Memory(k, mt.getLong("time"), mt.getString("detail")));
                    }
                }
                if (t.contains("stolen")) {
                    List<ItemStack> items = new ArrayList<>();
                    for (Tag it : t.getList("stolen", Tag.TAG_COMPOUND)) {
                        ItemStack s = ItemStack.parseOptional(registries, (CompoundTag) it);
                        if (!s.isEmpty()) items.add(s);
                    }
                    d.stolen.put(b.id, items);
                }
                f.brutes.put(b.id, b);
            } catch (RuntimeException e) {
                BloodFeud.LOG.warn("Skipped a Brute that couldn't be read: {}", e.toString());
            }
        }
        f.campsEnabled = BloodFeud.config().buildCamps;
        List<Pack> legacyPacks = new ArrayList<>();
        for (Tag raw : tag.getList("packs", Tag.TAG_COMPOUND)) {
            try {
                CompoundTag t = (CompoundTag) raw;
                Family family = Family.byKey(t.getString("family"));
                if (family == null) continue;
                Pack p = new Pack(t.getUUID("id"), family, t.getString("dimension"), t.getString("place"),
                        t.getInt("color"), t.getInt("homeX"), t.getInt("homeZ"), t.getLong("formedAt"));
                // Saves from before 0.1.0-beta.3 have no "settling": their packs keep the homes they have.
                p.settling = t.getBoolean("settling");
                p.retreatHome = t.getBoolean("retreatHome");
                p.settleFromX = t.getInt("settleFromX");
                p.settleFromZ = t.getInt("settleFromZ");
                if (t.hasUUID("boss")) p.boss = t.getUUID("boss");
                if (t.hasUUID("liege")) p.liege = t.getUUID("liege");
                p.grunts = t.getInt("grunts");
                p.lastAwake = t.getLong("lastAwake");
                p.playerKills = t.getInt("playerKills");
                if (t.contains("tier")) {
                    SettlementTier parsed = SettlementTier.byKey(t.getString("tier"));
                    p.tier = parsed != null ? parsed : SettlementTier.CAMP;
                    p.builtTier = Math.max(0, Math.min(SettlementTier.TOWN.level, t.getInt("builtTier")));
                    p.ruined = t.getBoolean("ruined");
                    p.builtRuined = t.getBoolean("builtRuined");
                    p.siteSet = t.getBoolean("siteSet");
                    if (p.siteSet) {
                        p.siteX = t.getInt("siteX");
                        p.siteY = t.getInt("siteY");
                        p.siteZ = t.getInt("siteZ");
                        p.siteFacing = Math.floorMod(t.getInt("siteFacing"), 4);
                    }
                    p.bannersDirty = t.getBoolean("bannersDirty");
                    p.buildStarted = t.getBoolean("buildStarted");
                    for (Tag s : t.getList("skippedZones", Tag.TAG_STRING)) p.skippedZones.add(s.getAsString());
                    for (long c : t.getLongArray("skippedColumns")) p.skippedColumns.add(c);
                    if (unverifiedOnEarth(tag, p.dimension)) forgetSite(p);
                } else {
                    p.builtTier = 0;
                    p.siteSet = false;
                    legacyPacks.add(p);
                }
                for (Tag s : t.getList("met", Tag.TAG_STRING)) p.met.add(UUID.fromString(s.getAsString()));
                if (p.siteSet && t.contains("works", Tag.TAG_COMPOUND)) p.works = loadWorks(t.getCompound("works"));
                if (p.siteSet) loadPlaced(t, p.placed);
                for (Tag c : t.getList("chronicle", Tag.TAG_COMPOUND)) {
                    p.remember(((CompoundTag) c).getLong("t"), ((CompoundTag) c).getString("s"));
                }
                loadStrategy(t, p);
                if (p.founder == null) p.founder = p.boss; // saves before version 3: the Boss it has is the best record
                f.packs.put(p.id, p);
            } catch (RuntimeException e) {
                BloodFeud.LOG.warn("Skipped a pack that couldn't be read: {}", e.toString());
            }
        }
        for (Pack p : legacyPacks) {
            SettlementTier sustained = SettlementTier.forPack(f.members(p).size(), p.grunts, f.strength(p), !f.vassals(p).isEmpty());
            p.tier = sustained == SettlementTier.NONE ? SettlementTier.CAMP : sustained;
            p.ruined = sustained == SettlementTier.NONE;
        }
        for (Tag raw : tag.getList("abandonedSites", Tag.TAG_COMPOUND)) {
            try {
                CompoundTag st = (CompoundTag) raw;
                Family fam = Family.byKey(st.getString("family"));
                if (fam == null || !st.hasUUID("id") || unverifiedOnEarth(tag, st.getString("dimension"))) continue;
                int bt = Math.max(1, Math.min(SettlementTier.TOWN.level, st.getInt("builtTier")));
                List<Integer> vc = new ArrayList<>();
                for (int c : st.getIntArray("vassalColors")) vc.add(c);
                java.util.Set<String> sz = new java.util.HashSet<>();
                for (Tag s : st.getList("skippedZones", Tag.TAG_STRING)) sz.add(s.getAsString());
                java.util.Set<Long> sc = new java.util.HashSet<>();
                for (long c : st.getLongArray("skippedColumns")) sc.add(c);
                Map<Long, String> placed = new HashMap<>();
                loadPlaced(st, placed);
                f.abandonedSites.add(new Feud.AbandonedSite(
                        st.getUUID("id"), fam, st.getInt("color"), st.getString("dimension"),
                        st.getInt("siteX"), st.getInt("siteY"), st.getInt("siteZ"),
                        Math.floorMod(st.getInt("siteFacing"), 4), bt, vc, sz, sc, placed));
            } catch (RuntimeException e) {
                BloodFeud.LOG.warn("Skipped an abandoned site that couldn't be read: {}", e.toString());
            }
        }
        loadCaravans(tag.getList("caravans", Tag.TAG_COMPOUND), f);
        f.caravans.values().removeIf(c -> f.pack(c.buyer) == null);
        long nextC = Math.max(1, tag.getLong("nextCaravan"));
        for (io.github.pirut.bloodfeud.feud.Caravan c : f.caravans.values()) nextC = Math.max(nextC, c.id + 1);
        f.nextCaravan = nextC;
        long next = Math.max(1, tag.getLong("nextWorksite"));
        for (io.github.pirut.bloodfeud.feud.Pack p : f.packs.values()) {
            for (io.github.pirut.bloodfeud.feud.Worksite w : p.worksites) next = Math.max(next, w.id + 1);
        }
        f.nextWorksite = next;
        return d;
    }

    /**
     * Up to 0.1.0-alpha.5 a settlement on the Earth could be recorded as built without a block being placed. Keeping
     * that record would treat whatever a player has since built there as the pack's own, to clear or overwrite.
     */
    private static boolean unverifiedOnEarth(CompoundTag saved, String dimension) {
        return saved.getInt("version") < 2 && Earth.is(dimension);
    }

    /** The pack looks for a new site. Whatever does stand at the old one is now protected like a player's build. */
    private static void forgetSite(Pack p) {
        p.siteSet = false;
        p.builtTier = 0;
        p.builtRuined = false;
        p.buildStarted = false;
        p.bannersDirty = false;
        p.skippedZones.clear();
        p.skippedColumns.clear();
    }

    private static ListTag strings(List<String> values) {
        ListTag l = new ListTag();
        for (String v : values) l.add(StringTag.valueOf(v));
        return l;
    }
}
