package io.github.pirut.compat;

import java.util.Map;

/**
 * Which mod each optional-mod mixin patches, and the exact versions some are pinned to. Kept free of Minecraft,
 * NeoForge and Mixin classes so plain-JVM tests can check it against the shipped {@code pirutcompat-pins.json}.
 */
public final class PirutCompatPins {
    private PirutCompatPins() {}

    /** Maps each optional-mod mixin to the NeoForge mod id it patches. */
    public static final Map<String, String> REQUIRED_MODS = Map.ofEntries(
        Map.entry("MowziesElokosaPawMixin", "mowziesmobs"),
        Map.entry("TravelersBackpackDeathHelperMixin", "travelersbackpack"),
        Map.entry("TravelersBackpackItemEntityMixin", "travelersbackpack"),
        Map.entry("TravelersBackpackEntityWaterMixin", "travelersbackpack"),
        Map.entry("CreateBigCannonsMountMixin", "createbigcannons"),
        Map.entry("CreateBigCannonsCarriageMixin", "createbigcannons"),
        Map.entry("CreateBigCannonsFixedMountMixin", "createbigcannons"),
        Map.entry("CreateBigCannonsLoadingContraptionMixin", "createbigcannons"),
        Map.entry("CreateBigCannonsSimulatedCompatMixin", "createbigcannons"),
        Map.entry("CreateBigCannonsBuildingContraptionMixin", "createbigcannons"),
        Map.entry("CreateBigCannonsContraptionRemixMixin", "createbigcannons"),
        Map.entry("CreateRadarsScanningMixin", "create_radar"),
        Map.entry("CreateRadarsOcclusionMixin", "create_radar"),
        Map.entry("CreateRadarsSonarMixin", "create_radar"),
        Map.entry("CreateRadarsAutoTargetMixin", "create_radar"),
        Map.entry("DieselPumpjackMixin", "createdieselgenerators"),
        Map.entry("RailwaysHandcarMixin", "railways"),
        Map.entry("PropulsionAssemblerStickMixin", "createpropulsion"),
        Map.entry("PropulsionThrustAdapterMixin", "createpropulsion"),
        Map.entry("ThrowableRopeLauncherMixin", "create_aeronautics_throwable_rope_connector"),
        Map.entry("AetherZephyrMixin", "aether"),
        Map.entry("CreateJetpackConfigMixin", "create_jetpack"),
        Map.entry("CreateMiscThingsArrowSaveMixin", "create_things_and_misc"),
        Map.entry("DeeperDarkerPortalMixin", "deeperdarker"),
        Map.entry("DeeperDarkerWardenHeartMixin", "deeperdarker"),
        Map.entry("DeeperDarkerTeleporterMixin", "deeperdarker"),
        Map.entry("CreateOreExcavationSpreadMixin", "createoreexcavation"),
        Map.entry("CreateOreExcavationMultiBlockMixin", "createoreexcavation"),
        Map.entry("ArtifactsChorusTotemMixin", "artifacts"),
        Map.entry("ArsNouveauChunkCacheMixin", "ars_nouveau"),
        Map.entry("ArsNouveauPathJobMixin", "ars_nouveau"),
        Map.entry("ArsNouveauPortalTileMixin", "ars_nouveau"),
        Map.entry("ArsNouveauWarpScrollMixin", "ars_nouveau"),
        Map.entry("ArsNouveauRitualWarpMixin", "ars_nouveau"),
        Map.entry("ArsNouveauBlinkMixin", "ars_nouveau"),
        Map.entry("ArsNouveauRitualBrazierMixin", "ars_nouveau"),
        Map.entry("WorldEditBlockStateInvoker", "worldedit"),
        Map.entry("WorldEditStateMapMixin", "worldedit"),
        Map.entry("RadarCompassReequipMixin", "create_radar"),
        Map.entry("EmfFarPositionMixin", "entity_model_features"),
        Map.entry("NeruinaConditionalRunnableMixin", "neruina"),
        Map.entry("QuarkTotemOfHoldingMixin", "quark"),
        Map.entry("BroccoliumClientRegistriesMixin", "broccolium")
    );

    /**
     * Mixins with {@code @Shadow} members, local captures or other members that must exist, mapped to the
     * one version of their mod they were validated against. {@code @Pseudo} and {@code require = 0} do not
     * cover a missing shadow or local, so on any other version the mixin is skipped instead of failing boot.
     * Versions come from the pack's modrinth.index.json and, for the cut mods, the compat REPORT.md.
     */
    public static final Map<String, String> PINNED_VERSIONS = Map.ofEntries(
        Map.entry("ArsNouveauChunkCacheMixin", "5.13.5"),
        Map.entry("ArsNouveauBlinkMixin", "5.13.5"),
        Map.entry("ArsNouveauRitualBrazierMixin", "5.13.5"),
        Map.entry("ArsNouveauRitualWarpMixin", "5.13.5"),
        Map.entry("CreateMiscThingsArrowSaveMixin", "4.1.1"),
        Map.entry("CreateOreExcavationSpreadMixin", "1.6.8"),
        Map.entry("DeeperDarkerTeleporterMixin", "1.4.1"),
        Map.entry("DieselPumpjackMixin", "1.21.1-1.3.16"),
        Map.entry("PropulsionAssemblerStickMixin", "1.1.5"),
        Map.entry("RailwaysHandcarMixin", "0.3.0-beta.2+neoforge-mc1.21.1"),
        Map.entry("TravelersBackpackEntityWaterMixin", "10.1.41"),
        Map.entry("WorldEditBlockStateInvoker", "7.3.8+6939-7d32b45"),
        Map.entry("WorldEditStateMapMixin", "7.3.8+6939-7d32b45"),
        Map.entry("RadarCompassReequipMixin", "5.1.2-1.21.1"),
        Map.entry("EmfFarPositionMixin", "3.3.12"),
        Map.entry("NeruinaConditionalRunnableMixin", "3.3.5"),
        Map.entry("QuarkTotemOfHoldingMixin", "4.1-488")
    );
}
