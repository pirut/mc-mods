package io.github.pirut.compat.mixin;

import io.github.pirut.compat.PirutCompatMod;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.world.item.CompassItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Restores Create: Radars' compass re-equip rule next to Earth Platform's.
 *
 * <p>Both mods add {@code CompassItem.shouldCauseReequipAnimation} through a mixin. Earth Platform's
 * {@code EarthCompassReequipMixin} is applied first, so Mixin skips the radar's {@code CompassItemMixin} copy
 * ("Method overwrite conflict ... Skipping method"). Earth's rule (no re-equip while the same Earth follower
 * compass updates) keeps working, but a compass linked to a radar replays the hand re-equip animation every
 * time the radar moves its lodestone target, which is every time a tracked ship or entity crosses a block.
 *
 * <p>This runs after Earth's merged method (priority 1500) and adds the radar's rule in front of it: when the
 * slot is unchanged and the two stacks are the same radar-linked compass apart from the live target, there is
 * no re-equip. Otherwise Earth's method decides, and it falls back to NeoForge's default. The radar's
 * {@code inventoryTick} injection is a separate injector and was never affected.
 *
 * <p>Deliberately global (every dimension, not only Earth): the conflict is in a shared item class. Pinned to
 * Create: Radars 5.1.2-1.21.1 by {@code PirutCompatMixinPlugin}, because it calls the radar's
 * {@code RadarCompassLink.matchesIgnoringLiveTarget} by name.
 */
@Mixin(value = CompassItem.class, priority = 1500)
public abstract class RadarCompassReequipMixin {
    @Unique
    private static volatile boolean pirutcompat$looked;
    @Unique
    private static volatile MethodHandle pirutcompat$radarMatch;

    /** Looked up on first use, not in CompassItem's static initializer, so item bootstrap never loads radar classes. */
    @Unique
    private static MethodHandle pirutcompat$radarMatch() {
        if (pirutcompat$looked) {
            return pirutcompat$radarMatch;
        }
        synchronized (RadarCompassReequipMixin.class) {
            if (!pirutcompat$looked) {
                pirutcompat$radarMatch = pirutcompat$findRadarMatch();
                pirutcompat$looked = true;
            }
        }
        return pirutcompat$radarMatch;
    }

    @Unique
    private static MethodHandle pirutcompat$findRadarMatch() {
        try {
            Class<?> link = Class.forName("com.happysg.radar.item.RadarCompassLink", false, CompassItem.class.getClassLoader());
            return MethodHandles.publicLookup().findStatic(link, "matchesIgnoringLiveTarget",
                MethodType.methodType(boolean.class, ItemStack.class, ItemStack.class));
        } catch (Throwable t) {
            PirutCompatMod.LOGGER.warn("Create: Radars compass link not found; radar compasses keep Earth's re-equip rule only", t);
            return null;
        }
    }

    @Inject(
        method = "shouldCauseReequipAnimation(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;Z)Z",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void pirutcompat$radarCompassKeepsHand(ItemStack oldStack, ItemStack newStack, boolean slotChanged,
                                                   CallbackInfoReturnable<Boolean> cir) {
        if (slotChanged) {
            return;
        }
        MethodHandle match = pirutcompat$radarMatch();
        if (match == null) {
            return;
        }
        try {
            if ((boolean) match.invokeExact(oldStack, newStack)) {
                cir.setReturnValue(false);
            }
        } catch (Throwable t) {
            // Fall through to Earth's rule; never break hand rendering.
        }
    }
}
