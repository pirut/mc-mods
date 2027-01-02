package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.lib.Net;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Sets a machine to a recipe and puts in what its user carries for it: what the plus in a recipe list does. */
public final class MachineFill {
    /** To the server, about the open menu: {menu, recipe, all}. */
    private static final ResourceLocation FILL = Clamorworks.id("fill_recipe");

    static void init() {
        Net.toServer(FILL, MachineFill::fill);
    }

    /** Client. {@code all}: as much as fits, not just enough for once. */
    public static void ask(MachineMenu menu, String recipe, boolean all) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("menu", menu.containerId);
        tag.putString("recipe", recipe);
        tag.putBoolean("all", all);
        Net.sendToServer(FILL, tag);
    }

    private static void fill(ServerPlayer player, CompoundTag tag) {
        if (!(player.containerMenu instanceof MachineMenu menu) || menu.containerId != tag.getInt("menu") || player.isSpectator() || !menu.stillValid(player)) return;
        Recipe r = Crafts.recipe(player.level(), tag.getString("recipe"));
        MachineBlockEntity machine = menu.owner();
        if (r == null || machine == null) return;
        Recipe before = machine.recipe();
        if (before == null || !before.id().equals(r.id())) menu.pick(player, r);
        Recipe set = machine.recipe();
        // Not researched, or not for this machine
        if (set == null || !set.id().equals(r.id())) return;
        int pockets = menu.firstPlate() - 36;
        for (int i = 0; i < set.in().size() && i < menu.spec.inputs(); i++) {
            int want = tag.getBoolean("all") ? Integer.MAX_VALUE : set.in().get(i).count();
            for (int p = pockets; p < pockets + 36 && want > 0; p++) want -= move(menu.slots.get(p), menu.slots.get(i), want);
        }
        menu.broadcastChanges();
    }

    /** Returns how many went over. */
    private static int move(Slot from, Slot to, int most) {
        ItemStack have = from.getItem(), there = to.getItem();
        if (have.isEmpty() || !to.mayPlace(have) || !there.isEmpty() && !ItemStack.isSameItemSameComponents(have, there)) return 0;
        int n = Math.min(Math.min(most, have.getCount()), to.getMaxStackSize(have) - there.getCount());
        if (n <= 0) return 0;
        to.setByPlayer(have.copyWithCount(there.getCount() + n));
        have.shrink(n);
        from.setByPlayer(have.isEmpty() ? ItemStack.EMPTY : have);
        return n;
    }

    private MachineFill() {}
}
