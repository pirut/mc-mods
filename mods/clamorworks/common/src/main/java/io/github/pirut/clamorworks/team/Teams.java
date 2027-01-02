package io.github.pirut.clamorworks.team;

import io.github.pirut.clamorworks.core.team.TeamBook;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Who works with whom, and whose research counts where. Server thread only.
 *
 * <p>Everybody is in one team, "Everyone" ({@link #EVERYONE}), until they found or join another. What stands in the world belongs to the player who
 * put it there ({@link Owners}), and so to the team that player is in now: joining a team brings all of it along, and leaving takes it away again. What
 * nobody is known for, as in worlds from before there were teams, is Everyone's.
 *
 * <pre>
 * Teams.research(level, pos)     what the team of whoever built the thing at pos has researched: machines, arms, turrets, towers
 * Teams.research(blockEntity)    the same
 * Teams.research(player)         what a player's own team has: their guns, their screens
 * Teams.research(level, entity)  the same if it is a player, Everyone's if not (or null)
 * Teams.research(server, uuid)   the same by a player's id, for what moves about: trains
 * Teams.near(level, cx, cz)      for what belongs to a chunk and not to a block, such as its noise
 * Teams.team(...)                the number of the team, for the same things
 * Teams.about(level, pos)        the number of the team something at a place is about: that of what stands there, or else of what stands near
 * Teams.online(server, team)     its players who are there, to tell them something
 * Owners.placed / Owners.set     says whose a block is. Every block item does this by itself; call it for what is placed in another way
 * </pre>
 * Each research answers a {@link TechState}: {@code bonus(key)}, {@code has(tech)}, {@code unlocked(recipe)}, {@code research()}. They are cheap enough to ask
 * every tick; do not keep the answer, teams change.
 */
public final class Teams {
    public static final int EVERYONE = TeamBook.EVERYONE;
    /** Chunks round a place in which somebody's works make it theirs. */
    private static final int NEAR = 2;

    public static TeamBook book(MinecraftServer server) {
        return TeamData.of(server).book;
    }

    // ------------------------------------------------------------------ which team

    /** The team of whoever built the thing at a place; Everyone if nobody is known for it. */
    public static int team(ServerLevel level, BlockPos pos) {
        TeamBook book = book(level.getServer());
        // As long as nobody has founded any, that is all there is to it
        return book.none() ? EVERYONE : book.teamOf(Owners.of(level).who(pos));
    }

    public static int team(BlockEntity be) {
        return be.getLevel() instanceof ServerLevel level ? team(level, be.getBlockPos()) : EVERYONE;
    }

    public static int team(ServerPlayer player) {
        return team(player.server, player.getUUID());
    }

    /** By a player's id, whether they are there or not; Everyone for null and for strangers. */
    public static int team(MinecraftServer server, @Nullable UUID who) {
        TeamBook book = book(server);
        return who == null || book.none() ? EVERYONE : book.teamOf(book.number(who));
    }

    /** Whoever built the thing at a place, to put it back as theirs when it was broken; null if nobody is known for it. */
    @Nullable
    public static UUID builder(ServerLevel level, BlockPos pos) {
        return book(level.getServer()).id(Owners.of(level).who(pos));
    }

    /** The team that has built most in and around a chunk. */
    public static int teamNear(ServerLevel level, int chunkX, int chunkZ) {
        TeamBook book = book(level.getServer());
        return book.none() ? EVERYONE : book.teamOf(Owners.of(level).near(chunkX, chunkZ, NEAR));
    }

    /** The team that has built most in one chunk, or -1 if nobody has: for the map. */
    public static int teamIn(ServerLevel level, int chunkX, int chunkZ) {
        int who = Owners.of(level).near(chunkX, chunkZ, 0);
        return who == 0 ? -1 : book(level.getServer()).teamOf(who);
    }

    /** That of what stands at a place; if it is something nobody is known for, a belt or a wall, that of the works it is part of. */
    public static int about(ServerLevel level, BlockPos pos) {
        TeamBook book = book(level.getServer());
        if (book.none()) return EVERYONE;
        int who = Owners.of(level).who(pos);
        return who != 0 ? book.teamOf(who) : teamNear(level, pos.getX() >> 4, pos.getZ() >> 4);
    }

    // ------------------------------------------------------------------ research

    /** What the team of whoever built the thing at a place has researched; with nothing there, or nobody known, what Everyone has. */
    public static TechState research(ServerLevel level, BlockPos pos) {
        return TechState.of(level.getServer(), team(level, pos));
    }

    /** The same for a block entity. It must be in a server's level. */
    public static TechState research(BlockEntity be) {
        return research((ServerLevel) be.getLevel(), be.getBlockPos());
    }

    /** What a player's own team has researched. */
    public static TechState research(ServerPlayer player) {
        return TechState.of(player.server, team(player));
    }

    /** The same for whoever it may be: a player's own, and Everyone's for anybody else, or nobody. */
    public static TechState research(ServerLevel level, @Nullable Entity who) {
        return who instanceof ServerPlayer p ? research(p) : TechState.get(level.getServer());
    }

    /** The same by a player's id, whether they are there or not: for what moves about and remembers who put it down. Null or unknown: Everyone's. */
    public static TechState research(MinecraftServer server, @Nullable UUID owner) {
        return TechState.of(server, team(server, owner));
    }

    /** What the team has researched that has built most in and around a chunk; Everyone if nobody has. */
    public static TechState near(ServerLevel level, int chunkX, int chunkZ) {
        return TechState.of(level.getServer(), teamNear(level, chunkX, chunkZ));
    }

    /** What a team has researched. */
    public static TechState research(MinecraftServer server, int team) {
        return TechState.of(server, team);
    }

    // ------------------------------------------------------------------ for telling people

    /** The members of a team who are there now. For Everyone: all who are in no other. */
    public static List<ServerPlayer> online(MinecraftServer server, int team) {
        List<ServerPlayer> all = server.getPlayerList().getPlayers();
        if (book(server).none()) return all;
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : all) if (team(p) == team) out.add(p);
        return out;
    }

    /** Its colour, RGB; Everyone's is a light grey. */
    public static int color(MinecraftServer server, int team) {
        return color(book(server).team(team));
    }

    private static int color(@Nullable TeamBook.Team t) {
        return t == null ? 0xC8C8C8 : color(t.color());
    }

    /** That of a dye, by its number, as it can be read on dark ground: black isn't. */
    public static int color(int dye) {
        DyeColor d = DyeColor.byId(dye);
        return d == DyeColor.BLACK ? 0x5A5A60 : d.getTextColor() & 0xFFFFFF;
    }

    /** Its name in its colour. */
    public static Component name(MinecraftServer server, int team) {
        return name(book(server).team(team));
    }

    static MutableComponent name(@Nullable TeamBook.Team t) {
        return t == null ? Txt.of("team.everyone", "Everyone") : Component.literal(t.name()).withColor(color(t));
    }

    private Teams() {}
}
