package io.github.pirut.bloodfeud.feud.strategy;

import java.util.UUID;

/**
 * What a pack has set its mind on, so it doesn't change its mind every night. From {@code since} to {@code until}
 * (nights) it either keeps to it or rests; only a critical event (it was raided, its Boss changed, its settlement fell)
 * lets it choose something else sooner. See {@link UtilityStrategist}.
 */
public record Plan(Strategist.Action action, UUID target, long since, long until) {
    public boolean active(long night) {
        return night <= until;
    }
}
