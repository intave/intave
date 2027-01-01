/*
 * Copyright 2027 Intave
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

import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_14;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_15;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16_2;

public final class SoulSandBlock extends Block {
	private static final BlockProperties BEFORE_1_14 = BlockProperties.builder().hardness(0.5F).build();
	private static final BlockProperties BEFORE_1_15 = BlockProperties.builder()
		.hardness(0.5F)
		.doesNotSuffocate()
		.build();
	private static final BlockProperties BEFORE_1_16 = BlockProperties.builder()
		.hardness(0.5F)
		.speedFactor(0.4F)
		.doesNotSuffocate()
		.build();
	private static final BlockProperties BEFORE_1_16_2 = BlockProperties.builder()
		.hardness(0.5F)
		.speedFactor(0.4F)
		.soulSpeedAffected()
		.doesNotSuffocate()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.5F)
		.speedFactor(0.4F)
		.soulSpeedAffected()
		.build();
	private static final BlockShape COLLISION = height(14);

	static boolean appliesTo(Material material) {
		return material == Material.SOUL_SAND;
	}

	SoulSandBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_14) {
			return BEFORE_1_14;
		}
		if (protocolVersion < VER_1_15) {
			return BEFORE_1_15;
		}
		if (protocolVersion < VER_1_16) {
			return BEFORE_1_16;
		}
		if (protocolVersion < VER_1_16_2) {
			return BEFORE_1_16_2;
		}
		return super.properties(protocolVersion);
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
		if (environment.user().protocolVersion() < VER_1_15) {
			return motion.copy().multiplyXZByFactor(0.4D);
		}
		return null;
	}

}
