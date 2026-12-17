package io.github.pirut.microcosm.mixin.client;

import java.util.Map;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.client.multiplayer.ClientAdvancements;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read the local player's journal without taking over the listener used by the Advancements screen. */
@Mixin(ClientAdvancements.class)
public interface SailAdvancementsAccess {
    @Accessor("progress")
    Map<AdvancementHolder, AdvancementProgress> microcosm$progress();
}
