package io.github.pirut.survey;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.advancements.critereon.ContextAwarePredicate;
import net.minecraft.advancements.critereon.EntityPredicate;
import net.minecraft.advancements.critereon.SimpleCriterionTrigger;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * The advancement criterion {@code survey:found}: fires when a player logs a point. Both conditions are optional:
 * {@code "id"} matches one point (any case), and {@code "count"} needs that many points logged in all.
 * <pre>{"trigger": "survey:found", "conditions": {"id": "001"}}</pre>
 */
public final class FoundTrigger extends SimpleCriterionTrigger<FoundTrigger.Instance> {
    public static final FoundTrigger INSTANCE = new FoundTrigger();

    private FoundTrigger() {
    }

    @Override
    public Codec<Instance> codec() {
        return Instance.CODEC;
    }

    /** A player logged {@code id}, and has now logged {@code total} points. */
    public void trigger(ServerPlayer player, String id, int total) {
        trigger(player, i -> i.matches(id, total));
    }

    public record Instance(Optional<ContextAwarePredicate> player, Optional<String> id, Optional<Integer> count)
            implements SimpleCriterionTrigger.SimpleInstance {
        static final Codec<Instance> CODEC = RecordCodecBuilder.create(i -> i.group(
                EntityPredicate.ADVANCEMENT_CODEC.optionalFieldOf("player").forGetter(Instance::player),
                Codec.STRING.optionalFieldOf("id").forGetter(Instance::id),
                Codec.intRange(1, 10_000).optionalFieldOf("count").forGetter(Instance::count)
        ).apply(i, Instance::new));

        boolean matches(String found, int total) {
            return id.map(found::equalsIgnoreCase).orElse(true) && count.map(c -> total >= c).orElse(true);
        }
    }
}
