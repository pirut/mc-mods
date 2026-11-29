package io.github.pirut.compat;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;
import net.neoforged.neoforgespi.language.IModInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class PirutCompatMixinPlugin implements IMixinConfigPlugin {
    private static final String PKG = "io.github.pirut.compat.mixin.";

    private static final Logger LOGGER = LoggerFactory.getLogger("pirutcompat");
    /** One WARN per mod and version, however many of its mixins are skipped. */
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!mixinClassName.startsWith(PKG)) {
            return true;
        }
        String simple = mixinClassName.substring(PKG.length());
        String modId = PirutCompatPins.REQUIRED_MODS.get(simple);
        if (modId == null) {
            return true;
        }
        LoadingModList list = LoadingModList.get();
        ModFileInfo file = list == null ? null : list.getModFileById(modId);
        if (file == null) {
            return false;
        }
        String pinned = PirutCompatPins.PINNED_VERSIONS.get(simple);
        if (pinned == null) {
            return true;
        }
        String actual = installedVersion(file, modId);
        return versionAllowed(simple, modId, pinned, actual);
    }

    /** The installed version; {@code -Dpirutcompat.fakeVersion.<modId>=<v>} overrides it for boot-safety tests. */
    static String installedVersion(ModFileInfo file, String modId) {
        String fake = System.getProperty("pirutcompat.fakeVersion." + modId);
        if (fake != null) {
            return fake;
        }
        for (IModInfo mod : file.getMods()) {
            if (modId.equals(mod.getModId())) {
                return String.valueOf(mod.getVersion());
            }
        }
        return "unknown";
    }

    static boolean versionAllowed(String mixin, String modId, String pinned, String actual) {
        // Exact string match: Maven's comparator treats 5.13.5, 5.13.5.0 and 5.13.5-final as equal.
        if (pinned.equals(actual)) {
            return true;
        }
        if (WARNED.add(modId + "@" + actual)) {
            LOGGER.warn("Skipping Pirut Compat mixins for {} {}: validated only against {} (first skipped: {})",
                modId, actual, pinned, mixin);
        }
        return false;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
