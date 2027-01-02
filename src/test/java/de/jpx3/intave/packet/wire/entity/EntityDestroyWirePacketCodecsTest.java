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

package de.jpx3.intave.packet.wire.entity;

import de.jpx3.intave.packet.contract.PacketType;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

final class EntityDestroyWirePacketCodecsTest {
	@Test
	void entityRemovalUsesSingleIdOnlyInOneSeventeen() {
		for (int protocol : new int[] {754, 755, 756}) {
			EntityDestroyWirePacket.Base packet =
					roundTrip(
							CLIENTBOUND,
							PacketType.Server.ENTITY_DESTROY,
							protocol,
							b -> {
								if (protocol != 755) b.writeByte(1);
								b.writeByte(42);
							});
			assertEquals(1, packet.entityCount());
			packet.copyEntityIds()[0] = 123;
			assertEquals(42, packet.entityId(0));
			assertFalse(packet.couldHaveBeenMutated());
		}
	}
}
