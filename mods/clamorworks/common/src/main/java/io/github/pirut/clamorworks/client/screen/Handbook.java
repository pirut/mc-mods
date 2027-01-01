package io.github.pirut.clamorworks.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.mixin.ContainerScreenAccessor;
import io.github.pirut.clamorworks.mixin.RecipeBookAccessor;
import io.github.pirut.lib.ClientHooks;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * How it's made: one key that opens the page ({@link HandbookScreen}) of whatever the pointer is on, in any screen, or of what is in the
 * hand. With nothing there it opens the list of everything. Render thread only.
 */
public final class Handbook {
    public static final KeyMapping KEY = new KeyMapping(Txt.PAGE_KEY, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, "key.categories.clamorworks");
    /** A key that is held down comes again and again. Once in so many milliseconds is a new press. */
    private static final int HELD = 500;
    private static long pressed;

    public static void init() {
        ClientHooks.key(KEY, () -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen != null || mc.player == null) return;
            pressed = Util.getMillis();
            open(null, inHand(mc));
        });
    }

    /** Opens a page, over {@code back}; the list of everything if {@code id} (an item's or a fluid's, as in core.Ways) is null. */
    public static void open(@Nullable Screen back, @Nullable String id) {
        Minecraft.getInstance().setScreen(new HandbookScreen(back, id));
    }

    /** What is in the hand; with empty hands the block of ours that is looked at. */
    @Nullable
    private static String inHand(Minecraft mc) {
        LocalPlayer player = mc.player;
        ItemStack held = player.getMainHandItem().isEmpty() ? player.getOffhandItem() : player.getMainHandItem();
        if (!held.isEmpty()) return ModItems.id(held);
        BlockPos at = LookHud.block();
        return at == null || mc.level == null ? null : known(new ItemStack(mc.level.getBlockState(at).getBlock()));
    }

    @Nullable
    private static String known(ItemStack stack) {
        return stack.isEmpty() || stack.is(Items.AIR) ? null : ModItems.id(stack);
    }

    /** See {@link io.github.pirut.clamorworks.client.ClientContent#key}. */
    public static boolean key(Screen screen, int key, int scan) {
        if (!KEY.matches(key, scan) || typing(screen)) return false;
        boolean container = screen instanceof AbstractContainerScreen<?>;
        // Not in menus, in the chat or on a sign
        if (!container && !screen.getClass().getName().startsWith(OURS)) return false;
        long now = Util.getMillis();
        boolean held = now - pressed < HELD;
        pressed = now;
        if (held) return true;
        if (screen instanceof HandbookScreen page) {
            page.openPointed();
            return true;
        }
        Slot slot = container ? ((ContainerScreenAccessor) screen).clamorworks$hoveredSlot() : null;
        open(screen, slot != null && slot.hasItem() ? known(slot.getItem()) : Pointed.on(screen));
        return true;
    }

    private static final String OURS = Clamorworks.class.getPackageName() + ".";

    /** Whether letters are going into a text box. */
    private static boolean typing(Screen screen) {
        if (screen.getFocused() instanceof EditBox box && box.canConsumeInput()) return true;
        for (GuiEventListener child : screen.children()) if (child instanceof EditBox box && box.canConsumeInput()) return true;
        if (!(screen instanceof RecipeUpdateListener book) || !book.getRecipeBookComponent().isVisible()) return false;
        EditBox box = ((RecipeBookAccessor) book.getRecipeBookComponent()).clamorworks$searchBox();
        return box != null && box.canConsumeInput();
    }

    /** The desk whose menu is open behind the screens, without which nothing can be started on the research board; or null. */
    @Nullable
    static MachineMenu desk() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && player.containerMenu instanceof MachineMenu m && m.spec.category() == Category.RESEARCH ? m : null;
    }

    /** "H: how it's made", for tooltips of pictures that are no slots. */
    static Component hint() {
        return Txt.of("page.hint", "%s: how it's made", KEY.getTranslatedKeyMessage());
    }

    private Handbook() {}
}
