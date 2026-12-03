package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.BloodFeud;
import io.github.pirut.bloodfeud.feud.Brute;
import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Lang;
import io.github.pirut.bloodfeud.feud.Memory;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.Relation;
import io.github.pirut.bloodfeud.feud.Scar;
import io.github.pirut.bloodfeud.feud.SettlementTier;
import io.github.pirut.bloodfeud.feud.Trait;
import io.github.pirut.lib.Net;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The Ledger and Map screens for players who have Blood Feud on their client: the server sends everything this
 * player knows as one tag, and the client draws it. Players without the mod get the book and map items instead.
 */
public final class Screens {
    /** Server to client: open the screens with this snapshot. */
    public static final ResourceLocation SHOW = BloodFeud.id("show");
    /** Client to server: please send a snapshot (the Ledger key). */
    public static final ResourceLocation ASK = BloodFeud.id("ask");
    /** Server to client: which Brutes near the player bear which scars, so a client with the mod can paint them. */
    public static final ResourceLocation SCARS = BloodFeud.id("scars");

    /** Map terrain: cells per side, and the kinds of ground each cell can be. */
    static final int GRID = 128;
    public static final byte PLAINS = 0, OCEAN = 1, DEEP = 2, RIVER = 3, BEACH = 4, DESERT = 5, BADLANDS = 6,
            FOREST = 7, JUNGLE = 8, TAIGA = 9, SNOW = 10, MOUNTAIN = 11, SWAMP = 12, SAVANNA = 13, NETHER = 14,
            END = 15, MUSHROOM = 16;

    private Screens() {
    }

    /** Opens the screens on the player's client, if it has the mod. False if it doesn't. */
    public static boolean open(Live live, ServerPlayer p, String tab, String focus) {
        if (!Net.canSend(p, SHOW)) return false;
        CompoundTag t = snapshot(live, p);
        t.putString("open", tab == null || tab.isEmpty() ? "ledger" : tab);
        t.putString("focus", focus == null ? "" : focus);
        Net.send(p, SHOW, t);
        return true;
    }

    static CompoundTag snapshot(Live live, ServerPlayer p) {
        Feud f = live.feud();
        Lang lang = Langs.of(p);
        UUID me = p.getUUID();
        String dim = Live.dim(p.level());
        CompoundTag t = new CompoundTag();
        CompoundTag self = new CompoundTag();
        self.putString("name", p.getName().getString());
        self.putInt("x", p.getBlockX());
        self.putInt("z", p.getBlockZ());
        self.putFloat("yaw", p.getYRot());
        self.putString("dim", dim);
        self.putLong("day", day(live.now()));
        t.put("me", self);

        ListTag packs = new ListTag();
        int minX = p.getBlockX(), maxX = minX, minZ = p.getBlockZ(), maxZ = minZ;
        for (Pack pk : f.packs.values()) {
            if (!pk.met.contains(me)) continue;
            packs.add(pack(f, pk, me, lang));
            if (pk.dimension.equals(dim)) {
                minX = Math.min(minX, pk.campX());
                maxX = Math.max(maxX, pk.campX());
                minZ = Math.min(minZ, pk.campZ());
                maxZ = Math.max(maxZ, pk.campZ());
            }
        }
        t.put("packs", packs);

        ListTag brutes = new ListTag();
        for (Brute br : f.brutes.values()) {
            Relation r = br.relations.get(me);
            if (r == null || !r.met) continue;
            brutes.add(brute(live, f, br, r, me, p.registryAccess(), lang));
            if (br.alive && br.dimension.equals(dim) && (r.nemesis || me.equals(br.hunting))) {
                minX = Math.min(minX, br.x);
                maxX = Math.max(maxX, br.x);
                minZ = Math.min(minZ, br.z);
                maxZ = Math.max(maxZ, br.z);
            }
        }
        t.put("brutes", brutes);
        t.put("terrain", terrain(p.serverLevel(), minX, maxX, minZ, maxZ));
        return t;
    }

    private static CompoundTag pack(Feud f, Pack pk, UUID me, Lang lang) {
        CompoundTag t = new CompoundTag();
        t.putString("id", pk.id.toString());
        t.putString("name", Feud.cap(lang.packTitle(pk.place, pk.family).bare(lang)));
        t.putString("family", pk.family.key());
        t.putString("familyTitle", Feud.cap(lang.family(pk.family)));
        t.putString("place", lang.placeName(pk.place));
        t.putInt("color", pk.color);
        t.putInt("x", pk.campX());
        t.putInt("z", pk.campZ());
        boolean campsOn = BloodFeud.config().buildCamps;
        SettlementTier displayTier = pk.displayTier(campsOn);
        t.putString("tier", displayTier.key);
        t.putString("tierTitle", pk.settlementLabel(campsOn, lang));
        t.putInt("builtTier", pk.builtTier);
        t.putBoolean("ruined", displayTier != SettlementTier.NONE && (campsOn ? pk.ruined : (pk.builtTier > 0 && (pk.builtRuined || pk.ruined))));
        t.putString("dim", pk.dimension);
        t.putLong("formed", day(pk.formedAt));
        t.putInt("grunts", pk.grunts);
        t.putString("boss", pk.boss == null ? "" : pk.boss.toString());
        Pack top = f.top(pk);
        t.putString("liege", top == pk ? "" : top.id.toString());
        t.putInt("vassals", f.vassals(pk).size());
        t.putDouble("strength", f.strength(pk));
        if (f.territorial() && !pk.cells.isEmpty()) { // its ground, chunk by chunk (TERRITORY.md), for the map
            t.putLongArray("cells", pk.cells.stream().mapToLong(Long::longValue).toArray());
        }
        io.github.pirut.bloodfeud.feud.Caravan cv = f.caravanOf(pk);
        if (cv != null) { // its caravan on the road (TRADE.md)
            double[] at = Caravans.point(cv.route, cv.along());
            t.putIntArray("caravan", new int[]{(int) at[0], (int) at[1]});
        }
        if (!pk.worksites.isEmpty()) { // its worksites (WORKSITES.md): x, z, kind and whether built, three ints each
            int[] sites = new int[pk.worksites.size() * 3];
            int i = 0;
            for (io.github.pirut.bloodfeud.feud.Worksite w : pk.worksites) {
                int x, z;
                if (w.pos != io.github.pirut.bloodfeud.feud.Worksite.NOWHERE) {
                    x = net.minecraft.core.BlockPos.getX(w.pos);
                    z = net.minecraft.core.BlockPos.getZ(w.pos);
                } else {
                    x = io.github.pirut.bloodfeud.feud.territory.Territory.cx(w.cell) * 16 + 8;
                    z = io.github.pirut.bloodfeud.feud.territory.Territory.cz(w.cell) * 16 + 8;
                }
                sites[i++] = x;
                sites[i++] = z;
                sites[i++] = w.kind.ordinal() * 2 + (w.whole() ? 1 : 0);
            }
            t.putIntArray("sites", sites);
        }
        ListTag members = new ListTag();
        int unknown = 0;
        for (Brute m : f.members(pk)) {
            Relation r = m.relations.get(me);
            if (r != null && r.met) members.add(StringTag.valueOf(m.id.toString()));
            else unknown++;
        }
        t.put("members", members);
        t.putInt("unknown", unknown);

        ListTag rivals = new ListTag();
        int unmet = 0;
        double mine = f.strength(pk);
        for (Pack q : f.packs.values()) {
            if (q == pk || f.top(q) == top || q.distanceTo(pk) > Feud.RIVAL_RANGE) continue;
            if (!q.met.contains(me)) {
                unmet++;
                continue;
            }
            CompoundTag r = new CompoundTag();
            r.putString("id", q.id.toString());
            String how = lang.t(q.family == pk.family
                    ? (mine >= f.strength(q) ? "screen.rival.swallow" : "screen.rival.swallowed")
                    : (mine >= f.strength(q) ? "screen.rival.stronger" : "screen.rival.weaker"));
            io.github.pirut.bloodfeud.feud.strategy.Tie tie = f.strategist == null ? null : pk.ties.get(q.id);
            if (tie != null && !tie.faded()) how += " · " + lang.t("state." + tie.state(Math.floorDiv(f.lastNight, Feud.DAY)));
            r.putString("how", how);
            rivals.add(r);
        }
        t.put("rivals", rivals);
        t.putInt("unmetRivals", unmet);

        int theyKilled = 0, youKilled = 0;
        for (Brute m : f.brutes.values()) {
            if (!pk.id.equals(m.pack)) continue;
            Relation r = m.relations.get(me);
            if (r == null) continue;
            theyKilled += r.killedPlayer;
            youKilled += r.killedByPlayer;
        }
        t.putInt("theyKilled", theyKilled);
        t.putInt("youKilled", youKilled);
        ListTag story = new ListTag();
        for (Pack.Event e : pk.chronicle) story.add(event(day(e.time()), e.text(lang)));
        t.put("story", story);
        ListTag mind = new ListTag();
        for (String line : io.github.pirut.bloodfeud.feud.strategy.Report.of(f, pk, me, lang)) mind.add(StringTag.valueOf(line));
        t.put("mind", mind);
        return t;
    }

    private static CompoundTag brute(Live live, Feud f, Brute br, Relation r, UUID me, net.minecraft.core.HolderLookup.Provider reg, Lang lang) {
        CompoundTag t = new CompoundTag();
        t.putString("id", br.id.toString());
        t.putString("name", br.name);
        boolean fem = br.family == Family.WITCHES;
        t.putString("full", lang.name(br));
        t.putString("epithet", br.epithet == null ? "" : lang.epithet(br.epithet, fem));
        t.putString("type", br.entityType);
        t.putString("family", br.family.key());
        t.putInt("level", br.level);
        t.putString("rank", f.rank(br).name());
        t.putString("rankTitle", lang.rank(f.rank(br)));
        t.putString("standing", f.standing(br, lang));
        t.putBoolean("alive", br.alive);
        t.putBoolean("final", br.finalDeath);
        t.putInt("returned", br.timesReturned);
        Pack pk = f.packOf(br);
        t.putString("pack", pk == null ? "" : pk.id.toString());
        t.putInt("color", pk == null ? -1 : pk.color);
        t.putInt("x", br.x);
        t.putInt("z", br.z);
        t.putString("dim", br.dimension == null ? "" : br.dimension);
        t.putBoolean("nemesis", r.nemesis);
        t.putBoolean("hunting", me.equals(br.hunting));
        t.putInt("killedYou", r.killedPlayer);
        t.putInt("youKilled", r.killedByPlayer);
        Brute boss = pk == null ? null : f.brute(pk.boss);
        t.putBoolean("wantsBoss", boss != null && boss != br && boss.alive && br.level >= boss.level + 2);

        ListTag scars = new ListTag();
        for (Scar s : br.scars) scars.add(StringTag.valueOf(g(lang, "screen.scar." + s.key(), fem)));
        t.put("scars", scars);
        ListTag traits = new ListTag();
        for (Trait tr : br.traits) {
            CompoundTag c = new CompoundTag();
            boolean known = r.known.contains(tr);
            c.putString("kind", tr.kind.name());
            c.putBoolean("known", known);
            if (known) {
                c.putString("key", tr.key());
                c.putString("title", lang.trait(tr));
                c.putString("desc", lang.traitText(tr));
            }
            traits.add(c);
        }
        t.put("traits", traits);
        ListTag carries = new ListTag();
        List<ItemStack> stolen = live.data().stolen.get(br.id);
        ListTag carryItems = new ListTag();
        if (stolen != null) {
            for (ItemStack s : stolen) {
                carries.add(StringTag.valueOf(s.getHoverName().getString()));
                carryItems.add(s.saveOptional(reg));
            }
        }
        t.put("carries", carries);
        t.put("carryItems", carryItems);
        ListTag memories = new ListTag();
        for (Memory m : r.memories) memories.add(event(day(m.time()), memory(m, lang, fem)));
        t.put("memories", memories);
        return t;
    }

    /** What the ground is like over the area the map needs, sampled from the world's biomes (no chunks loaded). */
    private static CompoundTag terrain(ServerLevel level, int minX, int maxX, int minZ, int maxZ) {
        int span = Math.max(Math.max(maxX - minX, maxZ - minZ) * 5 / 2, 768);
        int cell = Math.max(4, (span + GRID - 1) / GRID);
        int cx = (minX + maxX) / 2, cz = (minZ + maxZ) / 2;
        int x0 = cx - cell * GRID / 2, z0 = cz - cell * GRID / 2;
        byte[] data = new byte[GRID * GRID];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int j = 0; j < GRID; j++) {
            for (int i = 0; i < GRID; i++) {
                int x = x0 + i * cell + cell / 2, z = z0 + j * cell + cell / 2;
                Holder<Biome> b = level.getUncachedNoiseBiome(x >> 2, 63 >> 2, z >> 2);
                data[j * GRID + i] = kind(b, pos.set(x, 64, z));
            }
        }
        CompoundTag t = new CompoundTag();
        t.putInt("x0", x0);
        t.putInt("z0", z0);
        t.putInt("cell", cell);
        t.putInt("n", GRID);
        t.putByteArray("data", data);
        return t;
    }

    private static byte kind(Holder<Biome> b, BlockPos pos) {
        if (b.is(BiomeTags.IS_NETHER)) return NETHER;
        if (b.is(BiomeTags.IS_END)) return END;
        if (b.is(BiomeTags.IS_DEEP_OCEAN)) return DEEP;
        if (b.is(BiomeTags.IS_OCEAN)) return OCEAN;
        if (b.is(BiomeTags.IS_RIVER)) return RIVER;
        if (b.is(BiomeTags.IS_BEACH)) return BEACH;
        if (b.is(Biomes.MUSHROOM_FIELDS)) return MUSHROOM;
        if (b.is(Biomes.DESERT)) return DESERT;
        if (b.is(BiomeTags.IS_BADLANDS)) return BADLANDS;
        if (b.is(Biomes.SWAMP) || b.is(Biomes.MANGROVE_SWAMP)) return SWAMP;
        if (b.is(BiomeTags.IS_MOUNTAIN)) return b.value().coldEnoughToSnow(pos) ? SNOW : MOUNTAIN;
        if (b.value().coldEnoughToSnow(pos)) return SNOW;
        if (b.is(BiomeTags.IS_JUNGLE)) return JUNGLE;
        if (b.is(BiomeTags.IS_SAVANNA)) return SAVANNA;
        if (b.is(BiomeTags.IS_TAIGA)) return TAIGA;
        if (b.is(BiomeTags.IS_FOREST)) return FOREST;
        return PLAINS;
    }

    private static CompoundTag event(long day, String text) {
        CompoundTag c = new CompoundTag();
        c.putLong("day", day);
        c.putString("text", text);
        return c;
    }

    /** A key's text, in its feminine form ({@code .f}) for a feminine Brute when the language has one. */
    private static String g(Lang lang, String key, boolean fem, Object... args) {
        return lang.t(fem && lang.raw(key + ".f") != null ? key + ".f" : key, args);
    }

    /** What a Brute remembers of the player, as the Ledger screen tells it. */
    static String memory(Memory m, Lang lang, boolean fem) {
        String d = m.detail();
        String how = lang.raw("screen.cause." + d) != null ? lang.t("screen.cause." + d) : d;
        return switch (m.kind()) {
            case KILLED_PLAYER -> d.isEmpty() ? lang.t("screen.mem.killed_player") : lang.t("screen.mem.killed_player.how", how);
            case ROSE -> lang.t("screen.mem.rose");
            case SAW_KILLS -> lang.t("screen.mem.saw_kills");
            case STOOD_GROUND -> lang.t("screen.mem.stood_ground");
            case WAS_KILLED -> d.isEmpty() ? g(lang, "screen.mem.was_killed", fem) : g(lang, "screen.mem.was_killed.how", fem, how);
            case RETURNED -> lang.t("screen.mem.returned");
            case PLAYER_FLED -> g(lang, "screen.mem.player_fled", fem);
            case IT_FLED -> lang.t("screen.mem.it_fled");
            case STOLE -> lang.t("screen.mem.stole", d);
            case WRECKED_CAMP -> lang.t("screen.mem.wrecked_camp");
            case ROBBED_WORKS -> lang.t("screen.mem.robbed_works", new io.github.pirut.bloodfeud.feud.Msg.Term("site." + d));
            case WRECKED_WORKS -> lang.t("screen.mem.wrecked_works", new io.github.pirut.bloodfeud.feud.Msg.Term("site." + d));
        };
    }

    private static long day(long time) {
        return time / Feud.DAY + 1;
    }
}
