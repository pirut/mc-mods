package io.github.pirut.clamorworks.team;

import io.github.pirut.clamorworks.core.team.TeamBook;
import io.github.pirut.lib.Stores;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.IntFunction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Something that every team has one of: its research, its ledger. Everyone's is a file of its own, as it was before there were teams; those of all founded
 * teams are in one file together. Once a team is no more its part goes at once, from memory and with the next save from the disk. Server thread only.
 */
public final class PerTeam<T extends SavedData> {
    private final String name;
    private final IntFunction<T> fresh;
    private final BiFunction<CompoundTag, Integer, T> load;

    private MinecraftServer server;
    private T everyone;
    private Founded founded;
    /** The version of the book of teams that was last gone through for teams that have ended. */
    private int seen;

    /** @param name of Everyone's file; that of the others has {@code _teams} behind it. @param fresh makes an empty one for a team's number */
    public PerTeam(String name, IntFunction<T> fresh, BiFunction<CompoundTag, Integer, T> load) {
        this.name = name;
        this.fresh = fresh;
        this.load = load;
    }

    /** That of a team; of one that is no more, Everyone's, as its people are with Everyone again. Asked many times a tick. */
    public T of(MinecraftServer server, int team) {
        TeamBook book = Teams.book(server);
        if (this.server != server) {
            this.server = server;
            everyone = Stores.get(server, name, () -> fresh.apply(Teams.EVERYONE), (tag, registries) -> load.apply(tag, Teams.EVERYONE));
            founded = Stores.get(server, name + "_teams", Founded::new, (tag, registries) -> new Founded(tag));
            seen = book.version() - 1;
        }
        if (seen != book.version()) {
            seen = book.version();
            if (founded.of.keySet().removeIf(id -> book.team(id) == null)) founded.setDirty();
        }
        if (team == Teams.EVERYONE) return everyone;
        T t = founded.of.get(team);
        if (t != null) return t;
        if (book.team(team) == null) return everyone;
        founded.of.put(team, t = fresh.apply(team));
        founded.setDirty();
        return t;
    }

    /** Everyone's and those of the teams, as far as they have been asked for. */
    public List<T> known() {
        List<T> out = new ArrayList<>();
        if (server == null) return out;
        out.add(everyone);
        out.addAll(founded.of.values());
        return out;
    }

    public void stopped() {
        server = null;
        everyone = null;
        founded = null;
    }

    private final class Founded extends SavedData {
        final Map<Integer, T> of = new HashMap<>();

        Founded() {}

        Founded(CompoundTag tag) {
            for (String id : tag.getAllKeys()) {
                try {
                    int team = Integer.parseInt(id);
                    of.put(team, load.apply(tag.getCompound(id), team));
                } catch (NumberFormatException e) {
                    // Not one of ours
                }
            }
        }

        /** Each of them only knows that it has changed itself. */
        @Override
        public boolean isDirty() {
            if (super.isDirty()) return true;
            for (T t : of.values()) if (t.isDirty()) return true;
            return false;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            of.forEach((team, t) -> {
                tag.put(String.valueOf(team), t.save(new CompoundTag(), registries));
                t.setDirty(false);
            });
            return tag;
        }
    }
}
