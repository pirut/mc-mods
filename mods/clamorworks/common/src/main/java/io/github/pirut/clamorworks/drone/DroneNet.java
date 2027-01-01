package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.lib.Net;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Messages about drones, tags and what they ask for. */
public final class DroneNet {
    /** To clients: drones' legs ({@link DroneFeed}), and tags by chunk ({@link ChunkFeed}). */
    static final ResourceLocation DRONES = Clamorworks.id("drones"), PLATES = Clamorworks.id("tag_plates");
    /** To the server, about the open {@link WishMenu}: {menu, slot, n}, or {menu} to flip the switch. */
    private static final ResourceLocation WISH = Clamorworks.id("drone_wish");

    /** Set by the client. */
    public static Consumer<CompoundTag> clientDrones = tag -> {}, clientPlates = tag -> {};

    static void init() {
        Net.toClient(DRONES, tag -> clientDrones.accept(tag));
        Net.toClient(PLATES, tag -> clientPlates.accept(tag));
        Net.toServer(WISH, DroneNet::wish);
    }

    private static void wish(ServerPlayer player, CompoundTag tag) {
        if (!(player.containerMenu instanceof WishMenu m) || m.containerId != tag.getInt("menu") || player.isSpectator() || !m.stillValid(player)) return;
        if (tag.contains("slot")) m.amount(tag.getInt("slot"), tag.getInt("n"));
        else m.flip();
    }

    // ------------------------------------------------------------------ from the client

    /** Sets an amount; 0 clears the slot. */
    public static void amount(WishMenu menu, int slot, int n) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("menu", menu.containerId);
        tag.putInt("slot", slot);
        tag.putInt("n", n);
        Net.sendToServer(WISH, tag);
    }

    public static void flip(WishMenu menu) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("menu", menu.containerId);
        Net.sendToServer(WISH, tag);
    }

    private DroneNet() {}
}
