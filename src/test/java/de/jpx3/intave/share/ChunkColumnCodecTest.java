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

package de.jpx3.intave.share;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableMapChunkPacket;
import de.jpx3.intave.world.ChunkColumn;
import de.jpx3.intave.world.ChunkSection;
import de.jpx3.intave.world.PalettedContainer;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.*;
import static de.jpx3.intave.packet.wire.chunk.ChunkPacketFixtures.*;
import static de.jpx3.intave.world.PalettedContainerFixtures.withValue;
import static de.jpx3.intave.world.PalettedContainerType.BIOMES;
import static de.jpx3.intave.world.PalettedContainerType.BLOCK_STATES;
import static org.junit.jupiter.api.Assertions.*;

final class ChunkColumnCodecTest {
	@Test
	void protocol340RoundTripsWhenTheWrongSkyLightLayoutReadsAnOversizedVarInt() {
		byte[] fullLight = new byte[2048];
		Arrays.fill(fullLight, (byte) 0xff);
		for (boolean sky : new boolean[] {true, false}) {
			ByteBuf body = Unpooled.buffer();
			try {
				palette(body, 340, false);
				body.writeZero(2048); // block light
				// The wrong layout reads a palette from either sky light or packed indices, both all 0xff.
				if (sky) body.writeBytes(fullLight);
				body.writeByte(4).writeByte(16);
				for (int i = 0; i < 16; i++) body.writeByte(i);
				varInt(body, 256);
				for (int i = 0; i < 256; i++) body.writeLong(-1L); // every 4-bit index is 15
				body.writeZero(2048);
				if (sky) body.writeZero(2048);
				body.writeZero(256); // column biomes

				MutableMapChunkPacket packet = roundTrip(CLIENTBOUND, PacketType.Server.MAP_CHUNK, 340, output -> {
					output.writeInt(1).writeInt(0).writeBoolean(true).writeByte(3);
					varInt(output, body.readableBytes());
					output.writeBytes(body).writeByte(0); // no block entities
				});
				assertEquals(sky, packet.chunkData().skyLight());
				assertEquals(15, packet.chunkData().sections().get(1).blockStates().value(4095));
			} finally { body.release(); }
		}
	}

	@Test
	void protocol340RejectsOversizedVarIntInTheFirstPalette() {
		ByteBuf input = Unpooled.buffer();
		try {
			input.writeByte(9).writeByte(4).writeLong(-1L);
			assertThrows(RuntimeException.class, () -> ChunkColumn.streamCodec(340, 1, false).decode(input));
		} finally { input.release(); }
	}

	@Test
	void legacySkyLightAndColumnBiomeLayoutsRoundTripWithAndWithoutSkyLight() {
		for (int protocol : new int[] {47, 107, 110, 340, 393, 404, 477}) {
			for (boolean full : new boolean[] {false, true}) for (boolean sky : new boolean[] {false, true}) {
				MutableMapChunkPacket packet = roundTrip(CLIENTBOUND, PacketType.Server.MAP_CHUNK, protocol, output -> chunk(output, protocol, full, sky));
				ChunkColumn data = packet.chunkData();
				assertEquals(full ? 256 : 0, data.biomeIds().length);
				if (full) assertEquals(protocol < 393 ? 255 : 511, data.biomeIds()[255]);
				for (int i = 0; i < 2; i++) {
					ChunkSection section = data.sections().get(i);
					assertEquals(256, section.blockStates().value(16));
					if (protocol < 477) {
						assertEquals(0x12 + i, section.blockLight()[0]);
						if (sky) assertEquals(0x34 + i, section.skyLight()[0]);
						else assertNull(section.skyLight());
					} else {
						assertNull(section.blockLight());
						assertNull(section.skyLight());
					}
				}
			}
		}
	}

	@Test
	void paletteEditsAreEncodedThroughTheChunkPacket() {
		MutableMapChunkPacket packet = roundTrip(CLIENTBOUND, PacketType.Server.MAP_CHUNK, 770, output -> chunk(output, 770, true));
		ChunkSection previous = packet.chunkData().sections().get(0);
		PalettedContainer blocks = withValue(previous.blockStates(), 4095, 30000, 15);
		PalettedContainer biomes = withValue(previous.biomes(), 63, 300, 9);
		packet.setChunkData(new ChunkColumn(Collections.singletonList(new ChunkSection(previous.nonAirCount(), blocks, biomes))));
		ByteBuf output = Unpooled.buffer();
		try {
			encodePayload(packet, output);
			MutableMapChunkPacket decoded = decodePayload(packet.getClass(), output);
			assertFalse(output.isReadable());
			assertEquals(30000, decoded.chunkData().sections().get(0).blockStates().value(4095));
			assertEquals(300, decoded.chunkData().sections().get(0).biomes().value(63));
			assertNotEquals(30000, previous.blockStates().value(4095));
			assertTrue(packet.couldHaveBeenMutated());
		} finally { output.release(); }
	}

	@Test
	void zeroSectionChunksAndLegacyUnloadRemainDistinct() {
		ByteBuf input = Unpooled.buffer(), output = Unpooled.buffer();
		try {
			input.writeByte(0);
			StreamCodec<ByteBuf, ByteBuf, ChunkColumn> codec = ChunkColumn.streamCodec(47, 0, true);
			ChunkColumn unload = codec.decode(input);
			assertTrue(unload.sections().isEmpty());
			assertEquals(0, unload.biomeIds().length);
			codec.encode(output, unload);
			assertEquals(0, output.readUnsignedByte());
			output.clear();
			codec.encode(output, new ChunkColumn(Collections.emptyList(), new int[256]));
			assertEquals(256, codec.decode(output).biomeIds().length);
			assertFalse(output.isReadable());
		} finally {
			input.release();
			output.release();
		}
	}

	@Test
	void sectionCountsAndBoundedPayloadsRejectMissingTrailingAndTruncatedData() {
		ByteBuf input = Unpooled.buffer(), body = Unpooled.buffer();
		try {
			sectionData(body, 770, true, false);
			int validSize = body.readableBytes();
			varInt(input, validSize + 1);
			input.writeBytes(body, 0, validSize).writeByte(0);
			assertThrows(RuntimeException.class, () -> ChunkColumn.streamCodec(770, -1, true).decode(input));
			input.clear();
			varInt(input, validSize - 1);
			input.writeBytes(body, 0, validSize - 1);
			assertThrows(RuntimeException.class, () -> ChunkColumn.streamCodec(770, -1, true).decode(input));
			input.clear();
			varInt(input, validSize + 1);
			input.writeBytes(body, 0, validSize);
			assertThrows(IllegalArgumentException.class, () -> ChunkColumn.streamCodec(770, -1, true).decode(input));
			input.clear();
			varInt(input, ChunkColumn.MAX_BYTES + 1);
			assertThrows(IllegalArgumentException.class, () -> ChunkColumn.streamCodec(770, -1, true).decode(input));
			input.clear().writeByte(0);
			assertThrows(RuntimeException.class, () -> ChunkColumn.streamCodec(755, 1, true).decode(input));
			input.clear();
			assertThrows(IllegalArgumentException.class, () -> ChunkColumn.streamCodec(755, 1, true).encode(input, ChunkColumn.EMPTY));
		} finally {
			input.release();
			body.release();
		}
	}

	@Test
	void modernSectionsValidateCountsAndRequiredPalettes() {
		PalettedContainer blocks = PalettedContainer.uniform(BLOCK_STATES, 0), biomes = PalettedContainer.uniform(BIOMES, 1);
		ByteBuf input = Unpooled.buffer();
		try {
			StreamCodec<ByteBuf, ByteBuf, ChunkSection> codec = ChunkSection.streamCodec(774, false);
			codec.encode(input, new ChunkSection(8192, blocks, biomes));
			assertEquals(8192, codec.decode(input).nonAirCount());
			input.clear();
			assertThrows(IllegalArgumentException.class, () -> new ChunkSection(Short.MIN_VALUE, blocks, biomes));
			assertThrows(IllegalArgumentException.class, () -> new ChunkSection(0, -2, blocks, biomes, null, null));
			assertThrows(IllegalArgumentException.class, () -> new ChunkSection(8193, blocks, biomes));
			assertThrows(IllegalArgumentException.class, () -> new ChunkSection(8193, 0, blocks, biomes, null, null));
			assertThrows(IllegalArgumentException.class, () -> new ChunkSection(0, 4097, blocks, biomes, null, null));
			assertThrows(IllegalArgumentException.class, () -> codec.encode(input, new ChunkSection(-1, blocks, biomes)));
			assertThrows(IllegalArgumentException.class, () -> ChunkSection.streamCodec(775, false).encode(input, new ChunkSection(0, blocks, biomes)));
			input.clear();
			ChunkSection section = new ChunkSection(8192, 2, blocks, biomes, null, null);
			ChunkSection.streamCodec(775, false).encode(input, section);
			assertEquals(8192, input.getUnsignedShort(0));
			assertEquals(2, input.getUnsignedShort(2));
			ChunkSection decoded = ChunkSection.streamCodec(775, false).decode(input);
			assertEquals(8192, decoded.nonAirCount());
			assertEquals(2, decoded.fluidCount());
			assertFalse(input.isReadable());
			input.clear();
			assertThrows(NullPointerException.class, () -> ChunkSection.streamCodec(770, false).encode(input, new ChunkSection(0, blocks, null)));
		} finally { input.release(); }
	}

	@Test
	void sectionAndBiomeCollectionsDoNotExposeMutableState() {
		byte[] light = new byte[2048];
		light[0] = 12;
		ChunkSection section = new ChunkSection(-1, -1, PalettedContainer.uniform(BLOCK_STATES, 1), null, light, null);
		light[0] = 99;
		section.blockLight()[0] = 99;
		assertEquals(12, section.blockLight()[0]);
		int[] biomes = new int[256];
		biomes[0] = 7;
		ChunkColumn data = new ChunkColumn(Collections.singletonList(section), biomes);
		biomes[0] = 99;
		data.biomeIds()[0] = 99;
		assertEquals(7, data.biomeIds()[0]);
		assertThrows(UnsupportedOperationException.class, () -> data.sections().clear());
		assertThrows(IllegalArgumentException.class, () -> new ChunkColumn(Collections.emptyList(), new int[255]));
	}
}

