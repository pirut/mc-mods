package io.github.pirut.bloodfeud.game;

import net.minecraft.world.entity.Entity;

import java.util.Set;

/**
 * Brutes and pack grunts keep their form (DECISIONS.md, D-39). The game turns a zombie (or husk, or zombie villager)
 * that stays under water into a drowned, and a skeleton that stays in powder snow into a stray, by putting a new mob in
 * its place: the name carries over, but not the mob's place in the feud, so the Brute came back as itself while a
 * drowned walked off with its title. As piglins of the feud are already kept from zombifying, these don't convert.
 */
public final class KeepForm {
    private KeepForm() {
    }

    public static boolean kept(Entity e) {
        Set<String> tags = e.getTags();
        return tags.contains(Live.TAG_BRUTE) || tags.contains(Live.TAG_GRUNT);
    }
}
