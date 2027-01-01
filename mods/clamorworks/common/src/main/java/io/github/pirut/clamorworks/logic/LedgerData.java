package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.core.ledger.Ledger;
import io.github.pirut.clamorworks.core.ledger.Span;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.core.team.TeamBook;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.lib.Stores;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** The Works Ledgers: one for each team, for all dimensions together, saved with the overworld. Server thread only. */
final class LedgerData extends SavedData {
    private static final String NAME = "clamorworks_ledger";
    /** What a page can be about. */
    static final int GOODS = 0, POWER = 1, TROUBLE = 2, MACHINES = 3;
    /** Graphs on one page, and goods. */
    private static final int MOST_PICKS = 8, MOST_ROWS = 300;
    private static final String[] POWER_LINES = {Ledger.POWER_MADE, Ledger.POWER_WANTED, Ledger.POWER_USED, Ledger.POWER_STORED, Ledger.POWER_ROOM};
    private static final String[] TROUBLE_LINES = {Ledger.NOISE, Ledger.LOST, Ledger.FELLED};

    private static MinecraftServer cachedFor;
    /** By the team's number. */
    private static LedgerData[] cached = {};

    final Ledger ledger = new Ledger();
    private final int team;

    private LedgerData(int team) {
        this.team = team;
    }

    static LedgerData of(MinecraftServer server, int team) {
        if (cachedFor != server) {
            cached = new LedgerData[4];
            cachedFor = server;
        }
        if (team >= cached.length) cached = Arrays.copyOf(cached, team * 2);
        LedgerData d = cached[team];
        if (d == null) {
            d = cached[team] = Stores.get(server, team == Teams.EVERYONE ? NAME : NAME + "_" + team, () -> new LedgerData(team), (tag, registries) -> load(tag, team));
        }
        return d;
    }

    static void stopped(MinecraftServer server) {
        cachedFor = null;
        cached = new LedgerData[0];
    }

    void count(String what, long n, boolean made) {
        if (made) ledger.made(what, n);
        else ledger.used(what, n);
        setDirty();
    }

    void stat(String stat, double n) {
        ledger.level(stat, n);
        setDirty();
    }

    static void tick(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally() || server.getTickCount() % 20 != 0) return;
        of(server, Teams.EVERYONE).second();
        for (TeamBook.Team t : Teams.book(server).teams()) of(server, t.id).second();
    }

    private void second() {
        PowerGrid.Totals p = PowerGrid.totals(team);
        if (p.posts() > 0 || ledger.find(Ledger.POWER_MADE) != null) {
            stat(Ledger.POWER_MADE, p.supply());
            stat(Ledger.POWER_WANTED, p.demand());
            stat(Ledger.POWER_USED, p.used());
            stat(Ledger.POWER_STORED, p.stored());
            stat(Ledger.POWER_ROOM, p.capacity());
            double drones = DroneLevel.draw(team);
            if (drones > 0 || ledger.find(Ledger.POWER_DRONES) != null) stat(Ledger.POWER_DRONES, drones);
        }
        ledger.second();
    }

    // ------------------------------------------------------------------ for the screen

    /** What the client asked for: {tab, span, picks}. Anything odd in it is left out. */
    CompoundTag page(CompoundTag ask) {
        Span[] spans = Span.values();
        Span span = spans[Math.floorMod(ask.getByte("span"), spans.length)];
        int tab = Math.floorMod(ask.getByte("tab"), 4);
        CompoundTag out = new CompoundTag();
        out.putByte("span", (byte) span.ordinal());
        out.putByte("tab", (byte) tab);
        out.putLong("now", ledger.now());
        CompoundTag graphs = new CompoundTag();
        switch (tab) {
            case GOODS -> {
                List<Ledger.Row> rows = ledger.rows(span);
                int n = Math.min(MOST_ROWS, rows.size());
                ListTag ids = new ListTag();
                int[] made = new int[n], used = new int[n];
                long[] allMade = new long[n], allUsed = new long[n];
                for (int i = 0; i < n; i++) {
                    Ledger.Row r = rows.get(i);
                    ids.add(StringTag.valueOf(r.id()));
                    made[i] = Float.floatToIntBits((float) r.made());
                    used[i] = Float.floatToIntBits((float) r.used());
                    allMade[i] = r.totalMade();
                    allUsed[i] = r.totalUsed();
                }
                out.put("ids", ids);
                out.putIntArray("made", made);
                out.putIntArray("used", used);
                out.putLongArray("allMade", allMade);
                out.putLongArray("allUsed", allUsed);
                ListTag picks = ask.getList("picks", Tag.TAG_STRING);
                for (int i = 0; i < Math.min(MOST_PICKS, picks.size()); i++) {
                    String id = picks.getString(i);
                    if (!Sig.valid(id) || ledger.find(id) == null) continue;
                    graphs.putIntArray("+" + id, bits(ledger.graph(id, true, span)));
                    graphs.putIntArray("-" + id, bits(ledger.graph(id, false, span)));
                }
            }
            case POWER -> {
                for (String s : POWER_LINES) graphs.putIntArray(s, bits(ledger.levels(s, span)));
                if (ledger.find(Ledger.POWER_DRONES) != null) graphs.putIntArray(Ledger.POWER_DRONES, bits(ledger.levels(Ledger.POWER_DRONES, span)));
                CompoundTag habit = DroneLevel.habits(team);
                if (habit != null) out.put("habit", habit);
            }
            case MACHINES -> out.put("machines", Roster.page(team));
            default -> {
                for (String s : TROUBLE_LINES) {
                    // Per minute, as the goods are
                    float[] line = ledger.levels(s, span);
                    for (int i = 0; i < line.length; i++) line[i] *= 60;
                    graphs.putIntArray(s, bits(line));
                    out.putDouble("sum " + s, ledger.sum(s, span));
                    out.putDouble("all " + s, ledger.total(s));
                }
            }
        }
        out.put("graphs", graphs);
        return out;
    }

    private static int[] bits(float[] f) {
        int[] out = new int[f.length];
        for (int i = 0; i < f.length; i++) out[i] = Float.floatToIntBits(f[i]);
        return out;
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLong("now", ledger.now());
        CompoundTag all = new CompoundTag();
        for (Ledger.Entry e : ledger.entries()) {
            CompoundTag t = new CompoundTag();
            t.putLongArray("made", e.made.save());
            t.putLongArray("used", e.used.save());
            all.put(e.id, t);
        }
        tag.put("all", all);
        return tag;
    }

    private static LedgerData load(CompoundTag tag, int team) {
        LedgerData d = new LedgerData(team);
        d.ledger.load(tag.getLong("now"));
        CompoundTag all = tag.getCompound("all");
        for (String id : all.getAllKeys()) {
            CompoundTag t = all.getCompound(id);
            d.ledger.load(id, t.getLongArray("made"), t.getLongArray("used"));
        }
        return d;
    }
}
