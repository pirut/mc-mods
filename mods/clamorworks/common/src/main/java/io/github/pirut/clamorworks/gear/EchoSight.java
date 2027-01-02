package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.core.gear.Ear;
import io.github.pirut.clamorworks.core.gear.Plug;
import io.github.pirut.clamorworks.core.gear.Suit;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnSpire;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Sounds;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * The echo plug-in: whoever wears it and strikes a tuning fork sees what the sound comes back from. What is near their client knows already, so it is only
 * told that it may show it; who walks about farther out it is told in groups, by {@link Ear}.
 */
public final class EchoSight {
    /** How far one sees through rock, in blocks, and for how many ticks. */
    public static final int SEES = 48, LASTS = 140;

    private static final Ear EAR = new Ear();
    private static final SkarnEntity[] AWAKE = new SkarnEntity[1600];

    /** A tuning fork was struck. Server. */
    public static void strike(ServerPlayer player) {
        Suit suit = Kits.of(player).suit;
        if (suit.count(Plug.ECHO) <= 0) return;
        if (!suit.spend(Plug.ECHO_COSTS)) {
            player.displayClientMessage(Txt.of("plug.echo_empty", "The echo plug-in needs %s charge", (int) Plug.ECHO_COSTS).withStyle(ChatFormatting.YELLOW), true);
            return;
        }
        EAR.clear();
        ServerLevel level = player.serverLevel();
        double x = player.getX(), z = player.getZ();
        // Without the tuned ones: nobody has to be warned of his own guards
        int n = SkarnWorld.near(level, x, z, Ear.REACH, AWAKE);
        for (int i = 0; i < n; i++) {
            if (!(AWAKE[i] instanceof SkarnSpire) && Lands.same(level, AWAKE[i].blockPosition(), player.blockPosition())) EAR.add(AWAKE[i].getX() - x, AWAKE[i].getZ() - z, 1);
            AWAKE[i] = null;
        }
        Targets.skarn(level, player.blockPosition(), world -> world.swarm().forEachFar((fx, fz, size) -> EAR.add(fx - x, fz - z, size)));
        GearNet.ears(player, EAR.groups());
        Sounds.SUIT_ECHO_SIGHT.from(player, 1, 1);
    }

    private EchoSight() {}
}
