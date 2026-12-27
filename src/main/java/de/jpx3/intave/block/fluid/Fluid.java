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

package de.jpx3.intave.block.fluid;

import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.physics.BlockProperties;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.user.User;
import io.netty.buffer.ByteBuf;
import org.bukkit.Material;

public interface Fluid {
	StreamCodec<ByteBuf, ByteBuf, Fluid> STREAM_CODEC = StreamCodec.dispatchBuilder(Fluid.class, ByteBufStreamCodecs.UNSIGNED_BYTE)
		.subtype(1, Dry.class, () -> Dry.STREAM_CODEC)
		.subtype(2, Water.class, () -> Water.STREAM_CODEC)
		.subtype(3, Lava.class, () -> Lava.STREAM_CODEC)
		.build();

	static Fluid dry() {
		return Dry.of();
	}

	boolean isDry();

	boolean isOfWater();

	boolean isOfLava();

	float height();

	default float heightAt(User user, int x, int y, int z) {
		return similarTo(VolatileBlockAccess.fluidAccess(user, x, y + 1, z)) ? 1.0F : height();
	}

	default float heightForCamera(User user, int x, int y, int z) {
		if (isSource()) {
			int aboveY = y + 1;
			Material type = VolatileBlockAccess.typeAccess(user, x, aboveY, z);
			BlockShape shape = VolatileBlockAccess.collisionShapeAccess(user, x, aboveY, z);
			if (BlockProperties.hasSturdyDownFace(type, shape.normalized(x, aboveY, z))) return 1.0F;
		}
		return heightAt(user, x, y, z);
	}

	int level();

	boolean falling();

	boolean isSource();

	default boolean affectsFlow(Fluid other) {
		return other.isDry() || other.similarTo(this);
	}

	default boolean similarTo(Fluid other) {
		return isOfWater() == other.isOfWater() && isOfLava() == other.isOfLava();
	}
}
