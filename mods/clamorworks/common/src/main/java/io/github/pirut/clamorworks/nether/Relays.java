package io.github.pirut.clamorworks.nether;

import io.github.pirut.clamorworks.core.logic.In;
import io.github.pirut.clamorworks.core.logic.Signals;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Spot;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

/**
 * Who is whose twin among the echo relays of all worlds, and what each of them heard last. Kept for the whole server, not in the blocks: whoever
 * walks through a portal leaves the one side before the other is there, and still finds the numbers of the moment he left.
 */
final class Relays extends SavedData {
    private static final String NAME = "clamorworks_relays";
    private static final Factory<Relays> FACTORY = new Factory<>(Relays::new, Relays::load, DataFixTypes.LEVEL);

    private static final class End {
        @Nullable
        GlobalPos twin;
        Signals heard = Signals.NONE;
    }

    private final Map<GlobalPos, End> ends = new HashMap<>();
    private MinecraftServer server;

    static Relays of(MinecraftServer server) {
        Relays r = server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
        r.server = server;
        return r;
    }

    /** Ties two; whoever one of them was tied to before is alone from now on. False if the other one isn't there any more. */
    boolean tie(GlobalPos here, GlobalPos there) {
        ServerLevel level = server.getLevel(there.dimension());
        if (here.equals(there) || level == null || Chunks.there(level, there.pos()) && !RelayBlockEntity.stands(level, there.pos())) return false;
        // Of one that isn't loaded only what was written down is known
        if (!Chunks.there(level, there.pos()) && !ends.containsKey(there)) return false;
        part(here);
        part(there);
        end(here).twin = there;
        end(there).twin = here;
        setDirty();
        return true;
    }

    private void part(GlobalPos one) {
        End e = end(one), o = e.twin == null ? null : ends.get(e.twin);
        if (o != null && one.equals(o.twin)) o.twin = null;
        e.twin = null;
    }

    private End end(GlobalPos at) {
        return ends.computeIfAbsent(at, p -> new End());
    }

    /** It was taken away. */
    void gone(GlobalPos at) {
        if (!ends.containsKey(at)) return;
        part(at);
        ends.remove(at);
        setDirty();
    }

    @Nullable
    GlobalPos twin(GlobalPos at) {
        End e = ends.get(at);
        return e == null ? null : e.twin;
    }

    RelayBlock.Link link(GlobalPos at) {
        GlobalPos twin = twin(at);
        if (twin == null) return RelayBlock.Link.NONE;
        ServerLevel level = server.getLevel(twin.dimension());
        if (level == null || !Chunks.there(level, twin.pos())) return RelayBlock.Link.AWAY;
        if (RelayBlockEntity.stands(level, twin.pos())) return RelayBlock.Link.ON;
        // Gone without a word, by a command or another mod
        gone(twin);
        return RelayBlock.Link.NONE;
    }

    /** What the cable at a relay says: the twin may pass it on from now on. */
    void hears(GlobalPos at, Signals s) {
        End e = end(at);
        if (e.heard.equals(s)) return;
        e.heard = s;
        setDirty();
    }

    /** What a relay has to say: what its twin heard last. */
    Signals from(GlobalPos at) {
        GlobalPos twin = twin(at);
        End o = twin == null ? null : ends.get(twin);
        return o == null ? Signals.NONE : o.heard;
    }

    // ------------------------------------------------------------------ saving

    private static void write(CompoundTag tag, String as, GlobalPos at) {
        tag.putString(as + "_world", at.dimension().location().toString());
        Spot.put(tag, as, at.pos());
    }

    @Nullable
    private static GlobalPos read(CompoundTag tag, String as) {
        ResourceLocation world = tag.contains(as) ? ResourceLocation.tryParse(tag.getString(as + "_world")) : null;
        if (world == null) return null;
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, world);
        return GlobalPos.of(key, Spot.get(tag, as));
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        ends.forEach((at, e) -> {
            CompoundTag t = new CompoundTag();
            write(t, "at", at);
            if (e.twin != null) write(t, "twin", e.twin);
            CompoundTag heard = new CompoundTag();
            e.heard.forEach(heard::putInt);
            if (!heard.isEmpty()) t.put("heard", heard);
            list.add(t);
        });
        tag.put("relays", list);
        return tag;
    }

    private static Relays load(CompoundTag tag, HolderLookup.Provider registries) {
        Relays r = new Relays();
        ListTag list = tag.getList("relays", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i), heard = t.getCompound("heard");
            GlobalPos at = read(t, "at");
            if (at == null) continue;
            End e = r.end(at);
            e.twin = read(t, "twin");
            In.Pad p = new In.Pad();
            for (String k : heard.getAllKeys()) p.add(k, heard.getInt(k));
            e.heard = p.done();
        }
        return r;
    }
}
