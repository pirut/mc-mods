package io.github.pirut.clamorworks.core.book;

/** Recipes of the choir: the Howler, the Tuning Stand and the Skarn it wakes. Their techs stand in {@link NetherBook} with all others of the Nether. */
public final class ChoirBook implements Book {
    @Override
    public String items() {
        return "howler tuner seam_heart tuned_ram tuned_monolith";
    }

    /** Out of a Colossus. */
    @Override
    public String given() {
        return "seam_heart";
    }

    @Override
    public void recipes(Recipes r) {
        r.craft("howler", "shout_back", 700, "1 din_dynamo, 12 echo_crystal, 12 copper_ingot, 2 frame, 1 netherite_ingot, 1 logic_core", "1 howler");

        // One heart for the stand. What it wakes is made of what the wild ones leave behind.
        r.craft("tuner", "ours_now", 1500, "1 seam_heart, 1 tuning_mast, 24 echo_crystal, 16 blackstone, 6 logic_core, 4 netherite_ingot", "1 tuner");
        r.tune("tuned_ram", "ours_now", 900, "16 skarn_shard, 4 echo_crystal, 1 logic_core", "1 tuned_ram");
        r.tune("tuned_monolith", "ours_now", 3000, "64 skarn_shard, 16 echo_crystal, 2 frame", "1 tuned_monolith");
    }

    @Override
    public void techs(Techs t) {}
}
