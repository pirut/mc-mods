package io.github.pirut.chunks3.compat;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.portal.ReturnOrigin;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.platform.Platform;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Round trips through other mods' dimension portals that start in the Earth world. Those mods send
 * players home to the Overworld and search for or build a return portal, which can't work in the cubic
 * world (its carrier is only 16 blocks tall). Instead the Earth portal a player used is remembered on
 * the way in, and the way out lands beside it.
 */
public final class PortalReturn {
    public static final String AETHER_RETURN = "earthplatform:aether_return";
    private static final ResourceLocation AETHER = ResourceLocation.fromNamespaceAndPath("aether", "the_aether");

    private PortalReturn() {}

    /**
     * Falling out of the bottom of the Aether drops you into the Overworld. Someone who came from the
     * Earth world lands back beside their Earth portal instead, rather than in another dimension.
     * Called as an entity is about to change dimension; true cancels that trip.
     */
    public static boolean fallFromAether(Entity entity, ResourceKey<Level> dimension) {
        if (!(entity.level() instanceof ServerLevel level) || dimension != Level.OVERWORLD
                || !level.dimension().location().equals(AETHER) || !Platform.INSTANCE.persistentData(entity).contains(AETHER_RETURN)) return false;
        level.getServer().execute(() -> {
            if (entity.isRemoved() || entity.level() != level) return;
            DimensionTransition back = back(AETHER_RETURN, level, entity);
            if (back != null) entity.changeDimension(back);
        });
        return true;
    }

    /** Call when an entity uses a portal in {@code level}; remembers it if that is the Earth world. */
    public static boolean rememberIfEarth(String key, ServerLevel level, Entity entity, BlockPos portal) {
        if (!Cubic.isCubic(level.dimension())) return false;
        CompoundTag record = new CompoundTag();
        record.put("pos", NbtUtils.writeBlockPos(portal));
        record.putString("chunks3:origin", level.dimension().location().toString());
        record.putUUID("chunks3:trip", java.util.UUID.randomUUID());
        Platform.INSTANCE.persistentData(entity).put(key, record);
        return true;
    }

    /** The trip back to the remembered Earth portal, or null when the entity didn't come from Earth. */
    @Nullable
    public static DimensionTransition back(String key, ServerLevel level, Entity entity) {
        CompoundTag data = Platform.INSTANCE.persistentData(entity);
        if (!data.contains(key)) return null;
        // Keep the public descriptor used by PirutCompat. A retained but unusable record yields
        // a no-op trip, so external callers cannot mistake ambiguity for an ordinary vanilla return.
        var record = data.get(key).copy();
        var available = ReturnOrigin.available(level);
        ResourceKey<Level> origin = record instanceof CompoundTag modern
                ? (modern.contains("chunks3:origin", net.minecraft.nbt.Tag.TAG_STRING)
                    ? ReturnOrigin.resolve(modern.getString("chunks3:origin"), available) : null)
                : ReturnOrigin.resolve(java.util.Set.of(), true, available);
        ServerLevel earth = origin == null ? null : level.getServer().getLevel(origin);
        BlockPos portal = (record instanceof CompoundTag modern ? NbtUtils.readBlockPos(modern, "pos")
                : NbtUtils.readBlockPos(data, key)).orElse(null);
        if (earth == null || portal == null || !(CubicLevel.of(earth) instanceof ServerCubeWorld cubes)) {
            Cubic.LOGGER.warn("Cannot resolve portal return {} for {}; retained record {}", key, entity.getUUID(), record);
            return new DimensionTransition(level, entity.position(), Vec3.ZERO, entity.getYRot(), entity.getXRot(), arrived -> {});
        }
        cubes.loadAround(portal);
        return new DimensionTransition(earth, Vec3.atBottomCenterOf(beside(earth, portal)), Vec3.ZERO,
                entity.getYRot(), entity.getXRot(), DimensionTransition.PLAY_PORTAL_SOUND.then(arrived -> {
                    if (arrived.level().dimension().equals(origin)) consume(Platform.INSTANCE.persistentData(arrived), key, record);
                }));
    }

    /** A completed trip must not consume a newer trip's record. Called only by the post-teleport hook. */
    public static void consume(CompoundTag data, String key, net.minecraft.nbt.Tag expected) {
        if (expected.equals(data.get(key))) data.remove(key);
    }

    /** A free spot next to the portal, so the player doesn't land back in it. */
    static BlockPos beside(ServerLevel earth, BlockPos portal) {
        for (int r = 1; r <= 4; r++) {
            for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                for (int dy = 1; dy >= -1; dy--) {
                    BlockPos feet = portal.offset(dx, dy, dz);
                    if (earth.getBlockState(feet.below()).isSolid() && earth.getBlockState(feet).getCollisionShape(earth, feet).isEmpty()
                            && earth.getBlockState(feet.above()).getCollisionShape(earth, feet.above()).isEmpty()
                            && !earth.getBlockState(feet).is(earth.getBlockState(portal).getBlock())) {
                        return feet;
                    }
                }
            }
        }
        return portal.above();
    }
}
