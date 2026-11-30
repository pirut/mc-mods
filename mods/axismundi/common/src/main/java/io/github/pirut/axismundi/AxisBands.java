package io.github.pirut.axismundi;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Shared vertical layout and band contract for Axis Mundi (consumed across PRs 1-5).
 *
 * <pre>
 *   Nether (vanilla 0..127):     Y -400 .. -273  (cubes -25 .. -18, offset -400)
 *   Lower transition:            Y -272 ..  -65  (cubes -17 ..  -5)
 *   Overworld (vanilla -64..319):Y  -64 ..  319  (cubes  -4 ..  19, offset    0)
 *   Upper transition:            Y  320 ..  639  (cubes  20 ..  39)
 *   End (vanilla 0..255):        Y  640 ..  895  (cubes  40 ..  55, offset +640)
 * </pre>
 */
public final class AxisBands {
    public static final int NETHER_MIN_Y = -400;
    public static final int NETHER_MAX_Y = -273;
    public static final int NETHER_OFFSET = -400;
    public static final int NETHER_MIN_CUBE_Y = NETHER_MIN_Y >> 4; // -25
    public static final int NETHER_MAX_CUBE_Y = NETHER_MAX_Y >> 4; // -18

    public static final int LOWER_TRANSITION_MIN_Y = -272;
    public static final int LOWER_TRANSITION_MAX_Y = -65;
    public static final int LOWER_TRANSITION_MIN_CUBE_Y = LOWER_TRANSITION_MIN_Y >> 4; // -17
    public static final int LOWER_TRANSITION_MAX_CUBE_Y = LOWER_TRANSITION_MAX_Y >> 4; // -5

    public static final int OVERWORLD_MIN_Y = -64;
    public static final int OVERWORLD_MAX_Y = 319;
    public static final int OVERWORLD_OFFSET = 0;
    public static final int OVERWORLD_MIN_CUBE_Y = OVERWORLD_MIN_Y >> 4; // -4
    public static final int OVERWORLD_MAX_CUBE_Y = OVERWORLD_MAX_Y >> 4; // 19

    public static final int UPPER_TRANSITION_MIN_Y = 320;
    public static final int UPPER_TRANSITION_MAX_Y = 639;
    public static final int UPPER_TRANSITION_MIN_CUBE_Y = UPPER_TRANSITION_MIN_Y >> 4; // 20
    public static final int UPPER_TRANSITION_MAX_CUBE_Y = UPPER_TRANSITION_MAX_Y >> 4; // 39

    public static final int END_MIN_Y = 640;
    public static final int END_MAX_Y = 895;
    public static final int END_OFFSET = 640;
    public static final int END_MIN_CUBE_Y = END_MIN_Y >> 4; // 40
    public static final int END_MAX_CUBE_Y = END_MAX_Y >> 4; // 55

    /** World bounds of generated Axis Mundi terrain. */
    public static final int WORLD_MIN_Y = NETHER_MIN_Y;
    public static final int WORLD_MAX_Y = END_MAX_Y;
    /** Void damage threshold: only below the Nether floor, never between bands. */
    public static final int VOID_DAMAGE_Y = -464;

    /** Skylight policy boundaries (Nether <= -273 and End >= 640 have sky = 0). */
    public static final int SKY_MIN_Y = LOWER_TRANSITION_MIN_Y; // -272
    public static final int SKY_MAX_Y = UPPER_TRANSITION_MAX_Y; // 639
    public static final int SKY_TOP_MAX_Y = UPPER_TRANSITION_MAX_Y; // 639

    /** Approved bedrock-substitution seam windows (excluded from raw vanilla block-match fixtures). */
    public static final int NETHER_ROOF_SEAM_MIN_Y = -277; // vanilla Nether 123
    public static final int NETHER_ROOF_SEAM_MAX_Y = -273; // vanilla Nether 127
    public static final int OVERWORLD_FLOOR_SEAM_MIN_Y = -64;
    public static final int OVERWORLD_FLOOR_SEAM_MAX_Y = -60;

    /** End layer anchors (vanilla End Y + 640). */
    public static final BlockPos END_ORIGIN = new BlockPos(0, END_OFFSET, 0);
    public static final int END_ENTRY_FLOOR_Y = END_OFFSET + 48; // 688
    public static final int END_ENTRY_FEET_Y = END_OFFSET + 49;  // 689
    public static final int END_RETURN_GATEWAY_Y = END_OFFSET + 50; // 690
    public static final BlockPos END_SPAWN_POINT = new BlockPos(100, END_ENTRY_FEET_Y, 0);

    /** Sorted Y boundaries passed to Chunks3 band-aware spawn sampling. */
    public static final int[] SPAWN_BAND_BOUNDARIES = new int[]{
            NETHER_MIN_Y, LOWER_TRANSITION_MIN_Y, OVERWORLD_MIN_Y,
            UPPER_TRANSITION_MIN_Y, END_MIN_Y, END_MAX_Y + 1
    };

    private AxisBands() {}

    public enum Band {
        BELOW_WORLD(Integer.MIN_VALUE, NETHER_MIN_Y - 1, 0, null),
        NETHER(NETHER_MIN_Y, NETHER_MAX_Y, NETHER_OFFSET, Level.NETHER),
        LOWER_TRANSITION(LOWER_TRANSITION_MIN_Y, LOWER_TRANSITION_MAX_Y, 0, null),
        OVERWORLD(OVERWORLD_MIN_Y, OVERWORLD_MAX_Y, OVERWORLD_OFFSET, Level.OVERWORLD),
        UPPER_TRANSITION(UPPER_TRANSITION_MIN_Y, UPPER_TRANSITION_MAX_Y, 0, null),
        END(END_MIN_Y, END_MAX_Y, END_OFFSET, Level.END),
        ABOVE_WORLD(END_MAX_Y + 1, Integer.MAX_VALUE, 0, null);

        private final int minY;
        private final int maxY;
        private final int offsetY;
        @Nullable private final ResourceKey<Level> sourceDimension;

        Band(int minY, int maxY, int offsetY, @Nullable ResourceKey<Level> sourceDimension) {
            this.minY = minY;
            this.maxY = maxY;
            this.offsetY = offsetY;
            this.sourceDimension = sourceDimension;
        }

        public int minY() { return minY; }
        public int maxY() { return maxY; }
        public int minCubeY() { return minY >> 4; }
        public int maxCubeY() { return maxY >> 4; }
        public int offsetY() { return offsetY; }
        @Nullable public ResourceKey<Level> sourceDimension() { return sourceDimension; }
        public boolean isSourceLayer() { return sourceDimension != null; }

        /** Converts a world Y inside this band to the source level's native Y. */
        public int toNativeY(int worldY) { return worldY - offsetY; }

        /** Converts a source-level native Y to this band's world Y. */
        public int toWorldY(int nativeY) { return nativeY + offsetY; }

        /** Converts a world cube Y inside this band to the source level's native section Y. */
        public int toNativeSectionY(int cubeY) { return cubeY - (offsetY >> 4); }
    }

    public static Band ofY(int y) {
        if (y < NETHER_MIN_Y) return Band.BELOW_WORLD;
        if (y <= NETHER_MAX_Y) return Band.NETHER;
        if (y <= LOWER_TRANSITION_MAX_Y) return Band.LOWER_TRANSITION;
        if (y <= OVERWORLD_MAX_Y) return Band.OVERWORLD;
        if (y <= UPPER_TRANSITION_MAX_Y) return Band.UPPER_TRANSITION;
        if (y <= END_MAX_Y) return Band.END;
        return Band.ABOVE_WORLD;
    }

    public static Band ofCubeY(int cubeY) {
        return ofY(cubeY << 4);
    }

    public static boolean bedsWork(int y) {
        return y >= LOWER_TRANSITION_MIN_Y && y <= UPPER_TRANSITION_MAX_Y;
    }

    public static boolean respawnAnchorsWork(int y) {
        return y <= NETHER_MAX_Y;
    }

    public static boolean isUltrawarm(int y) {
        return y <= NETHER_MAX_Y;
    }

    public static boolean hasWeather(int y) {
        return y >= OVERWORLD_MIN_Y && y <= OVERWORLD_MAX_Y;
    }

    public static boolean hasSkylight(int y) {
        return y >= SKY_MIN_Y && y <= SKY_MAX_Y;
    }

    public static boolean isNetherRoofSeamY(int y) {
        return y >= NETHER_ROOF_SEAM_MIN_Y && y <= NETHER_ROOF_SEAM_MAX_Y;
    }

    public static boolean isOverworldFloorSeamY(int y) {
        return y >= OVERWORLD_FLOOR_SEAM_MIN_Y && y <= OVERWORLD_FLOOR_SEAM_MAX_Y;
    }

    public static boolean isApprovedSeamY(int y) {
        return isNetherRoofSeamY(y)
                || (y >= LOWER_TRANSITION_MIN_Y && y <= LOWER_TRANSITION_MAX_Y)
                || isOverworldFloorSeamY(y)
                || (y >= UPPER_TRANSITION_MIN_Y && y <= UPPER_TRANSITION_MAX_Y);
    }
}
