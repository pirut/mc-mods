package io.github.pirut.chunks3;

import io.github.pirut.chunks3.gen.CubeGenerator;
import java.nio.file.Path;
import java.util.function.IntSupplier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * A dimension registered with {@link Cubic#register}, or adopted because its dimension type is the Cubic
 * world type's ({@link Cubic#CUBIC_TYPE}): where its cubes come from, and its options.
 */
public final class CubicDimension {
    /** Opens a level's generator. {@code folder} is the dimension's own save folder, for the generator to pin its settings in. */
    @FunctionalInterface
    public interface Generators {
        CubeGenerator open(ServerLevel level, Path folder);
    }

    /** Owner of generation-captured block and fluid ticks. Configure when registering the dimension. */
    public enum TickOwnership {
        CARRIER("carrier"), CUBE("cube");

        static final String FIELD = "tick_owner";
        final String id;

        TickOwnership(String id) { this.id = id; }

        TickOwnership resolve(net.minecraft.nbt.CompoundTag cube) {
            if (!cube.contains(FIELD)) return this;
            String saved = cube.getString(FIELD);
            for (TickOwnership policy : values()) if (policy.id.equals(saved)) return policy;
            throw new IllegalArgumentException("Unknown saved tick owner: " + cube.get(FIELD));
        }

        void write(net.minecraft.nbt.CompoundTag cube) { cube.putString(FIELD, id); }
    }

    private volatile TickOwnership tickOwnership = TickOwnership.CARRIER;

    private boolean retainIncompleteSaves;

    /** Preserve raw cubes if required mod content is unavailable when this dimension loads. */
    public CubicDimension retainIncompleteSaves(boolean enabled) {
        retainIncompleteSaves = enabled;
        return this;
    }

    public boolean retainIncompleteSaves() { return retainIncompleteSaves; }

    public CubicDimension tickOwnership(TickOwnership policy) {
        this.tickOwnership = java.util.Objects.requireNonNull(policy);
        return this;
    }

    public TickOwnership tickOwnership() { return tickOwnership; }

    private final ResourceKey<Level> key;
    private final Generators generators;
    private final boolean adopted;
    private volatile boolean realZoom = true;
    private volatile IntSupplier cloudHeight = () -> 0;
    private volatile SkylightPolicy skylight = SkylightPolicy.DEFAULT;
    @javax.annotation.Nullable private volatile int[] spawnBands;
    @javax.annotation.Nullable private volatile VerticalView.Policy verticalView;

    CubicDimension(ResourceKey<Level> key, Generators generators, boolean adopted) {
        this.key = key;
        this.generators = generators;
        this.adopted = adopted;
    }

    /** Allow real zoom snapshots and block-sized far columns. Set at registration, before world creation. */
    public CubicDimension realZoom(boolean allowed) { realZoom = allowed; return this; }
    public boolean realZoom() { return realZoom; }

    public ResourceKey<Level> key() { return key; }
    public Generators generators() { return generators; }
    /** Whether the dimension is cubic for its dimension type alone, for the world being played, rather than registered by a mod. */
    public boolean adopted() { return adopted; }

    /**
     * Where shader packs' clouds float, as a Y read each frame: 0 (the default) leaves the pack's
     * own height. Client side only.
     */
    public CubicDimension cloudHeight(IntSupplier height) { this.cloudHeight = height; return this; }
    public int cloudHeight() { return cloudHeight.getAsInt(); }

    /**
     * Where the dimension has skylight (see {@link SkylightPolicy}); {@link SkylightPolicy#DEFAULT}, everywhere, unless
     * set. Set it when registering, on both client and server, before any level of the dimension loads: the server's
     * gameplay light and the client's meshes both read it.
     */
    public CubicDimension skylight(SkylightPolicy policy) { this.skylight = java.util.Objects.requireNonNull(policy); return this; }
    public SkylightPolicy skylight() { return skylight; }

    /**
     * Splits the dimension into vertical bands for natural spawning, as sorted block Y boundaries: band {@code i} runs
     * from {@code boundaries[i]} to {@code boundaries[i + 1] - 1}, and heights outside them form one band below and one
     * above. With bands, each spawn attempt picks one band that a player near the chunk stands in, then the player in it
     * nearest (in 3D) a point of the band, and samples heights round that player inside its band only; in a band
     * without {@linkplain SkylightPolicy#hasSkylight skylight} the sky top doesn't cap the sample. Without bands (the
     * default) the nearest player by X and Z alone is used, as before. Set it when registering.
     */
    public CubicDimension spawnBands(int... boundaries) {
        int[] copy = boundaries.clone();
        for (int i = 1; i < copy.length; i++) {
            if (copy[i] <= copy[i - 1]) throw new IllegalArgumentException("Spawn band boundaries must be strictly increasing");
        }
        this.spawnBands = copy.length == 0 ? null : copy;
        return this;
    }

    /** The spawn band boundaries, or null when none were set. */
    @javax.annotation.Nullable public int[] spawnBands() { int[] bands = spawnBands; return bands == null ? null : bands.clone(); }

    /**
     * Which heights of terrain the camera sees, by its own height (see {@link VerticalView}), so each layer of a world
     * stacked from layers can look like a world of its own from inside: terrain of other layers fades into the fog and
     * drops out. Without it (the default) every height shows. Client side only; read every frame.
     *
     * <p>Without a shader pack the cubes and far terrain fade per pixel. Under an Iris shader pack the far terrain is
     * still cut per pixel at the hidden heights, and the near cubes are left out a whole 16-block cube at a time,
     * once no part of the cube shows, with no fade.
     */
    public CubicDimension verticalView(@javax.annotation.Nullable VerticalView.Policy policy) {
        this.verticalView = policy;
        Cubic.refreshVerticalViewFlag();
        return this;
    }
    @javax.annotation.Nullable public VerticalView.Policy verticalView() { return verticalView; }
}
