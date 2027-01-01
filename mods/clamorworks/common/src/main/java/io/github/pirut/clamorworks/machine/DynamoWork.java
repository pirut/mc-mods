package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.skarn.Din;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * The din dynamo: power out of the noise around it. It only listens, so nothing gets quieter by it, and two of them close together hear the same
 * noise and share it.
 */
final class DynamoWork extends Work {
    /** Where there are any, and when each was last heard of: whoever is gone just stops saying so. */
    private static final Map<ServerLevel, Map<BlockPos, Long>> ALL = new WeakHashMap<>();
    private static final int LISTEN_EVERY = 20, FORGOTTEN = 60;

    private int wait, loud, listeners = 1;
    /** The part of its full output that there is to be had, 0..1. */
    private double hum;

    DynamoWork(MachineBlockEntity m) {
        super(m);
    }

    @Override
    void tick(ServerLevel level) {
        if (--wait <= 0) {
            wait = LISTEN_EVERY;
            loud = (int) Math.min(32_000, Din.at(level, m.getBlockPos()));
            listeners = count(level, m.getBlockPos());
            hum = Echo.hum(loud, listeners);
        }
        if (loud < 1) m.halt(Status.QUIET, 0);
        else if (m.used() <= 0) m.halt(Status.IDLE, 0);
        else m.run(Status.WORKING, listeners - 1, hum * m.used());
    }

    /** Dynamos close to this one, itself among them. */
    private static int count(ServerLevel level, BlockPos here) {
        Map<BlockPos, Long> all = ALL.computeIfAbsent(level, l -> new HashMap<>());
        long now = level.getGameTime();
        all.put(here, now);
        all.values().removeIf(t -> now - t > FORGOTTEN || t > now);
        int n = 0;
        for (BlockPos at : all.keySet()) if (at.closerThan(here, Echo.DYNAMO_APART)) n++;
        return n;
    }

    @Override
    double supply() {
        return spec.powerMake() * hum;
    }

    @Override
    float progress() {
        return (float) (hum * m.used());
    }

    /** For the screen: how loud it is, what it could make in percent, and how many it shares the noise with. */
    @Override
    int dial(int i) {
        return switch (i) {
            case 0 -> loud;
            case 1 -> (int) Math.round(hum * 100);
            case 2 -> listeners - 1;
            default -> 0;
        };
    }

    @Override
    int signal() {
        return (int) Math.round(hum * 15);
    }
}
