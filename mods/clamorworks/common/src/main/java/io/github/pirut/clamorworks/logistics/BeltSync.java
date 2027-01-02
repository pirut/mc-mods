package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.lib.Net;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** One tick's worth of changed belt cells: a single message per player. */
final class BeltSync {
    private static final ResourceLocation CHANNEL = Clamorworks.id("belts");
    /** Cells in one message at most; the rest goes in another. */
    private static final int MOST_CELLS = 2000;

    /** Set by the client's own start-up code. */
    static Consumer<CompoundTag> clientHandler = tag -> {};

    static void init() {
        Net.toClient(CHANNEL, tag -> clientHandler.accept(tag));
    }

    private static final class Message {
        final LongArrayList cells = new LongArrayList();
        final IntArrayList data = new IntArrayList();
        final List<ItemStack> kinds = new ArrayList<>();

        int kind(ItemStack s) {
            // Neighbouring cells mostly carry the same few things, which were added last
            for (int i = kinds.size() - 1; i >= 0; i--) if (ItemStack.isSameItemSameComponents(kinds.get(i), s)) return i;
            kinds.add(s);
            return kinds.size() - 1;
        }
    }

    private final ServerLevel level;
    private final long tick;
    private Map<ServerPlayer, Message> messages;

    BeltSync(ServerLevel level, long tick) {
        this.level = level;
        this.tick = tick;
    }

    void add(List<ServerPlayer> players, BlockPos pos, BeltGraph.Cell<ItemStack> cell) {
        if (messages == null) messages = new IdentityHashMap<>();
        long key = Spot.key(pos);
        for (ServerPlayer p : players) {
            Message m = messages.computeIfAbsent(p, k -> new Message());
            m.cells.add(key);
            m.data.add(cell.phase() | cell.count(0) << 8 | cell.count(1) << 16);
            for (int lane = 0; lane < 2; lane++) {
                for (int i = 0; i < cell.count(lane); i++) m.data.add(m.kind(cell.item(lane, i)) << 16 | cell.pos(lane, i));
            }
            if (m.cells.size() >= MOST_CELLS) {
                send(p, m);
                messages.remove(p);
            }
        }
    }

    void send() {
        if (messages != null) messages.forEach(this::send);
    }

    private void send(ServerPlayer player, Message m) {
        CompoundTag tag = new CompoundTag();
        tag.putLong("tick", tick);
        tag.putLongArray("cells", Spots.out(m.cells.toLongArray()));
        tag.putIntArray("data", m.data.toIntArray());
        // Plain items by number, which client and server agree on; the rest in full, where the number is 0
        int[] ids = new int[m.kinds.size()];
        ListTag full = new ListTag();
        for (int i = 0; i < ids.length; i++) {
            ItemStack s = m.kinds.get(i);
            if (s.getComponentsPatch().isEmpty()) ids[i] = Item.getId(s.getItem());
            else full.add(s.save(level.registryAccess()));
        }
        tag.putIntArray("kinds", ids);
        if (!full.isEmpty()) tag.put("full", full);
        Net.send(player, CHANNEL, tag);
    }

    /** Client: hands a message to the level's belts. */
    static void receive(Level level, CompoundTag tag) {
        int[] ids = tag.getIntArray("kinds"), data = tag.getIntArray("data");
        ListTag full = tag.getList("full", Tag.TAG_COMPOUND);
        List<ItemStack> kinds = new ArrayList<>(ids.length);
        int f = 0;
        for (int id : ids) kinds.add(id != 0 ? new ItemStack(Item.byId(id)) : ItemStack.parseOptional(level.registryAccess(), full.getCompound(f++)));
        BeltWorld world = BeltWorld.of(level);
        long tick = tag.getLong("tick");
        int at = 0;
        for (long cell : Spots.in(tag.getLongArray("cells"))) {
            if (at >= data.length) return;
            int head = data[at++], a = head >> 8 & 255, b = head >> 16 & 255;
            if (at + a + b > data.length) return;
            world.arrive(Spot.of(cell), BeltLoad.read(head & 255, a, data, at, a + b, kinds), null, 0, tick);
            at += a + b;
        }
    }
}
