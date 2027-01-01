package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.Turn;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.plan.Remote;
import io.github.pirut.clamorworks.plan.Uploads;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.lib.Net;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;

/**
 * Building from the Works Map: the messages, and the server's side of it up to {@link Remote}, which does the building. What a client asks
 * for is checked here: who, how often, which plan, how big, and only land that has been explored.
 */
public final class MapPlans {
    /** To the server: {do, ...}; and back: {do, ...}. */
    private static final ResourceLocation ASK = Clamorworks.id("map_build"), ANSWER = Clamorworks.id("map_build_answer");
    /** Ticks between two looks at what would come of something, and between two orders, for each player. */
    private static final int LOOK_EVERY = 4, ORDER_EVERY = 5;
    /** Blocks a plan may be moved up or down from the ground. */
    public static final int MOST_LIFT = 64;
    /** Chunks with planned blocks in one answer. */
    private static final int MOST_CHUNKS = 2000;

    /** What the client does with an answer; set at its start. */
    public static Consumer<CompoundTag> onAnswer = t -> {};

    /** What somebody wants to know next, and when they were last answered. */
    private static final class Asker {
        CompoundTag look;
        long looked = Long.MIN_VALUE / 2, ordered = Long.MIN_VALUE / 2;
    }

    private static final Map<ServerPlayer, Asker> ASKERS = new WeakHashMap<>();

    static void init() {
        Net.toClient(ANSWER, t -> onAnswer.accept(t));
        Net.toServer(ASK, MapPlans::asked);
    }

    static void clear() {
        ASKERS.clear();
    }

    private static boolean may(ServerPlayer p) {
        return !p.isSpectator() && p.isAlive() && p.mayBuild();
    }

    private static void asked(ServerPlayer p, CompoundTag t) {
        if (!may(p)) return;
        Asker a = ASKERS.computeIfAbsent(p, k -> new Asker());
        long now = p.server.getTickCount();
        switch (t.getString("do")) {
            // Only the last one counts: the pointer has moved on since the ones before
            case "look" -> a.look = t;
            case "order", "undo" -> {
                if (now - a.ordered < ORDER_EVERY) return;
                a.ordered = now;
                Consumer<Component> then = said -> say(p, said);
                if (t.getString("do").equals("undo")) {
                    Remote.hands.undo(p, then);
                    return;
                }
                Checked c = check(p, t);
                if (c.no != null) say(p, c.no);
                else Remote.hands.order(p, c.order, then);
            }
            case "have" -> have(p, t.getLong("plan"), Uploads.known(p.server, t.getLong("plan")) ? t.getLong("plan") : 0, null);
            case "part" -> {
                long as = t.getLong("plan");
                Uploads.take(p, t, (id, why) -> have(p, as, id, why == null ? Component.empty() : why));
            }
            case "blank" -> {
                if (now - a.ordered < ORDER_EVERY) return;
                a.ordered = now;
                say(p, Uploads.blank(p, t.getLong("plan"), t.getString("name"), t.getString("icon")));
            }
            default -> {
            }
        }
    }

    static void tick(MinecraftServer server) {
        if (ASKERS.isEmpty()) return;
        long now = server.getTickCount();
        for (Iterator<Map.Entry<ServerPlayer, Asker>> i = ASKERS.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<ServerPlayer, Asker> e = i.next();
            ServerPlayer p = e.getKey();
            Asker a = e.getValue();
            if (p.hasDisconnected()) {
                i.remove();
                continue;
            }
            if (a.look == null || now - a.looked < LOOK_EVERY || !may(p)) continue;
            CompoundTag t = a.look;
            a.look = null;
            a.looked = now;
            int seq = t.getInt("seq");
            Checked c = check(p, t);
            if (c.no != null) forecast(p, seq, Remote.Forecast.no(c.no));
            else Remote.hands.look(p, c.order, f -> forecast(p, seq, f));
        }
    }

    // ------------------------------------------------------------------ making sure

    private record Checked(Remote.Order order, Component no) {}

    private static Checked no(Component why) {
        return new Checked(null, why);
    }

    private static Checked check(ServerPlayer p, CompoundTag t) {
        MapGround.Sheet sheet = MapGround.byId(p.server, t.getString("world"));
        Remote.Kind[] kinds = Remote.Kind.values();
        int k = t.getInt("kind");
        if (sheet == null || k < 0 || k >= kinds.length) return no(Component.empty());
        // Drones and their towers know the open land and the one below it
        if (sheet.land() == Lands.ABOVE) return no(Txt.of("mapplan.not_here", "Nothing can be built from the map in this land"));
        ServerLevel level = sheet.level();
        Remote.Kind kind = kinds[k];
        int edge = 29_999_000;
        int x0 = Mth.clamp(t.getInt("x0"), -edge, edge), z0 = Mth.clamp(t.getInt("z0"), -edge, edge), x1 = Mth.clamp(t.getInt("x1"), -edge, edge), z1 = Mth.clamp(t.getInt("z1"), -edge, edge);
        Turn turn = Turn.of(t.getInt("turn"));
        // The land it takes up
        int ax, az, bx, bz;
        long plan = 0;
        String name = "";
        if (kind == Remote.Kind.PASTE) {
            plan = t.getLong("plan");
            PlanShape shape = Uploads.shape(p.server, plan);
            if (shape == null) return no(Txt.of("plan.lost", "This plan has faded: nobody used it for too long"));
            name = Uploads.name(t.getString("name"));
            int w = turn.width(shape.sx, shape.sz), d = turn.depth(shape.sx, shape.sz);
            ax = x0 - (w - 1) / 2;
            az = z0 - (d - 1) / 2;
            bx = ax + w - 1;
            bz = az + d - 1;
        } else {
            ax = Math.min(x0, x1);
            az = Math.min(z0, z1);
            bx = Math.max(x0, x1);
            bz = Math.max(z0, z1);
            x0 = ax;
            z0 = az;
            x1 = bx;
            z1 = bz;
            if (bx - ax >= Remote.WIDEST || bz - az >= Remote.WIDEST) return no(Txt.of("mapplan.wide", "A box can be %s blocks wide at most", Remote.WIDEST));
        }
        for (int cz = az >> 4; cz <= bz >> 4; cz++) {
            for (int cx = ax >> 4; cx <= bx >> 4; cx++) if (sheet.tile(cx, cz) == null) return no(Txt.of("mapplan.unknown", "Somebody has to have been there first"));
        }
        int y = t.contains("y") ? Mth.clamp(t.getInt("y"), Lands.bottom(level), Lands.top(level) - 1) : Remote.AUTO;
        int lift = Mth.clamp(t.getInt("lift"), -MOST_LIFT, MOST_LIFT);
        return new Checked(new Remote.Order(level, kind, plan, name, x0, z0, x1, z1, y, lift, sheet.under(), turn, t.getBoolean("clear")), null);
    }

    // ------------------------------------------------------------------ answers

    private static void say(ServerPlayer p, Component what) {
        if (p.hasDisconnected()) return;
        CompoundTag t = answer("said");
        t.putString("text", json(what));
        Net.send(p, ANSWER, t);
    }

    /** @param as the number it was asked for by. @param id the one it has here; 0 if it isn't here. @param why null for a plain question; else the plan was sent, and this says what was wrong with it */
    private static void have(ServerPlayer p, long as, long id, Component why) {
        CompoundTag t = answer("have");
        t.putLong("as", as);
        t.putLong("id", id);
        if (why != null) t.putString("sent", json(why));
        Net.send(p, ANSWER, t);
    }

    private static void forecast(ServerPlayer p, int seq, Remote.Forecast f) {
        if (p.hasDisconnected()) return;
        CompoundTag t = answer("look");
        t.putInt("seq", seq);
        if (f.no() != null) t.putString("no", json(f.no()));
        if (f.y() != Remote.AUTO) t.putInt("y", f.y());
        t.putInt("blocks", f.blocks());
        t.putInt("reached", f.reached());
        t.putInt("there", f.there());
        t.putInt("blocked", f.blocked());
        t.putInt("more", f.more());
        t.putInt("builders", f.builders());
        t.putDouble("power", f.power());
        ListTag items = new ListTag();
        IntArrayList counts = new IntArrayList();
        for (ItemStack s : f.missing()) {
            items.add(StringTag.valueOf(ModItems.id(s)));
            counts.add(s.getCount());
        }
        t.put("missing", items);
        t.putIntArray("counts", counts.toIntArray());
        Net.send(p, ANSWER, t);
    }

    private static CompoundTag answer(String what) {
        CompoundTag t = new CompoundTag();
        t.putString("do", what);
        return t;
    }

    private static String json(Component c) {
        return Component.Serializer.toJson(c, RegistryAccess.EMPTY);
    }

    // ------------------------------------------------------------------ the layer

    /** What kinds of planned blocks look like on the map: to be built, taken down, changed. */
    public static final int BUILD = 0, DOWN = 1, CHANGE = 2;

    static int look(Remote.Kind kind) {
        return switch (kind) {
            case PASTE -> BUILD;
            case TAKE_DOWN, ERASE -> DOWN;
            default -> CHANGE;
        };
    }

    /** Planned blocks from above, chunk by chunk: its place, which looks it has (a bit each), and 256 bits for each of those, row by row. */
    static long[] cells(ServerLevel level, int x0, int z0, int x1, int z1) {
        // In order, so that two looks at the same plans come out the same
        TreeMap<Long, long[]> chunks = new TreeMap<>();
        Remote.hands.planned(level, x0, z0, x1, z1, (x, z, kind) -> {
            if (x < x0 || x > x1 || z < z0 || z > z1) return;
            long key = ChunkPos.asLong(x >> 4, z >> 4);
            long[] bits = chunks.get(key);
            if (bits == null) {
                if (chunks.size() >= MOST_CHUNKS) return;
                chunks.put(key, bits = new long[12]);
            }
            bits[look(kind) * 4 + ((z & 15) >> 2)] |= 1L << ((z & 3) * 16 + (x & 15));
        });
        LongArrayList out = new LongArrayList();
        for (Map.Entry<Long, long[]> e : chunks.entrySet()) {
            long[] b = e.getValue();
            int has = 0;
            for (int i = 0; i < 12; i++) if (b[i] != 0) has |= 1 << i / 4;
            out.add(e.getKey().longValue());
            out.add(has);
            for (int i = 0; i < 12; i++) if ((has >> i / 4 & 1) != 0) out.add(b[i]);
        }
        return out.toLongArray();
    }

    /** What a team has ordered. */
    static ListTag works(ServerLevel level, int team) {
        ListTag out = new ListTag();
        for (Remote.Work w : Remote.hands.works(level)) {
            if (out.size() >= 200) break;
            if (Teams.team(level.getServer(), w.by()) != team) continue;
            CompoundTag t = new CompoundTag();
            t.putInt("look", look(w.kind()));
            t.putString("name", w.name());
            t.putIntArray("box", new int[] {w.x0(), w.z0(), w.x1(), w.z1()});
            t.putInt("total", w.total());
            t.putInt("left", w.left());
            t.putBoolean("going", w.going());
            ServerPlayer by = w.by() == null ? null : level.getServer().getPlayerList().getPlayer(w.by());
            if (by != null) t.putString("by", by.getGameProfile().getName());
            out.add(t);
        }
        return out;
    }

    /**
     * For the demo world: puts the land round a place on the map and orders a plan there, by the same way as one that comes from a player's
     * screen. {@code then} gets a line about what came of it, maybe more than once.
     */
    public static void demo(ServerPlayer by, BlockPos at, PlanShape shape, Consumer<String> then) {
        ServerLevel level = by.serverLevel();
        MapGround.Sheet sheet = MapGround.sheet(level, Lands.at(level, at));
        int seen = WorksMap.explore(sheet, at, 1);
        CompoundTag t = new CompoundTag();
        t.putString("world", sheet.id());
        t.putInt("kind", Remote.Kind.PASTE.ordinal());
        t.putLong("plan", Uploads.keep(level.getServer(), shape, by.getUUID()));
        t.putString("name", "Map");
        t.putInt("x0", at.getX());
        t.putInt("z0", at.getZ());
        Checked c = check(by, t);
        if (c.no != null) {
            then.accept("refused: " + c.no.getString() + ", " + seen + " columns on the map");
            return;
        }
        Remote.hands.look(by, c.order, f -> {
            String guess = f.no() != null ? f.no().getString() : f.blocks() + " blocks, " + f.reached() + " reached, " + f.builders() + " builders, height " + f.y() + " for " + at.getY();
            Remote.hands.order(by, c.order, said -> then.accept(said.getString() + " (" + guess + ")"));
        });
    }

    // ------------------------------------------------------------------ from the client

    /** {do: look (with seq), order, undo, have, part, blank} */
    public static void ask(String what, CompoundTag t) {
        t.putString("do", what);
        Net.sendToServer(ASK, t);
    }

    private MapPlans() {}
}
