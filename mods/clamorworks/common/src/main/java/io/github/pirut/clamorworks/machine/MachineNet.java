package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.lib.Net;
import io.github.pirut.lib.ServerEvents;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Messages between machine screens and the server. Everything from a client is about the machine menu that player has
 * open right now, and is dropped if it isn't.
 */
public final class MachineNet {
    /** To clients: the world's research. */
    static final ResourceLocation TECH = Clamorworks.id("tech");
    /** To the server: {menu, recipe}, {menu, tech} and {menu}. */
    private static final ResourceLocation PICK = Clamorworks.id("pick_recipe"), START = Clamorworks.id("start_tech"), RING = Clamorworks.id("ring_bell");

    /** Set by the client, so nothing here names a client class. */
    public static Consumer<CompoundTag> clientTech = tag -> {};
    /** Set by the client: opens the Din map. */
    public static Runnable openDinMap = () -> {};

    static void init() {
        Net.toClient(TECH, tag -> clientTech.accept(tag));
        Net.toServer(PICK, (player, tag) -> {
            MachineMenu menu = menu(player, tag);
            if (menu != null) menu.pick(player, tag.contains("recipe") ? Recipes.byId(tag.getString("recipe")) : null);
        });
        Net.toServer(START, (player, tag) -> {
            MachineMenu menu = menu(player, tag);
            if (menu != null && menu.spec.category() == Category.RESEARCH) TechState.get(player.server).start(tag.getString("tech"));
        });
        Net.toServer(RING, (player, tag) -> {
            MachineMenu menu = menu(player, tag);
            if (menu == null || menu.owner() == null || !(menu.owner().work() instanceof BellWork bell) || !bell.canRing()) return;
            player.closeContainer();
            bell.ring((ServerLevel) player.level(), player);
        });
        ServerEvents.onTick(TechState::tick);
        ServerEvents.onStopped(TechState::stopped);
    }

    /** The machine menu a message is about, if the player still has it open and stands near it. */
    private static MachineMenu menu(ServerPlayer player, CompoundTag tag) {
        return player.containerMenu instanceof MachineMenu m && m.containerId == tag.getInt("menu") && !player.isSpectator() && m.stillValid(player) ? m : null;
    }

    // ------------------------------------------------------------------ from the client

    /** Null for none. */
    public static void pickRecipe(MachineMenu menu, String recipe) {
        CompoundTag tag = about(menu);
        if (recipe != null) tag.putString("recipe", recipe);
        Net.sendToServer(PICK, tag);
    }

    public static void startTech(MachineMenu menu, String tech) {
        CompoundTag tag = about(menu);
        tag.putString("tech", tech);
        Net.sendToServer(START, tag);
    }

    public static void ringBell(MachineMenu menu) {
        Net.sendToServer(RING, about(menu));
    }

    private static CompoundTag about(MachineMenu menu) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("menu", menu.containerId);
        return tag;
    }

    private MachineNet() {}
}
