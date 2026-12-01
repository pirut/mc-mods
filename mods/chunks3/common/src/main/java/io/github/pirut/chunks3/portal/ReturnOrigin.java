package io.github.pirut.chunks3.portal;

import java.util.Collection;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import io.github.pirut.chunks3.Cubic;

/** Saved player tags carry identity independently of mod registration order. */
public final class ReturnOrigin {
    public static final String PREFIX = "chunks3.cubic_origin=";
    private ReturnOrigin() {}

    public static void remember(Set<String> tags, ResourceKey<Level> level) {
        clear(tags);
        tags.add(PREFIX + level.location());
    }

    public static void clear(Set<String> tags) { tags.removeIf(tag -> tag.startsWith(PREFIX)); }

    public static boolean recorded(Set<String> tags) {
        return tags.stream().anyMatch(tag -> tag.startsWith(PREFIX));
    }

    /** Malformed, conflicting or unavailable explicit identities never fall back to a different world. */
    @Nullable public static ResourceKey<Level> resolve(Set<String> tags, boolean legacy,
                                                       Collection<ResourceKey<Level>> available) {
        String origin = null;
        for (String tag : tags) {
            if (!tag.startsWith(PREFIX)) continue;
            if (origin != null) return null;
            origin = tag.substring(PREFIX.length());
        }
        if (origin != null) return resolve(origin, available);
        // The old boolean was also written by standalone Chunks3 for ANY cubic dimension.
        // Even an Earth-looking key cannot disambiguate a multiworld save.
        return legacy && available.size() == 1 ? available.iterator().next() : null;
    }

    @Nullable public static ResourceKey<Level> resolve(String origin, Collection<ResourceKey<Level>> available) {
        ResourceLocation id = ResourceLocation.tryParse(origin);
        if (id == null) return null;
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
        return available.contains(key) ? key : null;
    }

    public static java.util.List<ResourceKey<Level>> available(ServerLevel level) {
        java.util.List<ResourceKey<Level>> keys = new java.util.ArrayList<>();
        for (ServerLevel candidate : level.getServer().getAllLevels())
            if (Cubic.isCubic(candidate.dimension())) keys.add(candidate.dimension());
        return keys;
    }

    @Nullable public static ServerLevel level(ServerLevel any, Entity entity) {
        var key = resolve(entity.getTags(), entity.getTags().contains(CubicPortals.HOME_TAG), available(any));
        return key == null ? null : any.getServer().getLevel(key);
    }
}
