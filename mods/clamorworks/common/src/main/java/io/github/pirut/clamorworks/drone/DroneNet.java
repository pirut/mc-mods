package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.lib.Net;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Messages about drones, tags and what they ask for. */
public final class DroneNet {
    /** To clients: drones' legs ({@link DroneFeed}), and tags by chunk ({@link ChunkFeed}). */
    static final ResourceLocation DRONES = Clamorworks.id("drones"), PLATES = Clamorworks.id("tag_plates");
    /** To the server, about the open {@link WishMenu}: {menu, slot, n} or {menu, slot, item}, or {menu} to flip the switch. */
    private static final ResourceLocation WISH = Clamorworks.id("drone_wish");
    /** To the server: {item id: how many more of it} for the player's own radio, as from the planner. */
    private static final ResourceLocation ASK = Clamorworks.id("radio_ask");
    /** Kinds in one such message. */
    private static final int MOST_KINDS = 64;

    /** Set by the client. */
    public static Consumer<CompoundTag> clientDrones = tag -> {}, clientPlates = tag -> {};

    static void init() {
        Net.toClient(DRONES, tag -> clientDrones.accept(tag));
        Net.toClient(PLATES, tag -> clientPlates.accept(tag));
        Net.toServer(WISH, DroneNet::wish);
        Net.toServer(ASK, DroneNet::ask);
    }

    private static void wish(ServerPlayer player, CompoundTag tag) {
        if (!(player.containerMenu instanceof WishMenu m) || m.containerId != tag.getInt("menu") || player.isSpectator() || !m.stillValid(player)) return;
        if (tag.contains("item")) m.picture(tag.getInt("slot"), item(tag.getString("item")));
        else if (tag.contains("slot")) m.amount(tag.getInt("slot"), tag.getInt("n"));
        else m.flip();
    }

    private static void ask(ServerPlayer player, CompoundTag tag) {
        if (player.isSpectator()) return;
        Map<Item, Integer> things = new LinkedHashMap<>();
        for (String id : tag.getAllKeys()) {
            Item item = ModItems.item(id);
            int n = tag.getInt(id);
            if (item != Items.AIR && n > 0 && things.size() < MOST_KINDS) things.put(item, Math.min(n, Wishes.MOST));
        }
        if (things.isEmpty()) return;
        MutableComponent says;
        if (!Radios.carries(player)) {
            says = Txt.of("radio.none", "Take a Drone Radio along to ask for things").withStyle(ChatFormatting.YELLOW);
        } else {
            int left = Radios.ask(player, things);
            says = left == 0 ? Txt.of("radio.asked", "Your radio asks for all of it") : Txt.of("radio.asked_some", "Your radio is full: no place for %s of them", left).withStyle(ChatFormatting.YELLOW);
        }
        player.displayClientMessage(says, true);
    }

    /** Empty for anything that is no item's name. */
    private static ItemStack item(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        return key == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(key));
    }

    // ------------------------------------------------------------------ from the client

    /** Asks the drones for so many more of these, over the player's radio. */
    public static void ask(Map<String, Integer> things) {
        CompoundTag tag = new CompoundTag();
        things.forEach(tag::putInt);
        Net.sendToServer(ASK, tag);
    }

    /** Sets an amount; 0 clears the slot. */
    public static void amount(WishMenu menu, int slot, int n) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("menu", menu.containerId);
        tag.putInt("slot", slot);
        tag.putInt("n", n);
        Net.sendToServer(WISH, tag);
    }

    /** Puts an item's picture in a slot. */
    public static void picture(WishMenu menu, int slot, String item) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("menu", menu.containerId);
        tag.putInt("slot", slot);
        tag.putString("item", item);
        Net.sendToServer(WISH, tag);
    }

    public static void flip(WishMenu menu) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("menu", menu.containerId);
        Net.sendToServer(WISH, tag);
    }

    private DroneNet() {}
}
