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

import de.jpx3.intave.packet.contract.immutable.JoinGamePacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.world.DimensionTypes;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.stream.Stream;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.LOGIN;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

final class JoinGameWirePacketCodecsTest {
	@TestFactory
	Stream<DynamicTest> roundTripsEverySupportedProtocol() {
		return registry(CLIENTBOUND).supportedProtocolVersions().stream().map(protocol ->
			DynamicTest.dynamicTest("Protocol " + protocol, () -> {
				checkJoin(protocol, true);
				checkJoin(protocol, false);
			}));
	}

	private static JoinGamePacket join(int protocol, boolean withHistory) {
		return roundTrip(CLIENTBOUND, LOGIN, protocol, out -> JoinGameFixture.write(out, protocol, 123456, withHistory));
	}

	private static void checkJoin(int protocol, boolean withHistory) {
		JoinGamePacket packet = join(protocol, withHistory);
		assertEquals(123456, packet.entityId());
		assertEquals(withHistory, packet.hardcore());
		assertEquals(2, packet.gameModeId());
		assertEquals(protocol >= 735, packet.isPreviousGameModeAvailable());
		boolean previous = protocol >= 735 && withHistory;
		assertEquals(previous, packet.hasPreviousGameMode());
		assertEquals(previous ? 3 : -1, packet.previousGameModeId());
		assertEquals(protocol < 751 ? 240 : 300, packet.maxPlayers());
		checkDimension(packet, protocol);
		checkSettings(packet, protocol);
		checkSpawn(packet, protocol, withHistory);
	}

	private static void checkDimension(JoinGamePacket packet, int protocol) {
		assertEquals(protocol < 735, packet.isLegacyDimensionIdAvailable());
		assertEquals(protocol < 735, packet.isLevelTypeAvailable());
		assertEquals(protocol < 477, packet.isDifficultyIdAvailable());
		if (protocol < 735) {
			assertEquals(-1, packet.legacyDimensionId());
			assertEquals("flat", packet.levelType());
			if (protocol < 477) {
				assertEquals(3, packet.difficultyId());
			}
		}

		assertEquals(protocol >= 735, packet.areWorldKeysAvailable());
		assertEquals(protocol >= 735, packet.isWorldKeyAvailable());
		assertEquals(protocol >= 735 && protocol < 764, packet.isRegistryDataAvailable());
		assertEquals((protocol >= 735 && protocol < 751) || (protocol >= 759 && protocol < 766), packet.isDimensionTypeKeyAvailable());
		assertEquals(protocol >= 751 && protocol < 759, packet.isDimensionTypeDataAvailable());
		assertEquals(protocol >= 766, packet.isDimensionTypeIdAvailable());
		if (protocol >= 735) {
			assertEquals(List.of(MinecraftKey.parse("overworld"), MinecraftKey.parse("custom:world")), packet.worldKeys());
			assertEquals(MinecraftKey.parse("custom:world"), packet.worldKey());
			if (protocol < 764) {
				assertEquals(JoinGameFixture.registryData(), packet.registryData());
			}
			if (protocol >= 766) {
				assertEquals(2, packet.dimensionTypeId());
			} else if (protocol >= 751 && protocol < 759) {
				assertEquals(JoinGameFixture.dimension(-128), packet.dimensionTypeData());
			} else {
				assertEquals(MinecraftKey.parse("custom:deep"), packet.dimensionTypeKey());
			}
		}

		assertEquals(protocol >= 573 && protocol < 778, packet.isHashedSeedAvailable());
		if (packet.isHashedSeedAvailable()) {
			assertEquals(0x1122334455667788L, packet.hashedSeed());
		}
	}

	private static void checkSettings(JoinGamePacket packet, int protocol) {
		assertEquals(protocol >= 477, packet.isViewDistanceAvailable());
		if (packet.isViewDistanceAvailable()) {
			assertEquals(12, packet.viewDistance());
		}
		assertEquals(protocol >= 757, packet.isSimulationDistanceAvailable());
		if (packet.isSimulationDistanceAvailable()) {
			assertEquals(8, packet.simulationDistance());
		}
		assertEquals(protocol >= 47, packet.isReducedDebugInfoAvailable());
		if (packet.isReducedDebugInfoAvailable()) {
			assertTrue(packet.reducedDebugInfo());
		}
		assertEquals(protocol >= 573, packet.isDeathScreenAvailable());
		if (packet.isDeathScreenAvailable()) {
			assertFalse(packet.showDeathScreen());
		}
		assertEquals(protocol >= 764, packet.isLimitedCraftingAvailable());
		if (packet.isLimitedCraftingAvailable()) {
			assertTrue(packet.limitedCrafting());
		}
		assertEquals(protocol >= 766, packet.isSecureChatEnforcementAvailable());
		if (packet.isSecureChatEnforcementAvailable()) {
			assertTrue(packet.enforcesSecureChat());
		}
		assertEquals(protocol >= 776, packet.isOnlineModeAvailable());
		if (packet.isOnlineModeAvailable()) {
			assertFalse(packet.onlineMode());
		}
	}

	private static void checkSpawn(JoinGamePacket packet, int protocol, boolean withHistory) {
		assertEquals(protocol >= 735 && protocol < 778, packet.isDebugWorldAvailable());
		if (packet.isDebugWorldAvailable()) {
			assertFalse(packet.debugWorld());
		}
		assertEquals(protocol >= 735, packet.isFlatWorldAvailable());
		if (packet.isFlatWorldAvailable()) {
			assertTrue(packet.flatWorld());
		}
		assertEquals(protocol >= 759, packet.isLastDeathLocationAvailable());
		boolean death = protocol >= 759 && withHistory;
		assertEquals(death, packet.hasLastDeathLocation());
		assertEquals(death ? MinecraftKey.parse("the_end") : null, packet.lastDeathDimension());
		assertEquals(death ? new BlockPosition(-6144, 1092, 112) : null, packet.lastDeathPosition());
		assertEquals(protocol >= 763, packet.isPortalCooldownAvailable());
		if (packet.isPortalCooldownAvailable()) {
			assertEquals(280, packet.portalCooldown());
		}
		assertEquals(protocol >= 768, packet.isSeaLevelAvailable());
		if (packet.isSeaLevelAvailable()) {
			assertEquals(-32, packet.seaLevel());
		}
	}

	@Test
	void decodesMultiByteIdsAndOffsetPreviousMode() {
		for (int protocol : new int[]{777, 778, 779}) {
			JoinGamePacket packet = roundTrip(CLIENTBOUND, LOGIN, protocol, out -> {
				out.writeInt(5).writeBoolean(false).writeByte(1);
				VARINT_STRING.encode(out, "overworld");
				out.writeByte(20).writeByte(12).writeByte(8).writeZero(3);
				VARINT.encode(out, 257);
				VARINT_STRING.encode(out, "overworld");
				if (protocol == 777) {
					out.writeLong(0L);
				}
				VARINT.encode(out, 301);
				VARINT.encode(out, 301);
				if (protocol == 777) {
					out.writeBoolean(false);
				}
				out.writeBoolean(false).writeBoolean(false);
				out.writeByte(0).writeByte(63).writeBoolean(true).writeBoolean(false);
			});
			assertEquals(257, packet.dimensionTypeId());
			assertEquals(301, packet.gameModeId());
			assertEquals(300, packet.previousGameModeId());
			assertTrue(packet.onlineMode());
			assertFalse(packet.enforcesSecureChat());
		}
	}

	@Test
	void protectsDecodedWorldDataFromMutation() {
		JoinGamePacket inline = join(758, true);
		assertThrows(UnsupportedOperationException.class, () -> inline.worldKeys().clear());
		inline.dimensionTypeData().putInt("min_y", 0);
		assertEquals(-128, inline.readDimension(758, new DimensionTypes()).minimum);

		JoinGamePacket keyed = join(763, true);
		keyed.registryData().remove("minecraft:dimension_type");
		DimensionTypes types = new DimensionTypes();
		assertEquals(-128, keyed.readDimension(763, types).minimum);
		assertEquals(32, types.get(MinecraftKey.parse("custom:high")).minimum);
		assertThrows(UnsupportedOperationException.class, keyed::dimensionTypeId);
		assertThrows(UnsupportedOperationException.class, keyed::legacyDimensionId);
	}

	@Test
	void rejectsIncompleteDataAndImpossibleWorldCounts() {
		JoinGamePacket empty = WirePackets.createPlayPacket(LOGIN, 779);
		ByteBuf buffer = Unpooled.buffer();
		try {
			assertNull(empty.readDimension(779, new DimensionTypes()));
			assertThrows(IllegalStateException.class, empty::worldKey);
			assertThrows(IllegalStateException.class, () -> encodePayload(empty, buffer));
			buffer.writeInt(1);
			assertThrows(IndexOutOfBoundsException.class, () -> decodePayload(empty.getClass(), buffer.duplicate()));
			buffer.writeBoolean(true);
			VARINT.encode(buffer, Integer.MAX_VALUE);
			assertThrows(IllegalArgumentException.class, () -> decodePayload(empty.getClass(), buffer.duplicate()));

			buffer.clear();
			JoinGameFixture.write(buffer, 779, 1);
			buffer.writerIndex(buffer.writerIndex() - 1);
			assertThrows(IndexOutOfBoundsException.class, () -> decodePayload(empty.getClass(), buffer));
		} finally {
			buffer.release();
		}
	}
}
