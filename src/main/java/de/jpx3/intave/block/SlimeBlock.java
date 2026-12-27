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
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.MoveMetric;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Motion;

public final class SlimeBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.friction(0.8F)
		.bounceRestitution(1.0F)
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.SLIME_BLOCK;
	}

	public SlimeBlock(BlockProperties properties) {
		super(Material.SLIME_BLOCK, properties);
	}

	SlimeBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public @Nullable Motion stepOn(BlockState state, BlockPosition position, SimulationEnvironment environment, Motion motion) {
		double verticalSpeed = Math.abs(motion.motionY());
		if (verticalSpeed < 0.1D && !environment.isSneaking()) {
			environment.activeTick(MoveMetric.SLIME_BLOCK);
			return motion.copy().multiplyXZByFactor(0.4D + verticalSpeed * 0.2D);
		}
		return null;
	}

	@Override
	public @Nullable Motion landed(BlockState state, BlockPosition position, SimulationEnvironment environment, Motion motion) {
		if (motion.motionY() < 0.0D && !environment.isSneaking()) {
			BlockProperties properties = properties(environment.user().protocolVersion());
			return motion.copy().multiplyYByFactor(-properties.bounceRestitution());
		}
		return null;
	}

	@Override
	public void fallenUpon(BlockState state, BlockPosition position, SimulationEnvironment environment) {
		if (!environment.isSneaking()) {
			environment.resetFallDistance();
		}
	}
}
