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

package de.jpx3.intave.share;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

import java.util.Objects;
import java.util.function.BiFunction;

public final class ChunkSection {
	private final int nonAirCount, fluidCount;
	private final boolean hasFluidCount;
	private final ChunkPalette blockStates, biomes;
	private final byte[] blockLight, skyLight;

	public ChunkSection(int nonAirCount, ChunkPalette blockStates, ChunkPalette biomes) {
		this(nonAirCount, -1, blockStates, biomes, null, null);
	}

	public ChunkSection(int nonAirCount, int fluidCount, ChunkPalette blockStates, ChunkPalette biomes, byte[] blockLight, byte[] skyLight) {
		this(nonAirCount, fluidCount, fluidCount != -1, blockStates, biomes, blockLight, skyLight);
	}

	private ChunkSection(int nonAirCount, int fluidCount, boolean hasFluidCount, ChunkPalette blockStates, ChunkPalette biomes, byte[] blockLight, byte[] skyLight) {
		if (!validCounts(nonAirCount, fluidCount, hasFluidCount)) {
			throw new IllegalArgumentException(countError(nonAirCount, fluidCount));
		}
		if (Objects.requireNonNull(blockStates, "blockStates").kind() != ChunkPalette.Kind.BLOCK_STATES) {
			throw new IllegalArgumentException("Expected block state palette");
		}
		if (biomes != null && biomes.kind() == ChunkPalette.Kind.BLOCK_STATES) {
			throw new IllegalArgumentException("Expected biome palette");
		}
		this.nonAirCount = nonAirCount;
		this.fluidCount = fluidCount;
		this.hasFluidCount = hasFluidCount;
		this.blockStates = blockStates;
		this.biomes = biomes;
		this.blockLight = copyLight(blockLight);
		this.skyLight = copyLight(skyLight);
	}

	public int nonAirCount() {
		return nonAirCount;
	}

	public int fluidCount() {
		return fluidCount;
	}

	public boolean hasFluidCount() {
		return hasFluidCount;
	}

	public ChunkPalette blockStates() {
		return blockStates;
	}

	public ChunkPalette biomes() {
		return biomes;
	}

	public byte[] blockLight() {
		return blockLight == null ? null : blockLight.clone();
	}

	public byte[] skyLight() {
		return skyLight == null ? null : skyLight.clone();
	}

	private static boolean validCounts(int nonAirCount, int fluidCount, boolean hasFluidCount) {
		// Before protocol 775, vanilla's section recount adds non-air blocks and non-empty fluids to the same count.
		int sectionSize = ChunkPalette.Kind.BLOCK_STATES.size();
		int maxNonAirCount = hasFluidCount ? sectionSize : 2 * sectionSize;
		return nonAirCount >= -1 && nonAirCount <= maxNonAirCount && fluidCount >= -1 && fluidCount <= sectionSize;
	}

	private static String countError(int nonAirCount, int fluidCount) {
		return "Invalid section count (nonAirCount=" + nonAirCount + ", fluidCount=" + fluidCount + ")";
	}

	public static StreamCodec<ByteBuf, ByteBuf, ChunkSection> streamCodec(int protocol, boolean skyLight) {
		return streamCodec(protocol, skyLight, (detail, remaining) -> new IllegalArgumentException(detail));
	}

	static StreamCodec<ByteBuf, ByteBuf, ChunkSection> streamCodec(
		int protocol, boolean skyLight,
    BiFunction<String, Integer, IllegalArgumentException> invalidCounts
	) {
		StreamCodec<ByteBuf, ByteBuf, ChunkPalette> states = ChunkPalette.streamCodec(ChunkPalette.Kind.BLOCK_STATES, protocol);
		StreamCodec<ByteBuf, ByteBuf, ChunkPalette> biomes = protocol >= 757 ? ChunkPalette.streamCodec(ChunkPalette.Kind.biomesForProtocol(protocol), protocol) : null;
		boolean transmitsFluidCount = protocol >= 775;
		return StreamCodec.of((output, section) -> {
			if (protocol >= 477) {
				if (section.nonAirCount < 0) {
					throw new IllegalArgumentException("Missing non-air block count");
				}
				output.writeShort(section.nonAirCount);
			}
			if (transmitsFluidCount) {
				if (!section.hasFluidCount) {
					throw new IllegalArgumentException("Missing fluid count");
				}
				output.writeShort(section.fluidCount);
			}
			states.encode(output, section.blockStates);
			if (biomes != null) {
				biomes.encode(output, Objects.requireNonNull(section.biomes, "biomes"));
			} else if (section.biomes != null) {
				throw new IllegalArgumentException("Section biomes are absent in this protocol");
			}
			if (protocol < 477) {
				writeLight(output, section.blockLight);
				if (skyLight) {
					writeLight(output, section.skyLight);
				} else if (section.skyLight != null) {
					throw new IllegalArgumentException("Unexpected sky light");
				}
			} else if (section.blockLight != null || section.skyLight != null) {
				throw new IllegalArgumentException("Section light is absent in this protocol");
			}
		}, input -> {
			int sectionOffset = input.readerIndex();
			int count = protocol >= 477 ? input.readUnsignedShort() : -1;
			int fluids = transmitsFluidCount ? input.readShort() : -1;
			ChunkPalette blocks = states.decode(input);
			ChunkPalette biomeData = biomes == null ? null : biomes.decode(input);
			byte[] block = protocol < 477 ? ByteBufStreamCodecs.bytes(input, 2048) : null;
			byte[] sky = protocol < 477 && skyLight ? ByteBufStreamCodecs.bytes(input, 2048) : null;
			if (!validCounts(count, fluids, transmitsFluidCount)) {
				String detail = countError(count, fluids) + ", sectionDataOffset=" + sectionOffset;
				throw invalidCounts.apply(detail, input.writerIndex() - sectionOffset);
			}
			return new ChunkSection(count, fluids, transmitsFluidCount, blocks, biomeData, block, sky);
		});
	}

	static void writeLight(ByteBuf output, byte[] light) {
		if (light == null) {
			throw new IllegalArgumentException("Missing section light");
		}
		output.writeBytes(light);
	}

	private static byte[] copyLight(byte[] light) {
		if (light == null) {
			return null;
		}
		if (light.length != 2048) {
			throw new IllegalArgumentException("Section light requires 2048 bytes");
		}
		return light.clone();
	}
}

