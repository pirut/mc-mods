package io.github.pirut.clamorworks.plan;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.drone.ItemKey;
import io.github.pirut.clamorworks.world.Chunks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Between the world and {@link PlanShape}, which knows blocks by their text only. */
public final class PlanShapes {
    /** Most blocks looked at for one plan. */
    static final int MOST_LOOKED_AT = 400_000;

    /** The state a plan's text stands for, or null if this game has no such block. Properties it doesn't know are an error too. */
    @Nullable
    public static BlockState state(String text) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), text, false).blockState();
        } catch (CommandSyntaxException | RuntimeException e) {
            return null;
        }
    }

    /** All the states of a plan, in the order of its palette; null where there is nothing to build. */
    public static BlockState[] states(PlanShape shape) {
        BlockState[] out = new BlockState[shape.palette.size()];
        for (int i = 0; i < out.length; i++) {
            BlockState s = state(shape.palette.get(i));
            out[i] = s == null ? null : Parts.plain(s);
        }
        return out;
    }

    /** What a whole plan costs, the most of one thing first. */
    public static List<Map.Entry<ItemKey, Integer>> materials(PlanShape shape) {
        Map<ItemKey, Integer> sum = new LinkedHashMap<>();
        int[] n = shape.counts();
        BlockState[] states = states(shape);
        for (int i = 0; i < n.length; i++) {
            Parts.Cost c = states[i] == null ? null : Parts.cost(states[i]);
            if (c != null) sum.merge(c.item(), n[i] * c.count(), Integer::sum);
        }
        List<Map.Entry<ItemKey, Integer>> out = new ArrayList<>(sum.entrySet());
        out.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        return out;
    }

    /** A block's settings together with the tag on it; null if it has neither. */
    @Nullable
    static CompoundTag settings(ServerLevel level, BlockPos pos) {
        CompoundTag out = Settings.copy(level, pos), tag = DroneLevel.of(level).copyTag(pos);
        if (tag == null) return out;
        if (out == null) out = new CompoundTag();
        out.put(DroneLevel.TAG, tag);
        return out;
    }

    /**
     * Copies a box of the world. Machines and doors that reach into it come along whole.
     *
     * @param ground also earth, stone and plants
     * @return null if there is nothing to copy, or too much
     */
    @Nullable
    static PlanShape copy(ServerLevel level, BlockPos a, BlockPos b, boolean ground) {
        long volume = (Math.abs(a.getX() - b.getX()) + 1L) * (Math.abs(a.getY() - b.getY()) + 1) * (Math.abs(a.getZ() - b.getZ()) + 1);
        if (volume > MOST_LOOKED_AT) return null;
        PlanShape.Maker m = new PlanShape.Maker();
        Map<BlockState, String> names = new HashMap<>();
        Set<BlockPos> seen = new HashSet<>();
        for (BlockPos p : BlockPos.betweenClosed(a, b)) {
            if (!Chunks.there(level, p)) continue;
            BlockState there = level.getBlockState(p);
            if (there.isAir()) continue;
            BlockPos at = Parts.anchor(level, p);
            if (!at.equals(p)) {
                if (!Chunks.there(level, at) || !seen.add(at)) continue;
                there = level.getBlockState(at);
            }
            BlockState s = Parts.plain(there);
            if (s == null || Parts.cost(s) == null || !ground && Parts.natural(there)) continue;
            m.put(at.getX(), at.getY(), at.getZ(), names.computeIfAbsent(s, BlockStateParser::serialize), Settings.text(settings(level, at)));
            if (m.size() > PlanShape.MAX_CELLS) return null;
        }
        return m.make();
    }

    private PlanShapes() {}
}
