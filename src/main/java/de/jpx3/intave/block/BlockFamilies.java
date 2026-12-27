/*
 * Copyright 2026 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.block;

import de.jpx3.intave.block.type.Material;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Predicate;

final class BlockFamilies {
	private interface Factory {
		Block create(Material material, StateDefinition definition);
	}

	private static final Material[] MATERIALS = Material.values();
	private static final Map<Material, Factory> FACTORIES = new EnumMap<>(Material.class);

	static {
		register(AirBlock::appliesTo, AirBlock::new);
		register(AmethystBlock::appliesTo, AmethystBlock::new);
		register(AmethystClusterBlock::appliesTo, AmethystClusterBlock::new);
		register(AnvilBlock::appliesTo, AnvilBlock::new);
		register(AttachedStemBlock::appliesTo, AttachedStemBlock::new);
		register(AzaleaBlock::appliesTo, AzaleaBlock::new);
		register(BambooBlock::appliesTo, BambooBlock::new);
		register(BambooSaplingBlock::appliesTo, BambooSaplingBlock::new);
		register(BannerBlock::appliesTo, BannerBlock::new);
		register(BarrelBlock::appliesTo, BarrelBlock::new);
		register(BarrierBlock::appliesTo, BarrierBlock::new);
		register(BaseCoralFanBlock::appliesTo, BaseCoralFanBlock::new);
		register(BaseCoralPlantBlock::appliesTo, BaseCoralPlantBlock::new);
		register(BaseCoralWallFanBlock::appliesTo, BaseCoralWallFanBlock::new);
		register(BeaconBlock::appliesTo, BeaconBlock::new);
		register(BedBlock::appliesTo, BedBlock::new);
		register(BeehiveBlock::appliesTo, BeehiveBlock::new);
		register(BeetrootBlock::appliesTo, BeetrootBlock::new);
		register(BellBlock::appliesTo, BellBlock::new);
		register(BigDripleafBlock::appliesTo, BigDripleafBlock::new);
		register(BigDripleafStemBlock::appliesTo, BigDripleafStemBlock::new);
		register(BlastFurnaceBlock::appliesTo, BlastFurnaceBlock::new);
		register(BonemealableFeaturePlacerBlock::appliesTo, BonemealableFeaturePlacerBlock::new);
		register(BrewingStandBlock::appliesTo, BrewingStandBlock::new);
		register(BrittleIceBlock::appliesTo, BrittleIceBlock::new);
		register(BrushableBlock::appliesTo, BrushableBlock::new);
		register(BubbleColumnBlock::appliesTo, BubbleColumnBlock::new);
		register(BuddingAmethystBlock::appliesTo, BuddingAmethystBlock::new);
		register(BushBlock::appliesTo, BushBlock::new);
		register(ButtonBlock::appliesTo, ButtonBlock::new);
		register(CactusBlock::appliesTo, CactusBlock::new);
		register(CactusFlowerBlock::appliesTo, CactusFlowerBlock::new);
		register(CakeBlock::appliesTo, CakeBlock::new);
		register(CalibratedSculkSensorBlock::appliesTo, CalibratedSculkSensorBlock::new);
		register(CampfireBlock::appliesTo, CampfireBlock::new);
		register(CandleBlock::appliesTo, CandleBlock::new);
		register(CandleCakeBlock::appliesTo, CandleCakeBlock::new);
		register(CarpetBlock::appliesTo, CarpetBlock::new);
		register(CarrotBlock::appliesTo, CarrotBlock::new);
		register(CartographyTableBlock::appliesTo, CartographyTableBlock::new);
		register(CarvedPumpkinBlock::appliesTo, CarvedPumpkinBlock::new);
		register(CauldronBlock::appliesTo, CauldronBlock::new);
		register(CaveVinesBlock::appliesTo, CaveVinesBlock::new);
		register(CaveVinesPlantBlock::appliesTo, CaveVinesPlantBlock::new);
		register(CeilingHangingSignBlock::appliesTo, CeilingHangingSignBlock::new);
		register(ChainBlock::appliesTo, ChainBlock::new);
		register(ChestBlock::appliesTo, ChestBlock::new);
		register(ChiseledBookShelfBlock::appliesTo, ChiseledBookShelfBlock::new);
		register(ChorusFlowerBlock::appliesTo, ChorusFlowerBlock::new);
		register(ChorusPlantBlock::appliesTo, ChorusPlantBlock::new);
		register(CocoaBlock::appliesTo, CocoaBlock::new);
		register(ColoredFallingBlock::appliesTo, ColoredFallingBlock::new);
		register(CommandBlock::appliesTo, CommandBlock::new);
		register(ComparatorBlock::appliesTo, ComparatorBlock::new);
		register(ComposterBlock::appliesTo, ComposterBlock::new);
		register(ConcretePowderBlock::appliesTo, ConcretePowderBlock::new);
		register(ConduitBlock::appliesTo, ConduitBlock::new);
		register(CopperBulbBlock::appliesTo, CopperBulbBlock::new);
		register(CopperChestBlock::appliesTo, CopperChestBlock::new);
		register(CopperGolemStatueBlock::appliesTo, CopperGolemStatueBlock::new);
		register(CoralBlock::appliesTo, CoralBlock::new);
		register(CoralFanBlock::appliesTo, CoralFanBlock::new);
		register(CoralPlantBlock::appliesTo, CoralPlantBlock::new);
		register(CoralWallFanBlock::appliesTo, CoralWallFanBlock::new);
		register(CrafterBlock::appliesTo, CrafterBlock::new);
		register(CraftingTableBlock::appliesTo, CraftingTableBlock::new);
		register(CreakingHeartBlock::appliesTo, CreakingHeartBlock::new);
		register(CropBlock::appliesTo, CropBlock::new);
		register(CryingObsidianBlock::appliesTo, CryingObsidianBlock::new);
		register(DaylightDetectorBlock::appliesTo, DaylightDetectorBlock::new);
		register(DecoratedPotBlock::appliesTo, DecoratedPotBlock::new);
		register(DetectorRailBlock::appliesTo, DetectorRailBlock::new);
		register(DispenserBlock::appliesTo, DispenserBlock::new);
		register(DoorBlock::appliesTo, DoorBlock::new);
		register(DoublePlantBlock::appliesTo, DoublePlantBlock::new);
		register(DragonEggBlock::appliesTo, DragonEggBlock::new);
		register(DriedGhastBlock::appliesTo, DriedGhastBlock::new);
		register(DropExperienceBlock::appliesTo, DropExperienceBlock::new);
		register(DropperBlock::appliesTo, DropperBlock::new);
		register(DryVegetationBlock::appliesTo, DryVegetationBlock::new);
		register(EnchantingTableBlock::appliesTo, EnchantingTableBlock::new);
		register(EndGatewayBlock::appliesTo, EndGatewayBlock::new);
		register(EndPortalBlock::appliesTo, EndPortalBlock::new);
		register(EndPortalFrameBlock::appliesTo, EndPortalFrameBlock::new);
		register(EndRodBlock::appliesTo, EndRodBlock::new);
		register(EnderChestBlock::appliesTo, EnderChestBlock::new);
		register(EyeblossomBlock::appliesTo, EyeblossomBlock::new);
		register(FarmlandBlock::appliesTo, FarmlandBlock::new);
		register(FenceBlock::appliesTo, FenceBlock::new);
		register(FenceGateBlock::appliesTo, FenceGateBlock::new);
		register(FireBlock::appliesTo, FireBlock::new);
		register(FireflyBushBlock::appliesTo, FireflyBushBlock::new);
		register(FlowerBedBlock::appliesTo, FlowerBedBlock::new);
		register(FlowerBlock::appliesTo, FlowerBlock::new);
		register(FlowerPotBlock::appliesTo, FlowerPotBlock::new);
		register(FrogspawnBlock::appliesTo, FrogspawnBlock::new);
		register(FrostedIceBlock::appliesTo, FrostedIceBlock::new);
		register(FurnaceBlock::appliesTo, FurnaceBlock::new);
		register(GlazedTerracottaBlock::appliesTo, GlazedTerracottaBlock::new);
		register(GlowLichenBlock::appliesTo, GlowLichenBlock::new);
		register(GrassBlock::appliesTo, GrassBlock::new);
		register(GrindstoneBlock::appliesTo, GrindstoneBlock::new);
		register(HalfTransparentBlock::appliesTo, HalfTransparentBlock::new);
		register(HangingMossBlock::appliesTo, HangingMossBlock::new);
		register(HangingRootsBlock::appliesTo, HangingRootsBlock::new);
		register(HayBlock::appliesTo, HayBlock::new);
		register(HeavyCoreBlock::appliesTo, HeavyCoreBlock::new);
		register(HoneyBlock::appliesTo, HoneyBlock::new);
		register(HopperBlock::appliesTo, HopperBlock::new);
		register(HugeMushroomBlock::appliesTo, HugeMushroomBlock::new);
		register(IceBlock::appliesTo, IceBlock::new);
		register(IceCrystalBlock::appliesTo, IceCrystalBlock::new);
		register(IcicleBlock::appliesTo, IcicleBlock::new);
		register(InfestedBlock::appliesTo, InfestedBlock::new);
		register(InfestedRotatedPillarBlock::appliesTo, InfestedRotatedPillarBlock::new);
		register(IronBarsBlock::appliesTo, IronBarsBlock::new);
		register(JigsawBlock::appliesTo, JigsawBlock::new);
		register(JukeboxBlock::appliesTo, JukeboxBlock::new);
		register(KelpBlock::appliesTo, KelpBlock::new);
		register(KelpPlantBlock::appliesTo, KelpPlantBlock::new);
		register(LadderBlock::appliesTo, LadderBlock::new);
		register(LanternBlock::appliesTo, LanternBlock::new);
		register(LavaCauldronBlock::appliesTo, LavaCauldronBlock::new);
		register(LayeredCauldronBlock::appliesTo, LayeredCauldronBlock::new);
		register(LeafLitterBlock::appliesTo, LeafLitterBlock::new);
		register(LeavesBlock::appliesTo, LeavesBlock::new);
		register(LecternBlock::appliesTo, LecternBlock::new);
		register(LeverBlock::appliesTo, LeverBlock::new);
		register(LightBlock::appliesTo, LightBlock::new);
		register(LightningRodBlock::appliesTo, LightningRodBlock::new);
		register(LilyPadBlock::appliesTo, LilyPadBlock::new);
		register(LiquidBlock::appliesTo, LiquidBlock::new);
		register(LoomBlock::appliesTo, LoomBlock::new);
		register(MagmaBlock::appliesTo, MagmaBlock::new);
		register(MangroveLeavesBlock::appliesTo, MangroveLeavesBlock::new);
		register(MangrovePropaguleBlock::appliesTo, MangrovePropaguleBlock::new);
		register(MangroveRootsBlock::appliesTo, MangroveRootsBlock::new);
		register(MossyCarpetBlock::appliesTo, MossyCarpetBlock::new);
		register(MovingPistonBlock::appliesTo, MovingPistonBlock::new);
		register(MudBlock::appliesTo, MudBlock::new);
		register(MultifaceBlock::appliesTo, MultifaceBlock::new);
		register(MushroomBlock::appliesTo, MushroomBlock::new);
		register(MyceliumBlock::appliesTo, MyceliumBlock::new);
		register(NetherFungusBlock::appliesTo, NetherFungusBlock::new);
		register(NetherPortalBlock::appliesTo, NetherPortalBlock::new);
		register(NetherRootsBlock::appliesTo, NetherRootsBlock::new);
		register(NetherSproutsBlock::appliesTo, NetherSproutsBlock::new);
		register(NetherWartBlock::appliesTo, NetherWartBlock::new);
		register(NetherrackBlock::appliesTo, NetherrackBlock::new);
		register(NoteBlock::appliesTo, NoteBlock::new);
		register(NyliumBlock::appliesTo, NyliumBlock::new);
		register(ObserverBlock::appliesTo, ObserverBlock::new);
		register(PathBlock::appliesTo, PathBlock::new);
		register(PiglinWallSkullBlock::appliesTo, PiglinWallSkullBlock::new);
		register(PistonBaseBlock::appliesTo, PistonBaseBlock::new);
		register(PistonHeadBlock::appliesTo, PistonHeadBlock::new);
		register(PitcherCropBlock::appliesTo, PitcherCropBlock::new);
		register(PlayerHeadBlock::appliesTo, PlayerHeadBlock::new);
		register(PlayerWallHeadBlock::appliesTo, PlayerWallHeadBlock::new);
		register(PointedDripstoneBlock::appliesTo, PointedDripstoneBlock::new);
		register(PotatoBlock::appliesTo, PotatoBlock::new);
		register(PotentSulfurBlock::appliesTo, PotentSulfurBlock::new);
		register(PowderSnowBlock::appliesTo, PowderSnowBlock::new);
		register(PoweredBlock::appliesTo, PoweredBlock::new);
		register(PoweredRailBlock::appliesTo, PoweredRailBlock::new);
		register(PressurePlateBlock::appliesTo, PressurePlateBlock::new);
		register(PumpkinBlock::appliesTo, PumpkinBlock::new);
		register(RailBlock::appliesTo, RailBlock::new);
		register(RedStoneOreBlock::appliesTo, RedStoneOreBlock::new);
		register(RedstoneLampBlock::appliesTo, RedstoneLampBlock::new);
		register(RedstoneTorchBlock::appliesTo, RedstoneTorchBlock::new);
		register(RedstoneWallTorchBlock::appliesTo, RedstoneWallTorchBlock::new);
		register(RedstoneWireBlock::appliesTo, RedstoneWireBlock::new);
		register(RepeaterBlock::appliesTo, RepeaterBlock::new);
		register(RespawnAnchorBlock::appliesTo, RespawnAnchorBlock::new);
		register(RootedDirtBlock::appliesTo, RootedDirtBlock::new);
		register(RotatedPillarBlock::appliesTo, RotatedPillarBlock::new);
		register(SandBlock::appliesTo, SandBlock::new);
		register(SaplingBlock::appliesTo, SaplingBlock::new);
		register(ScaffoldingBlock::appliesTo, ScaffoldingBlock::new);
		register(SculkBlock::appliesTo, SculkBlock::new);
		register(SculkCatalystBlock::appliesTo, SculkCatalystBlock::new);
		register(SculkSensorBlock::appliesTo, SculkSensorBlock::new);
		register(SculkShriekerBlock::appliesTo, SculkShriekerBlock::new);
		register(SculkVeinBlock::appliesTo, SculkVeinBlock::new);
		register(SeaPickleBlock::appliesTo, SeaPickleBlock::new);
		register(SeagrassBlock::appliesTo, SeagrassBlock::new);
		register(ShelfBlock::appliesTo, ShelfBlock::new);
		register(ShelfMushroomBlock::appliesTo, ShelfMushroomBlock::new);
		register(ShortDryGrassBlock::appliesTo, ShortDryGrassBlock::new);
		register(ShulkerBoxBlock::appliesTo, ShulkerBoxBlock::new);
		register(SimpleBlock::appliesTo, SimpleBlock::new);
		register(SkullBlock::appliesTo, SkullBlock::new);
		register(SlabBlock::appliesTo, SlabBlock::new);
		register(SlimeBlock::appliesTo, SlimeBlock::new);
		register(SmallDripleafBlock::appliesTo, SmallDripleafBlock::new);
		register(SmithingTableBlock::appliesTo, SmithingTableBlock::new);
		register(SmokerBlock::appliesTo, SmokerBlock::new);
		register(SnifferEggBlock::appliesTo, SnifferEggBlock::new);
		register(SnowLayerBlock::appliesTo, SnowLayerBlock::new);
		register(SnowyBlock::appliesTo, SnowyBlock::new);
		register(SoulFireBlock::appliesTo, SoulFireBlock::new);
		register(SoulSandBlock::appliesTo, SoulSandBlock::new);
		register(SpawnerBlock::appliesTo, SpawnerBlock::new);
		register(SpongeBlock::appliesTo, SpongeBlock::new);
		register(SporeBlossomBlock::appliesTo, SporeBlossomBlock::new);
		register(StainedGlassBlock::appliesTo, StainedGlassBlock::new);
		register(StainedGlassPaneBlock::appliesTo, StainedGlassPaneBlock::new);
		register(StairBlock::appliesTo, StairBlock::new);
		register(StandingSignBlock::appliesTo, StandingSignBlock::new);
		register(StemBlock::appliesTo, StemBlock::new);
		register(StonecutterBlock::appliesTo, StonecutterBlock::new);
		register(StrawBedBlock::appliesTo, StrawBedBlock::new);
		register(StructureBlock::appliesTo, StructureBlock::new);
		register(StructureVoidBlock::appliesTo, StructureVoidBlock::new);
		register(SugarCaneBlock::appliesTo, SugarCaneBlock::new);
		register(SulfurSpikeBlock::appliesTo, SulfurSpikeBlock::new);
		register(SweetBerryBushBlock::appliesTo, SweetBerryBushBlock::new);
		register(TallDryGrassBlock::appliesTo, TallDryGrassBlock::new);
		register(TallFlowerBlock::appliesTo, TallFlowerBlock::new);
		register(TallGrassBlock::appliesTo, TallGrassBlock::new);
		register(TallSeagrassBlock::appliesTo, TallSeagrassBlock::new);
		register(TargetBlock::appliesTo, TargetBlock::new);
		register(TestBlock::appliesTo, TestBlock::new);
		register(TestInstanceBlock::appliesTo, TestInstanceBlock::new);
		register(TintedGlassBlock::appliesTo, TintedGlassBlock::new);
		register(TintedParticleLeavesBlock::appliesTo, TintedParticleLeavesBlock::new);
		register(TntBlock::appliesTo, TntBlock::new);
		register(TorchBlock::appliesTo, TorchBlock::new);
		register(TorchflowerCropBlock::appliesTo, TorchflowerCropBlock::new);
		register(TransparentBlock::appliesTo, TransparentBlock::new);
		register(TrapDoorBlock::appliesTo, TrapDoorBlock::new);
		register(TrappedChestBlock::appliesTo, TrappedChestBlock::new);
		register(TrialSpawnerBlock::appliesTo, TrialSpawnerBlock::new);
		register(TripWireBlock::appliesTo, TripWireBlock::new);
		register(TripWireHookBlock::appliesTo, TripWireHookBlock::new);
		register(TurtleEggBlock::appliesTo, TurtleEggBlock::new);
		register(TwistingVinesBlock::appliesTo, TwistingVinesBlock::new);
		register(TwistingVinesPlantBlock::appliesTo, TwistingVinesPlantBlock::new);
		register(UntintedParticleLeavesBlock::appliesTo, UntintedParticleLeavesBlock::new);
		register(VaultBlock::appliesTo, VaultBlock::new);
		register(VineBlock::appliesTo, VineBlock::new);
		register(WallBannerBlock::appliesTo, WallBannerBlock::new);
		register(WallBlock::appliesTo, WallBlock::new);
		register(WallHangingSignBlock::appliesTo, WallHangingSignBlock::new);
		register(WallSignBlock::appliesTo, WallSignBlock::new);
		register(WallSkullBlock::appliesTo, WallSkullBlock::new);
		register(WallTorchBlock::appliesTo, WallTorchBlock::new);
		register(WaterloggedTransparentBlock::appliesTo, WaterloggedTransparentBlock::new);
		register(WeatheringCopperBarsBlock::appliesTo, WeatheringCopperBarsBlock::new);
		register(WeatheringCopperBulbBlock::appliesTo, WeatheringCopperBulbBlock::new);
		register(WeatheringCopperChainBlock::appliesTo, WeatheringCopperChainBlock::new);
		register(WeatheringCopperChestBlock::appliesTo, WeatheringCopperChestBlock::new);
		register(WeatheringCopperDoorBlock::appliesTo, WeatheringCopperDoorBlock::new);
		register(WeatheringCopperFullBlock::appliesTo, WeatheringCopperFullBlock::new);
		register(WeatheringCopperGolemStatueBlock::appliesTo, WeatheringCopperGolemStatueBlock::new);
		register(WeatheringCopperGrateBlock::appliesTo, WeatheringCopperGrateBlock::new);
		register(WeatheringCopperSlabBlock::appliesTo, WeatheringCopperSlabBlock::new);
		register(WeatheringCopperStairBlock::appliesTo, WeatheringCopperStairBlock::new);
		register(WeatheringCopperTrapDoorBlock::appliesTo, WeatheringCopperTrapDoorBlock::new);
		register(WeatheringLanternBlock::appliesTo, WeatheringLanternBlock::new);
		register(WeatheringLightningRodBlock::appliesTo, WeatheringLightningRodBlock::new);
		register(WebBlock::appliesTo, WebBlock::new);
		register(WeepingVinesBlock::appliesTo, WeepingVinesBlock::new);
		register(WeepingVinesPlantBlock::appliesTo, WeepingVinesPlantBlock::new);
		register(WeightedPressurePlateBlock::appliesTo, WeightedPressurePlateBlock::new);
		register(WetSpongeBlock::appliesTo, WetSpongeBlock::new);
		register(WitherRoseBlock::appliesTo, WitherRoseBlock::new);
		register(WitherSkullBlock::appliesTo, WitherSkullBlock::new);
		register(WitherWallSkullBlock::appliesTo, WitherWallSkullBlock::new);
		register(WoolCarpetBlock::appliesTo, WoolCarpetBlock::new);

		for (Material material : MATERIALS) {
			if (!FACTORIES.containsKey(material)) {
				throw new IllegalStateException("Missing block family for " + material);
			}
		}
	}

	private BlockFamilies() {
	}

	private static void register(Predicate<Material> appliesTo, Factory factory) {
		for (Material material : MATERIALS) {
			if (!appliesTo.test(material)) {
				continue;
			}
			if (FACTORIES.putIfAbsent(material, factory) != null) {
				throw new IllegalStateException("Duplicate block family for " + material);
			}
		}
	}

	static Block create(Material material, StateDefinition definition) {
		return FACTORIES.get(material).create(material, definition);
	}
}
