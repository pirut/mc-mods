package io.github.pirut.chunks3.mixin;

import io.github.pirut.chunks3.PresetVisibility;
import java.util.List;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Both loaders build their normal and alternate pickers here, including after a datapack refresh. */
@Mixin(WorldCreationUiState.class)
abstract class CubicPresetListMixin {
    @Shadow @Final private List<WorldCreationUiState.WorldTypeEntry> normalPresetList;
    @Shadow @Final private List<WorldCreationUiState.WorldTypeEntry> altPresetList;

    @Inject(method = "updatePresetLists", at = @At("RETURN"))
    private void chunks3$filterPickers(CallbackInfo ci) {
        PresetVisibility.filterPicker(normalPresetList, CubicPresetListMixin::chunks3$presetId);
        PresetVisibility.filterPicker(altPresetList, CubicPresetListMixin::chunks3$presetId);
    }

    private static String chunks3$presetId(WorldCreationUiState.WorldTypeEntry entry) {
        return entry.preset() == null ? null : entry.preset().unwrapKey().map(key -> key.location().toString()).orElse(null);
    }
}
