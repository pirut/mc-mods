package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.gear.Plug;
import io.github.pirut.clamorworks.core.gear.PlugGrid;
import io.github.pirut.clamorworks.core.gear.Suit;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.world.PersonalDrones;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

/** What plugged armour does for its wearer, every tick, on the server. */
final class SuitPlay {
    private static final ResourceLocation PACE = Clamorworks.id("plug_pace"), JUMP = Clamorworks.id("plug_jump"), STEP = Clamorworks.id("plug_step"),
            FALL = Clamorworks.id("plug_fall");

    static void tick(ServerPlayer player, Kits.Kit kit) {
        Suit suit = kit.suit;
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime() + player.getId();
        if (now % 5 == 0) {
            suit.clear();
            for (PlugGrid.Piece piece : PlugGrid.Piece.values()) {
                net.minecraft.world.item.ItemStack armour = Plugs.worn(player, piece);
                if (armour.isEmpty() || !armour.has(Plugs.COMPONENT.get())) continue;
                Plugs.rescue(player, armour);
                suit.add(Plugs.grid(armour));
            }
        }
        boolean on = suit.any() && player.isAlive() && !player.isSpectator();
        if (!on) {
            if (kit.suitOn) {
                kit.suitOn = false;
                body(player, 0, false);
            }
            return;
        }
        kit.suitOn = true;

        BlockPos at = player.blockPosition();
        double sun = suit.count(Plug.SUN) > 0 && level.dimensionType().hasSkyLight() && level.canSeeSky(at.above())
                ? Math.max(0, 1 - level.getSkyDarken() / 7.0) * (level.isRaining() ? 0.5 : 1) : 0;
        if (now % 20 == 0) {
            PowerGrid.Stats s = PowerGrid.statsAt(level, at);
            kit.lit = s.connected() && (s.supply() > 0 || s.stored() > 0) ? 1 : 0;
        }
        boolean full = suit.charge >= suit.holds() - 0.01;
        suit.tick(sun, kit.lit == 1);
        if (kit.lit == 1 && !full && now % 20 == 0) level.sendParticles(ParticleTypes.ELECTRIC_SPARK, player.getX(), player.getY() + 1, player.getZ(), 3, 0.3, 0.5, 0.3, 0.05);

        // Runners and springs
        Vec3 v = player.getKnownMovement();
        boolean moves = v.x * v.x + v.z * v.z > 0.002 && !player.isPassenger();
        double pace = suit.pace();
        boolean runs = pace > 0 && suit.charge > 1;
        if (runs && moves) suit.spend(suit.count(Plug.RUNNER) * Plug.RUNNER_COSTS);
        boolean springs = suit.count(Plug.SPRING) > 0 && suit.charge > Plug.SPRING_COSTS;
        boolean up = !player.onGround() && v.y > 0.1 && !player.isPassenger() && !player.getAbilities().flying;
        if (springs && up && !kit.hopped) suit.spend(Plug.SPRING_COSTS);
        kit.hopped = up;
        if (now % 5 == 0) body(player, runs ? pace : 0, springs);

        if (suit.count(Plug.NIGHT) > 0 && now % 10 == 0) night(player, level, at, suit);
        if (suit.count(Plug.ZAPPER) > 0 && --kit.zapIn <= 0) {
            kit.zapIn = Plug.ZAP_EVERY;
            zap(player, level, suit);
        }
        if (suit.count(Plug.PULSE) > 0 && --kit.pulseIn <= 0) kit.pulseIn = pulse(player, level, suit) ? Plug.PULSE_EVERY : 10;
        if (suit.count(Plug.DOCK) > 0 && PersonalDrones.core != null && now % 20 == 0) {
            suit.spend(Math.min(suit.charge, PersonalDrones.core.look(player, suit.count(Plug.DOCK) * Plug.DOCK_HOLDS, suit.charge)));
        }
    }

    private static void body(ServerPlayer player, double pace, boolean springs) {
        modify(player, Attributes.MOVEMENT_SPEED, PACE, pace, AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        modify(player, Attributes.JUMP_STRENGTH, JUMP, springs ? Plug.SPRING_JUMP : 0, AttributeModifier.Operation.ADD_VALUE);
        modify(player, Attributes.STEP_HEIGHT, STEP, springs ? Plug.SPRING_STEP : 0, AttributeModifier.Operation.ADD_VALUE);
        modify(player, Attributes.SAFE_FALL_DISTANCE, FALL, springs ? 5 : 0, AttributeModifier.Operation.ADD_VALUE);
    }

    private static void modify(ServerPlayer player, Holder<Attribute> what, ResourceLocation id, double by, AttributeModifier.Operation how) {
        AttributeInstance a = player.getAttribute(what);
        if (a == null) return;
        AttributeModifier was = a.getModifier(id);
        if (by == 0 ? was == null : was != null && was.amount() == by) return;
        if (was != null) a.removeModifier(id);
        if (by != 0) a.addTransientModifier(new AttributeModifier(id, by, how));
    }

    private static void night(ServerPlayer player, ServerLevel level, BlockPos at, Suit suit) {
        boolean dark = level.getMaxLocalRawBrightness(at) < 8;
        if (!dark || !suit.spend(Plug.NIGHT_COSTS * 10)) return;
        MobEffectInstance has = player.getEffect(MobEffects.NIGHT_VISION);
        // Below ten seconds the game lets it flicker
        if (has == null || has.endsWithin(230)) player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 300, 0, true, false, false));
    }

    private static void zap(ServerPlayer player, ServerLevel level, Suit suit) {
        if (suit.charge < Plug.ZAP_COSTS) return;
        Vec3 from = player.position().add(0, 1.1, 0);
        List<LivingEntity> near = Targets.foes(level, from, Plug.ZAP_REACH);
        if (near.isEmpty()) return;
        near.sort(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(player)));
        int most = suit.count(Plug.ZAPPER) * Plug.ZAP_AT_ONCE;
        DamageSource source = GearDamage.of(level, GearDamage.ZAP, player, player);
        float damage = (float) (Plug.ZAP_DAMAGE * GearDamage.guns(level));
        List<Vec3> arcs = new ArrayList<>();
        for (LivingEntity e : near) {
            if (arcs.size() >= most) break;
            if (!Targets.clear(level, from, Targets.middle(e)) || !suit.spend(Plug.ZAP_COSTS)) continue;
            arcs.add(Targets.middle(e));
            e.hurt(source, damage);
            Bursts.push(e, player.position(), 0.2);
        }
        if (arcs.isEmpty()) return;
        GearNet.arcs(level, from, arcs);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.PLAYERS, 0.35f, 1.8f);
    }

    /** When three or more are close: a thud that makes them drag their feet. */
    private static boolean pulse(ServerPlayer player, ServerLevel level, Suit suit) {
        if (suit.charge < Plug.PULSE_COSTS) return false;
        Vec3 at = player.position();
        List<LivingEntity> near = Targets.foes(level, at, Plug.PULSE_REACH);
        if (near.size() < 3 || !suit.spend(Plug.PULSE_COSTS)) return false;
        for (LivingEntity e : near) {
            Spill.hold(e, Plug.PULSE_LASTS);
            Bursts.push(e, at, 0.3);
        }
        for (int i = 0; i < 40; i++) {
            double a = i / 40.0 * Math.PI * 2;
            level.sendParticles(ParticleTypes.CLOUD, at.x + Math.cos(a), at.y + 0.2, at.z + Math.sin(a), 0, Math.cos(a), 0, Math.sin(a), 0.6);
        }
        level.playSound(null, at.x, at.y, at.z, SoundEvents.BELL_BLOCK, SoundSource.PLAYERS, 1, 0.5f);
        return true;
    }

    // ------------------------------------------------------------------ blows

    /** Blows a shield can do something about. */
    private static boolean solid(DamageSource source) {
        return !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) && !source.is(DamageTypes.DROWN) && !source.is(DamageTypes.STARVE)
                && !source.is(DamageTypes.IN_WALL) && !source.is(DamageTypes.MAGIC) && !source.is(DamageTypes.WITHER);
    }

    /** What is left of a blow at a player after the vehicle and the shield; 0 if nothing is. */
    static float soften(ServerPlayer player, DamageSource source, float blow) {
        if (player.isCreative() || player.isSpectator() || player.isInvulnerableTo(source) || !solid(source)) return blow;
        float left = blow;
        if (player.getVehicle() instanceof Vehicle v) left = v.shelter(source, left);
        Suit suit = Kits.of(player).suit;
        if (left <= 0 || suit.shield <= 0) return left;
        float through = (float) suit.take(left);
        if (through < left) {
            ServerLevel level = player.serverLevel();
            level.sendParticles(ParticleTypes.ENCHANTED_HIT, player.getX(), player.getY() + 1, player.getZ(), 8, 0.35, 0.5, 0.35, 0.1);
            level.playSound(null, player.getX(), player.getY(), player.getZ(), suit.shield <= 0 ? SoundEvents.SHIELD_BREAK : SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS,
                    0.5f, 1.6f);
        }
        return through;
    }

    private SuitPlay() {}
}
