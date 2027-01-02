package io.github.pirut.clamorworks.client.jei;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.access.GameFluids;
import io.github.pirut.clamorworks.client.Takes;
import io.github.pirut.clamorworks.client.drone.WishScreen;
import io.github.pirut.clamorworks.client.logic.LogicScreen;
import io.github.pirut.clamorworks.client.screen.MachineScreen;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.access.Pages;
import io.github.pirut.clamorworks.machine.Crafts;
import io.github.pirut.clamorworks.machine.MachineLayout;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.gui.handlers.IGuiClickableArea;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.gui.handlers.IGuiProperties;
import mezz.jei.api.ingredients.IIngredientTypeWithSubtypes;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * Our machines in Just Enough Items, for who has it: what each makes, as in "How it's made", a click on a machine's arrow to get there, the
 * plus, and things dragged into wishes and cable settings. Only that mod ever loads this class. Nothing here but its api may be used.
 */
@JeiPlugin
public final class ClamorworksJei implements IModPlugin {
    /** Pages in our order, made anew with every registration. */
    private final Map<String, WayPage> pages = new LinkedHashMap<>();

    @Override
    public ResourceLocation getPluginUid() {
        return Clamorworks.id("recipes");
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration to) {
        pages.clear();
        for (String page : Pages.all().keySet()) pages.put(page, new WayPage(page, to.getJeiHelpers()));
        to.addRecipeCategories(pages.values().toArray(WayPage[]::new));
    }

    @Override
    public void registerRecipes(IRecipeRegistration to) {
        pages.forEach((page, c) -> to.addRecipes(c.getRecipeType(), WayPage.ways(page)));
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration to) {
        pages.forEach((page, c) -> {
            for (String maker : Pages.makers(page)) to.addRecipeCatalyst(ModItems.stack(maker, 1), c.getRecipeType());
        });
        // They know the game's own recipes too
        for (MachineSpec m : MachineSpec.values()) {
            switch (m.category()) {
                case CRAFT -> to.addRecipeCatalyst(ModItems.stack(m.id(), 1), RecipeTypes.CRAFTING);
                case SMELT -> to.addRecipeCatalyst(ModItems.stack(m.id(), 1), RecipeTypes.SMELTING);
                default -> {
                }
            }
        }
    }

    // ------------------------------------------------------------------ the plus

    @Override
    public void registerRecipeTransferHandlers(IRecipeTransferRegistration to) {
        for (WayPage c : pages.values()) to.addRecipeTransferHandler(Plus.machine(c.getRecipeType(), to.getTransferHelper(), Ways.Way::recipe), c.getRecipeType());
        to.addRecipeTransferHandler(Plus.machine(RecipeTypes.CRAFTING, to.getTransferHelper(), ClamorworksJei::ours), RecipeTypes.CRAFTING);
        WayPage craft = pages.get("craft");
        if (craft != null) to.addRecipeTransferHandler(Plus.hands(craft.getRecipeType(), to.getTransferHelper()), craft.getRecipeType());
    }

    /** What a recipe of the crafting table is to a fabricator. */
    @Nullable
    private static Recipe ours(RecipeHolder<CraftingRecipe> h) {
        // Ours are in the game's table under their own names
        if (h.id().getNamespace().equals(Clamorworks.MOD_ID)) return Recipes.byId(h.id().getPath());
        return Minecraft.getInstance().level == null ? null : Crafts.recipe(Minecraft.getInstance().level, h.id().toString());
    }

    // ------------------------------------------------------------------ on our screens

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration to) {
        to.addGuiContainerHandler(MachineScreen.class, new IGuiContainerHandler<MachineScreen>() {
            /** The plates' panel sticks out. */
            @Override
            public List<Rect2i> getGuiExtraAreas(MachineScreen screen) {
                int[] p = screen.sidePanel();
                return p == null ? List.of() : List.of(new Rect2i(p[0], p[1], p[2], p[3]));
            }

            @Override
            public Collection<IGuiClickableArea> getGuiClickableAreas(MachineScreen screen, double x, double y) {
                MachineSpec spec = screen.getMenu().spec;
                WayPage page = pages.get(Pages.id(spec.category()));
                MachineLayout.Line l = MachineLayout.of(spec).line;
                if (page == null) return List.of();
                List<RecipeType<?>> types = new ArrayList<>(List.of(page.getRecipeType()));
                switch (spec.category()) {
                    case CRAFT -> types.add(RecipeTypes.CRAFTING);
                    case SMELT -> types.add(RecipeTypes.SMELTING);
                    default -> {
                    }
                }
                // The arrow; on screens without one, the title
                return List.of(l == null ? IGuiClickableArea.createBasic(8, 5, 90, 11, types.toArray(RecipeType<?>[]::new))
                        : IGuiClickableArea.createBasic(l.x0() + 1, l.y() - 7, l.x1() - l.x0() - 3, 14, types.toArray(RecipeType<?>[]::new)));
            }
        });
        IIngredientTypeWithSubtypes<Fluid, ?> fluids = to.getJeiHelpers().getPlatformFluidHelper().getFluidIngredientType();
        to.addGhostIngredientHandler(WishScreen.class, new Drag<>(fluids));
        to.addGhostIngredientHandler(LogicScreen.class, new Drag<>(fluids));
        // Has no slots, so the list wouldn't come up beside it by itself
        to.addGuiScreenHandler(LogicScreen.class, screen -> new Beside(screen.getClass(), screen.panel(), screen.width, screen.height));
    }

    private record Beside(Class<? extends Screen> screenClass, int[] panel, int screenWidth, int screenHeight) implements IGuiProperties {
        @Override
        public int guiLeft() {
            return panel[0];
        }

        @Override
        public int guiTop() {
            return panel[1];
        }

        @Override
        public int guiXSize() {
            return panel[2];
        }

        @Override
        public int guiYSize() {
            return panel[3];
        }
    }

    /** Things and fluids from the list into the places of a screen. */
    private record Drag<T extends Screen & Takes>(IIngredientTypeWithSubtypes<Fluid, ?> fluids) implements IGhostIngredientHandler<T> {
        @Override
        public <I> List<Target<I>> getTargetsTyped(T screen, ITypedIngredient<I> what, boolean start) {
            String id = id(what);
            if (id == null) return List.of();
            List<Target<I>> out = new ArrayList<>();
            for (Takes.Place p : screen.places(id)) {
                out.add(new Target<>() {
                    @Override
                    public Rect2i getArea() {
                        return new Rect2i(p.x(), p.y(), p.w(), p.h());
                    }

                    @Override
                    public void accept(I ingredient) {
                        p.put().run();
                    }
                });
            }
            return out;
        }

        /** Null for what we have no name for: also things that are more than their kind, such as a potion. */
        @Nullable
        private String id(ITypedIngredient<?> what) {
            ItemStack stack = what.getItemStack().orElse(ItemStack.EMPTY);
            if (!stack.isEmpty()) return stack.getComponentsPatch().isEmpty() ? ModItems.id(stack) : null;
            Fluid f = base(what, fluids);
            io.github.pirut.clamorworks.core.Fluid ours = f == null ? null : GameFluids.ours(f);
            return ours == null ? null : Ways.id(ours);
        }

        @Nullable
        private static <F> Fluid base(ITypedIngredient<?> what, IIngredientTypeWithSubtypes<Fluid, F> type) {
            return what.getIngredient(type).map(type::getBase).orElse(null);
        }

        @Override
        public void onComplete() {}
    }

    // ------------------------------------------------------------------ for the tests

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        Jei.check = () -> check(runtime);
        Jei.look = () -> look(runtime, Minecraft.getInstance().screen);
        Jei.open = page -> {
            WayPage c = pages.get(page);
            if (c != null) runtime.getRecipesGui().showTypes(List.of(c.getRecipeType()));
        };
    }

    @Override
    public void onRuntimeUnavailable() {
        Jei.check = null;
        Jei.look = () -> "";
        Jei.open = page -> {};
    }

    private <T extends Screen> String look(IJeiRuntime runtime, T screen) {
        if (screen == null) return "no screen";
        ITypedIngredient<ItemStack> coal = runtime.getIngredientManager().createTypedIngredient(VanillaTypes.ITEM_STACK, new ItemStack(Items.COAL)).orElseThrow();
        int places = 0, areas = 0, plus = 0;
        for (IGhostIngredientHandler<T> h : runtime.getScreenHelper().getGhostIngredientHandlers(screen)) places += h.getTargetsTyped(screen, coal, false).size();
        if (screen instanceof MachineScreen m) {
            for (int y = 0; y < m.height; y += 4) for (int x = 0; x < m.width; x += 4) if (runtime.getScreenHelper().getGuiClickableArea(m, x, y).findAny().isPresent()) areas++;
            for (WayPage c : pages.values()) if (runtime.getRecipeTransferManager().getRecipeTransferHandler(m.getMenu(), c).isPresent()) plus++;
        }
        return "jei beside=" + runtime.getScreenHelper().getGuiProperties(screen).isPresent() + " drag_to=" + places + " click_on=" + areas + " plus=" + plus;
    }

    /** What the list really has of ours: it leaves out a recipe that it can't show. */
    private String check(IJeiRuntime runtime) {
        int ways = 0, drawn = 0;
        Set<String> recipes = new HashSet<>();
        for (WayPage c : pages.values()) {
            List<Ways.Way> has = runtime.getRecipeManager().createRecipeLookup(c.getRecipeType()).get().toList();
            ways += has.size();
            for (Ways.Way w : has) {
                if (w.recipe() != null) recipes.add(w.recipe().id());
                if (runtime.getRecipeManager().createRecipeLayoutDrawable(c, w, runtime.getJeiHelpers().getFocusFactory().getEmptyFocusGroup()).isPresent()) drawn++;
            }
        }
        List<String> missing = Recipes.all().stream().map(Recipe::id).filter(id -> !recipes.contains(id)).toList();
        int all = Ways.all().size();
        long fluids = BuiltInRegistries.FLUID.stream().filter(f -> BuiltInRegistries.FLUID.getKey(f).getNamespace().equals(Clamorworks.MOD_ID)).count();
        return "jei pages=" + pages.size() + " ways=" + ways + "/" + all + " drawn=" + drawn + "/" + all + " recipes=" + recipes.size() + "/" + Recipes.all().size()
                + " missing=" + (missing.isEmpty() ? "none" : String.join(",", missing)) + " fluids=" + fluids
                + " works=" + (missing.isEmpty() && ways == all && drawn == all);
    }
}
