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
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.shape.ShapeCacheBehavior;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.emptyShape;

public final class PowderSnowBlock extends Block {
	private static final MinecraftKey LEATHER_BOOTS = MinecraftKey.withDefaultNamespace("leather_boots");
	private static final BlockShape FALLING_SHAPE = BlockShapes.height(0.9F * 16.0);
	private static final RawVector3d MOTION_MULTIPLIER = new RawVector3d(0.9F, 1.5F, 0.9F);
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.25F)
		.doesNotSuffocate()
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.POWDER_SNOW;
	}

	PowderSnowBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return ShapeCacheBehavior.DYNAMIC;
	}

	@Override
	public BlockState drainedState(BlockState state) {
		return Blocks.AIR.defaultBlockState();
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return emptyShape();
	}

	@Override
	public BlockShape collisionShape(
		User user, BlockState state, World world, BlockPosition position, SimulationEnvironment environment
	) {
		if (environment.fallDistance() > 2.5) {
			return FALLING_SHAPE;
		}
		if (user != null && canWalkOnPowderSnow(user) && !environment.isSneaking()
			&& environment.verifiedLastPositionY() > position.getY() + 1.0D - (double) 1.0E-5F) {
			return BlockShapes.originCube();
		}
		return emptyShape();
	}

	public static boolean canWalkOnPowderSnow(User user) {
		return user.meta().inventory().hasEquipped(EquipmentSlot.FEET, LEATHER_BOOTS);
	}

	@Override
	public @Nullable Motion entityInside(
		BlockState state, World world, BlockPosition position,
		SimulationEnvironment environment, Position from, Motion motion, boolean insideBlockOrTooFast
	) {
		if (world.stateAt(environment.blockPosition()).block() == this) {
			environment.setMotionMultiplier(MOTION_MULTIPLIER);
		}
		return null;
	}

	@Override
	public BlockShape entityInsideCollisionShape(
		BlockState state, World world, BlockPosition position, SimulationEnvironment environment
	) {
		User user = environment.user();
		if (user.meta().protocol().powderSnowInsideShapeUsesCollisionContext()) {
			BlockShape collision = collisionShape(user, state, world, position, environment);
			if (!collision.isEmpty()) {
				return collision;
			}
		}
		return BlockShapes.originCube();
	}
}
