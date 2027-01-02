package io.github.pirut.clamorworks;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

/**
 * One registered thing. Declared from common code with {@link #of}; created when the loader registers that registry
 * (NeoForge's RegisterEvent, or in order at Fabric's init), so {@link #get()} only works after that.
 */
public final class Reg<T> implements Supplier<T> {
    private static final Map<ResourceKey<?>, List<Reg<?>>> ALL = new LinkedHashMap<>();

    public final ResourceLocation id;
    private final Supplier<? extends T> factory;
    private T value;

    private Reg(ResourceLocation id, Supplier<? extends T> factory) {
        this.id = id;
        this.factory = factory;
    }

    public static <R, T extends R> Reg<T> of(ResourceKey<? extends Registry<R>> registry, String path, Supplier<? extends T> factory) {
        Reg<T> r = new Reg<>(Clamorworks.id(path), factory);
        ALL.computeIfAbsent(registry, k -> new ArrayList<>()).add(r);
        return r;
    }

    /** Everything declared for a registry, in order. */
    public static List<Reg<?>> in(ResourceKey<?> registry) {
        return ALL.getOrDefault(registry, List.of());
    }

    /** Called once by the loader while the registry is open. */
    public T create() {
        if (value == null) value = factory.get();
        return value;
    }

    @Override
    public T get() {
        if (value == null) throw new IllegalStateException(id + " is not registered yet");
        return value;
    }
}
