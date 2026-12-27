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

package de.jpx3.intave.block.state.property;

import de.jpx3.intave.share.*;
import de.jpx3.intave.share.Direction.Axis;

public final class BlockStateProperties {
	public static final Property<Boolean> ACTIVE = BooleanProperty.named("active");
	public static final Property<Integer> AGE_1 = IntegerProperty.range("age", 0, 1);
	public static final Property<Integer> AGE_2 = IntegerProperty.range("age", 0, 2);
	public static final Property<Integer> AGE_3 = IntegerProperty.range("age", 0, 3);
	public static final Property<Integer> AGE_4 = IntegerProperty.range("age", 0, 4);
	public static final Property<Integer> AGE_5 = IntegerProperty.range("age", 0, 5);
	public static final Property<Integer> AGE_7 = IntegerProperty.range("age", 0, 7);
	public static final Property<Integer> AGE_15 = IntegerProperty.range("age", 0, 15);
	public static final Property<Integer> AGE_25 = IntegerProperty.range("age", 0, 25);
	public static final Property<Boolean> ATTACHED = BooleanProperty.named("attached");
	public static final Property<BellAttachment> BELL_ATTACHMENT = EnumProperty.create(
		"attachment", BellAttachment.class
	);
	public static final Property<Axis> HORIZONTAL_AXIS = EnumProperty.ordered(
		"axis", Axis.class, Axis.X_AXIS, Axis.Z_AXIS
	);
	public static final Property<Axis> AXIS = EnumProperty.create("axis", Axis.class);
	public static final Property<Boolean> BERRIES = BooleanProperty.named("berries");
	public static final Property<Integer> BITES = IntegerProperty.range("bites", 0, 6);
	public static final Property<Boolean> BLOOM = BooleanProperty.named("bloom");
	public static final Property<Boolean> BOTTOM = BooleanProperty.named("bottom");
	public static final Property<Boolean> CAN_SUMMON = BooleanProperty.named("can_summon");
	public static final Property<Integer> CANDLES = IntegerProperty.range("candles", 1, 4);
	public static final Property<Integer> RESPAWN_ANCHOR_CHARGES = IntegerProperty.range("charges", 0, 4);
	public static final Property<Boolean> CHECK_DECAY = BooleanProperty.named("check_decay");
	public static final Property<Boolean> CONDITIONAL = BooleanProperty.named("conditional");
	public static final Property<CopperGolemPose> COPPER_GOLEM_POSE = EnumProperty.create(
		"copper_golem_pose", CopperGolemPose.class
	);
	public static final Property<Boolean> CRACKED = BooleanProperty.named("cracked");
	public static final Property<Boolean> CRAFTING = BooleanProperty.named("crafting");
	public static final Property<Creaking> CREAKING = EnumProperty.create("creaking", Creaking.class);
	public static final Property<CreakingHeartState> CREAKING_HEART_STATE = EnumProperty.create(
		"creaking_heart_state", CreakingHeartState.class
	);
	public static final Property<Boolean> DECAYABLE = BooleanProperty.named("decayable");
	public static final Property<Integer> DELAY = IntegerProperty.range("delay", 1, 4);
	public static final Property<Boolean> DISARMED = BooleanProperty.named("disarmed");
	public static final Property<Integer> DISTANCE = IntegerProperty.range("distance", 1, 7);
	public static final Property<Integer> STABILITY_DISTANCE = IntegerProperty.range("distance", 0, 7);
	public static final Property<Boolean> DOWN = BooleanProperty.named("down");
	public static final Property<Boolean> DRAG = BooleanProperty.named("drag");
	public static final Property<Integer> DUSTED = IntegerProperty.range("dusted", 0, 3);
	public static final Property<Boolean> EAST = BooleanProperty.named("east");
	public static final Property<RedstoneSide> EAST_REDSTONE = EnumProperty.create("east", RedstoneSide.class);
	public static final Property<WallSide> EAST_WALL = EnumProperty.create("east", WallSide.class);
	public static final Property<Integer> EGGS = IntegerProperty.range("eggs", 1, 4);
	public static final Property<Boolean> ENABLED = BooleanProperty.named("enabled");
	public static final Property<Boolean> EXTENDED = BooleanProperty.named("extended");
	public static final Property<Boolean> EYE = BooleanProperty.named("eye");
	public static final Property<AttachFace> ATTACH_FACE = EnumProperty.create("face", AttachFace.class);
	public static final Property<Direction> HORIZONTAL_FACING = EnumProperty.ordered(
		"facing", Direction.class, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
	);
	public static final Property<Direction> FACING_HOPPER = EnumProperty.ordered(
		"facing", Direction.class, Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
	);
	public static final Property<Direction> FACING = EnumProperty.ordered(
		"facing", Direction.class, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.UP, Direction.DOWN
	);
	public static final Property<Integer> FLOWER_AMOUNT = IntegerProperty.range("flower_amount", 1, 4);
	public static final Property<DoubleBlockHalf> DOUBLE_BLOCK_HALF = EnumProperty.create("half", DoubleBlockHalf.class);
	public static final Property<Half> HALF = EnumProperty.create("half", Half.class);
	public static final Property<Boolean> HANGING = BooleanProperty.named("hanging");
	public static final Property<Boolean> HAS_BOOK = BooleanProperty.named("has_book");
	public static final Property<Boolean> HAS_BOTTLE_0 = BooleanProperty.named("has_bottle_0");
	public static final Property<Boolean> HAS_BOTTLE_1 = BooleanProperty.named("has_bottle_1");
	public static final Property<Boolean> HAS_BOTTLE_2 = BooleanProperty.named("has_bottle_2");
	public static final Property<Boolean> HAS_RECORD = BooleanProperty.named("has_record");
	public static final Property<Integer> HATCH = IntegerProperty.range("hatch", 0, 2);
	public static final Property<DoorHingeSide> DOOR_HINGE = EnumProperty.create("hinge", DoorHingeSide.class);
	public static final Property<Integer> LEVEL_HONEY = IntegerProperty.range("honey_level", 0, 5);
	public static final Property<Integer> DRIED_GHAST_HYDRATION_LEVELS = IntegerProperty.range("hydration", 0, 3);
	public static final Property<Boolean> IN_WALL = BooleanProperty.named("in_wall");
	public static final Property<NoteBlockInstrument> NOTEBLOCK_INSTRUMENT_393 = EnumProperty.create(
		"instrument", NoteBlockInstrument.class, instrument -> instrument.isAvailableIn(393)
	);
	public static final Property<NoteBlockInstrument> NOTEBLOCK_INSTRUMENT_477 = EnumProperty.create(
		"instrument", NoteBlockInstrument.class, instrument -> instrument.isAvailableIn(477)
	);
	public static final Property<NoteBlockInstrument> NOTEBLOCK_INSTRUMENT_761 = EnumProperty.create(
		"instrument", NoteBlockInstrument.class, instrument -> instrument.isAvailableIn(761)
	);
	public static final Property<NoteBlockInstrument> NOTEBLOCK_INSTRUMENT = EnumProperty.create(
		"instrument", NoteBlockInstrument.class
	);
	public static final Property<Boolean> INVERTED = BooleanProperty.named("inverted");
	public static final Property<Integer> LAYERS = IntegerProperty.range("layers", 1, 8);
	public static final Property<BambooLeaves> BAMBOO_LEAVES = EnumProperty.create("leaves", BambooLeaves.class);
	public static final Property<Integer> LEVEL_CAULDRON = IntegerProperty.range("level", 1, 3);
	public static final Property<Integer> LEVEL_CAULDRON_WITH_EMPTY = IntegerProperty.range("level", 0, 3);
	public static final Property<Integer> LEVEL_COMPOSTER = IntegerProperty.range("level", 0, 8);
	public static final Property<Integer> LEVEL = IntegerProperty.range("level", 0, 15);
	public static final Property<Boolean> LIT = BooleanProperty.named("lit");
	public static final Property<Boolean> LOCKED = BooleanProperty.named("locked");
	public static final Property<ComparatorMode> MODE_COMPARATOR = EnumProperty.create("mode", ComparatorMode.class);
	public static final Property<StructureMode> STRUCTUREBLOCK_MODE = EnumProperty.create("mode", StructureMode.class);
	public static final Property<TestBlockMode> TEST_BLOCK_MODE = EnumProperty.create("mode", TestBlockMode.class);
	public static final Property<Integer> MOISTURE = IntegerProperty.range("moisture", 0, 7);
	public static final Property<Boolean> NATURAL = BooleanProperty.named("natural");
	public static final Property<Boolean> NODROP = BooleanProperty.named("nodrop");
	public static final Property<Boolean> NORTH = BooleanProperty.named("north");
	public static final Property<RedstoneSide> NORTH_REDSTONE = EnumProperty.create("north", RedstoneSide.class);
	public static final Property<WallSide> NORTH_WALL = EnumProperty.create("north", WallSide.class);
	public static final Property<Integer> NOTE = IntegerProperty.range("note", 0, 24);
	public static final Property<Boolean> OCCUPIED = BooleanProperty.named("occupied");
	public static final Property<Boolean> OMINOUS = BooleanProperty.named("ominous");
	public static final Property<Boolean> OPEN = BooleanProperty.named("open");
	public static final Property<FrontAndTop> ORIENTATION = EnumProperty.create("orientation", FrontAndTop.class);
	public static final Property<BedPart> BED_PART = EnumProperty.create("part", BedPart.class);
	public static final Property<Boolean> PERSISTENT = BooleanProperty.named("persistent");
	public static final Property<Integer> PICKLES = IntegerProperty.range("pickles", 1, 4);
	public static final Property<Boolean> PLAYLIST_MODE = BooleanProperty.named("playlist_mode");
	public static final Property<PotentSulfurState> POTENT_SULFUR_STATE = EnumProperty.create(
		"potent_sulfur_state", PotentSulfurState.class
	);
	public static final Property<Integer> POWER = IntegerProperty.range("power", 0, 15);
	public static final Property<Boolean> POWERED = BooleanProperty.named("powered");
	public static final Property<Integer> ROTATION_16 = IntegerProperty.range("rotation", 0, 15);
	public static final Property<SculkSensorPhase> SCULK_SENSOR_PHASE = EnumProperty.create(
		"sculk_sensor_phase", SculkSensorPhase.class
	);
	public static final Property<Integer> SEGMENT_AMOUNT = IntegerProperty.range("segment_amount", 1, 4);
	public static final Property<StairsShape> STAIRS_SHAPE = EnumProperty.create("shape", StairsShape.class);
	public static final Property<RailShape> RAIL_SHAPE_STRAIGHT = EnumProperty.create(
		"shape", RailShape.class, RailShape::isStraight
	);
	public static final Property<RailShape> RAIL_SHAPE = EnumProperty.create("shape", RailShape.class);
	public static final Property<Boolean> SHORT = BooleanProperty.named("short");
	public static final Property<Boolean> SHRIEKING = BooleanProperty.named("shrieking");
	public static final Property<SideChain> SIDE_CHAIN_PART = EnumProperty.create("side_chain", SideChain.class);
	public static final Property<Boolean> SIGNAL_FIRE = BooleanProperty.named("signal_fire");
	public static final Property<Boolean> SLOT_0_OCCUPIED = BooleanProperty.named("slot_0_occupied");
	public static final Property<Boolean> SLOT_1_OCCUPIED = BooleanProperty.named("slot_1_occupied");
	public static final Property<Boolean> SLOT_2_OCCUPIED = BooleanProperty.named("slot_2_occupied");
	public static final Property<Boolean> SLOT_3_OCCUPIED = BooleanProperty.named("slot_3_occupied");
	public static final Property<Boolean> SLOT_4_OCCUPIED = BooleanProperty.named("slot_4_occupied");
	public static final Property<Boolean> SLOT_5_OCCUPIED = BooleanProperty.named("slot_5_occupied");
	public static final Property<Boolean> SNOWY = BooleanProperty.named("snowy");
	public static final Property<Boolean> SOUTH = BooleanProperty.named("south");
	public static final Property<RedstoneSide> SOUTH_REDSTONE = EnumProperty.create("south", RedstoneSide.class);
	public static final Property<WallSide> SOUTH_WALL = EnumProperty.create("south", WallSide.class);
	public static final Property<Integer> STAGE = IntegerProperty.range("stage", 0, 1);
	public static final Property<DripstoneThickness> SPELEOTHEM_THICKNESS = EnumProperty.create(
		"thickness", DripstoneThickness.class
	);
	public static final Property<Boolean> SUSPENDED = BooleanProperty.named("suspended");
	public static final Property<Tilt> TILT = EnumProperty.create("tilt", Tilt.class);
	public static final Property<Boolean> TIP = BooleanProperty.named("tip");
	public static final Property<TrialSpawnerState> TRIAL_SPAWNER_STATE = EnumProperty.create(
		"trial_spawner_state", TrialSpawnerState.class
	);
	public static final Property<Boolean> TRIGGERED = BooleanProperty.named("triggered");
	public static final Property<PistonType> PISTON_TYPE = EnumProperty.create("type", PistonType.class);
	public static final Property<ChestType> CHEST_TYPE = EnumProperty.create("type", ChestType.class);
	public static final Property<SlabType> SLAB_TYPE = EnumProperty.create("type", SlabType.class);
	public static final Property<Boolean> UNSTABLE = BooleanProperty.named("unstable");
	public static final Property<Boolean> UP = BooleanProperty.named("up");
	public static final Property<VaultState> VAULT_STATE = EnumProperty.create("vault_state", VaultState.class);
	public static final Property<Direction> VERTICAL_DIRECTION = EnumProperty.ordered(
		"vertical_direction", Direction.class, Direction.UP, Direction.DOWN
	);
	public static final Property<Boolean> WATERLOGGED = BooleanProperty.named("waterlogged");
	public static final Property<Boolean> WEST = BooleanProperty.named("west");
	public static final Property<RedstoneSide> WEST_REDSTONE = EnumProperty.create("west", RedstoneSide.class);
	public static final Property<WallSide> WEST_WALL = EnumProperty.create("west", WallSide.class);

	private BlockStateProperties() {
	}
}
