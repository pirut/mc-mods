package io.github.pirut.clamorworks.core;

/** An item and a count. Ids are always full: "minecraft:iron_ingot", "clamorworks:cog". Never a tag. */
public record Ing(String item, int count) {}
