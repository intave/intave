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

package de.jpx3.intave.world;

import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

import java.util.Objects;

public final class ChunkSection {
	private final int y;
	private final int nonAirCount, fluidCount;
	private final boolean hasNonAirCount, hasFluidCount;
	private final PalettedContainer blockStates, biomes;
	private final byte[] blockLight, skyLight;

	public ChunkSection(int nonAirCount, PalettedContainer blockStates, PalettedContainer biomes) {
		this(nonAirCount, -1, blockStates, biomes, null, null);
	}

	public ChunkSection(int nonAirCount, int fluidCount, PalettedContainer blockStates, PalettedContainer biomes, byte[] blockLight, byte[] skyLight) {
		this(0, nonAirCount, fluidCount, nonAirCount != -1, fluidCount != -1,
			blockStates, biomes, copyLight(blockLight), copyLight(skyLight));
		// Keep the construction contract strict. The client treats counters from the wire
		// as signed metadata and never uses them to size or index the palettes.
		if (!validCounts(nonAirCount, fluidCount)) {
			throw new IllegalArgumentException(countError(nonAirCount, fluidCount));
		}
	}

	// Decoded counters may use the full signed short range. The section takes ownership of the light arrays.
	ChunkSection(int y, int nonAirCount, int fluidCount, boolean hasNonAirCount, boolean hasFluidCount,
	             PalettedContainer blockStates, PalettedContainer biomes, byte[] blockLight, byte[] skyLight) {
		if (Objects.requireNonNull(blockStates, "blockStates").kind() != PalettedContainerType.BLOCK_STATES) {
			throw new IllegalArgumentException("Expected block state palette");
		}
		if (biomes != null && biomes.kind() == PalettedContainerType.BLOCK_STATES) {
			throw new IllegalArgumentException("Expected biome palette");
		}
		this.y = y;
		this.nonAirCount = nonAirCount;
		this.fluidCount = fluidCount;
		this.hasNonAirCount = hasNonAirCount;
		this.hasFluidCount = hasFluidCount;
		this.blockStates = blockStates;
		this.biomes = biomes;
		this.blockLight = blockLight;
		this.skyLight = skyLight;
	}

	public int relativeSectionY() {
		return y;
	}

	public int absoluteSectionY(WorldBounds world) {
		return (world.minimum >> 4) + y;
	}

	ChunkSection withYSetTo(int y) {
		if (this.y == y) {
			return this;
		}
		return new ChunkSection(y, nonAirCount, fluidCount, hasNonAirCount, hasFluidCount,
			blockStates, biomes, blockLight, skyLight);
	}

	public int nonAirCount() {
		return nonAirCount;
	}

	public int fluidCount() {
		return fluidCount;
	}

	boolean hasNonAirCount() {
		return hasNonAirCount;
	}

	public boolean hasFluidCount() {
		return hasFluidCount;
	}

	public PalettedContainer blockStates() {
		return blockStates;
	}

	public PalettedContainer biomes() {
		return biomes;
	}

	public byte[] blockLight() {
		return blockLight == null ? null : blockLight.clone();
	}

	public byte[] skyLight() {
		return skyLight == null ? null : skyLight.clone();
	}

	private static boolean validCounts(int nonAirCount, int fluidCount) {
		// Legacy recounts add blocks and fluids to the same counter. Even packets with a separate
		// fluid count can carry that combined value, so preserve it independently of the wire layout.
		int sectionSize = PalettedContainerType.BLOCK_STATES.size();
		return nonAirCount >= -1 && nonAirCount <= 2 * sectionSize && fluidCount >= -1 && fluidCount <= sectionSize;
	}

	private static String countError(int nonAirCount, int fluidCount) {
		return "Invalid section count (nonAirCount=" + nonAirCount + ", fluidCount=" + fluidCount + ")";
	}

	boolean hasBlockLight() {
		return blockLight != null;
	}

	boolean hasSkyLight() {
		return skyLight != null;
	}

	void copyBlockLightTo(ByteBuf output) {
		output.writeBytes(requireLight(blockLight));
	}

	void copySkyLightTo(ByteBuf output) {
		output.writeBytes(requireLight(skyLight));
	}

	private static byte[] requireLight(byte[] light) {
		if (light == null) {
			throw new IllegalArgumentException("Missing section light");
		}
		return light;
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

	public static StreamCodec<ByteBuf, ByteBuf, ChunkSection> streamCodec(int protocol, boolean skyLight) {
		return ChunkSectionCodecs.streamCodec(protocol, skyLight);
	}
}

