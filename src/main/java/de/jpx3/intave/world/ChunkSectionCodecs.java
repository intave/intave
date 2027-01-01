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

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

import java.util.Objects;

final class ChunkSectionCodecs {
	private ChunkSectionCodecs() {
	}

	static StreamCodec<ByteBuf, ByteBuf, ChunkSection> streamCodec(int protocol, boolean skyLight) {
		return streamCodec(protocol, skyLight, PalettedContainerType.biomesForProtocol(protocol).registryBits(protocol));
	}

	static StreamCodec<ByteBuf, ByteBuf, ChunkSection> streamCodec(int protocol, boolean skyLight, int biomeBits) {
		StreamCodec<ByteBuf, ByteBuf, PalettedContainer> states = PalettedContainer.streamCodec(PalettedContainerType.BLOCK_STATES, protocol);
		StreamCodec<ByteBuf, ByteBuf, PalettedContainer> biomes = protocol >= 757
			? PalettedContainer.streamCodec(PalettedContainerType.biomesForProtocol(protocol), protocol, biomeBits) : null;
		// Both counters are signed shorts. A transmitted -1 is distinct from an absent field.
		boolean transmitsNonAirCount = protocol >= 477;
		boolean transmitsFluidCount = protocol >= 775;
		return StreamCodec.of((output, section) -> {
			if (transmitsNonAirCount) {
				if (!section.hasNonAirCount()) {
					throw new IllegalArgumentException("Missing non-air block count");
				}
				output.writeShort(section.nonAirCount());
			}
			if (transmitsFluidCount) {
				if (!section.hasFluidCount()) {
					throw new IllegalArgumentException("Missing fluid count");
				}
				output.writeShort(section.fluidCount());
			}
			states.encode(output, section.blockStates());
			if (biomes != null) {
				biomes.encode(output, Objects.requireNonNull(section.biomes(), "biomes"));
			} else if (section.biomes() != null) {
				throw new IllegalArgumentException("Section biomes are absent in this protocol");
			}
			if (protocol < 477) {
				section.copyBlockLightTo(output);
				writeSkyLight(output, section, skyLight);
			} else if (section.hasBlockLight() || section.hasSkyLight()) {
				throw new IllegalArgumentException("Section light is absent in this protocol");
			}
		}, input -> {
			int count = transmitsNonAirCount ? input.readShort() : -1;
			int fluids = transmitsFluidCount ? input.readShort() : -1;
			PalettedContainer blocks = states.decode(input);
			PalettedContainer biomeData = biomes == null ? null : biomes.decode(input);
			byte[] block = protocol < 477 ? ByteBufStreamCodecs.bytes(input, 2048) : null;
			byte[] sky = protocol < 477 && skyLight ? ByteBufStreamCodecs.bytes(input, 2048) : null;
			return new ChunkSection(0, count, fluids, transmitsNonAirCount, transmitsFluidCount, blocks, biomeData, block, sky);
		});
	}

	static void writeSkyLight(ByteBuf output, ChunkSection section, boolean skyLight) {
		if (skyLight) {
			section.copySkyLightTo(output);
		} else if (section.hasSkyLight()) {
			throw new IllegalArgumentException("Unexpected sky light");
		}
	}
}
