package io.github.pirut.clamorworks.mixin;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The recipe book's search box, to know when the player is typing in it. */
@Mixin(RecipeBookComponent.class)
public interface RecipeBookAccessor {
    @Nullable
    @Accessor("searchBox")
    EditBox clamorworks$searchBox();
}
