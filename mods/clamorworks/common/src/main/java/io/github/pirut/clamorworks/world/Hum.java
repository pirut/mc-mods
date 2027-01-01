package io.github.pirut.clamorworks.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * For things that sound as long as they do something: an engine, a beam, a veil. Say so on the client, from the thing's own tick, for as long as it
 * goes on: every tick, or at least every half second. When nothing more comes it fades out by itself, also when the land is unloaded or the thing is
 * gone. Nothing else has to be started, stopped or cleaned up.
 *
 * <pre>
 * if (level.isClientSide && veil) Hum.block(level, worldPosition, Sounds.GATE_VEIL, 1, 1);
 * if (level().isClientSide && burning) Hum.entity(this, Sounds.SHIP_BURNER, 0.9f + 0.2f * lift, lift);
 * </pre>
 *
 * Costs next to nothing: only the nearest and loudest are played, and equal things close together are one voice ({@code client/sound/Loops}).
 * Does nothing on a server.
 */
public final class Hum {
    /** Set by the client. */
    public interface Ear {
        void block(BlockPos pos, Sounds.Sound loop, float pitch, float loud);

        void entity(Entity e, Sounds.Sound loop, float pitch, float loud);

        void tap(Level level, BlockPos pos, Sounds.Sound sound, float volume, float pitch);
    }

    public static Ear ear;

    /**
     * @param loop  one of the loops in {@link Sounds}
     * @param pitch 1 is as it was made; 0.5 to 2
     * @param loud  0..1
     */
    public static void block(Level level, BlockPos pos, Sounds.Sound loop, float pitch, float loud) {
        if (ear != null && level.isClientSide && loud > 0) ear.block(pos, loop, pitch, loud);
    }

    /** The same for something that moves. One entity can have several loops at once. */
    public static void entity(Entity e, Sounds.Sound loop, float pitch, float loud) {
        if (ear != null && e.level().isClientSide && loud > 0) ear.entity(e, loop, pitch, loud);
    }

    /**
     * A short sound of something there can be hundreds of, like a loader arm: on the client, where it happens. What is out of earshot and what would be too
     * much at once is left out.
     */
    public static void tap(Level level, BlockPos pos, Sounds.Sound sound, float volume, float pitch) {
        if (ear != null && level.isClientSide) ear.tap(level, pos, sound, volume, pitch);
    }

    private Hum() {}
}
