/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.dispatch;

import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.linker.packet.PacketEventSubscriber;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import ac.intave.samples.event.TeleportEvent;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.MotionUpdate;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.immutable.PlayerPositionLookPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerTeleportPacket;
import de.jpx3.intave.packet.contract.immutable.TeleportAcceptPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerLookPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerPositionLookPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerPositionPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerTeleportPacket;
import de.jpx3.intave.packet.contract.mutable.MutableTeleportAcceptPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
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
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static org.junit.jupiter.api.Assertions.*;

class NativeTeleportFeedbackTest {
	@Test
	void protocolFiveGroundedReplyReleasesMovementBeforeTrailingFeedback() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(5)) {
			client.linkMovementForwarding(feedback);

			double eyeY = 79.0D + 1.62F;
			assertTrue(client.channel.writeOutbound(client.channel.alloc().buffer().writeByte(8)
				.writeDouble(-31.75).writeDouble(eyeY).writeDouble(-86.5).writeFloat(30).writeFloat(10).writeBoolean(true)));
			var before = client.readFeedback(true);
			client.read(Server.POSITION);
			var after = client.readFeedback(true);
			assertFalse(client.controller.forwardMovementPackets(client.user));
			client.ack(before);
			assertTrue(client.channel.writeInbound(client.channel.alloc().buffer().writeByte(6)
				.writeDouble(-31.75).writeDouble(79).writeDouble(eyeY).writeDouble(-86.5)
				.writeFloat(30).writeFloat(10).writeBoolean(true)));
			client.readInbound(PacketType.Client.POSITION_LOOK);
			client.ack(after);
			assertTrue(client.controller.forwardMovementPackets(client.user));
			assertEquals(new Position(-31.75, 79, -86.5), client.user.meta().movement().verifiedLastPosition());
			assertNull(client.channel.readOutbound());
		}
	}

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
			assertEquals(protocol < 768, teleport.relativeSet().contains(Relative.DELTA_X));
			assertFalse(teleport.isAllowed());
			if (protocol >= 762) client.read(Server.BUNDLE_DELIMITER);
			var before = client.readFeedback(true);
			PlayerTeleportPacket position = client.read(Server.POSITION);
			assertEquals(EnumSet.of(Relative.X), position.copyFlags());
			assertEquals(teleport.id(), position.teleportId());
			var after = client.readFeedback(true);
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
	void splitTeleportReplyUsesPositionFlagsForMotionUntilSeparateDeltaFlagsExist() throws Exception {
		for (int protocol : new int[]{404, 477, 498, 578, 754, 756, 758, 762, 763, 764, 765, 766, 767, 768, 774}) {
			try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(protocol)) {
				MinecraftVersion.setCurrent(new MinecraftVersion("1.16.5"));
				client.linkMovementForwarding(feedback);
				var movement = client.user.meta().movement();
				movement.setVerifiedLastPosition(new Position(3, 64, 7), "before relative teleport");
				movement.setBaseMotion(0.125, -0.25, 0.5);
				var flags = EnumSet.of(Relative.X, Relative.Y);
				if (protocol >= 768) {
					flags.add(Relative.DELTA_Z);
				}
				MutablePlayerTeleportPacket packet = WirePackets.createPlayPacket(Server.POSITION, protocol);
				packet.setPosition(new Position(5, 2, 10));
				packet.setFlags(flags);
				packet.setTeleportId(42);
				assertTrue(client.channel.writeOutbound(client.encode(Server.POSITION, packet)));
				if (protocol >= 762) {
					client.read(Server.BUNDLE_DELIMITER);
				}
				var before = client.readFeedback(true);
				PlayerTeleportPacket sent = client.read(Server.POSITION);
				assertEquals(flags, sent.copyFlags());
				var after = client.readFeedback(true);
				if (protocol >= 762) {
					client.read(Server.BUNDLE_DELIMITER);
				}
				client.ack(before);

				MutableTeleportAcceptPacket accept = WirePackets.createPlayPacket(PacketType.Client.TELEPORT_ACCEPT, protocol);
				accept.setTeleportId(42);
				assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
				client.readInbound(PacketType.Client.TELEPORT_ACCEPT);
				MutablePlayerPositionLookPacket reply = WirePackets.createPlayPacket(PacketType.Client.POSITION_LOOK, protocol);
				reply.setPosition(new Position(8, 66, 10));
				assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.POSITION_LOOK, reply)));
				client.readInbound(PacketType.Client.POSITION_LOOK);
				client.ack(after);

				assertEquals(reply.position(), movement.verifiedLastPosition());
				Motion expected = protocol < 768 ? new Motion(0.125, -0.25, 0) : new Motion(0, 0, 0.5);
				assertEquals(expected, movement.mutableBaseMotionCopy(), "protocol " + protocol);
			}
		}
	}

	@Test
	void nativeCombinedAcceptForwardsOnlyTheResolvedDestinationUntilTheClientCatchesUp() throws Exception {
		for (int protocol : new int[]{777, 778}) {
			try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(protocol)) {
				feedback.linker.linkSubscriptionsIn(client.controller);
				var movement = client.user.meta().movement();
				var start = new Position(3, 64, 7);
				var target = new Position(8, 72, 7);
				var view = new Rotation(90, 15);
				movement.setVerifiedLastPosition(start, "before relative teleport");
				movement.setOnGround(false);
				client.blocks.horizontalFill(71);
				MutablePlayerTeleportPacket packet = WirePackets.createPlayPacket(Server.POSITION, protocol);
				packet.setPosition(new Position(5, 72, 0));
				packet.setFlags(EnumSet.of(Relative.X, Relative.Z));
				packet.setTeleportId(42);
				assertTrue(client.channel.writeOutbound(client.encode(Server.POSITION, packet)));
				client.read(Server.BUNDLE_DELIMITER);
				var before = client.readFeedback(true);
				client.read(Server.POSITION);
				client.readFeedback(true);
				client.read(Server.BUNDLE_DELIMITER);
				var pending = client.pending();
				client.ack(before);

				// A passenger can acknowledge the native ID while still at the previous position.
				MutableTeleportAcceptPacket accept = WirePackets.createPlayPacket(PacketType.Client.TELEPORT_ACCEPT, protocol);
				accept.setTeleportId(42);
				accept.setPositionAndRotation(new PositionAndRotation(start, view));
				assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
				TeleportAcceptPacket forwarded = client.readInbound(PacketType.Client.TELEPORT_ACCEPT);
				assertEquals(42, forwarded.teleportId());
				assertEquals(new PositionAndRotation(target, view), forwarded.positionAndRotation());
				assertSame(pending, client.pending());
				assertFalse(pending.wasAccepted());
				assertEquals(start, movement.verifiedLastPosition());
				assertFalse(client.controller.forwardMovementPackets(client.user));
				assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));

				accept.setPositionAndRotation(new PositionAndRotation(target, view));
				assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
				PlayerPositionLookPacket confirmed = client.readInbound(PacketType.Client.POSITION_LOOK);
				assertEquals(target, confirmed.position());
				assertEquals(Boolean.TRUE, confirmed.onGround());
				assertTrue(pending.wasAccepted());
				assertEquals(target, movement.verifiedLastPosition());
				assertTrue(client.controller.forwardMovementPackets(client.user));
				assertNull(client.channel.readInbound());
			}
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
				var before = client.readFeedback(true);
				client.read(Server.POSITION);
				var after = client.readFeedback(true);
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
				if (protocol == 777) {
					// The fallback already retired the queue entry. Only its original destination is valid.
					var laterPosition = new Position(1000, 71, -850);
					movement.setVerifiedLastPosition(laterPosition, "movement after teleport fallback");
					accept.setPositionAndRotation(new PositionAndRotation(laterPosition, Rotation.zero()));
					assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
					accept.setPositionAndRotation(new PositionAndRotation(target, Rotation.zero()));
				}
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
			feedback.linker.linkSubscriptionsIn(client.controller);
			var movement = client.user.meta().movement();
			movement.beginRecovery();
			for (int i = 0; i < 2; i++) {
				MutablePlayerTeleportPacket packet = WirePackets.createPlayPacket(Server.POSITION, client.protocol);
				packet.setPosition(new Position(0, 5, 0));
				packet.setFlags(EnumSet.of(Relative.Y));
				packet.setTeleportId(i);
				assertTrue(client.channel.writeOutbound(client.encode(Server.POSITION, packet)));
				client.read(Server.BUNDLE_DELIMITER);
				client.readFeedback(true);
				client.read(Server.POSITION);
				client.readFeedback(true);
				client.read(Server.BUNDLE_DELIMITER);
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
	void movementCorrectionFlushesThePipelineBeforeReturningOnTheConnectionThread() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(777)) {
			var packetsAtFlush = new ArrayList<Integer>();
			// The sender flushes each encoded packet from its own context toward the pipeline head.
			client.channel.pipeline().addFirst(new ChannelOutboundHandlerAdapter() {
				@Override
				public void flush(ChannelHandlerContext context) {
					context.flush();
					packetsAtFlush.add(client.channel.outboundMessages().size());
				}
			});
			var target = PositionMoveRotation.withoutRotation(new Position(5, 72, 0), new Motion(0, 0.25, 0));
			var corrections = new ArrayList<PositionMoveRotation>();
			client.controller.movementCorrection(client.user, target, true, () -> {
				assertFalse(client.user.meta().connection().feedbackAndTeleportLock.isHeldByCurrentThread());
				corrections.add(target);
			});

			assertEquals(Arrays.asList(target), corrections);
			assertEquals(Arrays.asList(1, 2, 3), packetsAtFlush);
			assertTrue(client.user.meta().movement().inRecovery);
			assertEquals(Boolean.TRUE, client.pending().simulatedOnGround());
			client.readFeedback(false);
			PlayerTeleportPacket packet = client.read(Server.POSITION);
			assertEquals(target.position(), packet.position());
			assertEquals(target.motion(), packet.copyMotion());
			client.readFeedback(false);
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
			var corrections = new ArrayList<PositionMoveRotation>();
			controller.movementCorrection(client.user, target, null, () -> corrections.add(target));
			assertTrue(movement.inRecovery);
			assertEquals(1, scheduled.size());
			controller.onConnection = true;
			movement.criticalFlyingDisallowStacks = 1;
			client.enterConfiguration();
			controller.teleport(client.user, target, EnumSet.of(Relative.Y));
			assertTrue(movement.inRecovery, "A skipped external teleport must leave the queued correction alone");
			scheduled.remove().run();

			assertTrue(corrections.isEmpty());
			assertTrue(movement.pendingTeleports.get().isEmpty());
			assertEquals(0, client.user.meta().connection().feedbackQueue().size());
			assertFalse(movement.inRecovery);
			assertFalse(movement.criticalFlyingDisallowWasTeleported);
			assertNull(client.channel.readOutbound());
			client.channel.checkException();
		}
	}

	@Test
	void hiddenSplitAcceptAndNormalMovementShareOneServerPositionPerTick() throws Exception {
		for (int protocol : new int[]{774, 776}) {
			try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(protocol)) {
				client.linkMovementForwarding(feedback);
				var movement = client.user.meta().movement();
				var target = new Position(5, 72, 0);
				client.controller.teleport(client.user, PositionMoveRotation.withoutMotion(target, Rotation.zero()), EnumSet.noneOf(Relative.class));
				var correction = client.pending();
				var before = client.readFeedback(false);
				client.read(Server.POSITION);
				client.readFeedback(false);
				client.ack(before);

				MutableTeleportAcceptPacket accept = WirePackets.createPlayPacket(PacketType.Client.TELEPORT_ACCEPT, protocol);
				accept.setTeleportId(correction.id().getAsInt());
				assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
				MutablePlayerPositionLookPacket reply = WirePackets.createPlayPacket(PacketType.Client.POSITION_LOOK, protocol);
				reply.setPosition(target);
				assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.POSITION_LOOK, reply)));
				client.readInbound(PacketType.Client.POSITION_LOOK);
				assertTrue(correction.wasAccepted());

				MutablePlayerPositionPacket move = WirePackets.createPlayPacket(PacketType.Client.POSITION, protocol);
				move.setPosition(new Position(5.1, 72, 0));
				movement.dropPostTickMotionProcessing = true;
				assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.POSITION, move)));
				assertFalse(movement.dropPostTickMotionProcessing);
				assertNull(client.channel.readInbound());

				Packet tickEnd = WirePackets.createPlayPacket(PacketType.Client.CLIENT_TICK_END, protocol);
				assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.CLIENT_TICK_END, tickEnd)));
				client.readInbound(PacketType.Client.CLIENT_TICK_END);
				assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.POSITION, move)));
				client.readInbound(PacketType.Client.POSITION);
			}
		}
	}

	@Test
	void splitClientsRequireBothTickEndAndAServerWithThePositionLimit() throws Exception {
		for (int protocol : new int[]{767, 776}) {
			try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(protocol)) {
				MinecraftVersion.setCurrent(protocol == 767 ? MinecraftVersions.VER26_3 : MinecraftVersions.VER26_2);
				client.linkMovementForwarding(feedback);
				MutablePlayerPositionPacket move = WirePackets.createPlayPacket(PacketType.Client.POSITION, protocol);
				move.setPosition(new Position(0, 64, 0));
				for (int i = 0; i < 2; i++) {
					assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.POSITION, move)));
					client.readInbound(PacketType.Client.POSITION);
					assertFalse(client.user.meta().movement().serverReceivedPositionThisTick);
				}
			}
		}
	}

	@Test
	void forwardedSplitAcceptUsesTheNextPositionLookWithoutConsumingMovement() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(776)) {
			client.linkMovementForwarding(feedback);
			var movement = client.user.meta().movement();
			MutablePlayerPositionLookPacket reply = WirePackets.createPlayPacket(PacketType.Client.POSITION_LOOK, 776);
			reply.setPosition(new Position(0, 64, 0));
			client.forwardSplitReply(42, reply);
			assertFalse(movement.serverReceivedPositionThisTick);

			assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.POSITION_LOOK, reply)));
			client.readInbound(PacketType.Client.POSITION_LOOK);
			assertTrue(movement.serverReceivedPositionThisTick);

			var accept = client.forwardSplitReply(43, reply);
			assertTrue(movement.serverReceivedPositionThisTick);
			// A repeated ID is hidden. ViaBackwards sees only the movement that follows it.
			assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
			movement.dropPostTickMotionProcessing = true;
			assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.POSITION_LOOK, reply)));
		}
	}

	@Test
	void combinedAcceptAndMovementBothForwardOnOlderServers() throws Exception {
		for (var server : new MinecraftVersion[]{MinecraftVersions.VER26_2, MinecraftVersions.VER1_8_0}) {
			try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(777)) {
				MinecraftVersion.setCurrent(server);
				client.linkMovementForwarding(feedback);
				MutablePlayerPositionPacket move = WirePackets.createPlayPacket(PacketType.Client.POSITION, 777);
				move.setPosition(new Position(0, 64, 0));
				assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.POSITION, move)));
				client.readInbound(PacketType.Client.POSITION);

				// The same tick's hidden correction must still reach the server as POSITION_LOOK.
				var target = new Position(5, 72, 0);
				client.controller.teleport(client.user, PositionMoveRotation.withoutMotion(target, Rotation.zero()), EnumSet.noneOf(Relative.class));
				var correction = client.pending();
				var before = client.readFeedback(false);
				client.read(Server.POSITION);
				client.readFeedback(false);
				client.ack(before);

				MutableTeleportAcceptPacket accept = WirePackets.createPlayPacket(PacketType.Client.TELEPORT_ACCEPT, 777);
				accept.setTeleportId(correction.id().getAsInt());
				accept.setPositionAndRotation(new PositionAndRotation(target, Rotation.zero()));
				assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
				PlayerPositionLookPacket forwarded = client.readInbound(PacketType.Client.POSITION_LOOK);
				assertEquals(target, forwarded.position());
				assertTrue(correction.wasAccepted());
				assertFalse(client.user.meta().movement().serverReceivedPositionThisTick);
				assertNull(client.channel.readInbound());
			}
		}
	}

	@Test
	void hiddenCombinedAcceptForwardsPositionLookToServer() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport(); var client = new Client(777)) {
			client.linkMovementForwarding(feedback);
			var movement = client.user.meta().movement();
			movement.setOnGround(true);
			var target = new Position(5, 72, 0);
			var view = new Rotation(90, 15);
			client.controller.teleport(client.user, PositionMoveRotation.withoutMotion(target, view), EnumSet.noneOf(Relative.class));
			Teleport correction = client.pending();
			var before = client.readFeedback(false);
			client.read(Server.POSITION);
			client.readFeedback(false);
			client.ack(before);

			// Unconfirmed or mismatched custom accepts must not inject movement packets.
			MutableTeleportAcceptPacket mismatched = WirePackets.createPlayPacket(PacketType.Client.TELEPORT_ACCEPT, 777);
			mismatched.setTeleportId(correction.id().getAsInt());
			mismatched.setPositionAndRotation(new PositionAndRotation(0, 64, 0, view.yaw(), view.pitch()));
			assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, mismatched)));
			assertNull(client.channel.readInbound());
			assertFalse(movement.serverReceivedPositionThisTick);

			// First custom accept in the tick forwards POSITION_LOOK without injecting CLIENT_TICK_END.
			MutableTeleportAcceptPacket accept = WirePackets.createPlayPacket(PacketType.Client.TELEPORT_ACCEPT, 777);
			accept.setTeleportId(correction.id().getAsInt());
			accept.setPositionAndRotation(new PositionAndRotation(target, view));
			assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
			PlayerPositionLookPacket forwarded = client.readInbound(PacketType.Client.POSITION_LOOK);
			assertEquals(target, forwarded.position());
			assertEquals(view, forwarded.rotation());
			assertEquals(Boolean.FALSE, forwarded.onGround());
			assertEquals(Boolean.FALSE, forwarded.horizontalCollision());
			assertNull(client.channel.readInbound());
			assertTrue(movement.serverReceivedPositionThisTick);

			// Spoofed negative accepts after confirmation must be dropped without forwarding movement.
			assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
			assertNull(client.channel.readInbound());

			// A client position packet in the same tick must be withheld, while rotation-only still forwards.
			movement.dropPostTickMotionProcessing = true;
			MutablePlayerPositionLookPacket sameTickMove = WirePackets.createPlayPacket(PacketType.Client.POSITION_LOOK, 777);
			sameTickMove.setPosition(new Position(6, 72, 0));
			sameTickMove.setRotation(view);
			assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.POSITION_LOOK, sameTickMove)));
			assertNull(client.channel.readInbound());
			assertFalse(movement.dropPostTickMotionProcessing);

			MutablePlayerLookPacket sameTickLook = WirePackets.createPlayPacket(PacketType.Client.LOOK, 777);
			sameTickLook.setRotation(new Rotation(95, 15));
			assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.LOOK, sameTickLook)));
			client.readInbound(PacketType.Client.LOOK);
			assertNull(client.channel.readInbound());

			// A second custom accept in the same tick must not inject another POSITION_LOOK.
			var nextTarget = new Position(8, 72, 0);
			client.controller.teleport(client.user, PositionMoveRotation.withoutMotion(nextTarget, view), EnumSet.noneOf(Relative.class));
			Teleport second = client.pending();
			var secondBefore = client.readFeedback(false);
			client.read(Server.POSITION);
			client.readFeedback(false);
			client.ack(secondBefore);

			MutableTeleportAcceptPacket secondAccept = WirePackets.createPlayPacket(PacketType.Client.TELEPORT_ACCEPT, 777);
			secondAccept.setTeleportId(second.id().getAsInt());
			secondAccept.setPositionAndRotation(new PositionAndRotation(nextTarget, view));
			assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, secondAccept)));
			assertTrue(second.wasAccepted());
			assertNull(client.channel.readInbound());

			// CLIENT_TICK_END resets the guard for the next tick.
			Packet tickEnd = WirePackets.createPlayPacket(PacketType.Client.CLIENT_TICK_END, 777);
			assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.CLIENT_TICK_END, tickEnd)));
			client.readInbound(PacketType.Client.CLIENT_TICK_END);
			assertFalse(movement.serverReceivedPositionThisTick);

			// If a normal position already forwarded in the new tick, a later custom accept must not inject POSITION_LOOK.
			movement.dropPostTickMotionProcessing = true;
			assertTrue(client.channel.writeInbound(client.encode(PacketType.Client.POSITION_LOOK, sameTickMove)));
			client.readInbound(PacketType.Client.POSITION_LOOK);
			assertTrue(movement.serverReceivedPositionThisTick);

			var thirdTarget = new Position(10, 72, 0);
			client.controller.teleport(client.user, PositionMoveRotation.withoutMotion(thirdTarget, view), EnumSet.noneOf(Relative.class));
			Teleport third = client.pending();
			var thirdBefore = client.readFeedback(false);
			client.read(Server.POSITION);
			client.readFeedback(false);
			client.ack(thirdBefore);

			MutableTeleportAcceptPacket thirdAccept = WirePackets.createPlayPacket(PacketType.Client.TELEPORT_ACCEPT, 777);
			thirdAccept.setTeleportId(third.id().getAsInt());
			thirdAccept.setPositionAndRotation(new PositionAndRotation(thirdTarget, view));
			assertFalse(client.channel.writeInbound(client.encode(PacketType.Client.TELEPORT_ACCEPT, thirdAccept)));
			assertTrue(third.wasAccepted());
			assertNull(client.channel.readInbound());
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
					var before = client.readFeedback(false);
					PlayerTeleportPacket position = client.read(Server.POSITION);
					assertEquals(teleport.id(), position.teleportId());
					assertEquals(protocol >= 107, teleport.id().isPresent());
					if (protocol < 768) {
						assertEquals(EnumSet.of(Relative.Y), position.copyFlags());
						MotionUpdate companion = client.read(additive ? Server.EXPLOSION : Server.ENTITY_VELOCITY);
						assertEquals(0.25, companion.copyMotion().motionY());
					} else {
						assertEquals(flags, position.copyFlags());
						assertEquals(0.25, position.copyMotion().motionY());
					}
					var after = client.readFeedback(false);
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
		final TeleportController controller = new TeleportController() {
			@Override
			void emitTeleport(User user, TeleportEvent event) {
			}
		};
		final EmbeddedChannel channel = new EmbeddedChannel();
		final MockFullBlockStaticPlane blocks = new MockFullBlockStaticPlane();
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
				case "isDead" -> false;
				default -> null;
			});
			user = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
				case "protocolVersion" -> protocol;
				case "binding" -> binding;
				case "blockCache" -> blocks;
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

		void linkMovementForwarding(NativeFeedbackTestSupport feedback) throws Exception {
			feedback.linker.linkSubscriptionsIn(controller);
			var dispatcher = new MovementDispatcher();
			var field = MovementDispatcher.class.getDeclaredField("teleportController");
			field.setAccessible(true);
			field.set(dispatcher, controller);
			var provider = new OneForAll<MovementDispatcher, PacketEventSubscriber, User>(dispatcher);
			feedback.linker.linkSubscription(provider, MovementDispatcher.class.getMethod(
				"classifyMovement", User.class, PlayerMovement.class, PacketReceiveEvent.class));
			feedback.linker.linkSubscription(provider, MovementDispatcher.class.getMethod(
				"filterMovement", User.class, MutablePlayerMovement.class, Cancellable.class));
			feedback.linker.linkSubscription(provider, MovementDispatcher.class.getMethod(
				"receiveFinalMovement", User.class, MutablePlayerMovement.class, Cancellable.class));
		}

		MutableTeleportAcceptPacket forwardSplitReply(int id, PlayerPositionLookPacket reply) {
			user.meta().movement().expectServerTeleport(OptionalInt.of(id));
			MutableTeleportAcceptPacket accept = WirePackets.createPlayPacket(PacketType.Client.TELEPORT_ACCEPT, protocol);
			accept.setTeleportId(id);
			assertTrue(channel.writeInbound(encode(PacketType.Client.TELEPORT_ACCEPT, accept)));
			readInbound(PacketType.Client.TELEPORT_ACCEPT);
			assertTrue(channel.writeInbound(encode(PacketType.Client.POSITION_LOOK, reply)));
			readInbound(PacketType.Client.POSITION_LOOK);
			return accept;
		}

		void enterConfiguration() {
			ByteBuf start = channel.alloc().buffer();
			VARINT.encode(start, PacketTypeRegistries.clientbound().idOf(PLAY, Server.START_CONFIGURATION, protocol));
			assertTrue(channel.writeOutbound(start));
			channel.<ByteBuf>readOutbound().release();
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

		Packet readFeedback(boolean inBundle) {
			ByteBuf bytes = channel.readOutbound();
			assertNotNull(bytes, "feedback");
			try {
				Packet packet = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, bytes);
				NativeFeedbackTestSupport.assertFeedbackType(protocol, packet.type(), inBundle);
				return packet;
			} finally {
				bytes.release();
			}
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

		<T extends Packet> T readInbound(PacketType.Client type) {
			ByteBuf bytes = channel.readInbound();
			assertNotNull(bytes, type.name());
			try {
				assertEquals(PacketTypeRegistries.serverbound().idOf(PLAY, type, protocol), VARINT.decode(bytes.duplicate()));
				return WirePackets.decodePacket(SERVERBOUND, PLAY, protocol, bytes);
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
