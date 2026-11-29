package io.github.pirut.chunks3.zoom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.far.FarCurve;
import io.github.pirut.chunks3.net.CubePayloads;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link ZoomAimValidator}, {@link ZoomRay}, {@link FarCurve#clamp}, and {@link ZoomReducedHalo}. */
class ZoomAimAndRayTest {
    @BeforeAll static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ZoomAimValidator.ServerPose pose(double speed, double height, double bpm) {
        return new ZoomAimValidator.ServerPose(true, true, 0, 100, 0, 0, -0.1, 1.0, speed, height, bpm);
    }

    @Test void validatorRejectsInvalidSpoofedAndDivergentAims() {
        var validAim = new CubePayloads.ZoomAim(true, 1, 100, 1, 0, -0.1, 1.0, 10.0F, 48, 0.0F, 64.0, 1);
        assertTrue(ZoomAimValidator.validate(validAim, pose(0, 50, 0), 48).ok());

        // Dead / wrong dimension
        assertEquals(ZoomAimValidator.RejectReason.NOT_ALIVE,
                ZoomAimValidator.validate(validAim, new ZoomAimValidator.ServerPose(false, true, 0, 100, 0, 0, 0, 1, 0, 50, 0), 48).rejected());
        assertEquals(ZoomAimValidator.RejectReason.DIMENSION_MISMATCH,
                ZoomAimValidator.validate(validAim, new ZoomAimValidator.ServerPose(true, false, 0, 100, 0, 0, 0, 1, 0, 50, 0), 48).rejected());

        // NaN / Infinity
        var nanEye = new CubePayloads.ZoomAim(true, Double.NaN, 100, 0, 0, 0, 1, 10.0F, 48, 0.0F, 64.0, 2);
        assertEquals(ZoomAimValidator.RejectReason.NON_FINITE, ZoomAimValidator.validate(nanEye, pose(0, 50, 0), 48).rejected());
        var infCurve = new CubePayloads.ZoomAim(true, 0, 100, 0, 0, 0, 1, 10.0F, 48, Float.POSITIVE_INFINITY, 64.0, 3);
        assertEquals(ZoomAimValidator.RejectReason.NON_FINITE, ZoomAimValidator.validate(infCurve, pose(0, 50, 0), 48).rejected());

        // Bad look vector length
        var zeroLook = new CubePayloads.ZoomAim(true, 0, 100, 0, 0, 0, 0, 10.0F, 48, 0.0F, 64.0, 4);
        assertEquals(ZoomAimValidator.RejectReason.BAD_LOOK_LENGTH, ZoomAimValidator.validate(zeroLook, pose(0, 50, 0), 48).rejected());

        // Spoofed eye position far from player (stationary tolerance is 12 blocks)
        var spoofedEye = new CubePayloads.ZoomAim(true, 500, 100, 0, 0, -0.1, 1.0, 10.0F, 48, 0.0F, 64.0, 5);
        assertEquals(ZoomAimValidator.RejectReason.SPOOFED_EYE, ZoomAimValidator.validate(spoofedEye, pose(0, 50, 0), 48).rejected());

        // Moving fast scales latency tolerance up to 36 blocks
        var fastEye = new CubePayloads.ZoomAim(true, 20, 100, 0, 0, -0.1, 1.0, 10.0F, 48, 0.0F, 64.0, 6);
        assertEquals(ZoomAimValidator.RejectReason.SPOOFED_EYE, ZoomAimValidator.validate(fastEye, pose(0, 50, 0), 48).rejected());
        assertTrue(ZoomAimValidator.validate(fastEye, pose(2.5, 50, 0), 48).ok());

        // Wild look divergence (looking backwards)
        var backLook = new CubePayloads.ZoomAim(true, 0, 100, 0, 0, 0, -1, 10.0F, 48, 0.0F, 64.0, 7);
        assertEquals(ZoomAimValidator.RejectReason.LOOK_DIVERGENCE, ZoomAimValidator.validate(backLook, pose(0, 50, 0), 48).rejected());
    }

    @Test void validatorClampsRadiusCurvatureAndNearReach() {
        var extreme = new CubePayloads.ZoomAim(true, 0, 100, 0, 0, -0.1, 1.0, 20.0F, 999, 1.0F, 99999.0, 1);

        // Flat world (blocksPerMetre == 0): curvature always clamped to 0.
        var flat = ZoomAimValidator.validate(extreme, pose(0, 1000, 0), 32);
        assertTrue(flat.ok());
        assertEquals(32, flat.aim().radius());
        assertEquals(0.0F, flat.aim().curvature());
        assertEquals(ZoomAimValidator.MAX_NEAR_REACH, flat.aim().nearReach());

        // Earth world high altitude: curvature clamped to legitimate FarCurve ceiling.
        double bpm = FarCurve.blocksPerMetre(1.0, 0.0);
        var high = ZoomAimValidator.validate(extreme, pose(0, 2000, bpm), 64);
        assertTrue(high.ok());
        assertTrue(high.aim().curvature() > 0 && high.aim().curvature() < 1.0F);
        assertEquals(FarCurve.clamp(1.0F, 2016.0, bpm), high.aim().curvature());

        // Below MIN_FOV_FACTOR turns into inactive clear
        var unzoomed = new CubePayloads.ZoomAim(true, 0, 100, 0, 0, -0.1, 1.0, 1.01F, 48, 0.0F, 64.0, 2);
        var res = ZoomAimValidator.validate(unzoomed, pose(0, 50, 0), 48);
        assertTrue(res.ok());
        assertFalse(res.aim().active());
    }

    @Test void zoomRayHitsFlatAndCurvedTerrainAndExitsEarlyOnSky() {
        ZoomRay.SurfaceLookup flat64 = (x, z) -> 64;

        // Looking down at ~5.7 degrees from y=164 -> hits y=64 around distance 1000.
        double len = Math.hypot(1.0, -0.1);
        ZoomRay.Hit flatHit = ZoomRay.march(flat64, 0, 164, 0, 1.0 / len, -0.1 / len, 0, 0.0F, 4000, 320);
        assertNotNull(flatHit);
        assertEquals(1000.0, flatHit.x(), 12.0);
        assertEquals(64.0, flatHit.y(), 2.0);

        // Looking horizontally with Earth curvature drop still intersects ground at the horizon.
        float curve = FarCurve.full(1.0);
        // Wait: curvature drops terrain down, so looking slightly downward hits farther with curvature > 0!
        ZoomRay.Hit curvedHit = ZoomRay.march(flat64, 0, 164, 0, 1.0 / len, -0.1 / len, 0, curve, 4000, 320);
        assertNotNull(curvedHit);
        assertTrue(curvedHit.x() >= flatHit.x(), "Earth curve drop pushes ray-terrain intersection farther out");

        // Looking up at sky exits early with null.
        assertNull(ZoomRay.march(flat64, 0, 400, 0, 0, 0.5, 0.866, 0.0F, 4000, 320));
    }

    @Test void reducedHaloPreservesOpacityAndEmissionOnly() {
        PalettedContainer<BlockState> empty = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        assertEquals(0, ZoomReducedHalo.encode(empty).length, "all-air encodes to 0 bytes");
        assertNull(ZoomReducedHalo.toSection(ZoomReducedHalo.encode(empty)));

        PalettedContainer<BlockState> uniformOre = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.DIAMOND_ORE.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        byte[] encUniform = ZoomReducedHalo.encode(uniformOre);
        assertEquals(1, encUniform.length, "uniform opaque encodes to 1 byte");
        PalettedContainer<BlockState> decUniform = ZoomReducedHalo.toSection(encUniform);
        assertNotNull(decUniform);
        assertNotEquals(Blocks.DIAMOND_ORE.defaultBlockState(), decUniform.get(0, 0, 0));

        PalettedContainer<BlockState> mixed = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        mixed.set(1, 2, 3, Blocks.ANCIENT_DEBRIS.defaultBlockState());
        mixed.set(4, 5, 6, Blocks.TORCH.defaultBlockState());
        mixed.set(7, 8, 9, Blocks.GLOWSTONE.defaultBlockState());
        PalettedContainer<BlockState> decMixed = ZoomReducedHalo.toSection(ZoomReducedHalo.encode(mixed));
        assertNotNull(decMixed);
        assertNotEquals(Blocks.ANCIENT_DEBRIS.defaultBlockState(), decMixed.get(1, 2, 3));
        assertEquals(14, decMixed.get(4, 5, 6).getLightEmission(), "torch emission preserved");
        assertEquals(15, decMixed.get(7, 8, 9).getLightEmission(), "glowstone emission preserved");
    }
}
