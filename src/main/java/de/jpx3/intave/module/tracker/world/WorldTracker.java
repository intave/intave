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

package de.jpx3.intave.module.tracker.world;

import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.ChunkLoad;
import de.jpx3.intave.share.ChunkSection;
import de.jpx3.intave.user.User;

public final class WorldTracker extends Module {
	@OnSend
	public void onSend(User user, ChunkLoad chunks) {
		int chunkCount = chunks.chunkCount();
		int sectionCount = 0;
		for (int chunkIndex = 0; chunkIndex < chunkCount; chunkIndex++) {
			for (ChunkSection section : chunks.chunkData(chunkIndex).sections()) {
				sectionCount++;



				user.sendMessage(section.blockStates() + " " + section.biomes() + " " + lengthOf(section.skyLight()));

			}
		}
	}

	private static int lengthOf(byte[] array) {
		return array == null ? -1 : array.length;
	}
}
