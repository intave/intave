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

import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.ShapeCacheBehavior;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Half;
import de.jpx3.intave.share.RedstoneSide;
import de.jpx3.intave.share.SlabType;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_11;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public final class RedstoneWireBlock extends Block {
	private static final BlockShape FLAT = height(1);
	private static final BlockShape SIDE = box(3, 0, 0, 13, 1, 3);
	private static final BlockShape CLIMB = merge(SIDE, box(3, 1, 0, 13, 16, 1));
	private static final HorizontalShapes SHAPES = new HorizontalShapes(column(10, 0, 1), SIDE, CLIMB);
	private static final HorizontalShapes LEGACY = new HorizontalShapes(RedstoneWireBlock::legacyShape);

	static boolean appliesTo(Material material) {
		return material == Material.REDSTONE_WIRE;
	}

	RedstoneWireBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.NO_COLLISION, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return protocolVersion >= VER_1_9 && protocolVersion < VER_1_13 ? ShapeCacheBehavior.NEIGHBORS : ShapeCacheBehavior.STATE;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(EAST_REDSTONE, RedstoneSide.NONE);
		builder.add(NORTH_REDSTONE, RedstoneSide.NONE);
		builder.add(POWER, 0);
		builder.add(SOUTH_REDSTONE, RedstoneSide.NONE);
		builder.add(WEST_REDSTONE, RedstoneSide.NONE);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(POWER, metadata);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		if (protocol < VER_1_9) {
			return FLAT;
		}
		if (protocol < VER_1_13) {
			return LEGACY.get(
				connectsTo(user, world, position, Direction.NORTH),
				connectsTo(user, world, position, Direction.EAST),
				connectsTo(user, world, position, Direction.SOUTH),
				connectsTo(user, world, position, Direction.WEST)
			);
		}
		RedstoneSide north = state.property(NORTH_REDSTONE);
		RedstoneSide east = state.property(EAST_REDSTONE);
		RedstoneSide south = state.property(SOUTH_REDSTONE);
		RedstoneSide west = state.property(WEST_REDSTONE);
		if (protocol < VER_1_16) {
			return LEGACY.get(
				north != RedstoneSide.NONE, east != RedstoneSide.NONE, south != RedstoneSide.NONE, west != RedstoneSide.NONE
			);
		}
		return SHAPES.get(arm(north), arm(east), arm(south), arm(west));
	}

	private static int arm(RedstoneSide side) {
		if (side == RedstoneSide.UP) {
			return 2;
		}
		return side == RedstoneSide.SIDE ? 1 : 0;
	}

	private static BlockShape legacyShape(boolean north, boolean east, boolean south, boolean west) {
		if (!north && !south && (east || west)) {
			return box(0, 0, 3, 16, 1, 13);
		}
		if (!east && !west && (north || south)) {
			return box(3, 0, 0, 13, 1, 16);
		}
		return box(west ? 0 : 3, 0, north ? 0 : 3, east ? 16 : 13, 1, south ? 16 : 13);
	}

	private static boolean connectsTo(User user, World world, BlockPosition position, Direction side) {
		BlockPosition adjacent = position.offset(side);
		BlockState neighbor = world.stateAt(adjacent);
		if (connectsDirectly(neighbor, side)) {
			return true;
		}
		boolean below = world.stateAt(adjacent.down()).material() == Material.REDSTONE_WIRE;
		boolean above = world.stateAt(adjacent.up()).material() == Material.REDSTONE_WIRE;
		if (!below && !above) {
			return false;
		}
		boolean conductor = isConductor(user, neighbor, world, adjacent);
		if (below && !conductor) {
			return true;
		}
		if (!above || (!conductor && !supportsWire(neighbor, user.protocolVersion()))) {
			return false;
		}
		BlockPosition overhead = position.up();
		return !isConductor(user, world.stateAt(overhead), world, overhead);
	}

	private static boolean connectsDirectly(BlockState neighbor, Direction side) {
		Block block = neighbor.block();
		if (block instanceof RepeaterBlock) {
			return neighbor.property(HORIZONTAL_FACING).axis() == side.axis();
		}
		if (block instanceof ObserverBlock) {
			return neighbor.property(FACING) == side;
		}
		return block instanceof RedstoneWireBlock || block instanceof ComparatorBlock || block instanceof PoweredBlock
			|| block instanceof LeverBlock || block instanceof RedstoneTorchBlock || block instanceof RedstoneWallTorchBlock
			|| block instanceof ButtonBlock || block instanceof PressurePlateBlock || block instanceof WeightedPressurePlateBlock
			|| block instanceof DetectorRailBlock || block instanceof DaylightDetectorBlock
			|| block instanceof TrappedChestBlock || block instanceof TripWireHookBlock;
	}

	private static boolean isConductor(User user, BlockState state, World world, BlockPosition position) {
		Block block = state.block();
		if (block instanceof HalfTransparentBlock || block instanceof IceBlock || block instanceof LeavesBlock
			|| block instanceof BeaconBlock || block instanceof ChorusFlowerBlock || block instanceof FarmlandBlock
			|| block instanceof PistonBaseBlock || block instanceof ShulkerBoxBlock || block instanceof ObserverBlock
			|| block instanceof PoweredBlock || block instanceof TntBlock || state.material() == Material.GLOWSTONE
			|| state.material() == Material.SEA_LANTERN) {
			return false;
		}
		return block instanceof SoulSandBlock || state.collisionShape(user, world, position).isCubic();
	}

	// Older clients also let wire climb onto some blocks that do not conduct redstone.
	private static boolean supportsWire(BlockState state, int protocol) {
		Block block = state.block();
		if (block instanceof SlabBlock) {
			return state.property(SLAB_TYPE) == SlabType.TOP;
		}
		if (block instanceof StairBlock) {
			return state.property(HALF) == Half.TOP;
		}
		if (block instanceof PistonBaseBlock) {
			return !state.property(EXTENDED) || state.property(FACING) == Direction.DOWN;
		}
		if (block instanceof PistonHeadBlock) {
			return state.property(FACING) == Direction.UP;
		}
		if (block instanceof SnowLayerBlock) {
			return state.property(LAYERS) == (protocol < VER_1_11 ? 7 : 8);
		}
		return block instanceof HopperBlock || block instanceof ObserverBlock || state.material() == Material.GLOWSTONE;
	}
}
