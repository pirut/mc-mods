package io.github.pirut.clamorworks.client.jei;

import io.github.pirut.clamorworks.client.ClientHands;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.craft.Handiwork;
import io.github.pirut.clamorworks.machine.Hands;
import io.github.pirut.clamorworks.machine.MachineFill;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.Optional;
import java.util.function.Function;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandlerHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import org.jetbrains.annotations.Nullable;

/** The plus beside a recipe, over one of our machines: sets it to that recipe and puts in what you carry for it. Over your inventory: makes one by hand. */
abstract class Plus<C extends AbstractContainerMenu, R> implements IRecipeTransferHandler<C, R> {
    private final Class<C> menu;
    private final RecipeType<R> type;
    final IRecipeTransferHandlerHelper help;

    private Plus(Class<C> menu, RecipeType<R> type, IRecipeTransferHandlerHelper help) {
        this.menu = menu;
        this.type = type;
        this.help = help;
    }

    @Override
    public Class<? extends C> getContainerClass() {
        return menu;
    }

    @Override
    public Optional<MenuType<C>> getMenuType() {
        return Optional.empty();
    }

    @Override
    public RecipeType<R> getRecipeType() {
        return type;
    }

    IRecipeTransferError locked(@Nullable String tech) {
        Tech t = TechTree.byId(tech);
        return help.createUserErrorWithTooltip(Txt.of("recipe.needs_tech", "Needs %s", t == null ? String.valueOf(tech) : t.name()));
    }

    /** @param ours what one of the list's recipes is to us; null if our machines can't make it */
    static <R> Plus<MachineMenu, R> machine(RecipeType<R> type, IRecipeTransferHandlerHelper help, Function<R, Recipe> ours) {
        return new Plus<>(MachineMenu.class, type, help) {
            @Nullable
            @Override
            public IRecipeTransferError transferRecipe(MachineMenu menu, R shown, IRecipeSlotsView slots, Player player, boolean all, boolean now) {
                Recipe r = ours.apply(shown);
                // Without a plus: another kind of machine, or a recipe that isn't for machines
                if (r == null || r.category() != menu.spec.category() || r.category() == Category.SMELT) return help.createInternalError();
                if (!ClientTech.unlocked(r)) return locked(r.tech());
                if (r.in().size() > menu.spec.inputs() || r.out().size() > menu.spec.outputs()) {
                    return help.createUserErrorWithTooltip(Txt.of("recipe.too_many", "Too many parts for this machine"));
                }
                if (now) MachineFill.ask(menu, r.id(), all);
                return null;
            }
        };
    }

    static Plus<InventoryMenu, Ways.Way> hands(RecipeType<Ways.Way> type, IRecipeTransferHandlerHelper help) {
        return new Plus<>(InventoryMenu.class, type, help) {
            @Nullable
            @Override
            public IRecipeTransferError transferRecipe(InventoryMenu menu, Ways.Way w, IRecipeSlotsView slots, Player player, boolean all, boolean now) {
                if (w.recipe() == null || w.out().size() != 1) return help.createInternalError();
                if (!ClientTech.has(w.tech())) return locked(w.tech());
                Ing out = w.out().get(0);
                if (!player.hasInfiniteMaterials()) {
                    Handiwork.Plan plan = Handiwork.plan(Hands.deeds(player.level()), ClientTech::has, ClientHands.spare(player), out.item(), 1);
                    if (!plan.possible()) {
                        Component why = plan.missing().isEmpty() ? Txt.of("hands.machine", "Not by hand: it takes a machine") : Txt.of("jei.missing", "Missing: %s", Hands.names(plan.missing()));
                        return help.createUserErrorWithTooltip(why);
                    }
                }
                if (now) Hands.make(out.item(), 1);
                return null;
            }
        };
    }
}
