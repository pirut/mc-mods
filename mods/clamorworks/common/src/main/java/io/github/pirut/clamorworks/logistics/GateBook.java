package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.book.NetherBook;
import io.github.pirut.clamorworks.core.gate.GateRules;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.lib.Stores;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

/**
 * Every Echo Gate of a game, in all its worlds, whether the land it stands in is loaded or not. A gate is known by its place alone: what its block
 * entity has or hasn't saved makes no difference, so land that comes and goes can't part two gates. Saved with the overworld. Server thread only.
 */
final class GateBook extends SavedData {
    private static final String NAME = "clamorworks_gates";
    static final int LONGEST = 24;

    static final class Gate {
        final int id;
        final ResourceKey<Level> world;
        final BlockPos pos;
        Direction front;
        String name;
        DyeColor color = DyeColor.CYAN;
        /** The gate it leads to; 0 for none. */
        int goal;

        private Gate(int id, ResourceKey<Level> world, BlockPos pos, Direction front, String name) {
            this.id = id;
            this.world = world;
            this.pos = pos.immutable();
            this.front = front;
            this.name = name;
        }
    }

    private final Map<Integer, Gate> gates = new LinkedHashMap<>();
    private int last;

    static GateBook of(MinecraftServer server) {
        return Stores.get(server, NAME, GateBook::new, GateBook::load);
    }

    @Nullable
    Gate get(int id) {
        return gates.get(id);
    }

    Collection<Gate> all() {
        return gates.values();
    }

    @Nullable
    private Gate find(ServerLevel level, BlockPos pos) {
        for (Gate g : gates.values()) if (g.world == level.dimension() && g.pos.equals(pos)) return g;
        return null;
    }

    /** The gate that stands at a place; one that isn't known yet is put down. */
    Gate at(ServerLevel level, BlockPos pos, Direction front) {
        Gate g = find(level, pos);
        if (g != null) return g;
        g = new Gate(++last, level.dimension(), pos, front, "Gate " + last);
        gates.put(g.id, g);
        setDirty();
        return g;
    }

    /** The block at a place was a gate and is something else now. */
    void gone(ServerLevel level, BlockPos pos, BlockState now) {
        Gate g = find(level, pos);
        if (g != null) remove(g, "it was replaced by " + now);
    }

    /** A gate is no more: whoever led there leads nowhere now. Only for one whose block is gone for certain. */
    void remove(Gate gate, String why) {
        if (!gates.remove(gate.id, gate)) return;
        for (Gate g : gates.values()) if (g.goal == gate.id) g.goal = 0;
        setDirty();
        Clamorworks.LOG.info("Echo Gate \"{}\" at {} in {} is off the list: {}", gate.name, gate.pos.toShortString(), gate.world.location(), why);
    }

    // ------------------------------------------------------------------ whose

    /** The team of whoever built it. That is known for land that isn't loaded, too. */
    private static int team(MinecraftServer server, Gate g) {
        ServerLevel level = server.getLevel(g.world);
        return level == null ? Teams.EVERYONE : Teams.team(level, g.pos);
    }

    static boolean mine(ServerPlayer player, Gate g) {
        return Teams.team(player) == team(player.server, g);
    }

    static boolean same(MinecraftServer server, Gate a, Gate b) {
        return team(server, a) == team(server, b);
    }

    /** All gates somebody could go to from here, for a player. */
    List<Gate> goals(ServerPlayer player, Gate from) {
        List<Gate> out = new ArrayList<>();
        for (Gate g : gates.values()) if (g != from && mine(player, g) && player.server.getLevel(g.world) != null) out.add(g);
        return out;
    }

    // ------------------------------------------------------------------ how far

    /** Whether the way from one to the other leads into another world, or another land of the same one. */
    static boolean elsewhere(MinecraftServer server, Gate a, Gate b) {
        ServerLevel level = server.getLevel(a.world);
        return a.world != b.world || level != null && !Lands.same(level, a.pos, b.pos);
    }

    static double distance(MinecraftServer server, Gate a, Gate b) {
        ServerLevel from = server.getLevel(a.world), to = server.getLevel(b.world);
        double here = from == null ? 1 : from.dimensionType().coordinateScale(), there = to == null ? 1 : to.dimensionType().coordinateScale();
        return GateRules.distance(a.pos.getX(), a.pos.getZ(), here, b.pos.getX(), b.pos.getZ(), there);
    }

    static double price(MinecraftServer server, Gate a, Gate b, int company) {
        return GateRules.price(distance(server, a, b), elsewhere(server, a, b), company, Teams.research(server, team(server, a)).bonus(NetherBook.GATE_COST));
    }

    // ------------------------------------------------------------------ saving

    private static GateBook load(CompoundTag tag, HolderLookup.Provider registries) {
        GateBook book = new GateBook();
        book.last = tag.getInt("last");
        ListTag list = tag.getList("gates", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            ResourceLocation world = ResourceLocation.tryParse(t.getString("world"));
            int id = t.getInt("id");
            if (world == null || id <= 0) continue;
            Gate g = new Gate(id, ResourceKey.create(Registries.DIMENSION, world), new BlockPos(t.getInt("x"), t.getInt("y"), t.getInt("z")),
                    Direction.from2DDataValue(t.getInt("front")), t.getString("name"));
            g.color = DyeColor.byId(t.getInt("color"));
            g.goal = t.getInt("goal");
            book.gates.put(id, g);
            book.last = Math.max(book.last, id);
        }
        return book;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Gate g : gates.values()) {
            CompoundTag t = new CompoundTag();
            t.putInt("id", g.id);
            t.putString("world", g.world.location().toString());
            t.putInt("x", g.pos.getX());
            t.putInt("y", g.pos.getY());
            t.putInt("z", g.pos.getZ());
            t.putInt("front", g.front.get2DDataValue());
            t.putString("name", g.name);
            t.putInt("color", g.color.getId());
            t.putInt("goal", g.goal);
            list.add(t);
        }
        tag.put("gates", list);
        tag.putInt("last", last);
        return tag;
    }

    GateBook() {}
}
