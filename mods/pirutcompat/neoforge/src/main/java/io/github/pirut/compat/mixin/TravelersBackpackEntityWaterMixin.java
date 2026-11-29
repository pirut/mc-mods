package io.github.pirut.compat.mixin;

import io.github.pirut.compat.EarthCompat;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Entity.class, priority = 900)
public abstract class TravelersBackpackEntityWaterMixin {
    @Shadow
    protected boolean wasTouchingWater;

    @Unique
    private static volatile Class<?> pirutcompat$backpackItemClass;
    @Unique
    private static volatile boolean pirutcompat$lookedUp;

    @Unique
    private static boolean pirutcompat$isBackpackItem(ItemEntity item) {
        if (!pirutcompat$lookedUp) {
            try {
                pirutcompat$backpackItemClass = Class.forName(
                    "com.tiviacz.travelersbackpack.items.TravelersBackpackItem");
            } catch (Throwable ignored) {
                pirutcompat$backpackItemClass = null;
            }
            pirutcompat$lookedUp = true;
        }
        return pirutcompat$backpackItemClass != null
            && pirutcompat$backpackItemClass.isInstance(item.getItem().getItem());
    }

    @Inject(method = "isInWater()Z", at = @At("HEAD"), cancellable = true)
    private void pirutcompat$earthVoidProtectionBound(CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof ItemEntity item)) {
            return;
        }
        Level level = item.level();
        if (!EarthCompat.isEarth(level)) {
            return;
        }
        double y = item.getY();
        // Only intercept the false-void zone between Earth's real bottom and the carrier chunk's -64.
        if (y >= EarthCompat.minY(level) + 1 && y < level.getMinBuildHeight() + 1 && pirutcompat$isBackpackItem(item)) {
            cir.setReturnValue(this.wasTouchingWater);
        }
    }
}
