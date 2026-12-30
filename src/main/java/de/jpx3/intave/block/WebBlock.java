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
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

public final class WebBlock extends Block {
	private static final RawVector3d MOTION_MULTIPLIER = new RawVector3d(0.25D, 0.05F, 0.25D);
	private static final RawVector3d WEAVING_MOTION_MULTIPLIER = new RawVector3d(0.5D, 0.25D, 0.5D);
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(4.0F)
		.requiresCorrectTool()
		.noCollision()
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.COBWEB;
	}

	WebBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public @Nullable Motion entityInside(
		BlockState state, World world, BlockPosition position,
		SimulationEnvironment environment, Position from, Motion motion, boolean insideBlockOrTooFast
	) {
		environment.setInWeb(true);
		User user = environment.user();
		if (user.protocolVersion() >= de.jpx3.intave.version.ProtocolVersions.VER_1_20_5) {
			boolean weaving = !environment.isInVehicle() && user.meta().abilities().potions().has(Effect.WEAVING);
			environment.setMotionMultiplier(weaving ? WEAVING_MOTION_MULTIPLIER : MOTION_MULTIPLIER);
		}
		environment.resetFallDistance();
		return null;
	}

}
