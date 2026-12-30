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

import ac.intave.samples.event.TeleportEvent;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packet.PacketEventSubscriber;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.nayoro.SampleTypes;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.EntityTeleportPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.immutable.PlayerPositionLookPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerTeleportPacket;
import de.jpx3.intave.packet.contract.immutable.TeleportAcceptPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableExplosionPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerPositionLookPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerTeleportPacket;
import de.jpx3.intave.packet.contract.mutable.MutableTeleportAcceptPacket;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket.TeleportChange;
import de.jpx3.intave.packet.wire.vehicle.ClientboundVehicleMoveWirePacket;
import de.jpx3.intave.player.ActionBar;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.channel.ChannelFuture;
import org.bukkit.ChatColor;

import java.util.Deque;
import java.util.EnumSet;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import static de.jpx3.intave.module.feedback.FeedbackOptions.SELF_SYNCHRONIZATION;
import static de.jpx3.intave.packet.CancellationPolicy.DONT_RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ListenerPriority.LAST;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.contract.PacketType.Server;
import static de.jpx3.intave.share.Teleport.LegacyMotionPacket.NONE;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_2;

public class TeleportController implements PacketEventSubscriber {

	@OnSend(priority = LAST, cancellationPolicy = DONT_RECEIVE_CANCELLED)
	public void onOutgoingTeleport(User user, PlayerTeleportPacket packet, PacketSendEvent event) {
		withTeleportLock(user, movement -> {
			Teleport teleport = packet.snapshotTeleport(movement.teleportSequence++);
			teleport.markServerRequested();
			movement.expectServerTeleport(teleport.id());
			debugServerTeleport(user, teleport);
			applyLegacyMotionFlags(user.meta().protocol(), teleport);

			Modules.feedback().doubleSynchronize(
				user, event,
				() -> beforeTeleportTransactionReceive(user, teleport),
				() -> afterTeleportTransactionReceive(user, teleport),
				SELF_SYNCHRONIZATION
			);
			movement.trackTeleport(teleport);
		});
	}

	private void debugServerTeleport(User user, Teleport teleport) {
		if (IntaveControl.DEBUG_TELEPORT_PACKET_STACKTRACE) {
			System.out.println("Teleporting " + user.name() + " with " + teleport);
			Thread.dumpStack();
		}
		if (IntaveControl.DEBUG_TELEPORT_LOCKS) {
			IntaveLogger.logger().info("[Intave] Sent teleportation request to " + user.name());
		}
		if (user.receives(MessageChannel.DEBUG_TELEPORT)) {
			user.sendMessage(IntavePlugin.prefix() + "You were instructed to teleport to " +
				teleport.change().position() + " as " + ChatColor.RED + " it was server-requested");
		}
	}

	private void applyLegacyMotionFlags(ProtocolMetadata protocol, Teleport teleport) {
		if (teleport.legacyMotionPacket() == NONE && protocol.legacyTeleportRelativeMotionBehavior()) {
			teleport.copyRelPosFlagsToRelDeltaFlags();
		}
	}

	@OnSend(stage = AFTER, priority = LAST, cancellationPolicy = DONT_RECEIVE_CANCELLED)
	public void onBoatTeleport(User user, EntityTeleportPacket packet, PacketSendEvent event) {
		if (!(packet instanceof TeleportChange)) return;
		ConnectionMetadata connection = user.meta().connection();
		Entity boat = connection.serverEntityById(packet.entityId());
		if (boat == null || !boat.hasTypeData() || !boat.typeData().isBoat()) return;

		TeleportChange teleport = (TeleportChange) packet;
		UnaryOperator<PositionMoveRotation> change = teleport.snapshotChange();
		boolean onGround = teleport.onGround();
		MovementMetadata movement = user.meta().movement();
		Modules.feedback().doubleSynchronize(user, event, () -> {
			// Mount changes and any in-flight driving packets precede this feedback.
			if (movement.vehicle() != boat || connection.clientEntityById(boat.entityId()) != boat
				|| connection.isSecondaryPassenger(boat.entityId(), user.entityId())) {
				return;
			}
			PositionMoveRotation current = new PositionMoveRotation(
				movement.verifiedLastPosition(), movement.mutableBaseMotionCopy(), movement.vehicleRotation());
			movement.beginBoatTeleport(change.apply(current), onGround);
		}, movement::endBoatTeleport, SELF_SYNCHRONIZATION);
	}

	@OnReceive(cancellationPolicy = DONT_RECEIVE_CANCELLED)
	public void receiveTeleportAccept(User user, Cancellable cancellable, MutableTeleportAcceptPacket packet, PacketReceiveEvent event) {
		if (!receiveTeleportAccept(user, packet, event.incomingPacketNumber())) {
			cancellable.setCancelled(true);
		}
	}

	// Called with the feedback and teleport lock held when the client can respond to this transmission.
	private void expectPositionReply(User user, Teleport teleport) {
		ProtocolMetadata protocol = user.meta().protocol();
		if (!protocol.sendsClientTickEnd() || protocol.teleportAcceptIncludesPositionAndRotation() || !teleport.id().isPresent()) {
			return;
		}
		MovementMetadata movement = user.meta().movement();
		// A retry reopens one reply for the same logical teleport.
		movement.expectedTeleportPositionReplies.put(teleport.uniqueId(), teleport);
		// 1.21.2 and 1.21.3 send the position before the ID.
		if (user.protocolVersion() == VER_1_21_2 && isBoatPassengerTeleport(user, teleport)) {
			movement.expectedPassengerPosition = expectedDestination(movement, teleport).position();
		}
	}

	private boolean isBoatPassengerTeleport(User user, Teleport teleport) {
		return teleport.isServerRequested() && user.protocolVersion() >= VER_1_21_2 && user.meta().movement().isInBoat();
	}

	boolean isPassengerPositionReply(User user, PlayerMovement packet, long packetNumber) {
		return packet instanceof PlayerPositionLookPacket && Boolean.FALSE.equals(packet.onGround())
			&& Boolean.FALSE.equals(packet.horizontalCollision())
			&& (user.protocolVersion() == VER_1_21_2 || packetNumber == user.meta().movement().splitTeleportAcceptPacketNumber + 1);
	}

	private void recordSplitAcknowledgement(User user, TeleportAcceptPacket packet, long packetNumber) {
		MovementMetadata movement = user.meta().movement();
		int id = packet.teleportId();
		movement.lastTeleportAcceptId = id;
		movement.sentTeleportIdBefore = true;
		if (packet.hasPositionAndRotation() || !user.meta().protocol().sendsClientTickEnd()) return;

		for (Teleport transmission : movement.expectedTeleportPositionReplies.values()) {
			if (transmission.matchesId(id)) {
				movement.splitTeleportAcceptPacketNumber = packetNumber;
				finishPositionReply(movement, transmission);
				return;
			}
		}
	}

	// The acknowledgement or trailing feedback proves that all earlier transmissions reached the client.
	private void finishPositionReply(MovementMetadata movement, Teleport transmission) {
		movement.expectedTeleportPositionReplies.values().removeIf(reply -> reply == transmission || reply.uniqueId() < transmission.uniqueId());
	}

	boolean receiveTeleportAccept(User user, MutableTeleportAcceptPacket packet) {
		return receiveTeleportAccept(user, packet, 0L);
	}

	private boolean receiveTeleportAccept(User user, MutableTeleportAcceptPacket packet, long packetNumber) {
		int id = packet.teleportId();
		PositionAndRotation state = packet.positionAndRotation();
		// Combined acknowledgements bypass the movement packet's finite-value check.
		if (state != null && !state.isFinite()) return false;

		MovementMetadata movement = user.meta().movement();
		ProtocolMetadata protocol = user.meta().protocol();
		ReentrantLock lock = user.meta().connection().feedbackAndTeleportLock;
		TeleportEvent event;
		boolean forwardToServer;
		lock.lock();
		try {
			boolean split = state == null || !protocol.teleportAcceptIncludesPositionAndRotation();
			if (split) recordSplitAcknowledgement(user, packet, packetNumber);

			Teleport first = movement.pendingTeleports.get().peekFirst();
			if (first == null || !first.id().isPresent() || !first.canConfirm(id)) {
				return split ? movement.acknowledgeServerTeleport(id) : movement.acknowledgeLateServerTeleport(id, state.position());
			}

			forwardToServer = movement.acknowledgeServerTeleport(id);
			boolean passenger = isBoatPassengerTeleport(user, first);
			if (passenger) {
				// Riders acknowledge POSITION without moving. ENTITY_TELEPORT moves the boat.
				movement.completePendingTeleport();
				if (split) {
					movement.expectedPassengerPosition = user.protocolVersion() == VER_1_21_2
						? null : expectedDestination(movement, first).position();
				}
			}
			if (split) return forwardToServer;

			PositionMoveRotation expected = expectedDestination(movement, first);
			if (passenger || !expected.position().isWithin(state.position(), Teleport.CONFIRMATION_TOLERANCE)) {
				// The server processes the reply as movement. Never forward an unverified position.
				if (forwardToServer) packet.setPositionAndRotation(state.withPosition(expected.position()));
				return forwardToServer;
			}
			event = acceptTeleport(user, first, expected, state.rotation());
		} finally {
			lock.unlock();
		}
		emitTeleport(user, event);
		// A retry can confirm recovery after the server consumed the ID. Only forward the movement.
		if (!forwardToServer && !movement.serverReceivedPositionThisTick) {
			movement.serverReceivedPositionThisTick = tracksServerPositions(protocol);
			forwardTeleportMovement(user, state);
		}
		return forwardToServer;
	}

	private boolean tracksServerPositions(ProtocolMetadata protocol) {
		// Pre-1.21.2 clients have no tick-end packet here to reset the guard.
		return protocol.sendsClientTickEnd() && MinecraftVersions.VER26_3.atOrAbove();
	}

	boolean isTranslatedTeleportReply(MovementMetadata movement, PlayerMovement packet) {
		return movement.awaitingTranslatedTeleportPosition && packet instanceof PlayerPositionLookPacket;
	}

	@OnReceive(stage = AFTER, priority = LAST, cancellationPolicy = DONT_RECEIVE_CANCELLED)
	public void observeForwardedTeleportAccept(User user, TeleportAcceptPacket packet) {
		// ViaBackwards folds the next forwarded POSITION_LOOK into this ID. For hidden
		// corrections and retries it sees no ID, so the reply is ordinary movement.
		if (!packet.hasPositionAndRotation() && tracksServerPositions(user.meta().protocol())) {
			user.meta().movement().awaitingTranslatedTeleportPosition = true;
		}
	}

	@OnReceive(stage = AFTER, priority = LAST, cancellationPolicy = DONT_RECEIVE_CANCELLED)
	public void observeForwardedMovement(User user, PlayerMovement packet) {
		if (packet.isVehicleMove() || !packet.hasPosition()) return;
		MovementMetadata movement = user.meta().movement();
		if (isTranslatedTeleportReply(movement, packet)) {
			movement.awaitingTranslatedTeleportPosition = false;
		} else if (tracksServerPositions(user.meta().protocol())) {
			movement.serverReceivedPositionThisTick = true;
		}
	}

	@OnReceive(stage = AFTER, priority = LAST, cancellationPolicy = DONT_RECEIVE_CANCELLED)
	public void observeForwardedClientTickEnd(User user, ClientTickEndPacket packet) {
		user.meta().movement().serverReceivedPositionThisTick = false;
	}

	void forwardTeleportMovement(User user, PositionAndRotation acceptedState) {
		Binding binding = user.binding();
		if (binding == null) {
			return;
		}
		int protocol = binding.protocolVersion();
		MutablePlayerPositionLookPacket packet = WirePackets.createPlayPacket(
			PacketType.Client.POSITION_LOOK, protocol
		);
		packet.setPosition(acceptedState.position());
		packet.setRotation(acceptedState.rotation());
		packet.setOnGround(user.meta().movement().isOnGroundAt(acceptedState.position()));
		if (protocol >= VER_1_21_2) {
			packet.setHorizontalCollision(false);
		}
		binding.sendServerboundPacketSilently(packet);
	}

	public void movementCorrection(User user, PositionMoveRotation change) {
		movementCorrection(user, change, null, null);
	}

	public void movementCorrection(User user, MovementCorrection correction) {
		movementCorrection(user, correction.change(), correction.onGround(), null);
	}

	public void movementCorrection(User user, PositionMoveRotation change, Boolean onGround, Runnable onSent) {
		MovementMetadata movement = user.meta().movement();
		PositionMoveRotation snapshot;
		long recovery;
		ReentrantLock lock = user.meta().connection().feedbackAndTeleportLock;
		lock.lock();
		try {
			movement.invalidMovement = true;
			if (!movement.pendingTeleports.get().isEmpty()) {
				movement.recoverPendingTeleport();
				return;
			}
			snapshot = PositionMoveRotation.withoutRotation(
				Position.mutableCopy(change.position()), change.motion().copy()
			);
			recovery = movement.beginRecovery();
			if (recovery == -1) {
				return;
			}
		} finally {
			lock.unlock();
		}
		try {
			executeOnConnection(user, () -> sendCorrection(user, recovery, snapshot, onGround, onSent));
		} catch (RuntimeException | Error failure) {
			movement.finishScheduledCorrection(recovery);
			throw failure;
		}
	}

	void sendCorrection(User user, long recovery, PositionMoveRotation snapshot, Boolean onGround, Runnable onSent) {
		MovementMetadata movement = user.meta().movement();
		ReentrantLock lock = user.meta().connection().feedbackAndTeleportLock;
		ChannelFuture sent;
		lock.lock();
		try {
			if (!movement.isCorrectionQueued(recovery) || !movement.pendingTeleports.get().isEmpty()) {
				return;
			}
			// Since 1.21.2 passengers acknowledge POSITION without applying it.
			if (user.protocolVersion() >= VER_1_21_2 && movement.isInVehicle()) {
				if (user.meta().connection().isSecondaryPassenger(movement.vehicle().entityId(), user.entityId())) {
					return;
				}
				PositionMoveRotation target = new PositionMoveRotation(snapshot.position(), snapshot.motion(), movement.vehicleRotation());
				sent = sendTeleport(user, Teleport.vehicleCorrection(movement.teleportSequence++, target, onGround));
			} else {
				Motion motion = movement.applyPendingVelocity(snapshot.motion());
				PositionMoveRotation target = new PositionMoveRotation(snapshot.position(), motion, snapshot.rotation());
				sent = sendPlayerTeleport(user, target, Relative.RELATIVE_ROTATION, onGround);
			}
		} finally {
			try {
				movement.finishScheduledCorrection(recovery);
			} finally {
				lock.unlock();
			}
		}
		notifyOnSuccess(sent, onSent);
	}

	// Register after unlocking since a completed write may call the listener immediately.
	private void notifyOnSuccess(ChannelFuture sent, Runnable onSent) {
		if (onSent != null) {
			sent.addListener(result -> {
				if (result.isSuccess()) {
					onSent.run();
				}
			});
		}
	}

	void executeOnConnection(User user, Runnable task) {
		user.binding().executeOnEventLoop(task);
	}

	private void withTeleportLock(User user, Consumer<MovementMetadata> action) {
		ReentrantLock lock = user.meta().connection().feedbackAndTeleportLock;
		lock.lock();
		try {
			action.accept(user.meta().movement());
		} finally {
			lock.unlock();
		}
	}

	public boolean processMovementPackets(User user) {
		ReentrantLock lock = user.meta().connection().feedbackAndTeleportLock;
		lock.lock();
		try {
			return !user.meta().movement().inRecovery;
		} finally {
			lock.unlock();
		}
	}

	public boolean forwardMovementPackets(User user) {
		MovementMetadata movement = user.meta().movement();
		ReentrantLock lock = user.meta().connection().feedbackAndTeleportLock;
		lock.lock();
		try {
			// A pending teleport withholds delivery even when local simulation can continue.
			return !movement.inRecovery && movement.pendingTeleports.get().isEmpty();
		} finally {
			lock.unlock();
		}
	}

	public boolean setbackTeleportsAllowed(User user) {
		return forwardMovementPackets(user);
	}

	boolean confirmVehicleCorrection(User user, Position position, Rotation rotation) {
		MovementMetadata movement = user.meta().movement();
		ReentrantLock lock = user.meta().connection().feedbackAndTeleportLock;
		lock.lock();
		try {
			Teleport first = movement.pendingTeleports.get().peekFirst();
			// Vanilla skips the snap within 1.0E-5F but still echoes the vehicle position.
			if (first == null || !first.isVehicleCorrection() || !first.isAllowed()
				|| !first.change().position().isWithin(position, 1.0E-5F)) return false;
			applyPendingTeleport(movement, first, first.change(), rotation);
			return true;
		} finally {
			lock.unlock();
		}
	}

	boolean confirmTeleport(User user, Position sentPosition, Rotation sentRotation) {
		return confirmTeleport(user, sentPosition, sentRotation, false);
	}

	boolean confirmTeleport(User user, Position sentPosition, Rotation sentRotation, boolean onGround) {
		MovementMetadata movement = user.meta().movement();
		ProtocolMetadata protocol = user.meta().protocol();
		if (onGround && !protocol.isPreMinecraft8()) return false;
		if (protocol.supportsTeleportAccepts() && !movement.sentTeleportIdBefore) return false;

		ReentrantLock lock = user.meta().connection().feedbackAndTeleportLock;
		TeleportEvent event;
		lock.lock();
		try {
			Deque<Teleport> pending = movement.pendingTeleports.get();
			Teleport first = pending.peekFirst();
			if (first == null || first.isVehicleCorrection()) return false;
			// Protocol 5 echoes the ground flag from the server's absolute position packet.
			if (protocol.isPreMinecraft8() && onGround != Boolean.TRUE.equals(first.simulatedOnGround())) return false;

			PositionMoveRotation expected = expectedDestination(movement, first);
			boolean matches = first.matchesConfirmation(movement.lastTeleportAcceptId, expected.position(), sentPosition);
			if (user.receives(MessageChannel.DEBUG_TELEPORT)) {
				ActionBar.sendActionBar(user.player(), "P:" + pending.size() + " A:" + first.isAllowed()
					+ " V:" + first.wasAccepted() + " I:" + first.id() + " L:" + movement.lastTeleportAcceptId);
				if (!matches) {
					user.sendMessage(IntavePlugin.prefix() + "Movement did not match the teleport request (delta-position: "
						+ expected.position().distanceTo(sentPosition) + ", delta-rotation: "
						+ expected.rotation().distanceTo(sentRotation) + ") to " + expected);
				}
			}
			if (!matches) return false;
			event = acceptTeleport(user, first, expected, sentRotation);
		} finally {
			lock.unlock();
		}
		emitTeleport(user, event);
		return true;
	}

	private PositionMoveRotation expectedDestination(MovementMetadata movement, Teleport teleport) {
		return teleport.expectedPositionMoveRotation(
			movement.verifiedLastPosition(), movement.interactionFacing(), movement.mutableBaseMotionCopy());
	}

	private TeleportEvent acceptTeleport(User user, Teleport teleport, PositionMoveRotation expected, Rotation sentRotation) {
		// Relative rotations use the client's current view, which we may not know exactly.
		applyPendingTeleport(user.meta().movement(), teleport, expected, sentRotation);
		if (user.receives(MessageChannel.DEBUG_TELEPORT)) {
			user.sendMessage(IntavePlugin.prefix() + "Movement matched the teleport request to " + expected);
		}
		return new TeleportEvent(
			SampleTypes.position(expected.position()), SampleTypes.rotation(expected.rotation()),
			teleport.id().isPresent() ? teleport.id().getAsInt() : null
		);
	}

	void emitTeleport(User user, TeleportEvent event) {
		Modules.nayoro().emit(user, event);
	}

	// Called with the feedback and teleport lock held for the head of the queue.
	private void applyPendingTeleport(
		MovementMetadata movement, Teleport teleport, PositionMoveRotation destination, Rotation rotation
	) {
		movement.applyTeleportMovement(destination, teleport.simulatedOnGround());
		if (teleport.isVehicleCorrection()) {
			movement.setVerifiedPosition(destination.position());
			movement.recordRiderPosition(rotation);
		} else {
			movement.discardVelocityBeforeTeleport(teleport.uniqueId());
			movement.setRotation(rotation);
			movement.setLastRotation(rotation);
		}
		movement.completePendingTeleport();
	}

	private void applyServerDestination(MovementMetadata movement, Teleport teleport) {
		// Retain the latest split reply in case the client acknowledges after the fallback.
		movement.expectedTeleportPositionReplies.values().removeIf(reply -> reply.uniqueId() < teleport.uniqueId());
		PositionMoveRotation destination = expectedDestination(movement, teleport);
		movement.rememberLateServerTeleport(teleport, destination.position());
		applyPendingTeleport(movement, teleport, destination, destination.rotation());
	}

	public void onResendTimeout(User user) {
		executeOnConnection(user, () -> retryPendingTeleport(user));
	}

	private void retryPendingTeleport(User user) {
		if (user.receives(MessageChannel.DEBUG_TELEPORT)) {
			user.sendMessage(IntavePlugin.prefix() + ChatColor.RED + "Teleport resend timeout reached, clearing pending teleports.");
		}
		withTeleportLock(user, movement -> {
			Deque<Teleport> teleports = movement.pendingTeleports.get();
			Teleport latest = teleports.peekLast();
			if (latest == null) return;
			if (user.trustFactor() == TrustFactor.BYPASS) {
				while (!teleports.isEmpty()) {
					applyServerDestination(movement, teleports.getFirst());
				}
				return;
			}
			// Resolve the outstanding chain in send order. Replaying an older relative
			// request can apply its offset twice or undo a newer server destination.
			PositionMoveRotation target = new PositionMoveRotation(
				movement.verifiedLastPosition(), movement.mutableBaseMotionCopy(), movement.rotation());
			Boolean onGround = null;
			for (Teleport pending : teleports) {
				target = target.merge(pending.change(), pending.relativeSet());
				if (pending.simulatedOnGround() != null) {
					onGround = pending.simulatedOnGround();
				}
			}
			// Keep the logical sequence and wire ID: native server teleports still
			// require their original acknowledgement. Callback identity belongs to
			// this transmission instance, not to the logical request or packet ID.
			target = new PositionMoveRotation(target.position(),
				movement.applyPendingVelocity(target.motion(), latest.uniqueId()), target.rotation());
			sendTeleport(user, latest.retryAt(target, onGround, user.protocolVersion() >= VER_1_21_2));
		});
	}

	public void teleport(User user, PositionMoveRotation change, Set<Relative> relativeSet) {
		teleport(user, change, relativeSet, null);
	}

	public void teleport(User user, PositionMoveRotation change, Set<Relative> relativeSet, Runnable onSent) {
		PositionMoveRotation snapshot = new PositionMoveRotation(
			Position.mutableCopy(change.position()),
			change.motion().copy(),
			change.rotation().copy()
		);
		Set<Relative> flags = EnumSet.noneOf(Relative.class);
		flags.addAll(relativeSet);
		executeOnConnection(user, () -> {
			ReentrantLock lock = user.meta().connection().feedbackAndTeleportLock;
			ChannelFuture sent;
			lock.lock();
			try {
				if (!user.meta().movement().pendingTeleports.get().isEmpty()) {
					return;
				}
				sent = sendPlayerTeleport(user, snapshot, flags, null);
			} finally {
				lock.unlock();
			}
			notifyOnSuccess(sent, onSent);
		});
	}

	// Called on the connection thread with the feedback and teleport lock held.
	private ChannelFuture sendPlayerTeleport(User user, PositionMoveRotation change, Set<Relative> flags, Boolean onGround) {
		MovementMetadata movement = user.meta().movement();
		ProtocolMetadata protocol = user.meta().protocol();
		// 1.7 sends an absolute rotation. Resolve relative flags once for both the packet and its reply.
		if (protocol.isPreMinecraft8() && !flags.isEmpty()) {
			change = new PositionMoveRotation(movement.verifiedLastPosition(), movement.mutableBaseMotionCopy(),
				movement.interactionFacing()).merge(change, flags);
			flags = EnumSet.noneOf(Relative.class);
		}
		OptionalInt id = protocol.supportsTeleportAccepts()
			? OptionalInt.of(-ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE))
			: OptionalInt.empty();
		Teleport teleport = Teleport.of(movement.teleportSequence++, id, change, flags, onGround, user.protocolVersion() >= VER_1_21_2);
		applyLegacyMotionFlags(protocol, teleport);
		return sendTeleport(user, teleport);
	}

	private Packet teleportPacket(User user, Teleport teleport) {
		if (teleport.isVehicleCorrection()) {
			PositionMoveRotation target = teleport.change();
			return new ClientboundVehicleMoveWirePacket(new PositionAndRotation(target.position(), target.rotation()));
		}
		MutablePlayerTeleportPacket packet = WirePackets.createPlayPacket(Server.POSITION, user.protocolVersion());
		packet.setTeleport(teleport);
		return packet;
	}

	ChannelFuture sendTeleport(User user, Teleport teleport) {
		ChannelFuture sent = PacketSender.sendSilently(user, () -> {
			Packet packet = teleportPacket(user, teleport);
			user.meta().movement().replacePendingTeleports(teleport);
			Modules.feedback().synchronize(user, () -> beforeTeleportTransactionReceive(user, teleport));
			return packet;
		});
		// Dispatch runs inline on this connection's event loop, so a skip is already observable.
		if (sent.isCancelled()) {
			return sent;
		}
		user.meta().movement().recordTeleportDuringFlightRevocation();
		// From 1.21.2 onward, POSITION already carries the motion vector.
		if (user.protocolVersion() < VER_1_21_2) {
			sendLegacyMotion(user, teleport);
		}
		Modules.feedback().synchronize(user, () -> afterTeleportTransactionReceive(user, teleport));
		return sent;
	}

	private void sendLegacyMotion(User user, Teleport teleport) {
		switch (teleport.legacyMotionPacket()) {
			case NONE:
				return;
			case ENTITY_VELOCITY:
				MutableEntityVelocityPacket velocity = WirePackets.createPlayPacket(Server.ENTITY_VELOCITY, user.protocolVersion());
				velocity.setEntityId(user.entityId());
				velocity.setMotion(teleport.change().motion().copy());
				PacketSender.sendSilently(user, velocity);
				return;
			case EXPLOSION:
				MutableExplosionPacket explosion = WirePackets.createPlayPacket(Server.EXPLOSION, user.protocolVersion());
				explosion.setSilentDefaults(user.protocolVersion());
				explosion.setMotion(teleport.change().motion().copy());
				PacketSender.sendSilently(user, explosion);
		}
	}

	// Retries can share an ID and destination. Feedback belongs to one transmission.
	private boolean isPending(MovementMetadata movement, Teleport transmission) {
		for (Teleport pending : movement.pendingTeleports.get()) {
			if (pending == transmission) return true;
		}
		return false;
	}

	void beforeTeleportTransactionReceive(User user, Teleport teleport) {
		withTeleportLock(user, movement -> {
			// A resend may already own validation while this transmission is still reaching the client.
			expectPositionReply(user, teleport);
			if (isPending(movement, teleport)) teleport.allow();
		});
	}

	void afterTeleportTransactionReceive(User user, Teleport teleport) {
		withTeleportLock(user, movement -> {
			movement.expectedPassengerPosition = null;
			boolean isHead = movement.pendingTeleports.get().peekFirst() == teleport;
			if (user.trustFactor() == TrustFactor.BYPASS) {
				// A translated client may acknowledge the teleport after this feedback.
				if (isHead) applyServerDestination(movement, teleport);
				return;
			}
			finishPositionReply(movement, teleport);
			if (!isHead && !isPending(movement, teleport)) return;
			if (!teleport.isAllowed()) {
				user.kick("Severe error occurred in Intave. Please contact the server administrator.");
				return;
			}
			teleport.disallow();
			if (isHead && !teleport.wasAccepted()) onResendTimeout(user);
		});
	}
}
