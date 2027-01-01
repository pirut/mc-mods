package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.book.GearBook;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.machine.TechState;
import javax.annotation.Nullable;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;

/**
 * The kinds of harm our gear does, from {@code data/clamorworks/damage_type}. By their tags they don't wait for the moment of grace after another hit:
 * there is always a next bolt.
 */
public final class GearDamage {
    public static final ResourceKey<DamageType> BOLT = key("gear_bolt"), BLAST = key("gear_blast"), FLAME = key("gear_flame"),
            ZAP = key("gear_zap"), CRUSH = key("gear_crush");

    private static ResourceKey<DamageType> key(String id) {
        return ResourceKey.create(Registries.DAMAGE_TYPE, Clamorworks.id(id));
    }

    /** @param direct what touched them (null: nothing that can be pointed at), @param owner who gets the credit */
    public static DamageSource of(ServerLevel level, ResourceKey<DamageType> type, @Nullable Entity direct, @Nullable Entity owner) {
        return new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(type), direct, owner);
    }

    private static double bonus(ServerLevel level, String key) {
        return Math.max(0, TechState.get(level.getServer()).research().bonus(key));
    }

    /** What research does for guns in hands and on vehicles, and for everything thrown: 1 is plain. */
    public static double guns(ServerLevel level) {
        return 1 + bonus(level, GearBook.GUN_DAMAGE);
    }

    /** Their pace. */
    public static double pace(ServerLevel level) {
        return 1 + bonus(level, GearBook.GUN_SPEED);
    }

    public static double turrets(ServerLevel level) {
        return 1 + bonus(level, TechTree.TURRET_DAMAGE);
    }

    public static double reach(ServerLevel level) {
        return 1 + bonus(level, GearBook.LONG_REACH);
    }

    private GearDamage() {}
}
