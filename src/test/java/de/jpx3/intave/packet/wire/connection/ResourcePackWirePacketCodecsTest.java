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

package de.jpx3.intave.packet.wire.connection;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.module.feedback.key.ResourcePackKeyGenerator;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.ResourcePackPushPacket;
import de.jpx3.intave.packet.contract.immutable.ResourcePackStatusPacket;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.user.UserFactory;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

final class ResourcePackWirePacketCodecsTest {
	@Test
	void resourcePackPushAndStatusRoundTripAcrossAllSupportedVersions() {
		UUID id = UUID.randomUUID();
		ChatComponent prompt = ChatComponent.legacy("Custom prompt");
		for (int protocol : registry(CLIENTBOUND).supportedProtocolVersions()) {
			if (protocol == 47) {
				assertLegacyPackRoundTrip(protocol);
				continue;
			}
			if (protocol < 765) {
				assertUnsupported(CLIENTBOUND, PacketType.Server.RESOURCE_PACK_PUSH, protocol);
				assertUnsupported(SERVERBOUND, PacketType.Client.RESOURCE_PACK_STATUS, protocol);
				continue;
			}
			ResourcePackPushPacket empty = roundTrip(CLIENTBOUND, PacketType.Server.RESOURCE_PACK_PUSH, protocol, output -> {
				ByteBufStreamCodecs.UUID.encode(output, id);
				ByteBufStreamCodecs.VARINT_STRING.encode(output, "");
				ByteBufStreamCodecs.stringCodec(40).encode(output, "");
				output.writeBoolean(false);
				output.writeBoolean(false);
			});
			assertEquals(id, empty.id());
			assertEquals("", empty.url());
			assertEquals("", empty.hash());
			assertFalse(empty.required());
			assertNull(empty.prompt());

			ResourcePackPushPacket withPrompt = roundTrip(CLIENTBOUND, PacketType.Server.RESOURCE_PACK_PUSH, protocol, output -> {
				ByteBufStreamCodecs.UUID.encode(output, id);
				ByteBufStreamCodecs.VARINT_STRING.encode(output, "https://example.invalid/pack.zip");
				ByteBufStreamCodecs.stringCodec(40).encode(output, "0123456789abcdef0123456789abcdef01234567");
				output.writeBoolean(true);
				output.writeBoolean(true);
				ChatComponent.NBT_CODEC.encode(output, prompt);
			});
			assertEquals(id, withPrompt.id());
			assertEquals("https://example.invalid/pack.zip", withPrompt.url());
			assertEquals("0123456789abcdef0123456789abcdef01234567", withPrompt.hash());
			assertTrue(withPrompt.required());
			assertNotNull(withPrompt.prompt());
			assertEquals(prompt.json(), withPrompt.prompt().json());

			ResourcePackStatusPacket status = roundTrip(SERVERBOUND, PacketType.Client.RESOURCE_PACK_STATUS, protocol, output -> {
				ByteBufStreamCodecs.UUID.encode(output, id);
				ByteBufStreamCodecs.VARINT.encode(output, ResourcePackStatusPacket.INVALID_URL);
			});
			assertEquals(id, status.id());
			assertNull(status.hash());
			assertEquals(ResourcePackStatusPacket.INVALID_URL, status.action());
		}
	}

	private void assertLegacyPackRoundTrip(int protocol) {
		var generator = new ResourcePackKeyGenerator();
		String hash = "0123456789abcdef0123456789abcdef01234567";
		ResourcePackPushPacket offer = roundTrip(CLIENTBOUND, PacketType.Server.RESOURCE_PACK_PUSH, protocol, output -> {
			ByteBufStreamCodecs.VARINT_STRING.encode(output, "https://example.invalid/pack.zip");
			ByteBufStreamCodecs.VARINT_STRING.encode(output, hash);
		});
		assertNull(offer.id());
		assertEquals("https://example.invalid/pack.zip", offer.url());
		assertEquals(hash, offer.hash());
		assertFalse(offer.required());
		assertNull(offer.prompt());
		assertNull(generator.keyFromPacket(offer));

		ResourcePackStatusPacket status = roundTrip(SERVERBOUND, PacketType.Client.RESOURCE_PACK_STATUS, protocol, output -> {
			ByteBufStreamCodecs.VARINT_STRING.encode(output, hash);
			ByteBufStreamCodecs.VARINT.encode(output, 3);
		});
		assertNull(status.id());
		assertEquals(hash, status.hash());
		assertEquals(ResourcePackStatusPacket.ACCEPTED, status.action());
		assertNull(generator.keyFromPacket(status));
	}

	@Test
	void resourcePackGeneratorUsesRandomizedV4TaggedUuids() {
		var user = UserFactory.createFallback();
		var first = new ResourcePackKeyGenerator();
		var second = new ResourcePackKeyGenerator();
		ResourcePackPushPacket p1 = first.packetFor(user, -1234L);
		ResourcePackPushPacket p2 = second.packetFor(user, -1234L);
		assertEquals(4, p1.id().version());
		assertEquals(2, p1.id().variant());
		assertNotEquals(p1.id(), p2.id());
		assertEquals(-1234L, first.keyFromPacket(p1));
		assertNull(second.keyFromPacket(p1));
	}
}
