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
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.column;

public final class HoneyBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.speedFactor(0.4F)
		.jumpFactor(0.5F)
		.suppressesBounce()
		.doesNotSuffocate()
		.build();
	private static final BlockShape COLLISION = column(14, 0, 15);

	static boolean appliesTo(Material material) {
		return material == Material.HONEY_BLOCK;
	}

	HoneyBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return COLLISION;
	}

	@Override
	public @Nullable Motion entityInside(
		BlockState state, World world, BlockPosition position,
		SimulationEnvironment environment, Position from, Motion motion, boolean insideBlockOrTooFast
	) {
		boolean afterGravity = environment.user().meta().protocol().newBlockEntityIntersectionLogic();
		double vertical = afterGravity ? getOldDeltaY(motion.motionY) : motion.motionY;
		if (isSliding(environment, position, vertical)) {
			return updateMovement(environment, motion.motionX, vertical, motion.motionZ, afterGravity);
		}
		return null;
	}

	private static double getOldDeltaY(double deltaY) {
		return deltaY / 0.98F + 0.08D;
	}

	private static double getNewDeltaY(double deltaY) {
		return (deltaY - 0.08D) * 0.98F;
	}

	private boolean isSliding(
		SimulationEnvironment environment,
		BlockPosition blockPos, double motionY
	) {
		if (environment.onGround()) {
			return false;
		} else if (environment.positionY() > blockPos.getY() + 0.9375D - 1.0E-7D) {
			return false;
		} else if (motionY >= -0.08D) {
			return false;
		} else {
			double d0 = Math.abs(blockPos.getX() + 0.5D - environment.positionX());
			double d1 = Math.abs(blockPos.getZ() + 0.5D - environment.positionZ());
			double d2 = 0.4375D + (double) (environment.width() / 2.0F);
			return d0 + 1.0E-7D > d2 || d1 + 1.0E-7D > d2;
		}
	}

	private Motion updateMovement(
		SimulationEnvironment environment,
		double motionX, double motionY, double motionZ,
		boolean blockEffectsAfterGravity
	) {
		double throttledMotionY = blockEffectsAfterGravity
			? getNewDeltaY(-0.05D)
			: -0.05D;
		Motion updatedMotion;
		if (motionY < -0.13D) {
			double d0 = -0.05D / motionY;
			updatedMotion = new Motion(motionX * d0, throttledMotionY, motionZ * d0);
		} else {
			updatedMotion = new Motion(motionX, throttledMotionY, motionZ);
		}
		environment.resetFallDistance();
		return updatedMotion;
	}
}
