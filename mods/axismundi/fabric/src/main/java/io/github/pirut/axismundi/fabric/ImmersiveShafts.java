package io.github.pirut.axismundi.fabric;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.portal.AxisNetherPortals;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeOffsets;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.portal.CubicPortals;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.HashSet;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.BlockUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.NetherPortalBlock;
import qouteall.imm_ptl.core.portal.custom_portal_gen.PortalGenInfo;
import qouteall.imm_ptl.core.portal.nether_portal.BlockPortalShape;
import qouteall.imm_ptl.core.portal.nether_portal.NetherPortalEntity;

/** Loaded only with Immersive Portals present. IP owns rendering, travel, and reciprocal frame breakage. */
public final class ImmersiveShafts {
    private static final java.util.Map<ServerLevel, java.util.Set<BlockPos>> preparing = new java.util.WeakHashMap<>();

    private ImmersiveShafts() {}

    public static boolean connect(ServerLevel level, BlockPos pos) {
        if (!(CubicLevel.of(level) instanceof ServerCubeWorld cubes)) return false;
        var frame = CubicPortals.frame(cubes, pos);
        if (frame == null) return false;
        var linked = CubicPortals.index(level).linked(frame.minCorner);
        if (linked != null) {
            // Ordinary travel leases a cold partner. Claim it only once both apertures can be compared.
            var other = CubicPortals.frame(cubes, linked);
            if (other == null || !linked.equals(other.minCorner) || frame.axis1Size != other.axis1Size
                    || frame.axis2Size != other.axis2Size || cubes.getBlockState(frame.minCorner) != cubes.getBlockState(linked))
                return false;
        }
        var active = preparing.computeIfAbsent(level, key -> new HashSet<>());
        BlockPos anchor = frame.minCorner.immutable();
        if (!active.add(anchor)) return true;
        AxisNetherPortals.preparePair(level, anchor, (from, to) -> {
            var pair = new PortalGenInfo(level.dimension(), level.dimension(), shape(level, from), shape(level, to));
            pair.generatePlaceholderBlocks();
            pair.generateBiWayBiFacedPortal(NetherPortalEntity.ENTITY_TYPE);
        }).whenCompleteAsync((unused, error) -> {
            active.remove(anchor);
            if (error != null) io.github.pirut.axismundi.AxisMundi.LOGGER.warn("Could not prepare immersive shaft at {}", anchor, error);
        }, level.getServer());
        return true;
    }

    private static BlockPortalShape shape(ServerLevel level, BlockUtil.FoundRectangle frame) {
        Direction.Axis along = level.getBlockState(frame.minCorner).getValue(NetherPortalBlock.AXIS);
        Direction step = Direction.get(Direction.AxisDirection.POSITIVE, along);
        var interior = new HashSet<BlockPos>();
        for (int x = 0; x < frame.axis1Size; x++) for (int y = 0; y < frame.axis2Size; y++)
            interior.add(frame.minCorner.relative(step, x).above(y));
        return new BlockPortalShape(interior, step.getClockWise().getAxis());
    }

    static void register() {
        AxisNetherPortals.seamless(ImmersiveShafts::connect, state -> state.getBlock() instanceof qouteall.imm_ptl.core.portal.PortalPlaceholderBlock);
        ServerTickEvents.END_WORLD_TICK.register(level -> {
            if (!AxisWorlds.isAxisWorld(level) || level.getGameTime() % 4 != 0
                    || !(CubicLevel.of(level) instanceof ServerCubeWorld cubes)) return;
            var offsets = CubeOffsets.of(Math.min(4, level.getServer().getPlayerList().getViewDistance()), 2);
            for (var player : level.players()) {
                var remote = new LongLinkedOpenHashSet();
                for (var portal : level.getEntitiesOfClass(NetherPortalEntity.class, player.getBoundingBox().inflate(32))) {
                    if (portal.getDestDim() != level.dimension()) continue;
                    BlockPos at = BlockPos.containing(portal.getDestPos());
                    for (int i = 0; i < offsets.size(); i++) {
                        remote.add(CubeKey.pack((at.getX() >> 4) + offsets.dx(i),
                                (at.getY() >> 4) + offsets.dy(i), (at.getZ() >> 4) + offsets.dz(i)));
                    }
                }
                cubes.updatePortalView(player, remote);
            }
        });
    }
}
