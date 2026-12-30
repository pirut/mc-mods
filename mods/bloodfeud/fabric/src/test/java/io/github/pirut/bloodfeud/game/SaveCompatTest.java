package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.feud.Brute;
import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.strategy.Plan;
import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.strategy.Strategist;
import io.github.pirut.bloodfeud.feud.strategy.Tie;
import io.github.pirut.bloodfeud.feud.strategy.UtilityStrategist;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-14 / INV-8: worlds saved before the strategic layer load; its state survives a save; big saves stay fast. */
class SaveCompatTest {
    static final UUID PACK = new UUID(1, 2), BOSS = new UUID(3, 4), PLAYER = new UUID(5, 6);

    /** A world as 0.1.0-beta.3 (save version 2) wrote it: one Brute leading one pack. */
    static CompoundTag version2() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", 2);
        tag.putLong("lastNight", 48000);
        ListTag brutes = new ListTag();
        CompoundTag b = new CompoundTag();
        b.putUUID("id", BOSS);
        b.putString("type", "minecraft:zombie");
        b.putString("family", Family.ROTTEN.key());
        b.putString("dimension", "minecraft:overworld");
        b.putString("name", "Grol");
        b.putString("epithet", "");
        b.putInt("level", 4);
        b.put("traits", new ListTag());
        b.put("scars", new ListTag());
        b.putUUID("pack", PACK);
        b.putBoolean("alive", true);
        b.put("relations", new ListTag());
        brutes.add(b);
        tag.put("brutes", brutes);
        ListTag packs = new ListTag();
        CompoundTag p = new CompoundTag();
        p.putUUID("id", PACK);
        p.putString("family", Family.ROTTEN.key());
        p.putString("dimension", "minecraft:overworld");
        p.putString("place", "Bog");
        p.putInt("color", 3);
        p.putInt("homeX", 100);
        p.putInt("homeZ", -40);
        p.putUUID("boss", BOSS);
        p.putInt("grunts", 7);
        p.putLong("formedAt", 0);
        p.putString("tier", "camp");
        p.putInt("builtTier", 0);
        ListTag met = new ListTag();
        met.add(StringTag.valueOf(PLAYER.toString()));
        p.put("met", met);
        p.put("chronicle", new ListTag());
        packs.add(p);
        tag.put("packs", packs);
        return tag;
    }

    @Test
    void aVersion2WorldLoads() {
        FeudData d = FeudData.load(version2(), null);
        Pack p = d.feud.pack(PACK);
        assertNotNull(p);
        assertEquals(7, p.grunts);
        assertEquals(BOSS, p.founder, "an old pack's founder is the Boss it has");
        assertNull(p.profile, "an old pack gets its character the first time it is needed");
        assertEquals(6, p.stores[Resource.FOOD.ordinal()], 1e-9);
        assertTrue(p.ties.isEmpty() && p.playerTies.isEmpty() && p.plan == null);
        assertTrue(p.met.contains(PLAYER));
        for (double v : p.face) assertEquals(0, v, 0.0, "an old pack has nothing at its face");
        assertTrue(p.loads.isEmpty());
    }

    /** TERRITORY.md (AC-38): a pack's ground is saved and loads as it was; an old pack has none and grows from home. */
    @Test
    void groundIsSaved() {
        FeudData d = FeudData.load(version2(), null);
        Pack p = d.feud.pack(PACK);
        assertTrue(p.cells.isEmpty(), "an old pack starts with no ground");
        for (int x = -3; x <= 3; x++) p.cells.add(io.github.pirut.bloodfeud.feud.territory.Territory.key(x, x * 2));
        Pack q = FeudData.load(d.save(new CompoundTag(), null), null).feud.pack(PACK);
        assertEquals(p.cells, q.cells);
    }

    /** WORKSITES.md (AC-41): worksites, wood and the chunks with no room are saved; an old pack has none and no wood. */
    @Test
    void worksitesAndWoodAreSaved() {
        FeudData d = FeudData.load(version2(), null);
        Pack p = d.feud.pack(PACK);
        assertTrue(p.worksites.isEmpty(), "an old pack has no worksites");
        assertEquals(0, p.stores[Resource.WOOD.ordinal()], 0.0, "and no wood");
        io.github.pirut.bloodfeud.feud.Worksite w = new io.github.pirut.bloodfeud.feud.Worksite(41,
                io.github.pirut.bloodfeud.feud.Worksite.Kind.PEN, io.github.pirut.bloodfeud.feud.territory.Territory.key(3, -4));
        w.built = 1;
        w.condition = 0.6;
        w.herd = 4;
        w.pos = net.minecraft.core.BlockPos.asLong(50, 70, -60);
        w.facing = 2;
        w.variant = "minecraft:sheep";
        w.stock[Resource.FOOD.ordinal()] = 0.7;
        p.worksites.add(w);
        p.stores[Resource.WOOD.ordinal()] = 5.5;
        p.noRoom.computeIfAbsent(io.github.pirut.bloodfeud.feud.Worksite.Kind.FISHERY.ordinal(), k -> new java.util.HashSet<>()).add(77L);
        d.feud.take(p, w, new UUID(9, 9), Resource.FOOD, 0.2); // a herder out: its load is saved at the face
        FeudData e = FeudData.load(d.save(new CompoundTag(), null), null);
        Pack q = e.feud.pack(PACK);
        assertEquals(1, q.worksites.size());
        io.github.pirut.bloodfeud.feud.Worksite v = q.worksites.get(0);
        assertEquals(41, v.id);
        assertEquals(w.kind, v.kind);
        assertEquals(w.cell, v.cell);
        assertEquals(1, v.built, 0.0);
        assertEquals(0.6, v.condition, 1e-12);
        assertEquals(4, v.herd);
        assertEquals(w.pos, v.pos);
        assertEquals(2, v.facing);
        assertEquals("minecraft:sheep", v.variant);
        assertEquals(0.5, v.stock[Resource.FOOD.ordinal()], 1e-12);
        assertEquals(0.2, q.face[Resource.FOOD.ordinal()], 1e-12);
        assertEquals(5.5, q.stores[Resource.WOOD.ordinal()], 1e-12);
        assertEquals(java.util.Set.of(77L), q.noRoom.get(io.github.pirut.bloodfeud.feud.Worksite.Kind.FISHERY.ordinal()));
        assertTrue(e.feud.nextWorksite > 41, "ids are never reused after a load");
        // CRAFTS.md: the grunts' kit, leather and wool
        p.armed = 3;
        p.armoured = 2;
        p.plated = 1;
        p.stores[Resource.LEATHER.ordinal()] = 1.5;
        p.stores[Resource.WOOL.ordinal()] = 0.25;
        Pack r = FeudData.load(d.save(new CompoundTag(), null), null).feud.pack(PACK);
        assertEquals(3, r.armed);
        assertEquals(2, r.armoured);
        assertEquals(1, r.plated);
        assertEquals(1.5, r.stores[Resource.LEATHER.ordinal()], 1e-12);
        assertEquals(0.25, r.stores[Resource.WOOL.ordinal()], 1e-12);
    }

    /** TRADE.md: a caravan on its way is saved with its route, leg, progress and load; an old world has none. */
    @Test
    void caravansAreSaved() {
        FeudData d = FeudData.load(version2(), null);
        assertTrue(d.feud.caravans.isEmpty());
        io.github.pirut.bloodfeud.feud.Caravan c = new io.github.pirut.bloodfeud.feud.Caravan(9, PACK, new UUID(5, 5),
                "minecraft:overworld", Resource.WOOD.ordinal(), 4.5, Resource.ORE.ordinal(), 3, new long[]{1L, 2L, 3L}, 32.0, 100);
        c.back = true;
        c.progress = 12.5;
        c.load[Resource.ORE.ordinal()] = 3;
        d.feud.caravans.put(c.id, c);
        FeudData e = FeudData.load(d.save(new CompoundTag(), null), null);
        io.github.pirut.bloodfeud.feud.Caravan k = e.feud.caravans.get(9L);
        assertNotNull(k);
        assertEquals(PACK, k.buyer);
        assertEquals(4.5, k.giveAmount, 1e-12);
        assertEquals(3, k.takeAmount, 1e-12);
        assertTrue(k.back);
        assertEquals(12.5, k.progress, 1e-12);
        assertEquals(3, k.load[Resource.ORE.ordinal()], 1e-12);
        assertEquals(3, k.route.length);
        assertTrue(e.feud.nextCaravan > 9);
    }

    /** WORK.md: no miner outlives a restart, so what it carried is back at the face after a load. */
    @Test
    void whatMinersCarryIsSavedAtTheFace() {
        FeudData d = FeudData.load(version2(), null);
        Pack p = d.feud.pack(PACK);
        p.face[Resource.STONE.ordinal()] = 0.75;
        p.face[Resource.RARE_ORE.ordinal()] = 0.1;
        d.feud.dig(p, new UUID(7, 7), Resource.STONE, 0.25);
        p.face[Resource.ORE.ordinal()] = 0.5;
        d.feud.dig(p, new UUID(7, 8), Resource.ORE, 0.5);
        Pack q = FeudData.load(d.save(new CompoundTag(), null), null).feud.pack(PACK);
        assertEquals(0.75, q.face[Resource.STONE.ordinal()], 1e-12);
        assertEquals(0.5, q.face[Resource.ORE.ordinal()], 1e-12);
        assertEquals(0.1, q.face[Resource.RARE_ORE.ordinal()], 1e-12);
        assertTrue(q.loads.isEmpty());
        assertEquals(2, p.loads.size(), "the running world keeps its miners' loads");
    }

    @Test
    void theStrategicStateSurvivesASave() {
        FeudData d = FeudData.load(version2(), null);
        Feud f = d.feud;
        f.strategist = new UtilityStrategist();
        Pack p = f.pack(PACK);
        f.profile(p).greed = 0.77;
        p.stores[Resource.ORE.ordinal()] = 3.5;
        Tie t = f.tie(p, new UUID(9, 9));
        t.grudge = 1.2;
        t.pactUntil = 40;
        t.betrayedNight = 12;
        f.playerTie(p, PLAYER).apply(Tie.Event.BOSS_KILLED);
        p.plan = new Plan(Strategist.Action.RAID, new UUID(9, 9), 3, 6);
        p.fame = 0.4;
        p.alarmNight = 5;
        p.lastWhy = "goes for revenge";
        CompoundTag saved = d.save(new CompoundTag(), null);
        assertEquals(3, saved.getInt("version"));
        Pack q = FeudData.load(saved, null).feud.pack(PACK);
        assertEquals(0.77, q.profile.greed, 1e-9);
        assertEquals(p.profileBoss, q.profileBoss);
        assertEquals(3.5, q.stores[Resource.ORE.ordinal()], 1e-9);
        Tie u = q.ties.get(new UUID(9, 9));
        assertEquals(1.2, u.grudge, 1e-9);
        assertEquals(40, u.pactUntil);
        assertEquals(12, u.betrayedNight);
        assertEquals(p.playerTies.get(PLAYER).grudge, q.playerTies.get(PLAYER).grudge, 1e-9);
        assertEquals(p.plan, q.plan);
        assertEquals(0.4, q.fame, 1e-9);
        assertEquals(5, q.alarmNight);
        assertEquals("goes for revenge", q.lastWhy);
        assertEquals(BOSS, q.founder);
    }

    @Test
    void aThousandPacksSaveAndLoadQuickly() {
        FeudData d = FeudData.load(new CompoundTag(), null);
        Feud f = d.feud;
        f.strategist = new UtilityStrategist();
        f.maxPacks = Integer.MAX_VALUE;
        f.maxBrutes = Integer.MAX_VALUE;
        java.util.List<Pack> made = new java.util.ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            Brute b = f.rise("minecraft:zombie", Family.ROTTEN, "minecraft:overworld", i * 200, 0, null, null, null, null, 0);
            Pack p = f.form(b, (r, dim, x, z) -> "Place", 0, 5);
            f.profile(p);
            made.add(p);
        }
        for (int i = 0; i < made.size(); i++) { // each knows its eight nearest neighbours
            for (int k = 1; k <= 8; k++) f.tie(made.get(i), made.get((i + k) % made.size()).id).grudge = 0.3;
        }
        long s = System.nanoTime();
        CompoundTag saved = d.save(new CompoundTag(), null);
        long saveMs = (System.nanoTime() - s) / 1_000_000;
        s = System.nanoTime();
        FeudData back = FeudData.load(saved, null);
        long loadMs = (System.nanoTime() - s) / 1_000_000;
        assertEquals(1000, back.feud.packs.size());
        System.out.println("AC-14 save " + saveMs + " ms, load " + loadMs + " ms for 1000 packs");
        // The budget (DECISIONS.md, D-9): one second each, on the server thread, for 1000 packs with their ties.
        assertTrue(saveMs < 1000 && loadMs < 1000, "save " + saveMs + " ms, load " + loadMs + " ms");
    }
}
