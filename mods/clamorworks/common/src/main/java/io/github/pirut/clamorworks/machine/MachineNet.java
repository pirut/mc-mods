package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.logic.LogicLook;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.lib.Net;
import io.github.pirut.lib.ServerEvents;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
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
    private static final ResourceLocation PICK = Clamorworks.id("pick_recipe"), START = Clamorworks.id("start_tech"), RING = Clamorworks.id("ring_bell"),
            TURN = Clamorworks.id("turn_dial");

    /** To the server: {pos} of a block in view. Back: {pos, text}, text missing if there is nothing to add. */
    private static final ResourceLocation LOOK = Clamorworks.id("look"), SEEN = Clamorworks.id("seen");
    /** How far off a block may be to be asked about, and how often, in ticks. */
    private static final int LOOK_REACH = 12, LOOK_EVERY = 3;
    private static final Map<ServerPlayer, Long> LOOKED = new WeakHashMap<>();

    /** Set by the client: a position and how the thing there is doing (or null). */
    public static BiConsumer<BlockPos, Component> seen = (pos, text) -> {};
    /** Set by the client, so nothing here names a client class. */
    public static Consumer<CompoundTag> clientTech = tag -> {};
    /** Set by the client: opens the Din map. */
    public static Runnable openDinMap = () -> {};

    static void init() {
        Hands.init();
        MachineFill.init();
        Net.toClient(TECH, tag -> clientTech.accept(tag));
        Net.toServer(LOOK, MachineNet::answerLook);
        Net.toClient(SEEN, tag -> {
            BlockPos pos = Spot.get(tag, "pos");
            seen.accept(pos, tag.contains("text") ? Component.Serializer.fromJson(tag.getString("text"), RegistryAccess.EMPTY) : null);
        });
        Net.toServer(PICK, (player, tag) -> {
            MachineMenu menu = menu(player, tag);
            if (menu == null) return;
            Recipe recipe = tag.contains("recipe") ? Crafts.recipe(player.level(), tag.getString("recipe")) : null;
            // Without a recipe it is to be cleared; one we don't know is a mistake
            if (recipe != null || !tag.contains("recipe")) menu.pick(player, recipe);
        });
        Net.toServer(START, (player, tag) -> {
            MachineMenu menu = menu(player, tag);
            if (menu == null || menu.owner() == null || menu.spec.category() != Category.RESEARCH) return;
            TechState desk = Teams.research(menu.owner());
            // The board shows one's own team's research: at somebody else's desk that would pick the wrong thing
            if (desk == Teams.research(player)) desk.start(tag.getString("tech"));
            else player.displayClientMessage(Txt.of("team.their_desk", "This desk works for %s", Teams.name(player.server, desk.team())), true);
        });
        Net.toServer(RING, (player, tag) -> {
            MachineMenu menu = menu(player, tag);
            if (menu == null || menu.owner() == null || !(menu.owner().work() instanceof BellWork bell) || !bell.canRing()) return;
            player.closeContainer();
            bell.ring((ServerLevel) player.level(), player);
        });
        Net.toServer(TURN, (player, tag) -> {
            MachineMenu menu = menu(player, tag);
            if (menu != null && menu.owner() != null) menu.owner().work().turn(tag.getInt("to"));
        });
        ServerEvents.onTick(TechState::tick);
        ServerEvents.onStopped(TechState::stopped);
    }

    private static void answerLook(ServerPlayer player, CompoundTag ask) {
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        Long last = LOOKED.get(player);
        if (last != null && Math.abs(now - last) < LOOK_EVERY) return;
        LOOKED.put(player, now);
        BlockPos pos = Spot.get(ask, "pos");
        // The chunk check comes first: asking about a block must never load one
        if (player.blockPosition().distManhattan(pos) > 3 * LOOK_REACH || !level.isLoaded(pos)) return;
        CompoundTag tag = new CompoundTag();
        Spot.put(tag, "pos", pos);
        Component text = LogicLook.add(level, pos, Look.now(level, pos));
        if (text != null) tag.putString("text", Component.Serializer.toJson(text, RegistryAccess.EMPTY));
        Net.send(player, SEEN, tag);
    }

    /** The machine menu a message is about, if the player still has it open and stands near it. */
    private static MachineMenu menu(ServerPlayer player, CompoundTag tag) {
        return player.containerMenu instanceof MachineMenu m && m.containerId == tag.getInt("menu") && !player.isSpectator() && m.stillValid(player) ? m : null;
    }

    // ------------------------------------------------------------------ from the client

    /** Asks how the thing at a position is doing; the answer goes to {@link #seen}. */
    public static void lookAt(BlockPos pos) {
        CompoundTag tag = new CompoundTag();
        Spot.put(tag, "pos", pos);
        Net.sendToServer(LOOK, tag);
    }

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

    /** Turns what the machine has to turn: a reactor's drive. */
    public static void turn(MachineMenu menu, int to) {
        CompoundTag tag = about(menu);
        tag.putInt("to", to);
        Net.sendToServer(TURN, tag);
    }

    private static CompoundTag about(MachineMenu menu) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("menu", menu.containerId);
        return tag;
    }

    private MachineNet() {}
}
