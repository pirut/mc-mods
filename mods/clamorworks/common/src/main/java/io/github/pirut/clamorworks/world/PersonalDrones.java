package io.github.pirut.clamorworks.world;

import net.minecraft.server.level.ServerPlayer;

/**
 * Small drones that live in a dock plugged into a player's armour. The drone package sets {@link #core} from its content class's init, before
 * the gear's; as long as nobody does, there is no dock plug-in at all.
 */
public final class PersonalDrones {
    public interface Core {
        /**
         * Every second while docks are worn.
         *
         * @param drones how many may be about at once
         * @param charge what the armour can spare for them
         * @return how much of that was used
         */
        double look(ServerPlayer player, int drones, double charge);
    }

    public static Core core;

    private PersonalDrones() {}
}
