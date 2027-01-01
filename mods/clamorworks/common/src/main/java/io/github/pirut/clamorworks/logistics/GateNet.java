package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.gate.GateRules;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.lib.Net;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Messages about Echo Gates. What comes from a client is about the gate whose screen that player was last shown, and is dropped if it isn't. */
public final class GateNet {
    /** To clients: {pos, open?, name, color, goal, stored, may, goals: [{id, name, color, where, price}]}. */
    private static final ResourceLocation SHOW = Clamorworks.id("gate");
    /** To the server: {pos} asks for the same again; with {name, color, goal} it sets them first. */
    private static final ResourceLocation EDIT = Clamorworks.id("gate_edit");
    private static final int MOST = 200;

    /** Set by the client. */
    public static Consumer<CompoundTag> client = tag -> {};

    /** The gate each player has open. Opening goes through an ordinary click on the block, where mods that protect land have their say. */
    private static final Map<ServerPlayer, BlockPos> OPEN = new WeakHashMap<>();

    static void init() {
        Net.toClient(SHOW, tag -> client.accept(tag));
        Net.toServer(EDIT, GateNet::heard);
    }

    static void clear() {
        OPEN.clear();
    }

    public static void send(CompoundTag tag) {
        Net.sendToServer(EDIT, tag);
    }

    static void open(ServerPlayer player, GateBlockEntity gate) {
        ServerLevel level = player.serverLevel();
        if (!GateBook.mine(player, gate.entry(level))) {
            player.displayClientMessage(Txt.of("gate.foreign", "This gate belongs to another team").withStyle(ChatFormatting.YELLOW), true);
            Sounds.TOOL_REFUSE.to(player);
            return;
        }
        OPEN.put(player, gate.getBlockPos());
        show(player, level, gate, true);
    }

    private static void heard(ServerPlayer player, CompoundTag tag) {
        ServerLevel level = player.serverLevel();
        BlockPos pos = Spot.get(tag, "pos");
        if (!pos.equals(OPEN.get(player)) || player.isSpectator() || !player.isAlive() || !player.canInteractWithBlock(pos, 6)) return;
        if (!(Chunks.entity(level, pos) instanceof GateBlockEntity gate) || !GateBook.mine(player, gate.entry(level))) return;
        if (tag.contains("name") && player.mayBuild() && level.mayInteract(player, pos)) {
            GateBook.Gate to = GateBook.of(player.server).get(tag.getInt("goal"));
            gate.set(level, tag.getString("name"), tag.getInt("color"), to != null && GateBook.mine(player, to) ? to.id : 0);
        }
        show(player, level, gate, false);
    }

    private static void show(ServerPlayer player, ServerLevel level, GateBlockEntity gate, boolean open) {
        GateBook book = GateBook.of(player.server);
        GateBook.Gate me = gate.entry(level);
        CompoundTag tag = new CompoundTag();
        Spot.put(tag, "pos", gate.getBlockPos());
        tag.putBoolean("open", open);
        tag.putBoolean("may", player.mayBuild());
        tag.putString("name", me.name);
        tag.putInt("color", me.color.getId());
        tag.putInt("goal", me.goal);
        tag.putInt("stored", (int) gate.charge());
        ListTag list = new ListTag();
        List<GateBook.Gate> goals = book.goals(player, me);
        goals.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        for (GateBook.Gate g : goals) {
            if (list.size() >= MOST) break;
            CompoundTag t = new CompoundTag();
            t.putInt("id", g.id);
            t.putString("name", g.name);
            t.putInt("color", g.color.getId());
            t.putInt("price", (int) GateBook.price(player.server, me, g, 0));
            t.putString("where", Component.Serializer.toJson(where(player, me, g), RegistryAccess.EMPTY));
            list.add(t);
        }
        tag.put("goals", list);
        Net.send(player, SHOW, tag);
    }

    private static Component where(ServerPlayer player, GateBook.Gate me, GateBook.Gate to) {
        int blocks = (int) Math.round(GateBook.distance(player.server, me, to));
        return GateBook.elsewhere(player.server, me, to) ? Txt.of("gate.where_else", "%s, %s blocks", world(player.server.getLevel(to.world), to), blocks) : Txt.of("gate.where", "%s blocks", blocks);
    }

    /** A world by the name players use. */
    private static Component world(@Nullable ServerLevel level, GateBook.Gate g) {
        if (level == null) return Component.literal(g.world.location().toString());
        int land = Lands.at(level, g.pos);
        if (land == Lands.BELOW || g.world == Level.NETHER) return Txt.of("gate.nether", "the Nether");
        if (land == Lands.ABOVE || g.world == Level.END) return Txt.of("gate.end", "the End");
        return g.world == Level.OVERWORLD ? Txt.of("gate.overworld", "the Overworld") : Component.literal(g.world.location().getPath().replace('_', ' '));
    }

    /** What a full battery holds, for the gauge. */
    public static int holds() {
        return (int) GateRules.HOLDS;
    }

    private GateNet() {}
}
