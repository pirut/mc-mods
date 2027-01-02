package io.github.pirut.clamorworks.core;

import java.util.List;
import java.util.Map;

/**
 * One step of research. It takes {@code units} units; each unit eats {@code cards} (full item id to count) and {@code ticks}
 * ticks of one reckoner. {@code x, y} are grid cells of the tech screen (column, row), one tech per cell: multiply by your own spacing.
 */
public record Tech(String id, String name, String blurb, String icon, List<String> needs, Map<String, Integer> cards,
                   int units, int ticks, Map<String, Double> bonus, int x, int y) {}
