package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Step;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** A geode's health, and on the client the time of its animations. */
public class GeodeBlockEntity extends BlockEntity {
    private static final int HURT_EVENT = 1, SWING_EVERY = 10;
    private static final float[] HEALTH = {150, 240, 360, 520, 440};

    /** Damage taken; 0 is whole. */
    private float worn;
    private long lastHurt;
    private boolean known;
    private boolean bursting;
    private final Map<UUID, Long> swings = new HashMap<>();

    // Client
    private int age, hurtSeen = -1000;

    public GeodeBlockEntity(BlockPos pos, BlockState state) {
        this(SkarnContent.GEODE_ENTITY.get(), pos, state);
    }

    protected GeodeBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public int grade() {
        return getBlockState().getValue(GeodeBlock.GRADE);
    }

    public float health() {
        return HEALTH[grade()] - worn;
    }

    /** Where to aim at it. */
    public Vec3 heart() {
        return new Vec3(worldPosition.getX() + 0.5, worldPosition.getY() + 1.1, worldPosition.getZ() + 0.5);
    }

    /** One swing of a player's tool, at most every half second. Anything that mines fast or hits hard works. */
    void swing(ServerLevel level, Player player) {
        long now = level.getGameTime();
        Long last = swings.get(player.getUUID());
        if (last != null && now - last < SWING_EVERY || player.isSpectator()) return;
        swings.put(player.getUUID(), now);
        ItemStack tool = player.getMainHandItem();
        float damage = Math.max((float) player.getAttributeValue(Attributes.ATTACK_DAMAGE), 1 + tool.getDestroySpeed(getBlockState()));
        if (tool.isDamageableItem()) tool.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
        hurt(level, damage, player);
    }

    /** Wears it down; at the end it bursts. Every Skarn round it wakes at the first blow. */
    public void hurt(ServerLevel level, float damage, @Nullable LivingEntity by) {
        if (damage <= 0 || bursting || isRemoved()) return;
        float full = HEALTH[grade()];
        worn += damage;
        lastHurt = level.getGameTime();
        setChanged();
        level.blockEvent(worldPosition, getBlockState().getBlock(), HURT_EVENT, 0);
        Vec3 heart = heart();
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, SkarnEntity.rubble(grade())), heart.x, heart.y, heart.z, 8, 0.9, 0.5, 0.9, 0.05);
        Sounds.NEST_HIT.at(level, worldPosition);
        // The whole field wakes, and pays it back
        SkarnWorld.at(level, worldPosition).defend(level, worldPosition, by);
        if (worn >= full) {
            bursting = true;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, SkarnEntity.rubble(grade())), heart.x, heart.y, heart.z, 70, 1.2, 0.8, 1.2, 0.15);
            Sounds.NEST_BREAK.at(level, worldPosition);
            level.destroyBlock(worldPosition, true, by);
            if (by instanceof ServerPlayer p) Step.NEST.to(p);
            else Step.NEST.near(level, worldPosition);
        }
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, GeodeBlockEntity geode) {
        if (!(level instanceof ServerLevel server)) return;
        if (!geode.known) {
            geode.known = true;
            SkarnWorld.at(server, pos).geodeFound(pos);
        }
        // Left alone for half a minute, it grows back
        if (geode.worn > 0 && level.getGameTime() - geode.lastHurt > 600 && level.getGameTime() % 20 == 0) {
            geode.worn = Math.max(0, geode.worn - HEALTH[geode.grade()] * 0.02f);
            if (geode.worn == 0) geode.swings.clear();
            geode.setChanged();
        }
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, GeodeBlockEntity geode) {
        geode.age++;
        if ((geode.age & 7) == 0) Hum.block(level, pos, Sounds.NEST_HUM, 1, 0.8f);
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (id != HURT_EVENT) return super.triggerEvent(id, param);
        hurtSeen = age;
        return true;
    }

    /** Client: seconds of idling, started at a different moment for each geode. */
    public float idleSeconds(float partialTick) {
        return (age + partialTick) / 20f + Mth.positiveModulo(worldPosition.getX() * 7 + worldPosition.getZ() * 13, 40) / 20f;
    }

    /** Client: seconds since it was last hit. */
    public float hurtSeconds(float partialTick) {
        return (age - hurtSeen + partialTick) / 20f;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (worn > 0) tag.putFloat("worn", worn);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        worn = tag.getFloat("worn");
    }
}
