package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
import io.github.pirut.clamorworks.world.Sounds;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** The Mother Seam: says what hits it to {@link SeamWorld}, and shows how that goes. */
public final class MotherSeamBlockEntity extends GeodeBlockEntity {
    /** Ticks from his fall until it breaks: as long as he takes to lie still. */
    private static final int BREAKS = 120;

    private int age, breaking = -1;

    // Client
    private int changed = -1000;
    private boolean wasShut;

    public MotherSeamBlockEntity(BlockPos pos, BlockState state) {
        super(ChoirContent.MOTHER_SEAM_ENTITY.get(), pos, state);
        wasShut = state.getValue(MotherSeamBlock.SHUT);
    }

    /** Where to aim at it. */
    @Override
    public Vec3 heart() {
        return new Vec3(worldPosition.getX() + 0.5, worldPosition.getY() + 2.2, worldPosition.getZ() + 0.5);
    }

    @Override
    public void hurt(ServerLevel level, float damage, @Nullable LivingEntity by) {
        if (damage <= 0 || isRemoved() || breaking >= 0) return;
        level.blockEvent(worldPosition, getBlockState().getBlock(), 1, 0);
        Vec3 heart = heart();
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BLACKSTONE.defaultBlockState()), heart.x, heart.y, heart.z, 12, 1.6, 1, 1.6, 0.05);
        Sounds.SEAM_HIT.at(level, heart.x, heart.y, heart.z);
        if (getBlockState().getValue(MotherSeamBlock.SHUT)) {
            if (by instanceof ServerPlayer p) p.displayClientMessage(Txt.of("seam.shut", "It is shut. The Colossus has to fall first"), true);
            return;
        }
        SeamWorld.of(level).struck(level, worldPosition, by);
        shut(level, SeamWorld.of(level).stage(worldPosition) == SeamWorld.Stage.AWAKE);
    }

    private void shut(ServerLevel level, boolean shut) {
        BlockState s = getBlockState();
        if (s.getValue(MotherSeamBlock.SHUT) != shut) level.setBlock(worldPosition, s.setValue(MotherSeamBlock.SHUT, shut), Block.UPDATE_ALL);
    }

    void tick(Level level) {
        age++;
        if (!(level instanceof ServerLevel server)) {
            clientTick(level, worldPosition, getBlockState(), this);
            boolean shut = getBlockState().getValue(MotherSeamBlock.SHUT);
            if (shut != wasShut) changed = age;
            wasShut = shut;
            return;
        }
        // It is known as a nest like any other
        serverTick(level, worldPosition, getBlockState(), this);
        if (breaking >= 0) {
            breaking(server);
            return;
        }
        if (age % 10 != 0) return;
        // An explosion, or whatever it was: it closes again, and that was a blow like any other
        if (BigBlock.mend(server, worldPosition, MotherSeamBlock.RADIUS, MotherSeamBlock.HIGH) > 0) hurt(server, 20, null);
        SeamWorld.Stage stage = SeamWorld.of(server).stage(worldPosition);
        if (stage == SeamWorld.Stage.BROKEN) burst(server);
        else shut(server, stage == SeamWorld.Stage.AWAKE);
    }

    /** Its Colossus has fallen. */
    void burst(ServerLevel level) {
        if (breaking < 0) breaking = BREAKS;
    }

    private void breaking(ServerLevel level) {
        Vec3 heart = heart();
        if (breaking % 6 == 0) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BLACKSTONE.defaultBlockState()), heart.x, heart.y, heart.z, 10 + (BREAKS - breaking) / 4, 2, 1.4, 2, 0.1);
        }
        if (breaking-- > 0) return;
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, heart.x, heart.y, heart.z, 2, 1, 0.5, 1, 0);
        level.sendParticles(ParticleTypes.END_ROD, heart.x, heart.y, heart.z, 120, 1, 1, 1, 0.25);
        Sounds.SEAM_BREAK.at(level, heart.x, heart.y, heart.z);
        level.removeBlock(worldPosition, false);
    }

    /** Client: seconds since it shut or opened. */
    public float changedSeconds(float partial) {
        return (age - changed + partial) / 20;
    }
}
