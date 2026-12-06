package io.github.pirut.bloodfeud.feud.strategy;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Every number the strategic layer uses, in one place. All of them are proposals calibrated with the lab
 * (StrategyLab), not truths: change them here or in config/bloodfeud.properties ({@code tuning.<name>}), never inline.
 */
public final class Tuning {
    // ---- decision
    /** Softmax temperature: lower picks the best option more often, higher explores more. */
    public double temperature = 0.5;
    /** Score of doing nothing special. */
    public double idle = 0.0;
    /** Bonus for sticking to the plan a pack already made, for {@link #inertiaNights} nights. */
    public double inertiaBonus = 0.4;
    /** A plan holds this many nights (2 to 4 in the blueprint); only a critical event breaks it sooner. */
    public int inertiaNights = 3;
    /** How sharply the odds of winning follow the ratio of strengths. */
    public double winSharpness = 4.0;
    // ---- weights of the factors
    public double wGain = 1.6, wGrudge = 0.9, wAmbition = 0.8, wRisk = 1.8, wDistance = 0.5, wHunger = 1.2, wFear = 0.6;
    public double wPeace = 1.4, wTrust = 0.8, wSubmit = 1.3;
    /** How much a famous neighbour draws the ambitious and keeps the weak away. */
    public double wFame = 0.5;
    /** Weight of what a trade brings in. */
    public double wTrade = 3.0;
    /** What breaking a pact costs a pack in its own eyes, scaled by its honor. */
    public double betrayalCost = 2.5;
    /** A pack only kneels on its own to a pack this many times stronger (or more). */
    public double submitRatio = 1.8;
    // ---- imperfect information
    /** Relative error when sizing up a pack right next door, and how much more it grows with distance. */
    public double sightNoiseNear = 0.08, sightNoiseFar = 0.30;
    /** Extra error about a pack it has never dealt with. */
    public double sightNoiseStranger = 0.15;
    // ---- memory and learning
    public double tieDecay = 0.03;
    /** Learning rate: how far one outcome moves a pack's character. */
    public double eta = 0.05;
    public int pactNights = 6;
    /** After a broken pact, the wronged pack won't trade with the other for this many nights. */
    public int betrayalNights = 12;
    /** How far a pack's character moves toward a new Boss's when the Boss changes (0 keeps it, 1 takes the Boss's). */
    public double bossBlend = 0.5;
    // ---- fame
    public double fameDecay = 0.03, fameRaidWin = 0.08, fameSwallow = 0.2, fameTier = 0.05;
    // ---- economy
    /** Food a night on average ground, before crowding. */
    public double baseIncome = 6.0;
    /** Each other awake pack within {@link #crowdRange} cuts a pack's income by this share (1/(1+n*crowd)). */
    public double crowd = 0.12;
    public int crowdRange = 600;
    /** Water, stone, ore and rare ore a night on average ground (times the ground's yield). */
    public double waterIncome = 2.0, stoneIncome = 1.2, oreIncome = 0.5, rareIncome = 0.15;
    public double upkeepPerGrunt = 0.2, upkeepPerBrute = 0.4;
    public double waterPerGrunt = 0.04, waterPerBrute = 0.1;
    /** Most food a pack can keep, and what it starts with. */
    public double provisionsCap = 20, startProvisions = 6;
    /** Most of each other resource it can keep, per settlement level (a camp keeps one share, a town four). */
    public double storeCapPerTier = 12;
    public double costPerGrunt = 0.8;
    /** Food (and ore) a pack needs to spare for a new Brute to rise in it. */
    public double broodCost = 4, broodOre = 1;
    /** Rare ore it takes to make the Boss a level stronger, and the level past which rare ore does no more. */
    public double rareForLevel = 4;
    public int rareMaxLevel = 12;
    /** Stone and ore a settlement wears out a night, times its level (walls, tools). */
    public double stoneWear = 0.25, oreWear = 0.08;
    /** Stone and ore to raise a settlement one level, times the level reached. */
    public double stonePerTier = 4, orePerTier = 1.5;
    /**
     * Net food a night (what its ground gives less what its pack eats) a pack must make to raise each level above a
     * camp: a settlement needs a surplus to feed its builders (blueprint F2, thresholds include net production).
     */
    public double netFoodPerTier = 0.1;
    /** Share of the loser's stores the winner of a raid takes. */
    public double lootShare = 0.5;
    /** What it costs just to go to war (men lost, time away): every raid must beat this. */
    public double raidCost = 1.4;
    /** Share of a vassal's night income that goes to its King. */
    public double tributeShare = 0.15;
    /** How much of what it has a pack wants of each resource before more stops mattering. */
    public double wantFood = 10, wantWater = 4, wantStone = 10, wantOre = 5, wantRare = 3;
    /** Units changing hands in one trade. */
    public double tradeLot = 3;
    // ---- splits
    /** Ambition plus grudge a bonded Brute needs before it walks out to found its own pack. */
    public double splitThreshold = 1.1;
    /** Chance a night that a Brute over the threshold does walk out. */
    public double splitChance = 0.08;

    // ---- territory (TERRITORY.md)
    /**
     * How far a pack's power carries over the land, in crossing cost (open ground costs 1 a chunk): a base, and more
     * for each grunt, each Brute, each settlement level above a camp and its fame.
     */
    public double terrBase = 4, terrPerGrunt = 0.35, terrPerBrute = 1, terrPerTier = 2, terrFame = 3;
    /** How much a neighbour's rich land at the border draws a raid. */
    public double wGround = 1.6;
    /**
     * A pack's yields with territory: what its cells give on average, times (cells / terrCellsRef)^terrSizePow, kept
     * between terrSizeMin and terrSizeMax (a bigger ground gives more, less than in step).
     */
    public double terrCellsRef = 400, terrSizePow = 1, terrSizeMin = 0.25, terrSizeMax = 1.2;
    /** Border cells the winner of a raid takes from the loser, when their grounds touch. */
    public double terrRaidCells = 3;

    // ---------------------------------------------------------------- wood and worksites (WORKSITES.md)

    /** Wood the ground gives by itself (deadfall), a night, times its wood yield. */
    public double woodIncome = 1.0;
    /** How much wood a pack wants in store. */
    public double wantWood = 8;
    /** Wood a settlement level costs (times the level), and wears out a night (times the level). */
    public double woodPerTier = 2, woodWear = 0.08;
    /** What a worksite costs to start: wood and stone (a lumber camp: no wood, more food instead). */
    public double siteWood = 3, siteStone = 1, lumberFood = 2;
    /** How far a worksite gets built a night off screen. */
    public double buildPerNight = 0.5;
    /** What a built worksite on typical ground gives a night, whole: farm, pen and fishery food, fishery water, lumber wood. */
    public double farmYield = 0.8, penYield = 0.7, fishYield = 0.6, fishWater = 0.3, lumberYield = 2.0;
    /** How much of a worksite's state is mended a night, and the wood a whole one costs to mend. */
    public double repairPerNight = 0.25, repairWood = 2;

    // ---------------------------------------------------------------- crafts (CRAFTS.md)

    /** Leather and wool a pen gives a night on typical ground, whole and full (cows leather, sheep wool). */
    public double penLeather = 0.5, penWool = 0.5;
    /** How much more food a pen of pigs or chickens gives (they give no hides or wool). */
    public double penFoodOnly = 1.4;
    public double wantLeather = 6, wantWool = 4;
    /** What each hall costs to start. */
    public double granaryWood = 6, granaryStone = 2, tanneryWood = 4, tanneryStone = 2;
    public double forgeStone = 6, forgeOre = 3, forgeWood = 4, towerStone = 5, towerWood = 3;
    /** How much a granary raises the store caps (times). */
    public double granaryCap = 1.5;
    /** Kits made a night: armour by the tannery, weapons and plate by the forge. */
    public double kitsPerNight = 2;
    /** An armour kit's cost in leather and wool; a weapon's in ore and wood; plate's in ore. */
    public double armourLeather = 1, armourWool = 0.5, weaponOre = 0.5, weaponWood = 0.5, plateOre = 1.5;
    /** What a kitted grunt adds to its pack's strength, on top of the 0.5 a grunt counts for. */
    public double armedStrength = 0.25, armouredStrength = 0.2, platedStrength = 0.15;
    /** How much stronger a pack defending at home is for each tower (at most four). */
    public double towerDefence = 0.1;

    // ---------------------------------------------------------------- trade (TRADE.md)

    /** How fast a caravan walks, in blocks a minute of game time (a mob with a mule in tow, at a steady walk). */
    public double caravanSpeed = 90;
    /** The most chunks a route search looks at before going straight across. */
    public double routeSearch = 6000;
    /** What a unit beyond what a pack wants is still worth to it, against the first unit it lacks (prices). */
    public double surplusWorth = 0.1;

    public static Tuning defaults() {
        return new Tuning();
    }

    public double want(int resource) {
        return switch (Resource.values()[resource]) {
            case FOOD -> wantFood;
            case WATER -> wantWater;
            case STONE -> wantStone;
            case ORE -> wantOre;
            case RARE_ORE -> wantRare;
            case WOOD -> wantWood;
            case LEATHER -> wantLeather;
            case WOOL -> wantWool;
        };
    }

    public Tuning copy() {
        Tuning t = new Tuning();
        for (Map.Entry<String, Double> e : values().entrySet()) t.set(e.getKey(), e.getValue());
        return t;
    }

    /** Every setting by name, in declaration order. */
    public Map<String, Double> values() {
        Map<String, Double> out = new LinkedHashMap<>();
        for (Field f : Tuning.class.getFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            try {
                out.put(f.getName(), ((Number) f.get(this)).doubleValue());
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        return out;
    }

    /** Sets one setting by name; false if there is none by that name. Whole-number settings are rounded. */
    public boolean set(String name, double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return false;
        try {
            Field f = Tuning.class.getField(name);
            if (Modifier.isStatic(f.getModifiers())) return false;
            if (f.getType() == int.class) f.setInt(this, (int) Math.round(value));
            else f.setDouble(this, value);
            return true;
        } catch (NoSuchFieldException | IllegalAccessException e) {
            return false;
        }
    }
}
