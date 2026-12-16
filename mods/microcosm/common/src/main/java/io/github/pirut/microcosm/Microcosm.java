package io.github.pirut.microcosm;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.microcosm.gen.MicroGenerator;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Microcosm: a shrink ray takes a player down into the micro-world, the normal world scaled up 128 times and kept in a
 * far zone of the same Cubic world (see {@link MicroSpace}). Code shared by both loaders; each loader's entry point
 * calls {@link #init}.
 */
public final class Microcosm {
    public static final String MOD_ID = "microcosm";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    /** Chunks3's Cubic world type, the only one a micro-world can live in: new worlds are made with it. */
    public static final ResourceKey<WorldPreset> CUBIC_PRESET = ResourceKey.create(Registries.WORLD_PRESET,
            ResourceLocation.fromNamespaceAndPath(Cubic.MOD_ID, "cubic"));

    private static final AtomicBoolean STARTED = new AtomicBoolean();
    /** The generator of the world being played, while its overworld is loaded. */
    @Nullable private static volatile MicroGenerator active;

    private Microcosm() {}

    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, path); }

    public static void init(String loader) {
        if (STARTED.compareAndSet(false, true)) {
            Cubic.worldTypeZone(MicroGenerator::open);
            Cubic.ambientLight(ZoneLight::seeds);
        }
        ((io.github.pirut.microcosm.mixin.RangedAttributeAccess) net.minecraft.world.entity.ai.attributes.Attributes.SCALE.value()).microcosm$setMinValue(InPlace.SMALL / 2);
        LOGGER.info("Microcosm loaded on {}", loader);
    }

    public static void attached(MicroGenerator generator) { active = generator; }
    public static void detached(MicroGenerator generator) { if (active == generator) active = null; }

    /** The micro-world's generator for a level, or null when the level has no micro-world. */
    public static @Nullable MicroGenerator generator(ServerLevel level) {
        MicroGenerator generator = active;
        return generator != null && generator.level() == level ? generator : null;
    }

    /** Called for every block change the server tells clients about: changes to the normal world reshape the micro-world. */
    public static void blockChanged(ServerLevel level, BlockPos pos, BlockState state) {
        MicroGenerator generator = active;
        if (generator == null || generator.level() != level || MicroSpace.inZone(pos.getX(), pos.getZ())) return;
        generator.normalBlockChanged(pos, state);
        ZoneLight.hurry();
    }
}
