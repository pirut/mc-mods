package io.github.pirut.clamorworks.team;

import io.github.pirut.clamorworks.core.team.TeamBook;
import io.github.pirut.lib.Stores;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

/** The world's teams, saved with the overworld. Server thread only. */
final class TeamData extends SavedData {
    private static final String NAME = "clamorworks_teams";

    final TeamBook book;
    /** Names an operator has put into a team before they ever came here, in lower case, and which. */
    final Map<String, Integer> awaited = new HashMap<>();
    /** The book's version that is on disk, or on its way there. */
    private int saved;

    private TeamData(TeamBook book) {
        this.book = book;
        saved = book.version();
    }

    private static MinecraftServer cachedFor;
    private static TeamData cached;

    static TeamData of(MinecraftServer server) {
        if (cachedFor != server) {
            cached = Stores.get(server, NAME, () -> new TeamData(new TeamBook()), (tag, registries) -> load(tag));
            cachedFor = server;
        }
        return cached;
    }

    static void stopped() {
        cachedFor = null;
        cached = null;
    }

    /** Whoever is here is known by number and name, and goes where somebody has put them. */
    void meet(ServerPlayer player) {
        String name = player.getGameProfile().getName();
        int n = book.player(player.getUUID(), name);
        Integer team = awaited.isEmpty() ? null : awaited.remove(name.toLowerCase(Locale.ROOT));
        if (team == null) return;
        setDirty();
        if (book.team(team) != null && book.teamOf(n) == TeamBook.EVERYONE) book.put(n, team);
    }

    /** The book doesn't know of files: after a change it is written down. */
    void keep() {
        if (saved == book.version()) return;
        saved = book.version();
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag lines = new ListTag();
        for (String line : book.save()) lines.add(StringTag.valueOf(line));
        tag.put("book", lines);
        CompoundTag names = new CompoundTag();
        awaited.forEach(names::putInt);
        tag.put("awaited", names);
        return tag;
    }

    private static TeamData load(CompoundTag tag) {
        List<String> lines = new ArrayList<>();
        ListTag list = tag.getList("book", Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) lines.add(list.getString(i));
        TeamData d = new TeamData(TeamBook.load(lines));
        CompoundTag names = tag.getCompound("awaited");
        for (String n : names.getAllKeys()) d.awaited.put(n, names.getInt(n));
        return d;
    }
}
