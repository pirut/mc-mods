package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.Microcosm;
import java.util.Optional;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * New worlds start as Cubic worlds: the Create World screen opens with the Cubic world type chosen, whatever it was
 * going to open with. With the world preset tag in this mod's data, Cubic is also the only type the button offers.
 */
@Mixin(WorldCreationUiState.class)
abstract class WorldCreationUiStateMixin {
    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true)
    private static Optional<ResourceKey<WorldPreset>> microcosm$cubic(Optional<ResourceKey<WorldPreset>> preset) {
        return Optional.of(Microcosm.CUBIC_PRESET);
    }
}
