package io.github.pirut.microcosm.mixin;

import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * A dedicated server makes its new world Cubic, as Create World does: a {@code level-type} left at the default is
 * taken as Cubic. A world that exists already keeps the type it was made with; any other level type set on purpose is
 * kept too.
 */
@Mixin(targets = "net.minecraft.server.dedicated.DedicatedServerProperties$WorldDimensionData")
abstract class ServerPropertiesMixin {
    private static final Set<String> DEFAULTS = Set.of("minecraft:normal", "normal", "default", "");

    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private static String microcosm$cubic(String levelType) {
        return levelType == null || DEFAULTS.contains(levelType) ? "chunks3:cubic" : levelType;
    }
}
