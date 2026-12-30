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

package de.jpx3.intave.block.inside;

import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;

import java.util.List;

public abstract class BlockInsideCheck {
	public abstract void checkInsideBlocks(
		User user,
		SimulationEnvironment environment,
		Motion motion,
		List<EntityMovement> movements
	);

	public boolean checkInsideBlocksAndWater(User user, SimulationEnvironment environment, Motion motion, List<EntityMovement> movements) {
		checkInsideBlocks(user, environment, motion, movements);
		return false;
	}

	protected final void applyBlockEffect(
		User user,
		SimulationEnvironment environment,
		Motion motion,
		BlockPosition blockPosition,
		Position movementFrom,
		boolean insideBlockOrTooFast
	) {
		BlockState state = user.blocks().stateAt(blockPosition);
		if (state.material().isAir()) {
			return;
		}
		applyBlockEffect(
			user, environment, motion, blockPosition,
			movementFrom, insideBlockOrTooFast, state
		);
	}

	protected final void applyBlockEffect(
		User user,
		SimulationEnvironment environment,
		Motion motion,
		BlockPosition blockPosition,
		Position movementFrom,
		boolean insideBlockOrTooFast,
		BlockState state
	) {
		Motion newMotion = state.block().entityInside(
			state, user.blocks(), blockPosition, environment,
			movementFrom, motion, insideBlockOrTooFast
		);
		if (newMotion != null) {
			motion.setTo(newMotion);
		}
	}

	protected final boolean intersectsEntityInsideShape(
		User user,
		SimulationEnvironment environment,
		BlockState state,
		BlockPosition blockPosition,
		Position from,
		Position to
	) {
		BlockShape shape = state.block().entityInsideCollisionShape(state, user.blocks(), blockPosition, environment)
			.toWorldSpace(blockPosition);
		return intersectsEntityInsideShape(user, environment, from, to, shape);
	}

	protected final boolean intersectsEntityInsideShape(
		User user,
		SimulationEnvironment environment,
		Position from,
		Position to,
		BlockShape shape
	) {
		if (shape.isCubic()) {
			return true;
		}
		BoundingBox fromBox = BoundingBox.fromPosition(user, environment, from);
		return fromBox.collidedAlongVector(to.subtractToMotion(from), shape);
	}
}
