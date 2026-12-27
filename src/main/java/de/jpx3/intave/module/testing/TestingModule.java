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

package de.jpx3.intave.module.testing;

import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.ChunkLoad;
import de.jpx3.intave.share.ChunkSection;
import de.jpx3.intave.user.User;

import java.util.Arrays;

public final class TestingModule extends Module {
	@OnSend
	public void onSend(User user, ChunkLoad chunks) {
		int chunkCount = chunks.chunkCount();
		int sectionCount = 0;
		for (int chunkIndex = 0; chunkIndex < chunkCount; chunkIndex++) {
			for (ChunkSection section : chunks.chunkData(chunkIndex).sections()) {
				sectionCount++;
				int[] values = section.blockStates().values();
				int nonAirCount = (int) Arrays.stream(values).filter(value -> value != 0).count();
//				user.sendMessage("Chunk " + chunkIndex + " section " + section.y() + " has " + nonAirCount + " non-air blocks");
			}
		}
//		user.sendMessage("Sending " + chunkCount + " chunks with " + sectionCount + " sections...");
	}
}
