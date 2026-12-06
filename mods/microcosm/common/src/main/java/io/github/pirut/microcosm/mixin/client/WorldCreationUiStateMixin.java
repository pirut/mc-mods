package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.Microcosm;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.registries.Registries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * New worlds start as Cubic worlds: the Create World screen opens with the Cubic world type chosen, whatever it was
 * going to open with. Choosing it here, the way the World Type button does, also swaps the world's dimensions for the
 * Cubic ones: the screen arrives with the default type's dimensions already made. With the world preset tag in this
 * mod's data, Cubic is also the only type the button offers.
 */
@Mixin(WorldCreationUiState.class)
abstract class WorldCreationUiStateMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void microcosm$cubic(CallbackInfo info) {
        WorldCreationUiState self = (WorldCreationUiState) (Object) this;
        self.getSettings().worldgenLoadContext().registryOrThrow(Registries.WORLD_PRESET).getHolder(Microcosm.CUBIC_PRESET)
                .ifPresent(preset -> self.setWorldType(new WorldCreationUiState.WorldTypeEntry(preset)));
    }
}
