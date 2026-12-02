package io.github.pirut.axismundi.dragon;

import com.google.common.collect.ImmutableList;
import io.github.pirut.axismundi.AxisBands;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.end.DragonRespawnAnimation;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;
import net.minecraft.world.level.levelgen.feature.configurations.SpikeConfiguration;

/**
 * Axis Mundi End-band implementation of {@link DragonRespawnAnimation} (S12).
 *
 * <p>Mirrors vanilla 1.21.1 tick-for-tick while shifting all Y coordinates by {@link AxisBands#END_OFFSET}
 * ({@code +640}): beam targets ({@code (0, 768, 0)} and per-spike tops), level event 3001 positions,
 * the 21x21x21 pillar-top clearing box, pillar explosions, and running {@link Feature#END_SPIKE} through
 * {@link EndLocalLevelAccessor}.
 */
public final class AxisDragonRespawn {
    private AxisDragonRespawn() {}

    public static void tick(
            DragonRespawnAnimation stage,
            ServerLevel level,
            EndDragonFight fight,
            Consumer<DragonRespawnAnimation> setRespawnStage,
            List<EndCrystal> crystals,
            int ticks,
            BlockPos portalLocation) {
        BlockPos beamCenter = AxisDragon.DRAGON_BEAM_TARGET;
        switch (stage) {
            case START -> {
                for (EndCrystal crystal : crystals) {
                    crystal.setBeamTarget(beamCenter);
                }
                setRespawnStage.accept(DragonRespawnAnimation.PREPARING_TO_SUMMON_PILLARS);
            }
            case PREPARING_TO_SUMMON_PILLARS -> {
                if (ticks < 100) {
                    if (ticks == 0 || ticks == 50 || ticks == 51 || ticks == 52 || ticks >= 95) {
                        level.levelEvent(3001, beamCenter, 0);
                    }
                } else {
                    setRespawnStage.accept(DragonRespawnAnimation.SUMMONING_PILLARS);
                }
            }
            case SUMMONING_PILLARS -> {
                boolean startSpike = ticks % 40 == 0;
                boolean rebuildSpike = ticks % 40 == 39;
                if (startSpike || rebuildSpike) {
                    List<SpikeFeature.EndSpike> spikes = SpikeFeature.getSpikesForLevel(level);
                    int spikeIndex = ticks / 40;
                    if (spikeIndex < spikes.size()) {
                        SpikeFeature.EndSpike spike = spikes.get(spikeIndex);
                        int shiftedHeight = spike.getHeight() + AxisBands.END_OFFSET;
                        if (startSpike) {
                            BlockPos spikeBeam = new BlockPos(spike.getCenterX(), shiftedHeight + 1, spike.getCenterZ());
                            for (EndCrystal crystal : crystals) {
                                crystal.setBeamTarget(spikeBeam);
                            }
                        } else {
                            BlockPos clearMin = new BlockPos(
                                    spike.getCenterX() - 10,
                                    Math.max(AxisBands.END_MIN_Y, shiftedHeight - 10),
                                    spike.getCenterZ() - 10);
                            BlockPos clearMax = new BlockPos(
                                    spike.getCenterX() + 10,
                                    Math.min(AxisBands.END_MAX_Y, shiftedHeight + 10),
                                    spike.getCenterZ() + 10);
                            for (BlockPos pos : BlockPos.betweenClosed(clearMin, clearMax)) {
                                level.removeBlock(pos, false);
                            }

                            level.explode(
                                    null,
                                    (double) ((float) spike.getCenterX() + 0.5F),
                                    (double) shiftedHeight,
                                    (double) ((float) spike.getCenterZ() + 0.5F),
                                    5.0F,
                                    Level.ExplosionInteraction.BLOCK);

                            SpikeConfiguration config =
                                    new SpikeConfiguration(true, ImmutableList.of(spike), beamCenter);
                            Feature.END_SPIKE.place(
                                    config,
                                    new EndLocalLevelAccessor(level),
                                    level.getChunkSource().getGenerator(),
                                    RandomSource.create(),
                                    new BlockPos(spike.getCenterX(), 45, spike.getCenterZ()));
                        }
                    } else if (startSpike) {
                        setRespawnStage.accept(DragonRespawnAnimation.SUMMONING_DRAGON);
                    }
                }
            }
            case SUMMONING_DRAGON -> {
                if (ticks >= 100) {
                    setRespawnStage.accept(DragonRespawnAnimation.END);
                    fight.resetSpikeCrystals();
                    for (EndCrystal crystal : crystals) {
                        crystal.setBeamTarget(null);
                        level.explode(
                                crystal,
                                crystal.getX(),
                                crystal.getY(),
                                crystal.getZ(),
                                6.0F,
                                Level.ExplosionInteraction.NONE);
                        crystal.discard();
                    }
                } else if (ticks >= 80) {
                    level.levelEvent(3001, beamCenter, 0);
                } else if (ticks == 0) {
                    for (EndCrystal crystal : crystals) {
                        crystal.setBeamTarget(beamCenter);
                    }
                } else if (ticks < 5) {
                    level.levelEvent(3001, beamCenter, 0);
                }
            }
            case END -> {
                // Terminal stage; no action.
            }
        }
    }
}
