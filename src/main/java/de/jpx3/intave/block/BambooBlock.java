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

import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.state.property.Property;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.ShiftedBlockShape;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BambooLeaves;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.share.BoundingBox.originFromX16;

public final class BambooBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(1.0F)
		.doesNotSuffocate()
		.offsetType(BlockProperties.OffsetType.XZ)
		.build();

	public static final Property<Integer> AGE = BlockStateProperties.AGE_1;
	public static final Property<BambooLeaves> LEAVES = BlockStateProperties.BAMBOO_LEAVES;
	public static final Property<Integer> STAGE = BlockStateProperties.STAGE;

	private final BlockShape smallShape;
	private final BlockShape largeShape;
	private final BlockShape collisionShape;

	static boolean appliesTo(Material material) {
		return material == Material.BAMBOO;
	}

	public BambooBlock(BlockProperties properties) {
		this(Material.BAMBOO, properties, new StateDefinition());
	}

	BambooBlock(Material material, StateDefinition definition) {
		this(material, PROPERTIES, definition);
	}

	private BambooBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
		smallShape = new ShiftedBlockShape(originFromX16(5, 0, 5, 11, 16, 11), properties);
		largeShape = new ShiftedBlockShape(originFromX16(3, 0, 3, 13, 16, 13), properties);
		collisionShape = new ShiftedBlockShape(originFromX16(6.5, 0, 6.5, 9.5, 16, 9.5), properties);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(AGE, LEAVES, STAGE);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return state.property(LEAVES) == BambooLeaves.LARGE ? largeShape : smallShape;
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return collisionShape;
	}
}
