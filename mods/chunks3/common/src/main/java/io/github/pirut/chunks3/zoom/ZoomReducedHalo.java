package io.github.pirut.chunks3.zoom;

import io.github.pirut.chunks3.CubeLight;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import javax.annotation.Nullable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;

/**
 * Reduced wire encoding for halo sections outside a zoom tile's served {@code [minY, maxY]} range: carries ONLY
 * per-block light opacity (4 bits, 0..15) and block light emission (4 bits, 0..15), never real block IDs.
 *
 * <p>Wire format:
 * <ul>
 *   <li>0 bytes: uniform air (opacity 0, block light 0).</li>
 *   <li>1 byte: uniform packed byte {@code (opacity << 4) | emission} across all 4,096 blocks.</li>
 *   <li>2N bytes: RLE pairs of {@code (runLength - 1)} (unsigned 0..255 => 1..256) and packed byte, summing to 4,096.</li>
 * </ul>
 */
public final class ZoomReducedHalo {
    public static final int VOLUME = 4096;
    public static final int MAX_BYTES = VOLUME * 2;
    public static final byte[] EMPTY = new byte[0];

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState ICE = Blocks.ICE.defaultBlockState();
    private static final BlockState GLOWSTONE = Blocks.GLOWSTONE.defaultBlockState();

    private ZoomReducedHalo() {}

    /** Packs opacity (0..15) and block light emission (0..15) into one byte. */
    public static byte pack(int opacity, int emission) {
        return (byte) ((Math.clamp(opacity, 0, 15) << 4) | Math.clamp(emission, 0, 15));
    }

    public static int opacity(byte packed) { return (packed >>> 4) & 0xF; }

    public static int emission(byte packed) { return packed & 0xF; }

    /** Reduces a block section to opacity and block light only; real block identities are discarded. */
    public static byte[] encode(@Nullable PalettedContainer<BlockState> section) {
        if (section == null) return EMPTY;
        byte[] raw = new byte[VOLUME];
        byte first = 0;
        boolean uniform = true;
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            BlockState state = section.get(x, y, z);
            byte packed = pack(CubeLight.opacity(state), state.getLightEmission());
            int idx = (y << 8) | (z << 4) | x;
            raw[idx] = packed;
            if (idx == 0) first = packed;
            else if (packed != first) uniform = false;
        }
        if (uniform) return first == 0 ? EMPTY : new byte[] {first};
        return encodeRle(raw);
    }

    /** Encodes a 4,096-byte array of packed {@code (opacity << 4 | emission)} values. */
    public static byte[] encodeRaw(byte[] raw) {
        if (raw.length != VOLUME) throw new IllegalArgumentException("Expected 4096 bytes, got " + raw.length);
        byte first = raw[0];
        boolean uniform = true;
        for (int i = 1; i < VOLUME; i++) {
            if (raw[i] != first) { uniform = false; break; }
        }
        if (uniform) return first == 0 ? EMPTY : new byte[] {first};
        return encodeRle(raw);
    }

    private static byte[] encodeRle(byte[] raw) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(256);
        int i = 0;
        while (i < VOLUME) {
            byte v = raw[i];
            int run = 1;
            while (i + run < VOLUME && run < 256 && raw[i + run] == v) run++;
            out.write((run - 1) & 0xFF);
            out.write(v & 0xFF);
            i += run;
        }
        return out.toByteArray();
    }

    /** Decodes reduced halo bytes into a 4,096-byte array of packed {@code (opacity << 4 | emission)} values. */
    public static byte[] decode(@Nullable byte[] encoded) {
        byte[] out = new byte[VOLUME];
        if (encoded == null || encoded.length == 0) return out;
        if (encoded.length == 1) {
            Arrays.fill(out, encoded[0]);
            return out;
        }
        int pos = 0;
        for (int i = 0; i + 1 < encoded.length && pos < VOLUME; i += 2) {
            int run = (encoded[i] & 0xFF) + 1;
            byte val = encoded[i + 1];
            int end = Math.min(VOLUME, pos + run);
            Arrays.fill(out, pos, end, val);
            pos = end;
        }
        return out;
    }

    /**
     * Reconstructs a synthetic {@link PalettedContainer} for {@code CubeMesher}/{@code CubeLight} containing ONLY
     * neutral states matching each voxel's reduced opacity and block light (never real world blocks).
     * Returns null for an all-air halo so the mesher can treat the slot as empty air directly.
     */
    @Nullable
    public static PalettedContainer<BlockState> toSection(@Nullable byte[] encoded) {
        if (encoded == null || encoded.length == 0) return null;
        if (encoded.length == 1) {
            BlockState uniform = syntheticState(encoded[0]);
            if (uniform == AIR) return null;
            return new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, uniform, PalettedContainer.Strategy.SECTION_STATES);
        }
        byte[] raw = decode(encoded);
        PalettedContainer<BlockState> container = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, AIR, PalettedContainer.Strategy.SECTION_STATES);
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            byte packed = raw[(y << 8) | (z << 4) | x];
            if (packed != 0) container.getAndSetUnchecked(x, y, z, syntheticState(packed));
        }
        return container;
    }

    /** Neutral synthetic block state carrying the reduced opacity and block-light emission. */
    static BlockState syntheticState(byte packed) {
        int op = opacity(packed), em = emission(packed);
        if (em == 0) {
            if (op == 0) return AIR;
            if (op >= 15) return STONE;
            return ICE;
        }
        if (op >= 15 && em >= 15) return GLOWSTONE;
        return Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, em);
    }
}
