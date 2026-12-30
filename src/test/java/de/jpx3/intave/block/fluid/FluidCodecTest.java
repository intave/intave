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

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class FluidCodecTest {
	@Test
	void dryRoundTrips() {
		Fluid decoded = roundTrip(Dry.of());

		assertSame(Dry.of(), decoded);
		assertTrue(decoded.isDry());
	}

	@Test
	void waterRoundTrips() {
		Fluid decoded = roundTrip(Water.of(0.75F, 3, false));

		assertTrue(decoded.isOfWater());
		assertFalse(decoded.isOfLava());
		assertEquals(0.75F, decoded.height(), 0.0F);
		assertEquals(3, decoded.level());
		assertFalse(decoded.falling());
		assertFalse(decoded.isSource());
	}

	@Test
	void sourceWaterRoundTripsInTheExistingFluidLayout() {
		Fluid decoded = roundTrip(Water.of(0.8888889F, 0, false));

		assertTrue(decoded.isSource());
	}

	@Test
	void fallingLevelZeroWaterIsNotASource() {
		assertFalse(Water.of(1.0F, 0, true).isSource());
	}

	@Test
	void packetSourceStateUsesTheExistingSerializableRepresentation() {
		Fluid source = Blocks.get(Material.WATER).defaultBlockState().fluid();

		assertEquals(0, source.level());
		assertFalse(source.falling());
		assertTrue(roundTrip(source).isSource());
	}

	@Test
	void lavaRoundTrips() {
		Fluid decoded = roundTrip(Lava.of(0.5F, 8, true));

		assertTrue(decoded.isOfLava());
		assertFalse(decoded.isOfWater());
		assertEquals(0.5F, decoded.height(), 0.0F);
		assertEquals(8, decoded.level());
		assertTrue(decoded.falling());
		assertFalse(decoded.isSource());
	}

	@Test
	void unknownFluidTypeFails() {
		ByteBuf buffer = Unpooled.buffer();
		try {
			buffer.writeByte(255);

			assertThrows(IllegalStateException.class, () -> Fluid.STREAM_CODEC.decode(buffer));
		} finally {
			buffer.release();
		}
	}

	private static Fluid roundTrip(
		Fluid fluid
	) {
		ByteBuf buffer = Unpooled.buffer();
		try {
			Fluid.STREAM_CODEC.encode(buffer, fluid);
			return Fluid.STREAM_CODEC.decode(buffer);
		} finally {
			buffer.release();
		}
	}
}
