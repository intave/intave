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
import de.jpx3.intave.world.WorldHeight;
import io.netty.buffer.ByteBuf;

import java.util.Objects;

public final class ChunkSectionData {
	private final int y;
	private final int nonAirCount, fluidCount;
	private final boolean hasNonAirCount, hasFluidCount;
	private final PalettedContainer blockStates, biomes;
	private final byte[] blockLight, skyLight;

	public ChunkSectionData(int nonAirCount, PalettedContainer blockStates, PalettedContainer biomes) {
		this(nonAirCount, -1, blockStates, biomes, null, null);
	}

	public ChunkSectionData(int nonAirCount, int fluidCount, PalettedContainer blockStates, PalettedContainer biomes, byte[] blockLight, byte[] skyLight) {
		this(0, nonAirCount, fluidCount, nonAirCount != -1, fluidCount != -1,
			blockStates, biomes, copyLight(blockLight), copyLight(skyLight));
		// Keep the construction contract strict. The client treats counters from the wire
		// as signed metadata and never uses them to size or index the palettes.
		if (!validCounts(nonAirCount, fluidCount)) {
			throw new IllegalArgumentException(countError(nonAirCount, fluidCount));
		}
	}

	private ChunkSectionData(int y, int nonAirCount, int fluidCount, boolean hasNonAirCount, boolean hasFluidCount,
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

	public int absoluteSectionY(WorldHeight.Bounds world) {
		return (world.minimum >> 4) + y;
	}

	ChunkSectionData withYSetTo(int y) {
		if (this.y == y) {
			return this;
		}
		return new ChunkSectionData(y, nonAirCount, fluidCount, hasNonAirCount, hasFluidCount,
			blockStates, biomes, blockLight, skyLight);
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

	public static StreamCodec<ByteBuf, ByteBuf, ChunkSectionData> streamCodec(int protocol, boolean skyLight) {
		return streamCodec(protocol, skyLight, PalettedContainerType.biomesForProtocol(protocol).registryBits(protocol));
	}

	static StreamCodec<ByteBuf, ByteBuf, ChunkSectionData> streamCodec(int protocol, boolean skyLight, int biomeBits) {
		StreamCodec<ByteBuf, ByteBuf, PalettedContainer> states = PalettedContainer.streamCodec(PalettedContainerType.BLOCK_STATES, protocol);
		StreamCodec<ByteBuf, ByteBuf, PalettedContainer> biomes = protocol >= 757
			? PalettedContainer.streamCodec(PalettedContainerType.biomesForProtocol(protocol), protocol, biomeBits) : null;
		// Both counters are signed shorts. A transmitted -1 is distinct from an absent field.
		boolean transmitsNonAirCount = protocol >= 477;
		boolean transmitsFluidCount = protocol >= 775;
		return StreamCodec.of((output, section) -> {
			if (transmitsNonAirCount) {
				if (!section.hasNonAirCount) {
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
			int count = transmitsNonAirCount ? input.readShort() : -1;
			int fluids = transmitsFluidCount ? input.readShort() : -1;
			PalettedContainer blocks = states.decode(input);
			PalettedContainer biomeData = biomes == null ? null : biomes.decode(input);
			byte[] block = protocol < 477 ? ByteBufStreamCodecs.bytes(input, 2048) : null;
			byte[] sky = protocol < 477 && skyLight ? ByteBufStreamCodecs.bytes(input, 2048) : null;
			return new ChunkSectionData(0, count, fluids, transmitsNonAirCount, transmitsFluidCount, blocks, biomeData, block, sky);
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

