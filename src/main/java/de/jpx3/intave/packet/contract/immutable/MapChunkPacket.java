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

package de.jpx3.intave.packet.contract.immutable;

import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.world.WorldHeight;

import static de.jpx3.intave.packet.contract.PacketType.Server.MAP_CHUNK;

public interface MapChunkPacket extends Packet, ChunkLoad {
	/** Reads the dimension's sections and returns the number of unused bytes in the section buffer. */
	int readSections(WorldHeight.Bounds dimension);

	ChunkColumnData chunkData();

	boolean fullChunk();

	@Override
	default int chunkCount() {
		return 1;
	}

	@Override
	default PacketType type() {
		return MAP_CHUNK;
	}
}
