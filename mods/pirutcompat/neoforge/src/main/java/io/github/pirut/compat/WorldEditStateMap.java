package io.github.pirut.compat;

import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * Read-only replacement for the {@code ImmutableMap} that WorldEdit 7.3.8 builds in
 * {@code BlockState.generateStateMap}. The keys are property-to-value maps. {@code Map.hashCode()} sums
 * {@code property.hashCode() ^ value.hashCode()} per entry, and Boolean and Integer values hash to tiny numbers,
 * so a block with many boolean or integer properties puts thousands of states on a few dozen hash codes
 * (12 booleans: 4,096 states on 81 hashes). Every lookup then walks a long collision chain, and WorldEdit makes
 * one lookup per state, property and other value while it links the states.
 *
 * <p>This map keeps WorldEdit's semantics: the same keys and values, the same iteration order, lookup by
 * {@link Map#equals}, and no mutation. It only hashes each key with a mixed, order-independent hash of its entries,
 * so equal maps still hash alike, whatever their {@code Map} class or entry order.
 */
public final class WorldEditStateMap<V> extends AbstractMap<Map<?, ?>, V> {
    private final Map<?, ?>[] keys;
    private final Object[] values;
    private final int[] table;
    private final int mask;

    public WorldEditStateMap(List<? extends Map<?, ?>> keys, List<? extends V> values) {
        int n = keys.size();
        if (values.size() != n) {
            throw new IllegalArgumentException("keys and values differ in size");
        }
        this.keys = keys.toArray(new Map<?, ?>[0]);
        this.values = values.toArray();
        int capacity = Integer.highestOneBit(Math.max(4, n * 2 - 1)) << 1;
        this.table = new int[capacity];
        this.mask = capacity - 1;
        for (int i = 0; i < n; i++) {
            Map<?, ?> key = this.keys[i];
            if (key == null || this.values[i] == null) {
                throw new NullPointerException("null state map entry");
            }
            int slot = hash(key) & mask;
            while (table[slot] != 0) {
                if (this.keys[table[slot] - 1].equals(key)) {
                    throw new IllegalArgumentException("duplicate state key " + key);
                }
                slot = (slot + 1) & mask;
            }
            table[slot] = i + 1;
        }
    }

    /** Murmur3's 32-bit finalizer. */
    private static int mix(int h) {
        h ^= h >>> 16;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        h *= 0xc2b2ae35;
        h ^= h >>> 16;
        return h;
    }

    /** Order-independent like {@code Map.hashCode()}, but each entry is mixed before the sum. */
    static int hash(Map<?, ?> map) {
        int sum = 0;
        for (Map.Entry<?, ?> e : map.entrySet()) {
            Object k = e.getKey();
            Object v = e.getValue();
            sum += mix((k == null ? 0 : k.hashCode()) * 0x9e3779b9 + (v == null ? 0 : v.hashCode()));
        }
        return mix(sum);
    }

    private int indexOf(Object key) {
        if (!(key instanceof Map<?, ?> map)) {
            return -1;
        }
        int slot = hash(map) & mask;
        int entry;
        while ((entry = table[slot]) != 0) {
            if (keys[entry - 1].equals(map)) {
                return entry - 1;
            }
            slot = (slot + 1) & mask;
        }
        return -1;
    }

    @Override
    @SuppressWarnings("unchecked")
    public V get(Object key) {
        int i = indexOf(key);
        return i < 0 ? null : (V) values[i];
    }

    @Override
    public boolean containsKey(Object key) {
        return indexOf(key) >= 0;
    }

    @Override
    public int size() {
        return keys.length;
    }

    @Override
    public Set<Entry<Map<?, ?>, V>> entrySet() {
        return new AbstractSet<>() {
            @Override
            public Iterator<Entry<Map<?, ?>, V>> iterator() {
                return new Iterator<>() {
                    private int next;

                    @Override
                    public boolean hasNext() {
                        return next < keys.length;
                    }

                    @Override
                    @SuppressWarnings("unchecked")
                    public Entry<Map<?, ?>, V> next() {
                        if (next >= keys.length) {
                            throw new NoSuchElementException();
                        }
                        int i = next++;
                        return new SimpleImmutableEntry<>(keys[i], (V) values[i]);
                    }
                };
            }

            @Override
            public int size() {
                return keys.length;
            }
        };
    }
}
