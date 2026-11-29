package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.PirutCompatMod;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fixes the dedicated-server NoClassDefFoundError on the elokosa paw's client particle.
 * Deliberately global (every dimension, not only Earth): it is a crash fix that only changes a path that used to crash.
 */
@Pseudo
@Mixin(targets = "com.bobmowzie.mowziesmobs.server.item.ItemElokosaPaw", remap = false)
public abstract class MowziesElokosaPawMixin {
    @Unique
    private static volatile boolean pirutcompat$init;
    @Unique
    private static Field pirutcompat$pawTypeField;
    @Unique
    private static Method pirutcompat$getPotionMethod;
    @Unique
    private static ModConfigSpec.IntValue pirutcompat$durationConfig;

    @Unique
    private static void pirutcompat$ensureInit(Object self) {
        if (pirutcompat$init) {
            return;
        }
        synchronized (MowziesElokosaPawMixin.class) {
            if (pirutcompat$init) {
                return;
            }
            try {
                Field pt = self.getClass().getDeclaredField("pawType");
                pt.setAccessible(true);
                Object pawType = pt.get(self);
                Method gp = pawType.getClass().getMethod("getPotion");

                Class<?> configHandler = Class.forName("com.bobmowzie.mowziesmobs.server.config.ConfigHandler");
                Object common = configHandler.getField("COMMON").get(null);
                Object tools = common.getClass().getField("TOOLS_AND_ABILITIES").get(common);
                Object pawCfg = tools.getClass().getField("ELOKOSA_PAW").get(tools);
                ModConfigSpec.IntValue dur = (ModConfigSpec.IntValue) pawCfg.getClass().getField("effectDuration").get(pawCfg);

                pirutcompat$pawTypeField = pt;
                pirutcompat$getPotionMethod = gp;
                pirutcompat$durationConfig = dur;
            } catch (Throwable t) {
                PirutCompatMod.LOGGER.error("Failed to initialize Elokosa Paw server guard", t);
            } finally {
                pirutcompat$init = true;
            }
        }
    }

    @SuppressWarnings("unchecked")
    @WrapOperation(
        method = "use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResultHolder;",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"
        ),
        require = 0
    )
    private <T extends Entity> List<T> pirutcompat$guardServerParticles(
        Level level,
        Class<T> entityClass,
        AABB aabb,
        Predicate<? super T> predicate,
        Operation<List<T>> original
    ) {
        List<T> entities = original.call(level, entityClass, aabb, predicate);
        if (level.isClientSide) {
            return entities;
        }
        // Apply the potion effect on the server and return an empty list so the server
        // never enters the unguarded client-only AdvancedParticleBase loop.
        pirutcompat$ensureInit(this);
        if (pirutcompat$pawTypeField != null && pirutcompat$getPotionMethod != null && pirutcompat$durationConfig != null) {
            try {
                Object pawType = pirutcompat$pawTypeField.get(this);
                Holder<MobEffect> potion = (Holder<MobEffect>) pirutcompat$getPotionMethod.invoke(pawType);
                int duration = pirutcompat$durationConfig.getAsInt();
                for (T entity : entities) {
                    if (entity instanceof LivingEntity living) {
                        living.addEffect(new MobEffectInstance(potion, duration));
                    }
                }
            } catch (Throwable t) {
                PirutCompatMod.LOGGER.error("Failed to apply Elokosa Paw effect on server", t);
            }
        }
        return Collections.emptyList();
    }
}
