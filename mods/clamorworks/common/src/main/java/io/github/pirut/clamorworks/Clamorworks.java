package io.github.pirut.clamorworks;

import io.github.pirut.clamorworks.core.settings.Setting;
import io.github.pirut.clamorworks.settings.SettingsFiles;
import io.github.pirut.clamorworks.settings.SettingsNet;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Code shared by both loaders. Each loader's entry point sets {@link Platform}, calls {@link #init()}, then registers {@link Reg}. */
public final class Clamorworks {
    public static final String MOD_ID = "clamorworks";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    /** Declares content and hooks. Nothing is created in the registries until the loader asks {@link Reg} for it. */
    public static void init() {
        // First: others ask for them as they start
        SettingsFiles.load(Setting.Side.WORLD);
        SettingsNet.init();
        Content.init();
    }

    private Clamorworks() {}
}
