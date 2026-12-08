package io.github.pirut.survey;

import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import java.util.Set;

/**
 * A sound a point makes once it is in the world: played at its heart (its base plus {@code find_offset}) every
 * {@code every} seconds to each player within {@code radius} blocks, while its conditions let it be logged. The id
 * may name any sound, including one that only a resource pack defines.
 *
 * @param id         the sound event's id, such as {@code minecraft:block.bell.resonate}
 * @param every      seconds between plays, 2 to 3600
 * @param radius     how close, in blocks, a player must be to hear it, 1 to 256
 * @param volume     0 to 16; above 1 the client hears it further off
 * @param pitch      0.5 to 2
 * @param untilFound true to fall silent for a player once they have logged the point
 */
public record Sound(ResourceLocation id, int every, int radius, float volume, float pitch, boolean untilFound) {
    private static final Set<String> KEYS = Set.of("id", "every", "radius", "volume", "pitch", "until_found");

    static Sound parse(JsonObject o) {
        for (String key : o.keySet()) if (!KEYS.contains(key)) throw new IllegalArgumentException("unknown sound key " + key);
        if (!o.has("id")) throw new IllegalArgumentException("sound needs an id");
        ResourceLocation id = ResourceLocation.tryParse(o.get("id").getAsString());
        if (id == null) throw new IllegalArgumentException("sound.id is not a valid id");
        int every = o.has("every") ? o.get("every").getAsInt() : 30;
        if (every < 2 || every > 3600) throw new IllegalArgumentException("sound.every must be 2 to 3600 seconds");
        int radius = o.has("radius") ? o.get("radius").getAsInt() : 48;
        if (radius < 1 || radius > 256) throw new IllegalArgumentException("sound.radius must be 1 to 256");
        float volume = o.has("volume") ? o.get("volume").getAsFloat() : 1f;
        if (!(volume > 0 && volume <= 16)) throw new IllegalArgumentException("sound.volume must be above 0 and at most 16");
        float pitch = o.has("pitch") ? o.get("pitch").getAsFloat() : 1f;
        if (!(pitch >= 0.5f && pitch <= 2f)) throw new IllegalArgumentException("sound.pitch must be 0.5 to 2");
        boolean untilFound = !o.has("until_found") || o.get("until_found").getAsBoolean();
        return new Sound(id, every, radius, volume, pitch, untilFound);
    }

    /** Whether this second is one of the point's beats; points are spread out so they don't all sound at once. */
    boolean due(String pointId, int second) {
        return Math.floorMod(second + pointId.hashCode(), every) == 0;
    }

    /** Plays it to one player only, at {@code at}. */
    void play(ServerPlayer player, BlockPos at) {
        Holder<SoundEvent> event = Holder.direct(SoundEvent.createVariableRangeEvent(id));
        player.connection.send(new ClientboundSoundPacket(event, SoundSource.AMBIENT, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5,
                volume, pitch, player.getRandom().nextLong()));
    }
}
