package io.github.pirut.compat;

import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(PirutCompatMod.MOD_ID)
public final class PirutCompatMod {
    public static final String MOD_ID = "pirutcompat";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public PirutCompatMod() {
        NeoForge.EVENT_BUS.addListener(EarthWarps::onServerTick);
        NeoForge.EVENT_BUS.addListener(NeruinaSchedulers::onServerStopping);
        NeoForge.EVENT_BUS.addListener(NeruinaSchedulers::onServerStopped);
        LOGGER.info("Pirut Compat loaded");
    }
}
