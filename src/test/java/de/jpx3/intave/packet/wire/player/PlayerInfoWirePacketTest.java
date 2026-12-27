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

package de.jpx3.intave.packet.wire.player;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.StringTag;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInfoPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInfoRemovePacket;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.PlayerProfile;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.TRUSTED_TAG;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_BYTES;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.PLAYER_INFO;
import static de.jpx3.intave.packet.contract.PacketType.Server.PLAYER_INFO_REMOVE;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.encodePayload;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.share.PlayerInfoAction.*;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerInfoWirePacketTest {
	private final UUID first = new UUID(1, 2), second = new UUID(3, 4), dropped = new UUID(5, 6);

	@Test
	void appendsOnlyTheIdAndPingForLatencyUpdates() {
		for (int protocol : List.of(47, 759, 761, 765, 768, 769, 777)) {
			int action = protocol < 761 ? 2 : 0x10;
			MutablePlayerInfoPacket packet = roundTrip(CLIENTBOUND, PLAYER_INFO, protocol, out -> {
				out.writeByte(action).writeByte(1);
				ByteBufStreamCodecs.UUID.encode(out, first);
				VARINT.encode(out, 53);
			});
			packet.appendPlayer(new PlayerProfile(second, "bot", List.of()), 182, 0, true, ChatComponent.legacy("bot"));
			assertTrue(packet.updatedGameModeId(first).isEmpty());
			assertTrue(packet.updatedGameModeId(second).isEmpty());
			assertTrue(packet.couldHaveBeenMutated());
			ByteBuf actual = Unpooled.buffer();
			try {
				encodePayload(packet, actual);
				assertEquals(action, actual.readUnsignedByte());
				assertEquals(2, VARINT.decode(actual));
				assertEquals(first, ByteBufStreamCodecs.UUID.decode(actual));
				assertEquals(53, VARINT.decode(actual));
				assertEquals(second, ByteBufStreamCodecs.UUID.decode(actual));
				assertEquals(182, VARINT.decode(actual));
				assertFalse(actual.isReadable());
			} finally {
				actual.release();
			}
		}
	}

	@Test
	void appendsProfileAndDisplayDataWhenLatencyIsCombinedWithOtherActions() {
		PlayerProfile profile = new PlayerProfile(second, "bot", List.of(
			new PlayerProfile.Property("textures", "skin", "signature"),
			new PlayerProfile.Property("unsigned", "value", null)
		));
		for (int protocol : List.of(761, 765, 768, 769, 777)) {
			MutablePlayerInfoPacket packet = roundTrip(CLIENTBOUND, PLAYER_INFO, protocol, out -> {
				header(out, protocol, 1);
				entry(out, protocol, first, 1);
			});
			packet.appendPlayer(profile, 182, 2, true, ChatComponent.legacy("bot"));
			ByteBuf expected = Unpooled.buffer(), actual = Unpooled.buffer();
			try {
				header(expected, protocol, 2);
				entry(expected, protocol, first, 1);
				ByteBufStreamCodecs.UUID.encode(expected, second);
				VARINT_STRING.encode(expected, "bot");
				VARINT.encode(expected, 2);
				VARINT_STRING.encode(expected, "textures");
				VARINT_STRING.encode(expected, "skin");
				expected.writeBoolean(true);
				VARINT_STRING.encode(expected, "signature");
				VARINT_STRING.encode(expected, "unsigned");
				VARINT_STRING.encode(expected, "value");
				expected.writeBoolean(false);
				expected.writeBoolean(false); // no chat session
				VARINT.encode(expected, 2);
				expected.writeBoolean(true);
				VARINT.encode(expected, 182);
				expected.writeBoolean(true);
				if (protocol < 765) VARINT_STRING.encode(expected, "\"bot\"");
				else TRUSTED_TAG.encode(expected, new StringTag("bot"));
				if (protocol >= 768) VARINT.encode(expected, 0);
				if (protocol >= 769) expected.writeBoolean(false);
				encodePayload(packet, actual);
				assertEquals(expected, actual, "protocol " + protocol);
			} finally {
				expected.release();
				actual.release();
			}
		}
	}

	@Test
	void keepsThePayloadOfEveryRetainedEntryWhenFilteringAndReordering() {
		for (int protocol : List.of(47, 758, 759, 760, 761, 764, 765, 768, 769, 777)) {
			MutablePlayerInfoPacket packet = roundTrip(CLIENTBOUND, PLAYER_INFO, protocol, out -> {
				header(out, protocol, 4);
				entry(out, protocol, first, 1);
				entry(out, protocol, dropped, 2);
				entry(out, protocol, first, 3);
				entry(out, protocol, second, 4);
			});
			assertTrue(packet.hasAction(ADD_PLAYER));
			assertEquals(protocol >= 768, packet.hasAction(UPDATE_LIST_ORDER));
			assertEquals(protocol >= 769, packet.hasAction(UPDATE_HAT));
			assertEquals(List.of(first, dropped, first, second), packet.playerIds());
			if (protocol >= 761) {
				assertEquals(3, packet.updatedGameModeId(first).orElseThrow());
				assertEquals(0, packet.updatedGameModeId(second).orElseThrow());
			}
			Map<UUID, String> names = new HashMap<>();
			packet.forEachAddedProfile(names::put);
			assertEquals(Map.of(first, "name3", dropped, "name2", second, "name4"), names);
			assertFalse(packet.couldHaveBeenMutated());
			packet.setPlayerIds(List.of(second, first, first));
			ByteBuf expected = Unpooled.buffer(), actual = Unpooled.buffer();
			try {
				header(expected, protocol, 3);
				entry(expected, protocol, second, 4);
				entry(expected, protocol, first, 1);
				entry(expected, protocol, first, 3);
				encodePayload(packet, actual);
				assertEquals(expected, actual, "protocol " + protocol);
			} finally {
				expected.release();
				actual.release();
			}
		}
	}

	@Test
	void readingRemovalIdsIsCleanAndEditingTheLiveListMarksThePacket() {
		MutablePlayerInfoRemovePacket packet = roundTrip(CLIENTBOUND, PLAYER_INFO_REMOVE, 761, out -> {
			VARINT.encode(out, 2);
			ByteBufStreamCodecs.UUID.encode(out, first);
			ByteBufStreamCodecs.UUID.encode(out, second);
		});
		assertEquals(List.of(first, second), packet.playerIds());
		assertFalse(packet.couldHaveBeenMutated());
		packet.playerIds().remove(first);
		assertTrue(packet.couldHaveBeenMutated());
		assertEquals(List.of(second), packet.playerIds());
	}

	private static void header(ByteBuf out, int protocol, int count) {
		if (protocol < 761) VARINT.encode(out, 0);
		else out.writeByte(protocol < 768 ? 0x3f : protocol < 769 ? 0x7f : 0xff);
		VARINT.encode(out, count);
	}

	private static void entry(ByteBuf out, int protocol, UUID id, int value) {
		ByteBufStreamCodecs.UUID.encode(out, id);
		VARINT_STRING.encode(out, "name" + value);
		VARINT.encode(out, 2);
		VARINT_STRING.encode(out, "textures");
		VARINT_STRING.encode(out, "texture" + value);
		out.writeBoolean(true);
		VARINT_STRING.encode(out, "signature" + value);
		VARINT_STRING.encode(out, "unsigned");
		VARINT_STRING.encode(out, "value" + value);
		out.writeBoolean(false);
		if (protocol >= 761) key(out, value, true);
		VARINT.encode(out, value % 4);
		if (protocol >= 761) out.writeBoolean(value % 2 == 1);
		VARINT.encode(out, 130 + value);
		out.writeBoolean(true);
		if (protocol < 765) VARINT_STRING.encode(out, "{\"text\":\"player" + value + "\"}");
		else {
			CompoundTag component = new CompoundTag();
			component.put("text", new StringTag("player" + value));
			TRUSTED_TAG.encode(out, component);
		}
		if (protocol == 759 || protocol == 760) key(out, value, false);
		if (protocol >= 768) VARINT.encode(out, 400 + value);
		if (protocol >= 769) out.writeBoolean(value % 2 == 0);
	}

	private static void key(ByteBuf out, int value, boolean session) {
		out.writeBoolean(value != 2);
		if (value == 2) return;
		if (session) ByteBufStreamCodecs.UUID.encode(out, new UUID(13, value));
		out.writeLong(1000 + value);
		VARINT_BYTES.encode(out, new byte[]{13, (byte) value});
		VARINT_BYTES.encode(out, new byte[]{(byte) value, 30, 31});
	}
}
