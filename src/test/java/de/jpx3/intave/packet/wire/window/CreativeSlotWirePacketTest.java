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

package de.jpx3.intave.packet.wire.window;

import de.jpx3.intave.item.ItemComponentTypeRegistry;
import de.jpx3.intave.item.ItemRegistry;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.packet.contract.immutable.CreativeSlotPacket;
import de.jpx3.intave.share.MinecraftKey;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.SET_CREATIVE_SLOT;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.registry;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

final class CreativeSlotWirePacketTest {
	private static final MinecraftKey STONE = MinecraftKey.withDefaultNamespace("stone");
	private static final MinecraftKey DAMAGE = MinecraftKey.withDefaultNamespace("damage");

	@Test
	void onlyTheOuterCreativeComponentHasALengthPrefix() {
		int protocol = 770;
		MinecraftKey bundle = MinecraftKey.withDefaultNamespace("bundle");
		MinecraftKey contents = MinecraftKey.withDefaultNamespace("bundle_contents");
		ItemRegistry items = ItemRegistry.forProtocol(protocol);
		ItemComponentTypeRegistry components = ItemComponentTypeRegistry.forProtocol(protocol);
		CreativeSlotPacket packet = roundTrip(SERVERBOUND, SET_CREATIVE_SLOT, protocol, out -> {
			out.writeShort(12).writeByte(1);
			VARINT.encode(out, items.idOf(bundle));
			out.writeByte(1).writeByte(0);
			VARINT.encode(out, components.idOf(contents));
			out.writeByte(8); // One list entry, including its ordinary item component patch.
			out.writeByte(1).writeByte(2);
			VARINT.encode(out, items.idOf(STONE));
			out.writeByte(1).writeByte(0);
			VARINT.encode(out, components.idOf(DAMAGE));
			VARINT.encode(out, 300);
		});
		ItemStack nested = packet.item().components().get(contents).elements().get(0).item();
		assertEquals(STONE, nested.type());
		assertEquals(2, nested.amount());
		assertEquals(300, nested.components().get(DAMAGE).number().intValue());
	}

	@Test
	void roundTripsCreativeItemsAndClearsOnEveryRegisteredProtocol() {
		for (int protocol : registry(SERVERBOUND).supportedProtocolVersions()) {
			CreativeSlotPacket clear = roundTrip(SERVERBOUND, SET_CREATIVE_SLOT, protocol, out -> {
				out.writeShort(12);
				ItemStack.codecFor(protocol).encode(out, null);
			});
			assertEquals(12, clear.slot());
			assertNull(clear.item());

			CreativeSlotPacket drop = roundTrip(SERVERBOUND, SET_CREATIVE_SLOT, protocol, out -> {
				out.writeShort(-1);
				if (protocol < 766) {
					ItemStack.codecFor(protocol).encode(out, new ItemStack(STONE, 3, protocol));
					return;
				}
				VARINT.encode(out, 3);
				VARINT.encode(out, ItemRegistry.forProtocol(protocol).idOf(STONE));
				out.writeByte(1).writeByte(0);
				VARINT.encode(out, ItemComponentTypeRegistry.forProtocol(protocol).idOf(DAMAGE));
				if (protocol >= 770) out.writeByte(2);
				VARINT.encode(out, 300);
			});
			assertEquals(-1, drop.slot());
			assertEquals(STONE, drop.item().type());
			if (protocol >= 766) assertEquals(protocol, drop.item().protocol());
			assertEquals(3, drop.item().amount());
			if (protocol >= 766) assertEquals(300, drop.item().components().get(DAMAGE).number().intValue());
		}
	}
}
