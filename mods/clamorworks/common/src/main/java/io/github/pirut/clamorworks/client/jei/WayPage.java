package io.github.pirut.clamorworks.client.jei;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.access.GameFluids;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Words;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.access.Pages;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.helpers.IJeiHelpers;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.AbstractRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** One kind of machine: what goes in, what comes out, how long that takes the simplest one, its power, and the research it needs. */
final class WayPage extends AbstractRecipeCategory<Ways.Way> {
    private static final int W = 152, H = 62, ROW = 18, ARROW_X = 82, ARROW_Y = 10, ARROW_W = 24, ARROW_H = 17, OUT_X = 115, TEXT_Y = 42;

    private final long bucket;

    WayPage(String page, IJeiHelpers helpers) {
        super(RecipeType.create(Clamorworks.MOD_ID, page, Ways.Way.class), title(page), helpers.getGuiHelper().createDrawableItemStack(icon(page)), W, H);
        bucket = helpers.getPlatformFluidHelper().bucketVolume();
    }

    private static ItemStack icon(String page) {
        MachineSpec m = Pages.machine(Pages.all().get(page).get(0));
        return ModItems.stack(m == null ? "tank" : m.id(), 1);
    }

    private static Component title(String page) {
        return switch (page) {
            case "craft" -> Txt.of("jei.fabricators", "Fabricators");
            case "drill" -> Txt.of("jei.drills", "Drills");
            case Pages.DRUMS -> Txt.of("jei.drums", "Filling drums");
            default -> icon(page).getHoverName();
        };
    }

    // ------------------------------------------------------------------ what there is

    @Override
    public void setRecipe(IRecipeLayoutBuilder b, Ways.Way w, IFocusGroup focuses) {
        // Up to six things in threes, two fluids beside them; two things and a fluid on the other side
        for (int i = 0; i < w.in().size(); i++) {
            Ing in = w.in().get(i);
            boolean stays = in.count() == 0;
            IRecipeSlotBuilder slot = b.addSlot(stays ? RecipeIngredientRole.CATALYST : RecipeIngredientRole.INPUT, 1 + i % 3 * ROW, 1 + i / 3 * ROW)
                    .setStandardSlotBackground();
            put(slot, in, Math.max(1, in.count()));
            if (stays) slot.addRichTooltipCallback((view, tip) -> tip.add(Txt.of("jei.stays", "Has to be there, and isn't used up")));
        }
        for (int i = 0; i < w.fluidIn().size(); i++) put(b.addSlot(RecipeIngredientRole.INPUT, 1 + 3 * ROW + 5, 1 + i * ROW), w.fluidIn().get(i));
        int n = 0;
        for (Ing out : w.out()) put(out(b, n++), out, out.count());
        if (w.fluidOut() != null) put(out(b, n), w.fluidOut());
    }

    private static IRecipeSlotBuilder out(IRecipeLayoutBuilder b, int i) {
        return b.addSlot(RecipeIngredientRole.OUTPUT, OUT_X + i % 2 * ROW, 1 + i / 2 * ROW).setStandardSlotBackground();
    }

    private static void put(IRecipeSlotBuilder slot, Ing what, int count) {
        ItemStack stack = ModItems.stack(what.item(), count);
        if (stack.isEmpty()) throw new IllegalStateException("there is no " + what.item());
        slot.addItemStack(stack);
    }

    private void put(IRecipeSlotBuilder slot, FluidAmount f) {
        long amount = Math.max(1, f.amount() * bucket / GameFluids.BUCKET);
        slot.setStandardSlotBackground().setFluidRenderer(amount, false, 16, 16).addFluidStack(GameFluids.of(f.fluid()), amount);
        // The list counts in thousandths of a bucket, our pipes and screens don't
        slot.addRichTooltipCallback((view, tip) -> tip.add(Txt.of("jei.units", "In this mod's pipes and tanks: %s", Words.fluid(f))));
    }

    @Override
    public void createRecipeExtras(IRecipeExtrasBuilder b, Ways.Way w, IFocusGroup focuses) {
        int ticks = (int) Math.round(ticks(w));
        (ticks > 0 ? b.addAnimatedRecipeArrow(ticks) : b.addRecipeArrow()).setPosition(ARROW_X, ARROW_Y);
    }

    /** With a name of its own a recipe can be bookmarked. Ways without a recipe behind them have none. */
    @Nullable
    @Override
    public ResourceLocation getRegistryName(Ways.Way w) {
        return w.recipe() == null ? null : Clamorworks.id(w.recipe().id());
    }

    // ------------------------------------------------------------------ in words

    /** In the simplest of our machines that can do it. */
    private static double ticks(Ways.Way w) {
        for (Ways.Maker m : w.makers()) if (Pages.machine(m) != null) return m.ticks();
        return 0;
    }

    @Nullable
    private static Component pace(Ways.Maker maker) {
        MachineSpec m = Pages.machine(maker);
        if (m == null || maker.ticks() <= 0) return null;
        String time = Words.seconds(maker.ticks());
        return m.powerUse() > 0 ? Txt.of("jei.time_power", "%s, %s power", time, Math.round(m.powerUse()))
                : m.powerMake() > 0 ? Txt.of("jei.time_makes", "%s, makes %s power", time, Math.round(m.powerMake())) : Component.literal(time);
    }

    @Nullable
    private static Component note(Ways.Way w) {
        return switch (w.note()) {
            case NONE -> null;
            case ON_TOP -> Txt.of("way.on_top", "Place it on top");
            case AT_WATER -> Txt.of("way.at_water", "On or beside water");
            case AT_LAVA -> Txt.of("way.at_lava", "Beside a lake of lava. Six times as slow outside the Nether");
            case BURNS_FUEL -> Txt.of("way.burns", "Burns fuel, such as coal");
            case NEEDS_HEAT -> Txt.of("way.heat", "With heat pipes from a reactor");
            case IN_TUNE -> Txt.of("way.in_tune", "If the reactor was in tune most of the time");
            default -> null;
        };
    }

    @Override
    public void draw(Ways.Way w, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
        int y = TEXT_Y;
        for (Ways.Maker m : w.makers()) {
            if (Pages.machine(m) == null) continue;
            y = line(g, pace(m), y, Theme.LABEL);
            break;
        }
        y = line(g, note(w), y, Theme.SOFT);
        if (w.tech() == null) return;
        Tech t = TechTree.byId(w.tech());
        line(g, Txt.of("recipe.needs_tech", "Needs %s", t == null ? w.tech() : t.name()), y, ClientTech.has(w.tech()) ? Theme.SOFT : Theme.ALERT);
    }

    private static int line(GuiGraphics g, @Nullable Component text, int y, int color) {
        if (text == null) return y;
        Font font = Minecraft.getInstance().font;
        String whole = text.getString();
        g.drawString(font, font.width(whole) <= W ? whole : font.plainSubstrByWidth(whole, W - font.width("...")) + "...", 0, y, color, false);
        return y + 10;
    }

    /** Over the arrow: how long each of the machines takes. Over a line that was too long: all of it. */
    @Override
    public void getTooltip(ITooltipBuilder tip, Ways.Way w, IRecipeSlotsView slots, double mouseX, double mouseY) {
        if (mouseX >= ARROW_X && mouseX < ARROW_X + ARROW_W && mouseY >= ARROW_Y && mouseY < ARROW_Y + ARROW_H) {
            for (Ways.Maker m : w.makers()) {
                Component name = ModItems.stack(m.item(), 1).getHoverName(), pace = pace(m);
                tip.add(pace == null ? name : Txt.of("jei.maker", "%s: %s", name, pace));
            }
        } else if (mouseY >= TEXT_Y && mouseX >= 0 && mouseX < W) {
            Component note = note(w);
            if (note != null && Minecraft.getInstance().font.width(note) > W) tip.add(note);
        }
    }

    static List<Ways.Way> ways(String page) {
        return Pages.all().get(page);
    }
}
