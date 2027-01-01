package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.craft.Bench;
import io.github.pirut.clamorworks.core.craft.Deed;
import io.github.pirut.clamorworks.core.craft.Deeds;
import io.github.pirut.clamorworks.core.craft.Handiwork;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.lib.Net;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Crafting by hand, from the pages of the handbook. {@link Handiwork} finds out how, {@link Bench} is each player's queue; here they get the
 * player's pockets and the messages. A queue is saved in the player's own file together with the pockets, so the two always belong together.
 * It works while the player is there, and nobody can lose anything by leaving or dying.
 */
public final class Hands {
    /** To the server: {item, n}, or {back} with the line's number and {item}. Back to that player: {@link #write}. */
    private static final ResourceLocation ASK = Clamorworks.id("hands_ask"), QUEUE = Clamorworks.id("hands");
    private static final String SAVED = "clamorworks_hands";
    /** Ticks between two wishes of one player. */
    private static final int ASK_EVERY = 3;
    /** What the crafting table does at once takes hands this long. */
    private static final int TABLE_TICKS = 10;

    private static final Map<UUID, Bench> BENCHES = new HashMap<>();
    /** The version each connection has seen. */
    private static final Map<Object, Integer> SENT = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> ASKED = new WeakHashMap<>();

    /** Set by the client: its player's queue. */
    public static Consumer<CompoundTag> client = tag -> {};

    static void init() {
        Net.toClient(QUEUE, tag -> client.accept(tag));
        Net.toServer(ASK, Hands::asked);
        ServerEvents.onTick(Hands::tick);
        ServerEvents.onStopped(server -> {
            BENCHES.clear();
            SERVER.from = null;
        });
    }

    // ------------------------------------------------------------------ what hands can do

    /** One for each side, as in {@link Crafts}. */
    private static final class Known {
        List<?> from;
        Deeds deeds;
    }

    private static final Known SERVER = new Known(), CLIENT = new Known();

    /** Everything that can be made by hand, ours and the crafting table's. */
    public static Deeds deeds(Level level) {
        Known k = level.isClientSide ? CLIENT : SERVER;
        List<Crafts.Craft> now = Crafts.all(level);
        if (k.from != now) {
            Collection<Deed> out = new ArrayList<>();
            for (Crafts.Craft c : now) out.add(deed(c));
            k.deeds = new Deeds(out);
            k.from = now;
        }
        return k.deeds;
    }

    private static Deed deed(Crafts.Craft c) {
        Recipe r = c.recipe();
        List<Deed.Need> in = new ArrayList<>();
        for (int i = 0; i < r.in().size(); i++) {
            Set<String> any = new LinkedHashSet<>();
            for (ItemStack s : c.any().get(i).getItems()) any.add(ModItems.id(s));
            in.add(new Deed.Need(List.copyOf(any), r.in().get(i).count()));
        }
        return new Deed(r.id(), null, in, r.out().get(0), TABLE_TICKS);
    }

    private static Predicate<String> known(ServerPlayer player) {
        return Teams.research(player)::has;
    }

    /** What a player has of everything that is as it comes: nothing worn, named or filled. Either side. */
    public static Map<String, Integer> pockets(Player player) {
        Map<String, Integer> out = new HashMap<>();
        Inventory inv = player.getInventory();
        for (ItemStack s : inv.items) if (plain(s)) out.merge(ModItems.id(s), s.getCount(), Integer::sum);
        for (ItemStack s : inv.offhand) if (plain(s)) out.merge(ModItems.id(s), s.getCount(), Integer::sum);
        return out;
    }

    private static boolean plain(ItemStack s) {
        return !s.isEmpty() && s.getComponentsPatch().isEmpty();
    }

    private record Bag(ServerPlayer player) implements Bench.Pockets {
        @Override
        public Map<String, Integer> all() {
            return pockets(player);
        }

        @Override
        public void take(String item, int n) {
            Inventory inv = player.getInventory();
            // From the far end, so the hotbar is the last to go
            int left = n;
            for (int i = inv.items.size() - 1; i >= 0 && left > 0; i--) left -= from(inv.items.get(i), item, left);
            for (ItemStack s : inv.offhand) left -= from(s, item, left);
            inv.setChanged();
        }

        private static int from(ItemStack s, String item, int most) {
            if (most <= 0 || !plain(s) || !ModItems.id(s).equals(item)) return 0;
            int n = Math.min(most, s.getCount());
            s.shrink(n);
            return n;
        }

        @Override
        public int put(String item, int n) {
            int left = n;
            while (left > 0) {
                ItemStack s = ModItems.stack(item, 1);
                // Of a mod that is gone
                if (s.isEmpty()) return 0;
                int some = Math.min(left, s.getMaxStackSize());
                s.setCount(some);
                player.getInventory().add(s);
                int in = some - s.getCount();
                left -= in;
                if (in < some) break;
            }
            return left;
        }

        @Override
        public boolean free() {
            return player.hasInfiniteMaterials();
        }
    }

    // ------------------------------------------------------------------ on the server

    private static Bench bench(ServerPlayer player) {
        return BENCHES.computeIfAbsent(player.getUUID(), id -> new Bench());
    }

    private static boolean can(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator();
    }

    private static void asked(ServerPlayer player, CompoundTag tag) {
        if (!can(player)) return;
        Bench bench = bench(player);
        String item = tag.getString("item");
        if (tag.contains("back")) {
            int i = tag.getInt("back");
            List<Bench.Order> all = bench.orders();
            // The queue may have moved on since that was clicked
            if (i >= 0 && i < all.size() && all.get(i).item().equals(item)) giveBack(player, bench.cancel(i));
            return;
        }
        long now = player.serverLevel().getGameTime();
        Long last = ASKED.get(player);
        if (last != null && Math.abs(now - last) < ASK_EVERY) return;
        ASKED.put(player, now);
        int n = tag.getInt("n");
        if (n <= 0 || n > Handiwork.MOST * 64 || deeds(player.level()).making(item).isEmpty()) return;
        boolean full = bench.full();
        Handiwork.Plan plan = bench.add(new Bag(player), deeds(player.level()), known(player), item, n);
        if (plan.possible()) return;
        MutableComponent why = plan.missing().isEmpty() ? full ? Txt.of("hands.full", "Your hands have enough to do") : Txt.of("hands.cannot", "That can't be made by hand now")
                : Txt.of("hands.missing", "Missing: %s", names(plan.missing()));
        player.displayClientMessage(why.withStyle(ChatFormatting.YELLOW), true);
    }

    /** For the demo's test, as its somebody has no screen and isn't on the list of players: a wish, and then so many ticks of work. False if it can't be made. */
    public static boolean work(ServerPlayer player, String item, int n, int ticks) {
        Bench bench = bench(player);
        boolean can = bench.add(new Bag(player), deeds(player.level()), known(player), item, n).possible();
        for (int i = 0; i < ticks; i++) bench.tick(new Bag(player), deeds(player.level()), known(player));
        return can;
    }

    /** "3 Iron Ingot, 1 Coal" */
    public static Component names(Map<String, Integer> items) {
        MutableComponent out = Component.empty();
        boolean first = true;
        for (Map.Entry<String, Integer> e : items.entrySet()) {
            if (!first) out.append(", ");
            out.append(e.getValue() + " ").append(ModItems.stack(e.getKey(), 1).getHoverName());
            first = false;
        }
        return out;
    }

    private static void tick(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Bench bench = BENCHES.get(p.getUUID());
            if (bench == null) continue;
            if (can(p) && !bench.orders().isEmpty()) {
                Bench.Result r = bench.tick(new Bag(p), deeds(p.level()), known(p));
                if (r.made() != null) ModItems.stack(r.made().item(), r.made().count()).onCraftedBy(p.level(), p, r.made().count());
                if (r.order() != null) (bench.orders().isEmpty() ? Sounds.NOTICE_CRAFT : Sounds.NOTICE_CRAFT_STEP).to(p);
            }
            Integer seen = SENT.get(p.connection);
            if (seen == null ? bench.orders().isEmpty() : seen == bench.version()) continue;
            if (!Net.canSend(p, QUEUE)) continue;
            SENT.put(p.connection, bench.version());
            Net.send(p, QUEUE, write(p, bench));
        }
    }

    /** What the client shows: the lines, and how much of what is in the pockets they will still need ("bound", less than 0 for what they will add). */
    private static CompoundTag write(ServerPlayer player, Bench bench) {
        Map<String, Integer> bound = pockets(player);
        bench.after(new Bag(player), deeds(player.level()), known(player)).forEach((k, n) -> bound.merge(k, -n, Integer::sum));
        bound.values().removeIf(n -> n == 0);
        ListTag lines = new ListTag();
        for (Bench.Order o : bench.orders()) {
            CompoundTag t = new CompoundTag();
            t.putString("item", o.item());
            t.putInt("left", o.left());
            t.putByte("state", (byte) o.state().ordinal());
            t.putInt("rest", o.rest());
            if (o.making() != null) {
                t.put("making", one(o.making()));
                t.putInt("at", o.at());
                t.putInt("ticks", o.ticks());
            }
            if (!o.missing().isEmpty()) t.put("missing", counts(o.missing()));
            lines.add(t);
        }
        CompoundTag out = new CompoundTag();
        out.put("lines", lines);
        out.put("bound", counts(bound));
        return out;
    }

    private static void giveBack(ServerPlayer player, List<Ing> things) {
        for (Ing i : things) {
            int left = i.count();
            while (left > 0) {
                ItemStack s = ModItems.stack(i.item(), 1);
                if (s.isEmpty()) break;
                s.setCount(Math.min(left, s.getMaxStackSize()));
                left -= s.getCount();
                // At the feet, if there is no room
                player.getInventory().placeItemBackInInventory(s);
            }
        }
    }

    /** Just before a player's things drop, or stay, as the game's rules have it: what was in the making goes the same way. */
    public static void died(ServerPlayer player) {
        Bench bench = BENCHES.get(player.getUUID());
        if (bench != null) giveBack(player, bench.clear());
    }

    // ------------------------------------------------------------------ from the client

    public static void make(String item, int n) {
        CompoundTag tag = new CompoundTag();
        tag.putString("item", item);
        tag.putInt("n", n);
        Net.sendToServer(ASK, tag);
    }

    /** Takes a line off the queue. */
    public static void takeBack(int line, String item) {
        CompoundTag tag = new CompoundTag();
        tag.putString("item", item);
        tag.putInt("back", line);
        Net.sendToServer(ASK, tag);
    }

    // ------------------------------------------------------------------ saving, with the player

    public static void save(ServerPlayer player, CompoundTag into) {
        Bench bench = BENCHES.get(player.getUUID());
        if (bench == null || bench.orders().isEmpty()) return;
        ListTag all = new ListTag();
        for (Bench.Saved s : bench.save()) {
            CompoundTag t = new CompoundTag();
            t.putString("item", s.item());
            t.putInt("left", s.left());
            t.put("tray", counts(s.tray()));
            t.put("done", counts(s.done()));
            ListTag held = new ListTag();
            for (Ing i : s.held()) held.add(one(i));
            t.put("held", held);
            if (s.making() != null) t.put("making", one(s.making()));
            t.putBoolean("goal", s.goal());
            t.putInt("at", s.at());
            t.putInt("ticks", s.ticks());
            all.add(t);
        }
        into.put(SAVED, all);
    }

    public static void load(ServerPlayer player, CompoundTag from) {
        ListTag all = from.getList(SAVED, Tag.TAG_COMPOUND);
        if (all.isEmpty()) {
            BENCHES.remove(player.getUUID());
            return;
        }
        List<Bench.Saved> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            CompoundTag t = all.getCompound(i);
            List<Ing> held = new ArrayList<>();
            ListTag in = t.getList("held", Tag.TAG_COMPOUND);
            for (int k = 0; k < in.size(); k++) held.add(one(in.getCompound(k)));
            out.add(new Bench.Saved(t.getString("item"), t.getInt("left"), counts(t.getCompound("tray")), counts(t.getCompound("done")), held,
                    t.contains("making") ? one(t.getCompound("making")) : null, t.getBoolean("goal"), t.getInt("at"), t.getInt("ticks")));
        }
        Bench bench = new Bench();
        bench.load(out);
        BENCHES.put(player.getUUID(), bench);
    }

    private static CompoundTag one(Ing i) {
        CompoundTag t = new CompoundTag();
        t.putString("item", i.item());
        t.putInt("n", i.count());
        return t;
    }

    public static Ing one(CompoundTag t) {
        return new Ing(t.getString("item"), t.getInt("n"));
    }

    private static CompoundTag counts(Map<String, Integer> all) {
        CompoundTag t = new CompoundTag();
        all.forEach(t::putInt);
        return t;
    }

    public static Map<String, Integer> counts(CompoundTag t) {
        Map<String, Integer> out = new HashMap<>();
        for (String k : t.getAllKeys()) out.put(k, t.getInt(k));
        return out;
    }

    private Hands() {}
}
