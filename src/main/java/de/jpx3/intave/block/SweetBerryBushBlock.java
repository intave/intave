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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.block.state.property.BlockStateProperties.AGE_3;

public final class SweetBerryBushBlock extends Block {
	private static final RawVector3d MOTION_MULTIPLIER = new RawVector3d(0.8F, 0.75D, 0.8F);
	private static final BlockShape SAPLING = column(10, 0, 8);
	private static final BlockShape BUSH = column(14, 0, 16);

	static boolean appliesTo(Material material) {
		return material == Material.SWEET_BERRY_BUSH;
	}

	SweetBerryBushBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.NO_COLLISION, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(AGE_3, 0);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		switch (state.property(AGE_3)) {
			case 0: return SAPLING;
			case 3: return originCube();
			default: return BUSH;
		}
	}

	@Override
	public @Nullable Motion entityInside(
		BlockState state, World world, BlockPosition position,
		SimulationEnvironment environment, Position from, Motion motion, boolean insideBlockOrTooFast
	) {
		environment.setMotionMultiplier(MOTION_MULTIPLIER);
		return null;
	}

}
