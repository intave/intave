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
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.block.shape.BlockShapes.rotateAll;
import static de.jpx3.intave.block.state.property.BlockStateProperties.EXTENDED;
import static de.jpx3.intave.block.state.property.BlockStateProperties.FACING;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_11;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16;

public final class PistonBaseBlock extends Block {
	private static final BlockProperties BEFORE_1_11 = BlockProperties.builder().hardness(0.5F).doesNotSuffocate().build();
	private static final BlockProperties BEFORE_1_16 = BlockProperties.builder().hardness(0.5F).build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(1.5F).build();
	private static final Map<Direction, BlockShape> EXTENDED_SHAPES = rotateAll(height(12));

	static boolean appliesTo(Material material) {
		return material == Material.STICKY_PISTON || material == Material.PISTON;
	}

	PistonBaseBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	public static PistonReaction reaction(BlockState state, int protocol) {
		Block block = state.block();
		if (block instanceof PistonBaseBlock) {
			return state.property(EXTENDED) ? PistonReaction.BLOCK : PistonReaction.NORMAL;
		}
		if (block instanceof GlazedTerracottaBlock) {
			return PistonReaction.PUSH_ONLY;
		}
		BlockProperties properties = block.properties(protocol);
		if (properties.hardness() < 0 || block instanceof ChestBlock || block instanceof AnvilBlock
			|| block instanceof SignBlock || block instanceof ShelfBlock) {
			return PistonReaction.BLOCK;
		}
		if (block instanceof ShulkerBoxBlock || block instanceof BedBlock || block instanceof DoorBlock
			|| block instanceof AbstractSkullBlock || block instanceof LeavesBlock || block instanceof CarpetBlock
			|| block instanceof FlowerPotBlock || block instanceof CandleBlock || block instanceof CandleCakeBlock) {
			return PistonReaction.DESTROY;
		}
		switch (state.material()) {
			case PISTON_HEAD:
			case MOVING_PISTON:
			case OBSIDIAN:
			case CRYING_OBSIDIAN:
			case RESPAWN_ANCHOR:
			case REINFORCED_DEEPSLATE:
			case CONDUIT:
			case FURNACE:
			case BLAST_FURNACE:
			case SMOKER:
			case BARREL:
			case HOPPER:
			case DISPENSER:
			case DROPPER:
			case BREWING_STAND:
			case BEACON:
			case ENCHANTING_TABLE:
			case ENDER_CHEST:
			case END_GATEWAY:
			case END_PORTAL:
			case NETHER_PORTAL:
			case JUKEBOX:
			case CAMPFIRE:
			case SOUL_CAMPFIRE:
			case CHISELED_BOOKSHELF:
			case BEEHIVE:
			case BEE_NEST:
			case CRAFTER:
			case SPAWNER:
			case TRIAL_SPAWNER:
			case VAULT:
			case LECTERN:
			case GRINDSTONE:
			case LODESTONE:
			case CREAKING_HEART:
			case DAYLIGHT_DETECTOR:
			case SCULK_SENSOR:
			case CALIBRATED_SCULK_SENSOR:
			case SCULK_CATALYST:
			case SCULK_SHRIEKER:
			case JIGSAW:
			case STRUCTURE_BLOCK:
			case COMMAND_BLOCK:
			case CHAIN_COMMAND_BLOCK:
			case REPEATING_COMMAND_BLOCK:
			case TEST_BLOCK:
			case TEST_INSTANCE_BLOCK:
				return PistonReaction.BLOCK;
			case COBWEB:
			case SNOW:
			case CACTUS:
			case SUSPICIOUS_SAND:
			case SUSPICIOUS_GRAVEL:
			case BAMBOO:
			case CAKE:
			case LADDER:
			case LANTERN:
			case SOUL_LANTERN:
			case SCAFFOLDING:
			case CARVED_PUMPKIN:
			case PUMPKIN:
			case JACK_O_LANTERN:
			case MELON:
			case SEA_PICKLE:
			case DRAGON_EGG:
			case LILY_PAD:
			case TURTLE_EGG:
			case CHORUS_PLANT:
			case CHORUS_FLOWER:
			case BELL:
			case MOSS_BLOCK:
			case PALE_MOSS_BLOCK:
			case BUDDING_AMETHYST:
			case DECORATED_POT:
			case POINTED_DRIPSTONE:
			case COCOA:
			case AZALEA:
			case FLOWERING_AZALEA:
			case BIG_DRIPLEAF:
			case BIG_DRIPLEAF_STEM:
				return PistonReaction.DESTROY;
			default:
				return properties.hasCollision() && !state.material().isReplaceable() ? PistonReaction.NORMAL : PistonReaction.DESTROY;
		}
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_11) {
			return BEFORE_1_11;
		}
		if (protocolVersion < VER_1_16) {
			return BEFORE_1_16;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(EXTENDED, false);
		builder.add(FACING, Direction.NORTH);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(FACING, Direction.getFront(metadata & 7))
			.withProperty(EXTENDED, (metadata & 8) != 0);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return state.property(EXTENDED) ? EXTENDED_SHAPES.get(state.property(FACING)) : originCube();
	}
}
