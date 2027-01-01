package io.github.pirut.clamorworks.mixin;

import io.github.pirut.clamorworks.gear.Plugs;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RepairItemRecipe;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Two worn pieces of armour put together make one new one, and nothing that was on them is left. Not while there are plug-ins in one of them: a Crafter
 * then does nothing. On a player's own workbench the plug-ins come out first, and then it works: see {@link Plugs}.
 */
@Mixin(RepairItemRecipe.class)
public abstract class RepairItemRecipeMixin {
    @Inject(method = "matches(Lnet/minecraft/world/item/crafting/CraftingInput;Lnet/minecraft/world/level/Level;)Z", at = @At("HEAD"), cancellable = true)
    private void clamorworks$keepPlugs(CraftingInput input, Level level, CallbackInfoReturnable<Boolean> cir) {
        for (int i = 0; i < input.size(); i++) {
            if (!Plugs.has(input.getItem(i))) continue;
            cir.setReturnValue(false);
            return;
        }
    }
}
