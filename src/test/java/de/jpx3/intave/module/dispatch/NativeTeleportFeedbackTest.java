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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.MotionUpdate;
import de.jpx3.intave.packet.contract.immutable.PlayerTeleportPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerTeleportPacket;
import de.jpx3.intave.packet.contract.mutable.MutableTeleportAcceptPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.HandshakeWirePacket;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static org.junit.jupiter.api.Assertions.*;

class NativeTeleportFeedbackTest {
	@Test
	void serverTeleportIsBracketedOnceAndKeepsItsIdOnRetry() throws Exception {
		for (int protocol : new int[]{47, 107, 765, 768, 777}) verifyServerTeleport(protocol);
	}

	private void verifyServerTeleport(int protocol) throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(protocol)) {
			feedback.linker.linkSubscriptionsIn(client.controller);
			MutablePlayerTeleportPacket packet = WirePackets.createPlayPacket(Server.POSITION, protocol);
			packet.setPosition(new Position(5, 72, 0));
			packet.setFlags(EnumSet.of(Relative.X));
			if (packet.hasTeleportId()) packet.setTeleportId(42);
			var cancelled = new PacketSendEvent(client.user, packet, true);
			assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
			assertTrue(client.user.meta().movement().pendingTeleports.get().isEmpty());

			assertTrue(client.channel.writeOutbound(client.encode(Server.POSITION, packet)));
			var teleport = client.pending();
			assertEquals(protocol <= 404, teleport.relativeSet().contains(Relative.DELTA_X));
			assertFalse(teleport.isAllowed());
			if (protocol >= 762) client.read(Server.BUNDLE_DELIMITER);
			var before = client.read(client.feedbackType);
			PlayerTeleportPacket position = client.read(Server.POSITION);
			assertEquals(EnumSet.of(Relative.X), position.flags());
			assertEquals(teleport.id(), position.teleportId());
			var after = client.read(client.feedbackType);
			if (protocol >= 762) client.read(Server.BUNDLE_DELIMITER);
			assertNull(client.channel.readOutbound());
			client.ack(before);
			assertTrue(teleport.isAllowed());
			if (position.hasTeleportId()) {
				MutableTeleportAcceptPacket accept = WirePackets.createPlayPacket(PacketType.Client.TELEPORT_ACCEPT, protocol);
				accept.setTeleportId(42);
				if (protocol == 777) accept.setPositionAndRotation(new PositionAndRotation(0, 0, 0, 0, 0));
				assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
				client.channel.<ByteBuf>readInbound().release();
				assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
			}
			client.ack(after);
			var retry = client.pending();
			assertNotSame(teleport, retry);
			assertEquals(teleport.id(), retry.id());
			assertEquals(teleport.uniqueId(), retry.uniqueId());
			assertFalse(retry.isAllowed());
		}
	}

	@Test
	void bypassCanMoveAtTheServerDestinationBeforeALateTeleportAccept() throws Exception {
		for (int protocol : new int[]{768, 777}) {
			try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(protocol, TrustFactor.BYPASS)) {
				feedback.linker.linkSubscriptionsIn(client.controller);
				var movement = client.user.meta().movement();
				var target = new Position(1000, 72, -850);
				MutablePlayerTeleportPacket packet = WirePackets.createPlayPacket(Server.POSITION, protocol);
				packet.setPosition(target);
				packet.setTeleportId(42);
				assertTrue(client.channel.writeOutbound(client.encode(Server.POSITION, packet)));
				client.read(Server.BUNDLE_DELIMITER);
				var before = client.read(client.feedbackType);
				client.read(Server.POSITION);
				var after = client.read(client.feedbackType);
				client.read(Server.BUNDLE_DELIMITER);

				client.ack(before);
				// On split-ack clients the movement timeout can also precede trailing feedback.
				if (protocol == 768) client.controller.onResendTimeout(client.user);
				client.ack(after);
				assertTrue(client.controller.forwardMovementPackets(client.user));
				assertEquals(target, movement.verifiedLastPosition());
				assertNull(client.channel.readOutbound());

				MutableTeleportAcceptPacket accept = WirePackets.createPlayPacket(PacketType.Client.TELEPORT_ACCEPT, protocol);
				accept.setTeleportId(42);
				if (protocol == 777) accept.setPositionAndRotation(new PositionAndRotation(target, Rotation.zero()));
				assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
				client.channel.<ByteBuf>readInbound().release();
				if (protocol == 768) assertTrue(movement.splitTeleportAcceptPacketNumber > 0);
				assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
			}
		}
	}

	@Test
	void bypassTimeoutAppliesQueuedRelativeTeleportsOnceAndReleasesRecovery() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(768, TrustFactor.BYPASS)) {
			var enforcement = TeleportController.class.getDeclaredField("teleportFeedbackSyncEnforcement");
			enforcement.setAccessible(true);
			enforcement.setBoolean(client.controller, false);
			feedback.linker.linkSubscriptionsIn(client.controller);
			var movement = client.user.meta().movement();
			movement.beginRecovery();
			for (int i = 0; i < 2; i++) {
				MutablePlayerTeleportPacket packet = WirePackets.createPlayPacket(Server.POSITION, client.protocol);
				packet.setPosition(new Position(0, 5, 0));
				packet.setFlags(EnumSet.of(Relative.Y));
				packet.setTeleportId(i);
				assertTrue(client.channel.writeOutbound(client.encode(Server.POSITION, packet)));
				client.read(Server.POSITION);
			}
			assertFalse(client.controller.processMovementPackets(client.user));
			client.controller.onResendTimeout(client.user);
			client.controller.onResendTimeout(client.user);
			assertTrue(client.controller.forwardMovementPackets(client.user));
			assertEquals(new Position(0, 74, 0), movement.verifiedLastPosition());
			assertFalse(movement.inRecovery);
			assertNull(client.channel.readOutbound());
		}
	}

	@Test
	void correctionsBracketTheClientMotionExactlyOnce() throws Exception {
		for (int protocol : new int[]{47, 765, 768, 777}) verifyCorrections(protocol);
	}

	@Test
	void movementCorrectionSendsBeforeReturningOnTheConnectionThread() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(777)) {
			var target = PositionMoveRotation.withoutRotation(new Position(5, 72, 0), new Motion(0, 0.25, 0));
			client.controller.movementCorrection(client.user, new MovementCorrection(target, true));

			assertTrue(client.user.meta().movement().inRecovery);
			assertEquals(Boolean.TRUE, client.pending().simulatedOnGround());
			client.read(client.feedbackType);
			PlayerTeleportPacket packet = client.read(Server.POSITION);
			assertEquals(target.position(), packet.position());
			assertEquals(target.motion(), packet.motion());
			client.read(client.feedbackType);
			assertNull(client.channel.readOutbound());
		}
	}

	@Test
	void rejectedConnectionTaskReleasesRecovery() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(777)) {
			var controller = new TeleportController() {
				@Override void executeOnConnection(User user, Runnable task) {
					throw new RejectedExecutionException("Connection closed");
				}
			};
			var target = PositionMoveRotation.withoutRotation(new Position(5, 72, 0), Motion.newEmpty());
			assertThrows(RejectedExecutionException.class, () -> controller.movementCorrection(client.user, target));
			assertTrue(controller.setbackTeleportsAllowed(client.user));
			assertNull(client.channel.readOutbound());
		}
	}

	@Test
	void skippedCorrectionLeavesNoConfirmationOrFeedbackToWaitFor() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(765)) {
			var movement = client.user.meta().movement();
			var scheduled = new ArrayDeque<Runnable>();
			var controller = new TeleportController() {
				boolean onConnection;
				@Override void executeOnConnection(User user, Runnable task) {
					if (onConnection) super.executeOnConnection(user, task);
					else scheduled.add(task);
				}
			};
			var target = new PositionMoveRotation(new Position(5, 72, 0), new Motion(0, 0.25, 0), Rotation.zero());
			controller.movementCorrection(client.user, target);
			assertTrue(movement.inRecovery);
			assertEquals(1, scheduled.size());
			controller.onConnection = true;
			movement.criticalFlyingDisallowStacks = 1;
			client.enterConfiguration();
			controller.teleport(client.user, target, EnumSet.of(Relative.Y));
			assertTrue(movement.inRecovery, "A skipped external teleport must leave the queued correction alone");
			scheduled.remove().run();

			assertTrue(movement.pendingTeleports.get().isEmpty());
			assertEquals(0, client.user.meta().connection().feedbackQueue().size());
			assertFalse(movement.inRecovery);
			assertFalse(movement.criticalFlyingDisallowWasTeleported);
			assertNull(client.channel.readOutbound());
			client.channel.checkException();
		}
	}

	@Test
	void skippedRetryKeepsTheDispatchedTeleportAsTheRecoveryTarget() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(765)) {
			var target = PositionMoveRotation.withoutRotation(new Position(5, 72, 0), Motion.newEmpty());
			client.controller.teleport(client.user, target, EnumSet.noneOf(Relative.class));
			Teleport original = client.pending();
			client.controller.movementCorrection(client.user, target);
			int writes = client.channel.outboundMessages().size();
			int markers = client.user.meta().connection().feedbackQueue().size();

			client.enterConfiguration();
			client.controller.onResendTimeout(client.user);

			assertSame(original, client.pending());
			assertTrue(client.user.meta().movement().inRecovery);
			assertEquals(writes, client.channel.outboundMessages().size());
			assertEquals(markers, client.user.meta().connection().feedbackQueue().size());
		}
	}

	private void verifyCorrections(int protocol) throws Exception {
		try (var feedback = new NativeFeedbackTestSupport()) {
			// Exercise both directions of client/server version mismatch.
			MinecraftVersion.setCurrent(protocol >= 768 ? MinecraftVersions.VER1_8_0 : MinecraftVersions.VER26_3);
			for (boolean additive : new boolean[]{false, true}) {
				try (var client = new Client(protocol)) {
					feedback.linker.linkSubscriptionsIn(client.controller);
					client.user.meta().movement().criticalFlyingDisallowStacks = 1;
					var flags = EnumSet.of(Relative.Y);
					if (additive) flags.add(Relative.DELTA_Y);
					client.controller.teleport(client.user, new PositionMoveRotation(
						new Position(5, 72, 0), new Motion(0, 0.25, 0), Rotation.zero()), flags);
					var teleport = client.pending();
					assertTrue(client.user.meta().movement().criticalFlyingDisallowWasTeleported);
					var before = client.read(client.feedbackType);
					PlayerTeleportPacket position = client.read(Server.POSITION);
					assertEquals(teleport.id(), position.teleportId());
					assertEquals(protocol >= 107, teleport.id().isPresent());
					if (protocol < 768) {
						assertEquals(EnumSet.of(Relative.Y), position.flags());
						MotionUpdate companion = client.read(additive ? Server.EXPLOSION : Server.ENTITY_VELOCITY);
						assertEquals(0.25, companion.motion().motionY());
					} else {
						assertEquals(flags, position.flags());
						assertEquals(0.25, position.motion().motionY());
					}
					var after = client.read(client.feedbackType);
					assertNull(client.channel.readOutbound());
					assertFalse(teleport.isAllowed());
					client.ack(before);
					assertTrue(teleport.isAllowed());
					client.ack(after);
					assertFalse(teleport.isAllowed());
					assertNotSame(teleport, client.pending());
					feedback.linker.removeSubscriptionsOf(client.controller);
				}
			}
		}
	}

	static final class Client implements AutoCloseable {
		final TeleportController controller = new TeleportController();
		final EmbeddedChannel channel = new EmbeddedChannel();
		final Binding binding;
		final int protocol;
		final Server feedbackType;
		final User user;

		Client(int protocol) throws Exception {
			this(protocol, TrustFactor.DARK_RED);
		}

		Client(int protocol, TrustFactor trustFactor) throws Exception {
			this.protocol = protocol;
			feedbackType = protocol < 755 ? Server.TRANSACTION_OUT : Server.PING;
			channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
			channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
			binding = Binding.bind(channel);
			var world = FakeWorldFactory.createWorld((name, args) -> null);
			UUID id = UUID.randomUUID();
			var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
				case "getUniqueId" -> id;
				case "getWorld" -> world;
				case "getLocation" -> new Location(world, 0, 64, 0);
				case "getEntityId" -> 7;
				default -> null;
			});
			user = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
				case "protocolVersion" -> protocol;
				case "binding" -> binding;
				case "trustFactor" -> trustFactor;
				default -> null;
			});
			var field = Binding.class.getDeclaredField("user");
			field.setAccessible(true);
			field.set(binding, user);
			ByteBuf handshake = channel.alloc().buffer();
			WirePackets.encodePacket(ConnectionState.HANDSHAKING, new HandshakeWirePacket(protocol, "localhost", 25565, ConnectionState.LOGIN), protocol, handshake);
			assertTrue(channel.writeInbound(handshake));
			channel.<ByteBuf>readInbound().release();
			ByteBuf login = channel.alloc().buffer();
			VARINT.encode(login, PacketTypeRegistries.clientbound().idOf(ConnectionState.LOGIN, Server.SUCCESS, protocol));
			assertTrue(channel.writeOutbound(login));
			channel.<ByteBuf>readOutbound().release();
			if (binding.connectionState() == ConnectionState.LOGIN) {
				for (var type : new PacketType.Client[]{PacketType.Client.LOGIN_ACK, PacketType.Client.FINISH_CONFIGURATION}) {
					ByteBuf input = channel.alloc().buffer();
					VARINT.encode(input, PacketTypeRegistries.serverbound().idOf(binding.connectionState(), type, protocol));
					assertTrue(channel.writeInbound(input));
					channel.<ByteBuf>readInbound().release();
				}
			}
			assertEquals(PLAY, binding.connectionState());
		}

		void enterConfiguration() {
			ByteBuf ack = channel.alloc().buffer();
			VARINT.encode(ack, PacketTypeRegistries.serverbound().idOf(PLAY, PacketType.Client.CONFIGURATION_ACK, protocol));
			assertTrue(channel.writeInbound(ack));
			channel.<ByteBuf>readInbound().release();
			assertEquals(ConnectionState.CONFIGURATION, binding.connectionState());
		}

		Teleport pending() {
			var teleports = user.meta().movement().pendingTeleports.get();
			assertEquals(1, teleports.size());
			return teleports.getFirst();
		}

		ByteBuf encode(PacketType type, Packet packet) {
			assertSame(type, packet.type());
			ByteBuf bytes = channel.alloc().buffer();
			WirePackets.encodePacket(PLAY, packet, protocol, bytes);
			return bytes;
		}

		<T extends Packet> T read(Server type) {
			ByteBuf bytes = channel.readOutbound();
			assertNotNull(bytes, type.name());
			try {
				assertEquals(PacketTypeRegistries.clientbound().idOf(PLAY, type, protocol), VARINT.decode(bytes.duplicate()));
				return WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, bytes);
			} finally {
				bytes.release();
			}
		}

		void ack(Packet marker) {
			var ack = NativeFeedbackTestSupport.acknowledgement(user, marker);
			assertFalse(channel.writeInbound(encode(ack.packetId(), ack.packet())));
		}

		@Override
		public void close() {
			binding.close();
			channel.finishAndReleaseAll();
		}
	}
}
