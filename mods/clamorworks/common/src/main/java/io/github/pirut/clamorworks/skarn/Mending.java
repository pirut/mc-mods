package io.github.pirut.clamorworks.skarn;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** What those who repair things need to know about the damage done to blocks. */
public final class Mending {
    public interface Lost {
        /** A block is about to be broken by the Skarn. It is still there. */
        void lost(ServerLevel level, BlockPos pos, BlockState state);
    }

    /** Somebody else's things that can be hurt as well, each at a place as long as it stands there: cars of trains. */
    public interface Patients {
        void hurt(ServerLevel level, Consumer<BlockPos> out);

        void heal(ServerLevel level, BlockPos pos);
    }

    private static final List<Patients> PATIENTS = new ArrayList<>();

    public static void add(Patients p) {
        PATIENTS.add(p);
    }

    /** Filled in by the builders. */
    public static Lost lost = (level, pos, state) -> {};

    /** Blocks (controllers, for big ones) that are damaged now. */
    public static List<BlockPos> hurt(ServerLevel level) {
        List<BlockPos> out = new ArrayList<>(BlockWounds.hurt(level));
        for (Patients p : PATIENTS) p.hurt(level, out::add);
        return out;
    }

    public static void heal(ServerLevel level, BlockPos pos) {
        BlockWounds.heal(level, pos);
        for (Patients p : PATIENTS) p.heal(level, pos);
    }

    private Mending() {}
}
