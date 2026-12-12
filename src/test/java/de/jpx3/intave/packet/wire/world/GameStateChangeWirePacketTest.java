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

package de.jpx3.intave.packet.wire.world;

import de.jpx3.intave.share.GameStateChangeType;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.GAME_STATE_CHANGE;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.share.GameStateChangeType.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class GameStateChangeWirePacketTest {
	@Test
	void mapsVanillaGameEventsInBothDirections() {
		assertEvent(1, BEGIN_RAIN);
		assertEvent(2, END_RAIN);
		assertEvent(12, LIMITED_CRAFTING);
		assertEvent(13, LEVEL_CHUNKS_LOAD_START);
	}

	private void assertEvent(int id, GameStateChangeType type) {
		GameStateChangeWirePacket decoded = roundTrip(CLIENTBOUND, GAME_STATE_CHANGE, 778,
			out -> out.writeByte(id).writeFloat(0.0F));
		assertEquals(type, decoded.gameStateChangeType());
		GameStateChangeWirePacket created = new GameStateChangeWirePacket();
		created.setGameStateChangeType(type);
		assertEquals(id, created.typeId());
	}
}
