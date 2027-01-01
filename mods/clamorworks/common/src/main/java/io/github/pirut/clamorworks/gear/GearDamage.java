package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.book.GearBook;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.team.Teams;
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

    private static double bonus(TechState research, String key) {
        return Math.max(0, research.bonus(key));
    }

    /**
     * What research does for guns in hands and on vehicles, and for everything thrown: 1 is plain.
     *
     * @param by who shoots or drives: it is their team's research that counts. Null, or no player: everyone's
     */
    public static double guns(ServerLevel level, @Nullable Entity by) {
        return 1 + bonus(Teams.research(level, by), GearBook.GUN_DAMAGE);
    }

    /** Their pace. */
    public static double pace(ServerLevel level, @Nullable Entity by) {
        return 1 + bonus(Teams.research(level, by), GearBook.GUN_SPEED);
    }

    /** For what somebody has set down: {@code Teams.research(level, pos)}, or {@code Teams.research(blockEntity)}. */
    public static double guns(TechState research) {
        return 1 + bonus(research, GearBook.GUN_DAMAGE);
    }

    public static double turrets(TechState research) {
        return 1 + bonus(research, TechTree.TURRET_DAMAGE);
    }

    public static double reach(TechState research) {
        return 1 + bonus(research, GearBook.LONG_REACH);
    }

    private GearDamage() {}
}
