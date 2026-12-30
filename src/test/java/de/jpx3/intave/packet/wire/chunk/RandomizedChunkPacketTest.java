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

package de.jpx3.intave.packet.wire.chunk;

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.packet.contract.immutable.LightUpdatePacket;
import de.jpx3.intave.packet.contract.immutable.MapChunkBulkPacket;
import de.jpx3.intave.packet.contract.mutable.MutableLightUpdatePacket;
import de.jpx3.intave.packet.contract.mutable.MutableMapChunkBulkPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.ChunkBulkData;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.share.ChunkLightData;
import de.jpx3.intave.share.PalettedContainer;
import de.jpx3.intave.share.PalettedContainerType;
import de.jpx3.intave.share.ChunkSectionData;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.*;
import static de.jpx3.intave.share.PalettedContainerType.BLOCK_STATES;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

final class RandomizedChunkPacketTest {
	private enum Sky { OPEN, SHAFT, NONE }

	private static final byte[] DARK = new byte[2048];

	@TestFactory
	List<DynamicTest> randomizedColumns() {
		List<DynamicTest> tests = new ArrayList<>();
		for (int protocol : registry(CLIENTBOUND).supportedProtocolVersions()) {
			int[] states = dryStates(protocol);
			for (Sky sky : Sky.values()) {
				for (int sample = 0; sample < 2; sample++) {
					boolean full = protocol >= 755 || sample == 0;
					long seed = 307_000_000L + protocol * 10L + sky.ordinal() * 2 + sample;
					String name = "protocol " + protocol + (full ? " full " : " partial ") + sky + " seed " + seed;
					tests.add(dynamicTest(name, () -> checkColumn(protocol, new Random(seed), full, sky, states)));
				}
			}
		}
		return tests;
	}

	private void checkColumn(int protocol, Random random, boolean full, Sky sky, int[] states) {
		int x = random.nextInt(200001) - 100000, z = random.nextInt(200001) - 100000;
		BitSet mask = new BitSet();
		if (protocol < 757) {
			int count = 3 + random.nextInt(5);
			while (mask.cardinality() < count) mask.set(random.nextInt(16));
		} else {
			mask.set(0, sky == Sky.NONE ? 16 : 24);
		}

		List<ChunkSectionData> sections = new ArrayList<>();
		LightLayers sunlight = new LightLayers(), lamps = new LightLayers();
		for (int y = mask.nextSetBit(0); y >= 0; y = mask.nextSetBit(y + 1)) {
			int index = sections.size();
			PalettedContainer blocks = blocks(protocol, random, index, states);
			PalettedContainer biomes = protocol >= 757 ? biomes(protocol, random) : null;
			int nonAir = protocol < 477 ? -1 : (int) Arrays.stream(blocks.values()).filter(id -> id != 0).count();
			byte[] blockLight = index % 3 == 0 || index >= 6 ? DARK : falloff(random, false);
			byte[] skyLight = skylight(index, sky, random);
			if (protocol >= 477) {
				// Light mask bit zero belongs to the section below the column.
				lamps.add(y + 1, blockLight);
				if (skyLight != null) sunlight.add(y + 1, skyLight);
			}
			sections.add(new ChunkSectionData(nonAir, protocol >= 775 ? 0 : -1, blocks, biomes,
				protocol < 477 ? blockLight : null, protocol < 477 ? skyLight : null));
		}
		int[] columnBiomes = full && protocol < 573 ? random.ints(256, 0, 10).toArray() : new int[0];
		ChunkColumnData data = new ChunkColumnData(sections, columnBiomes);
		ChunkLightData light = new ChunkLightData(sunlight.mask.toLongArray(), lamps.mask.toLongArray(),
			sunlight.empty.toLongArray(), lamps.empty.toLongArray(), sunlight.updates, lamps.updates);

		MapChunkWirePacket.Base chunk = WirePackets.createPlayPacket(MAP_CHUNK, protocol);
		chunk.setChunkCoordinates(0, x, z);
		if (protocol < 755) chunk.setFullChunk(full);
		if (protocol < 757) chunk.setSectionMask(mask.toLongArray());
		if (full && protocol >= 573 && protocol < 757) chunk.setBiomeIds(random.ints(1024, 0, 10).toArray());
		chunk.setChunkData(data);
		if (protocol >= 757) chunk.setLightData(light);

		MapChunkWirePacket.Base decoded = roundTrip(CLIENTBOUND, MAP_CHUNK, protocol, out -> encodePayload(chunk, out));
		assertEquals(x, decoded.chunkX(0));
		assertEquals(z, decoded.chunkZ(0));
		assertEquals(full, decoded.fullChunk());
		assertArrayEquals(chunk.sectionMask(), decoded.sectionMask());
		assertArrayEquals(chunk.biomeIds(), decoded.biomeIds());
		assertArrayEquals(mask.stream().toArray(), decoded.chunkData().sections().stream().mapToInt(ChunkSectionData::relativeSectionY).toArray());
		checkData(data, decoded.chunkData());
		if (protocol >= 757) checkLight(light, decoded.lightData());

		if (protocol >= 477) checkLightUpdate(protocol, x, z, light);
		if (protocol < 107 && full) {
			checkBulk(protocol, sky != Sky.NONE, new ChunkBulkData(x, z, (int) mask.toLongArray()[0], data));
		}
	}

	private void checkLightUpdate(int protocol, int x, int z, ChunkLightData light) {
		MutableLightUpdatePacket update = WirePackets.createPlayPacket(LIGHT_UPDATE, protocol);
		update.setChunkCoordinates(0, x, z);
		update.setLightData(light);
		LightUpdatePacket result = roundTrip(CLIENTBOUND, LIGHT_UPDATE, protocol, out -> encodePayload(update, out));
		assertEquals(x, result.chunkX(0));
		assertEquals(z, result.chunkZ(0));
		checkLight(light, result.lightData());
	}

	private void checkBulk(int protocol, boolean sky, ChunkBulkData column) {
		MutableMapChunkBulkPacket bulk = WirePackets.createPlayPacket(MAP_CHUNK_BULK, protocol);
		bulk.setChunks(sky, List.of(column));
		MapChunkBulkPacket result = roundTrip(CLIENTBOUND, MAP_CHUNK_BULK, protocol, out -> encodePayload(bulk, out));
		assertEquals(sky, result.skyLight());
		assertEquals(column.x(), result.chunkX(0));
		assertEquals(column.z(), result.chunkZ(0));
		assertEquals(column.sectionMask(), result.chunks().get(0).sectionMask());
		assertArrayEquals(BitSet.valueOf(new long[] {column.sectionMask()}).stream().toArray(),
			result.chunkData(0).sections().stream().mapToInt(ChunkSectionData::relativeSectionY).toArray());
		checkData(column.data(), result.chunkData(0));
	}

	private int[] dryStates(int protocol) {
		BlockRegistry registry = Blocks.forProtocol(protocol);
		if (protocol < 393) {
			// Legacy IDs are sparse. Wool, stained glass, stained clay and carpet have all 16 colors.
			return IntStream.of(35, 95, 159, 171)
				.flatMap(id -> IntStream.range(0, 16).map(color -> (id << 4) | color))
				.map(id -> registry.stateId(registry.stateById(id))).toArray();
		}
		// Keep the section fluid count at zero, including on versions with waterlogged blocks.
		return IntStream.range(0, 512).mapToObj(registry::stateById)
			.filter(state -> !state.material().isLiquid())
			.filter(state -> !Boolean.TRUE.equals(state.property(WATERLOGGED)))
			.mapToInt(registry::stateId).toArray();
	}

	private PalettedContainer blocks(int protocol, Random random, int index, int[] states) {
		if (protocol >= 757 && index >= 6) return PalettedContainer.single(BLOCK_STATES, 0);
		if (protocol < 107 || index == 2) {
			int[] ids = random.ints(4096, 0, states.length).map(i -> states[i]).toArray();
			return PalettedContainer.direct(BLOCK_STATES, directBits(protocol), ids);
		}
		if (protocol < 477 && index == 1) {
			// A solid top layer packs to 0xff where the wrong sky-light layout probes a no-sky column (#307).
			int[] indices = random.ints(4096, 0, 16).toArray();
			Arrays.fill(indices, 4096 - 256, 4096, 15);
			return PalettedContainer.indirect(BLOCK_STATES, 4, Arrays.copyOf(states, 16), indices);
		}
		int bits = 4 + random.nextInt(protocol < 393 ? 3 : 5);
		int half = 1 << (bits - 1);
		int size = half + 1 + random.nextInt(half);
		int[] ids = Arrays.copyOf(states, size);
		return PalettedContainer.indirect(BLOCK_STATES, bits, ids, random.ints(4096, 0, size).toArray());
	}

	private int directBits(int protocol) {
		if (protocol < 107) return 16;
		if (protocol < 393) return 13;
		if (protocol < 735) return 14;
		return protocol < 777 ? 15 : 16;
	}

	private PalettedContainer biomes(int protocol, Random random) {
		PalettedContainerType kind = PalettedContainerType.biomesForProtocol(protocol);
		if (random.nextBoolean()) return PalettedContainer.single(kind, random.nextInt(8));
		int bits = protocol >= 778 ? 4 : 2;
		return PalettedContainer.indirect(kind, bits, new int[] {1, 2, 4, 5}, random.ints(kind.size(), 0, 4).toArray());
	}

	private byte[] skylight(int index, Sky sky, Random random) {
		if (sky == Sky.NONE) return null;
		if (sky == Sky.SHAFT && index == 0) return DARK;
		if (sky == Sky.SHAFT && index == 1) return falloff(random, true);
		byte[] light = new byte[2048];
		Arrays.fill(light, (byte) 0xff);
		return light;
	}

	private byte[] falloff(Random random, boolean sky) {
		int sourceX = random.nextInt(16), sourceZ = random.nextInt(16), sourceY = random.nextInt(16);
		byte[] light = new byte[2048];
		for (int i = 0; i < 4096; i++) {
			int x = i & 15, z = (i >> 4) & 15, y = i >> 8;
			// Direct sky travels down a shaft at level 15. Torch light attenuates in all three axes.
			int distance = Math.abs(x - sourceX) + Math.abs(z - sourceZ);
			int level = sky ? 15 - distance : 14 - distance - Math.abs(y - sourceY);
			light[i >> 1] |= (byte) (Math.max(0, level) << ((i & 1) * 4));
		}
		return light;
	}

	private static final class LightLayers {
		final BitSet mask = new BitSet(), empty = new BitSet();
		final List<byte[]> updates = new ArrayList<>();

		void add(int bit, byte[] light) {
			if (Arrays.equals(light, DARK)) {
				empty.set(bit);
			} else {
				mask.set(bit);
				updates.add(light);
			}
		}
	}

	private void checkData(ChunkColumnData expected, ChunkColumnData actual) {
		assertArrayEquals(expected.biomeIds(), actual.biomeIds());
		assertEquals(expected.sections().size(), actual.sections().size());
		for (int i = 0; i < expected.sections().size(); i++) {
			ChunkSectionData before = expected.sections().get(i), after = actual.sections().get(i);
			String label = "section " + i;
			assertEquals(before.nonAirCount(), after.nonAirCount(), label);
			assertEquals(before.fluidCount(), after.fluidCount(), label);
			assertArrayEquals(before.blockStates().values(), after.blockStates().values(), label);
			if (before.biomes() == null) assertNull(after.biomes(), label);
			else assertArrayEquals(before.biomes().values(), after.biomes().values(), label);
			assertArrayEquals(before.blockLight(), after.blockLight(), label);
			assertArrayEquals(before.skyLight(), after.skyLight(), label);
		}
	}

	private void checkLight(ChunkLightData expected, ChunkLightData actual) {
		assertArrayEquals(expected.skyMask(), actual.skyMask());
		assertArrayEquals(expected.blockMask(), actual.blockMask());
		assertArrayEquals(expected.emptySkyMask(), actual.emptySkyMask());
		assertArrayEquals(expected.emptyBlockMask(), actual.emptyBlockMask());
		assertArrayEquals(expected.skyUpdates().toArray(), actual.skyUpdates().toArray());
		assertArrayEquals(expected.blockUpdates().toArray(), actual.blockUpdates().toArray());
	}
}
