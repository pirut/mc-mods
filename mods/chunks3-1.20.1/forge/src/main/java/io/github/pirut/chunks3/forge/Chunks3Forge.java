package io.github.pirut.chunks3.forge;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.config.Chunks3Config;
import io.github.pirut.chunks3.net.CubePayloads;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * The Forge entry point, for Minecraft 1.20.1 on Forge 47 (and NeoForge 47.1). A world made with the Cubic world
 * type is cubic through its dimension type; other mods make their own dimensions cubic with {@link Cubic#register}.
 * The engine is wired to Forge's events in {@link ForgeEvents} and {@link ForgeClientEvents}; its mixin configs are
 * listed in the jar's manifest, which is where Forge 47 reads them.
 */
@Mod(Cubic.MOD_ID)
public final class Chunks3Forge {
    public Chunks3Forge() {
        // The settings first, before any engine class reads the properties they set.
        if (FMLEnvironment.dist.isClient()) ForgeClientEvents.construct();
        Chunks3Config.loadServer(FMLPaths.CONFIGDIR.get());
        // Forge wants its network channels made while mods construct.
        CubePayloads.register(new ForgePayloads(CubePayloads.VERSION));
        Cubic.LOGGER.info("Chunks3 loaded");
    }
}
