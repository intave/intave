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

import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.share.ChunkLightData;
import de.jpx3.intave.share.PalettedContainer;
import de.jpx3.intave.share.ChunkSectionData;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.CHUNK_BATCH_RECEIVED;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

final class ChunkPacketClientParityTest {
	private static final List<PacketType> TYPES = List.of(MAP_CHUNK, MAP_CHUNK_BULK, UNLOAD_CHUNK, LIGHT_UPDATE,
		CHUNKS_BIOMES, CHUNK_BATCH_START, CHUNK_BATCH_FINISHED, CHUNK_BATCH_RECEIVED);

	// Each reference client supplies the same packet IDs and layouts for the listed protocols.
	private record Client(String version, int... protocols) {}

	private static final List<Client> CLIENTS = List.of(
		new Client("1.7.10", 5),
		new Client("1.8.9", 47),
		new Client("1.9", 107, 108, 109),
		new Client("1.9.4", 110),
		new Client("1.10.2", 210),
		new Client("1.11.2", 315, 316),
		new Client("1.12.2", 335, 338, 340),
		new Client("1.13.2", 393, 401, 404),
		new Client("1.14.4", 477, 480, 485, 490, 498),
		new Client("1.15.2", 573, 575, 578),
		new Client("1.16.1", 735, 736),
		new Client("1.16.5", 751, 753, 754),
		new Client("1.17.1", 755, 756),
		new Client("1.18.2", 757, 758),
		new Client("1.19", 759),
		new Client("1.19.2", 760),
		new Client("1.19.3", 761),
		new Client("1.19.4", 762),
		new Client("1.20.1", 763),
		new Client("1.20.2", 764),
		new Client("1.20.4", 765),
		new Client("1.20.6", 766),
		new Client("1.21.1", 767),
		new Client("1.21.3", 768),
		new Client("1.21.4", 769),
		new Client("1.21.5", 770),
		new Client("1.21.6", 771),
		new Client("1.21.8", 772),
		new Client("1.21.10", 773),
		new Client("1.21.11", 774),
		new Client("26.1.2", 775),
		new Client("26.2", 776),
		new Client("26.3", 777),
		new Client("26.4", 778, 779)
	);

	@TestFactory
	List<DynamicTest> matchesClientPackets() throws IOException {
		Map<String, byte[]> frames = clientFrames("chunk-clients.zip");
		Set<Integer> covered = new HashSet<>();
		List<DynamicTest> tests = new ArrayList<>();
		// The reference archive starts at 1.8. Build the two 1.7 frames independently from
		// the pre-palette layout, including the bulk packet's trailing column headers.
		frames.put("1.7.10/MAP_CHUNK.bin", legacyFrame(MAP_CHUNK));
		frames.put("1.7.10/MAP_CHUNK_BULK.bin", legacyFrame(MAP_CHUNK_BULK));
		for (Client client : CLIENTS) {
			for (int protocol : client.protocols()) {
				assertTrue(covered.add(protocol), "Duplicate protocol " + protocol);
				for (PacketType type : TYPES) {
					String name = client.version() + " protocol " + protocol + " " + type;
					byte[] frame = frames.get(client.version() + "/" + type.registryName() + ".bin");
					if (frame == null) {
						assertEquals(-1, registry(type.direction()).idOf(PLAY, type, protocol), "Missing client frame for " + name);
						continue;
					}
					tests.add(dynamicTest(name, () -> checkPacket(protocol, type, frame)));
				}
			}
		}
		assertEquals(registry(CLIENTBOUND).supportedProtocolVersions(), covered);
		assertEquals(registry(SERVERBOUND).supportedProtocolVersions(), covered);
		return tests;
	}

	// Each row represents client inputs that differ in exactly one byte. The width is the
	// storage width observed after reading the section, independent of the original header.
	private record Headers(int offset, int first, int last, int width) {}

	@TestFactory
	List<DynamicTest> preservesEverySignedSectionCounter() {
		List<DynamicTest> tests = new ArrayList<>();
		for (int protocol : registry(CLIENTBOUND).supportedProtocolVersions()) {
			if (protocol < 477) continue;
			tests.add(dynamicTest("protocol " + protocol + " signed section counters", () -> {
				var codec = ChunkSectionData.streamCodec(protocol, false);
				ByteBuf input = Unpooled.buffer(), output = Unpooled.buffer();
				try {
					input.writeShort(0);
					if (protocol >= 775) input.writeShort(0);
					if (protocol < 757) {
						input.writeByte(4).writeByte(16);
						for (int id = 0; id < 16; id++) input.writeByte(id);
						input.writeByte(0x80).writeByte(2).writeZero(2048); // 256 longs
					} else {
						input.writeZero(protocol < 770 ? 6 : 4); // two single-value palettes
					}
					for (int count = Short.MIN_VALUE; count <= Short.MAX_VALUE; count++) {
						input.readerIndex(0).setShort(0, count);
						if (protocol >= 775) input.setShort(2, ~count);
						ChunkSectionData section = codec.decode(input);
						assertFalse(input.isReadable());
						assertEquals(count, section.nonAirCount());
						assertEquals(protocol >= 775, section.hasFluidCount());
						assertEquals(protocol >= 775 ? ~count : -1, section.fluidCount());
						codec.encode(output.clear(), section);
						assertEquals(input.readerIndex(0), output);
					}
				} finally {
					output.release();
					input.release();
				}
			}));
		}
		return tests;
	}

	@TestFactory
	List<DynamicTest> acceptsClientInputs() throws IOException {
		Map<String, byte[]> frames = clientFrames("chunk-client-inputs.zip");
		Map<String, Headers> headers = new HashMap<>();
		String index = new String(frames.remove("headers.tsv"), StandardCharsets.US_ASCII);
		for (String row : index.lines().toList()) {
			String[] fields = row.split("\t");
			assertTrue(frames.containsKey(fields[0]), row);
			assertNull(headers.put(fields[0], new Headers(Integer.parseInt(fields[1]), Integer.parseInt(fields[2]),
				Integer.parseInt(fields[3]), Integer.parseInt(fields[4]))), row);
		}
		List<DynamicTest> tests = new ArrayList<>();
		for (Client client : CLIENTS) {
			for (int protocol : client.protocols()) {
				for (PacketType type : TYPES) {
					String prefix = client.version() + "/" + type.registryName() + "/";
					List<String> paths = frames.keySet().stream().filter(path -> path.startsWith(prefix)).sorted().toList();
					assertEquals(registry(type.direction()).idOf(PLAY, type, protocol) >= 0, !paths.isEmpty(), prefix);
					if (paths.isEmpty()) continue;
					String label = client.version() + " protocol " + protocol + " " + type;
					tests.add(dynamicTest(label + " reader", () -> {
						Class<? extends Packet> implementation = WirePackets.createPlayPacket(type, protocol).getClass();
						BitSet blocks = new BitSet(), biomes = new BitSet();
						for (String path : paths) {
							String name = path.substring(prefix.length(), path.length() - 4);
							byte[] bytes = frames.get(path);
							Headers range = headers.get(path);
							if (range == null) {
								checkInput(implementation, protocol, name, bytes, null);
								continue;
							}
							BitSet seen = name.startsWith("block") ? blocks : biomes;
							byte[] variant = bytes.clone();
							assertEquals(range.first(), variant[range.offset()] & 255, path);
							for (int header = range.first(); header <= range.last(); header++) {
								assertFalse(seen.get(header), path);
								seen.set(header);
								variant[range.offset()] = (byte) header;
								checkInput(implementation, protocol, name, variant, range);
							}
						}
						assertEquals(type == MAP_CHUNK && protocol >= 107 ? 256 : 0, blocks.cardinality());
						assertEquals(type == CHUNKS_BIOMES || type == MAP_CHUNK && protocol >= 757 ? 256 : 0, biomes.cardinality());
					}));
				}
			}
		}
		return tests;
	}

	private void checkInput(Class<? extends Packet> implementation, int protocol, String name, byte[] bytes, Headers range) {
		ByteBuf input = Unpooled.wrappedBuffer(bytes);
		ByteBuf output = Unpooled.buffer();
		try {
			if (name.equals("rejectNullHeight")) {
				assertThrows(IllegalArgumentException.class, () -> decodePayload(implementation, input));
				return;
			}
			Packet packet = decodePayload(implementation, input);
			assertFalse(input.isReadable(), "Incomplete payload read");
			checkFields(packet, protocol, name, range);
			encodePayload(packet, output);
			// A reader can accept noncanonical VarInts, booleans, bit sets or zlib streams.
			// Verify the meaning again after encoding, even when the bytes change.
			if (range != null || name.startsWith("count")) {
				assertEquals(input.readerIndex(0), output);
			} else {
				checkFields(decodePayload(implementation, output), protocol, name, null);
				assertFalse(output.isReadable());
			}
		} catch (RuntimeException | AssertionError failure) {
			String header = range == null ? "" : " header " + (bytes[range.offset()] & 255);
			throw new AssertionError(name + header, failure);
		} finally {
			output.release();
			input.release();
		}
	}

	private void checkFields(Packet packet, int protocol, String name, Headers range) {
		if (range != null) {
			PalettedContainer palette;
			if (packet instanceof ChunksBiomesPacket update) {
				assertEquals(2, update.chunks().get(0).sections().size());
				palette = update.chunks().get(0).sections().get(0);
			} else {
				List<ChunkSectionData> sections = ((MapChunkPacket) packet).chunkData().sections();
				assertEquals(2, sections.size());
				ChunkSectionData first = sections.get(0);
				assertEquals(-1, first.nonAirCount());
				if (protocol >= 775) assertEquals(4097, first.fluidCount());
				palette = name.startsWith("block") ? first.blockStates() : first.biomes();
			}
			assertEquals(range.width(), palette.bitsPerEntry());
			boolean direct = range.first() > (palette.size() == 64 ? 3 : 8) && !(protocol < 757 && range.first() >= 128);
			assertEquals(direct, palette.direct());
			int scale = protocol < 393 ? 16 : 1;
			assertEquals(direct || range.width() == 0 ? 1 : 2 * scale, palette.value(0));
			assertEquals(direct ? 0 : scale, palette.value(1));
			assertEquals(palette.value(0), palette.value(2));
			assertEquals(palette.value(1), palette.value(palette.size() - 1));
		} else if (protocol < 107) {
			String[] parts = name.split("-");
			ChunkColumnData data = ((ChunkLoad) packet).chunkData(0);
			assertEquals(parts[0].equals("1"), data.skyLight());
			assertEquals(Integer.parseInt(parts[1]), data.sections().size());
			assertEquals(parts.length == 2 || parts[2].equals("1") ? 256 : 0, data.biomeIds().length);
			assertEquals(protocol == 5 ? 0x3001 : 1, data.sections().get(0).blockStates().value(0));
			assertEquals(protocol == 5 ? 0x4002 : 1, data.sections().get(0).blockStates().value(1));
		} else if (packet instanceof MapChunkWirePacket.Base chunk) {
			assertEquals(2, chunk.chunkData().sections().size());
			if (name.startsWith("count")) {
				int count = Integer.parseInt(name.substring(5));
				ChunkSectionData first = chunk.chunkData().sections().get(0);
				assertEquals(count, first.nonAirCount());
				assertEquals(protocol >= 775 ? ~count : -1, first.fluidCount());
			} else if (name.equals("repeatedHeight")) {
				assertArrayEquals(new long[] {0x1122334455667788L}, chunk.heightmaps().get(1));
			} else if (name.equals("nullHeight")) {
				assertNull(chunk.heightmapTag());
			} else if (name.equals("nullEntity")) {
				assertNull(protocol < 757 ? chunk.blockEntityTags().get(0) : chunk.blockEntities().get(0).tag());
			} else {
				assertTrue(chunk.fullChunk());
			}
		} else if (packet instanceof LightUpdatePacket light) {
			List<byte[]> updates = light.lightData().skyUpdates();
			if (name.equals("empty")) assertTrue(updates.isEmpty());
			else assertEquals(name.equals("padding") ? 2048 : Integer.parseInt(name.substring(4)), updates.get(0).length);
		} else if (packet instanceof ChunksBiomesPacket biomes) {
			assertEquals(name.equals("empty") ? 0 : 2, biomes.chunkCount());
		} else if (packet instanceof UnloadChunkPacket unload) {
			assertEquals(protocol >= 764 ? Integer.MAX_VALUE : Integer.MIN_VALUE, unload.chunkX(0));
			assertEquals(~unload.chunkX(0), unload.chunkZ(0));
		} else if (packet instanceof ChunkBatchFinishedPacket finished) {
			assertEquals(name.equals("overlong") ? 1 : Integer.parseInt(name), finished.batchSize());
		} else if (packet instanceof ChunkBatchReceivedPacket received) {
			assertEquals(Integer.parseUnsignedInt(name), Float.floatToRawIntBits(received.desiredChunksPerTick()));
		} else {
			assertInstanceOf(ChunkBatchStartPacket.class, packet);
		}
	}

	private byte[] legacyFrame(PacketType type) throws IOException {
		boolean bulk = type == MAP_CHUNK_BULK;
		var compressed = new java.io.ByteArrayOutputStream();
		try (var zlib = new java.util.zip.DeflaterOutputStream(compressed)) {
			for (int i = 0; i < 4096; i++) zlib.write(i % 17 + 1);
			zlib.write(repeated(4096, 1));
			zlib.write(new byte[4096]);
			zlib.write(repeated(4096, 0x12));
			zlib.write(repeated(4096, 0x35));
			zlib.write(repeated(256, 255));
			if (bulk) zlib.write(repeated(256, 1));
		}
		ByteBuf frame = Unpooled.buffer();
		try {
			if (bulk) {
				frame.writeByte(0x26).writeShort(2).writeInt(compressed.size()).writeBoolean(true).writeBytes(compressed.toByteArray());
				frame.writeInt(-17).writeInt(261).writeShort(0x8001).writeShort(0);
				frame.writeInt(15).writeInt(-13).writeShort(0).writeShort(0);
			} else {
				frame.writeByte(0x21).writeInt(-17).writeInt(261).writeBoolean(true).writeShort(0x8001).writeShort(0);
				frame.writeInt(compressed.size()).writeBytes(compressed.toByteArray());
			}
			return io.netty.buffer.ByteBufUtil.getBytes(frame);
		} finally {
			frame.release();
		}
	}

	private byte[] repeated(int length, int value) {
		byte[] result = new byte[length];
		java.util.Arrays.fill(result, (byte) value);
		return result;
	}

	private Map<String, byte[]> clientFrames(String archive) throws IOException {
		InputStream resource = getClass().getResourceAsStream("/packets/" + archive);
		assertNotNull(resource);
		Map<String, byte[]> frames = new HashMap<>();
		try (ZipInputStream zip = new ZipInputStream(resource)) {
			for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
				assertNull(frames.put(entry.getName(), zip.readAllBytes()), entry.getName());
			}
		}
		return frames;
	}

	private void checkPacket(int protocol, PacketType type, byte[] frame) {
		Packet packet;
		ByteBuf input = Unpooled.wrappedBuffer(frame);
		try {
			assertEquals(VARINT.decode(input), registry(type.direction()).idOf(PLAY, type, protocol), "Client packet ID");
			packet = roundTrip(type.direction(), type, protocol, output -> output.writeBytes(input));
		} finally {
			input.release();
		}
		if (packet instanceof ChunkAddressed chunk) {
			assertEquals(type == MAP_CHUNK_BULK ? 2 : 1, chunk.chunkCount());
			assertEquals(-17, chunk.chunkX(0));
			assertEquals(261, chunk.chunkZ(0));
		}
		if (packet instanceof MapChunkWirePacket.Base chunk) {
			checkMapChunk(protocol, chunk);
		} else if (packet instanceof MapChunkBulkPacket bulk) {
			assertTrue(bulk.skyLight());
			assertEquals(0x8001, bulk.chunks().get(0).sectionMask());
			checkSections(protocol, bulk.chunkData(0));
			assertEquals(15, bulk.chunkX(1));
			assertEquals(-13, bulk.chunkZ(1));
			assertTrue(bulk.chunkData(1).sections().isEmpty());
			assertEquals(1, bulk.chunkData(1).biomeIds()[255]);
		} else if (packet instanceof LightUpdatePacket light) {
			checkLight(light.lightData());
		} else if (packet instanceof ChunksBiomesPacket biomes) {
			List<PalettedContainer> sections = biomes.chunks().get(0).sections();
			assertEquals(2, sections.size());
			checkBiomes(protocol, sections.get(0), sections.get(1));
		} else if (packet instanceof ChunkBatchFinishedPacket finished) {
			assertEquals(321, finished.batchSize());
		} else if (packet instanceof ChunkBatchReceivedPacket received) {
			assertEquals(5.75f, received.desiredChunksPerTick());
		} else {
			assertTrue(packet instanceof UnloadChunkPacket || packet instanceof ChunkBatchStartPacket);
		}
	}

	private void checkMapChunk(int protocol, MapChunkWirePacket.Base packet) {
		assertTrue(packet.fullChunk());
		assertEquals(protocol == 735 || protocol == 736, packet.ignoreOldData());
		if (protocol < 757) assertArrayEquals(new long[] {0x8001}, packet.sectionMask());
		if (protocol >= 770) {
			assertArrayEquals(new long[] {0x1122334455667788L}, packet.heightmaps().get(1));
		} else if (protocol >= 477) {
			assertEquals(12345, packet.heightmapTag().getInt("H"));
		}
		if (protocol >= 573 && protocol < 757) {
			assertEquals(1024, packet.biomeIds().length);
			assertEquals(4, packet.biomeIds()[1023]);
		}
		checkSections(protocol, packet.chunkData());
		if (protocol >= 757) {
			assertEquals(1, packet.blockEntities().size());
			var entity = packet.blockEntities().get(0);
			assertEquals(0xd2, entity.packedXZ());
			assertEquals(-27, entity.y());
			assertEquals(0, entity.typeId());
			assertEquals(12345, entity.tag().getInt("H"));
			assertEquals(protocol < 763, packet.trustEdges());
			checkLight(packet.lightData());
		} else if (protocol >= 110) {
			assertEquals(12345, packet.blockEntityTags().get(0).getInt("H"));
		}
	}

	private void checkSections(int protocol, ChunkColumnData data) {
		assertEquals(2, data.sections().size());
		ChunkSectionData first = data.sections().get(0), second = data.sections().get(1);
		int scale = protocol < 393 ? 16 : 1;
		int paletteSize = protocol >= 107 && protocol <= 109 ? 16 : 17;
		for (int i = 0; i < 4096; i++) {
			assertEquals((1 + i % paletteSize) * scale, first.blockStates().value(i));
			assertEquals(scale, second.blockStates().value(i));
		}
		if (protocol < 477) {
			assertEquals(0x12, first.blockLight()[0]);
			assertEquals(0x35, second.skyLight()[2047]);
		} else {
			assertEquals(4096, first.nonAirCount());
			assertEquals(protocol < 757 ? 4096 : 4097, second.nonAirCount());
		}
		assertEquals(protocol >= 775, first.hasFluidCount());
		assertEquals(-1, first.fluidCount());
		assertEquals(protocol >= 775 ? 0 : -1, second.fluidCount());
		if (protocol >= 757) checkBiomes(protocol, first.biomes(), second.biomes());
		if (protocol < 573) assertEquals(protocol < 393 ? 255 : 4, data.biomeIds()[255]);
	}

	private void checkBiomes(int protocol, PalettedContainer first, PalettedContainer second) {
		assertEquals(protocol >= 778 ? 4096 : 64, first.size());
		assertEquals(first.size(), second.size());
		for (int i = 0; i < first.size(); i++) {
			assertEquals(2 + i % 3, first.value(i));
			assertEquals(4, second.value(i));
		}
	}

	private void checkLight(ChunkLightData light) {
		assertArrayEquals(new long[] {0x20001}, light.skyMask());
		assertArrayEquals(new long[] {2}, light.blockMask());
		assertArrayEquals(new long[] {4}, light.emptySkyMask());
		assertArrayEquals(new long[] {8}, light.emptyBlockMask());
		assertEquals(0x45, light.skyUpdates().get(0)[0]);
		assertEquals(0x56, light.skyUpdates().get(1)[2047]);
		assertEquals(0x67, light.blockUpdates().get(0)[2047]);
	}
}
