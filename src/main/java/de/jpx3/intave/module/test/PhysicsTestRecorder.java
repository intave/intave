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

package de.jpx3.intave.module.test;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.update.MotionUpdateMode;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.test.record.MovementFrameState;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.module.test.record.action.ActiveItemReplacementAction;
import de.jpx3.intave.module.test.record.action.ClientTickEndAction;
import de.jpx3.intave.module.test.record.action.ItemCooldownAction;
import de.jpx3.intave.module.test.record.action.ItemUsePacketAction;
import de.jpx3.intave.module.test.record.action.RainChangeAction;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.HeldItemSlot;
import de.jpx3.intave.packet.contract.immutable.ItemUseRequest;
import de.jpx3.intave.packet.contract.immutable.PlayerActionPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerInputPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutableVehicleMovePacket;
import de.jpx3.intave.player.ActionBar;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserLocal;
import de.jpx3.intave.user.meta.MovementMetadata;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.DeflaterOutputStream;

import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.MUTABLE;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.TRUNCATE_EXISTING;

public final class PhysicsTestRecorder extends Module {
	private final UserLocal<AtomicBoolean> recording = UserLocal.withInitial(() -> new AtomicBoolean(false));
	private final UserLocal<MovementRecording> recordingData = UserLocal.withInitial(MovementRecording::createFor);

	// Capture the mount's starting state before MovementDispatcher runs the vehicle simulation.
	@OnReceive(stage = MUTABLE, priority = EARLY)
	public void onVehicleMove(User user, MutableVehicleMovePacket packet) {
		MovementRecording recording = recordingSessionOf(user);
		if (recording == null) return;
		MovementMetadata movement = user.meta().movement();
		if (!movement.isInVehicle() || movement.ignoresMovement(packet)) return;
		recordInitialRain(recording, movement);
		recording.recordMountedMovement(user, packet);
	}

	@OnReceive(stage = AFTER)
	public void recordSteering(User user, PlayerInputPacket packet) {
		MovementRecording recording = recordingSessionOf(user);
		if (recording == null || packet.hasDigitalInput()) return;
		MovementMetadata movement = user.meta().movement();
		if (movement.isInVehicle()) {
			recording.recordSteering(movement.vehicle(), packet.forward(), packet.strafe(), packet.jumping(), packet.dismounting());
		}
	}

	@OnReceive(stage = AFTER)
	public void recordRidingJump(User user, PlayerActionPacket packet) {
		MovementRecording recording = recordingSessionOf(user);
		if (recording == null || packet.playerAction() != PlayerAction.START_RIDING_JUMP) return;
		MovementMetadata movement = user.meta().movement();
		if (movement.isInVehicle()) recording.recordRidingJump(movement.vehicle(), packet.jumpCharge());
	}

	@OnReceive(stage = MUTABLE, priority = LATER)
	public void on(User user, MutablePlayerMovement packet) {
		MovementRecording movementRecording = recordingSessionOf(user);
		if (movementRecording == null) return;
		MovementMetadata movement = user.meta().movement();
		if (packet.isVehicleMove() || movement.ignoresMovement(packet)) return;
		recordInitialRain(movementRecording, movement);
		if (movement.isRiderLook(packet)) {
			movementRecording.recordMountedMovement(user, packet);
			displayProgress(user, movementRecording);
			return;
		}

		Position position = packet.position();
		Rotation rotation = packet.rotation();
		BoundingBox boundingBox = movement.boundingBox();
		Input input = Input.none();
		if (user.meta().protocol().sendsInputs()) {
			input = movement.input;
		}
		input = input.overrideFromPartial(Input.partialFrom(movement));
		MovementFrameState frameState = MovementFrameState.capture(user);

		if (position == null && !movementRecording.firstPositionHasBeenSent()) {
			position = movement.position();
		}
		if (rotation == null && !movementRecording.firstRotationHasBeenSent()) {
			rotation = movement.rotation();
		}
		movementRecording.insertFrame(
			boundingBox, input,
			position, rotation,
			user.blocks(),
			user.meta().abilities().attributeSnapshot(),
			movement.gliding,
			movement.pose(),
			frameState,
			packet.onGround()
		);
		displayProgress(user, movementRecording);
	}

	private void recordInitialRain(MovementRecording recording, MovementMetadata movement) {
		// Replay seeds its state from the first movement frame, which can be mid-storm.
		if (recording.frameCount() == 0 && movement.raining) {
			recording.insertAction(new RainChangeAction(true, 0));
		}
	}

	private void displayProgress(User user, MovementRecording movementRecording) {
		ActionBar.sendActionBar(user.player(), movementRecording.frameCount() + " frames, " + movementRecording.actions().size() + " actions, " + movementRecording.collisionShapes().size() + " block-types");
	}

	@OnReceive(stage = AFTER, priority = NORMAL)
	public void recordClientTickEnd(User user, ClientTickEndPacket packet) {
		MovementRecording recording = recordingSessionOf(user);
		if (recording != null && !user.isDead()) {
			recording.finishVehicleTick();
			recording.insertAction(new ClientTickEndAction(recording.ticks()));
		}
	}

	@OnReceive(stage = AFTER)
	public void recordItemUse(User user, ItemUseRequest packet) {
		MovementRecording recording = recordingSessionOf(user);
		if (recording == null || !packet.isItemUseRequest() || !packet.hasHand()) {
			return;
		}
		PlayerHand hand = packet.hand();
		if (!packet.isDirectItemUseRequest()
			&& !user.meta().inventory().startsUsingOnBlock(hand)) {
			return;
		}
		recording.insertAction(ItemUsePacketAction.useItem(hand, recording.ticks()));
	}

	@OnReceive(stage = AFTER)
	public void recordItemRelease(User user, BlockDigPacket packet) {
		MovementRecording recording = recordingSessionOf(user);
		if (recording == null || (packet.action() != PlayerDigAction.RELEASE_USE_ITEM && packet.action() != PlayerDigAction.CANCEL_USE_ITEM)
			|| !packet.isCanonicalItemUseRelease()) {
			return;
		}
		recording.insertAction(packet.action() == PlayerDigAction.CANCEL_USE_ITEM
			? ItemUsePacketAction.cancelUseItem(recording.ticks())
			: ItemUsePacketAction.releaseUseItem(recording.ticks()));
	}

	@OnReceive(stage = AFTER)
	public void recordHeldItemSlot(User user, HeldItemSlot packet) {
		MovementRecording recording = recordingSessionOf(user);
		if (recording == null) return;
		int slot = packet.slot();
		if (slot < 0 || slot > 8) {
			return;
		}
		recording.insertAction(ItemUsePacketAction.heldItemSlot(slot, recording.ticks()));
	}

	public void saveRecordingDataTo(User user, File file) throws IOException {
		MovementRecording movementRecording = recordingData.get(user);
		movementRecording.materializeVelocities();
		Files.write(file.toPath(), compressedBytes(movementRecording), CREATE, TRUNCATE_EXISTING);
		movementRecording.clear();
	}

	private static byte[] compressedBytes(MovementRecording recording) throws IOException {
		ByteBuf buffer = Unpooled.buffer();
		try {
			MovementRecording.STREAM_CODEC.encode(buffer, recording);
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (DeflaterOutputStream compressed = new DeflaterOutputStream(bytes)) {
				buffer.readBytes(compressed, buffer.readableBytes());
			}
			return bytes.toByteArray();
		} finally {
			buffer.release();
		}
	}

	public @Nullable VelocityCapture beginVelocity(User user, Motion motion) {
		return beginVelocity(user, motion, null);
	}

	public @Nullable VelocityCapture beginVelocity(User user, Motion motion, @Nullable MotionUpdateMode vehicleMode) {
		MovementRecording movementRecording = recordingSessionOf(user);
		return movementRecording == null ? null : new VelocityCapture(movementRecording, movementRecording.beginVelocity(motion, vehicleMode));
	}

	public void completeVelocity(@Nullable VelocityCapture capture) {
		if (capture != null) {
			capture.recording.completeVelocity(capture.velocity);
		}
	}

	/** Captures one attack-induced client motion reduction between movement frames. */
	public void recordAttackReduction(
		User user, boolean lastActiveInTick, boolean mandatory
	) {
		MovementRecording movementRecording = recordingSessionOf(user);
		if (movementRecording != null) {
			movementRecording.recordAttackReduction(lastActiveInTick, mandatory);
		}
	}

	/** Captures an acknowledged clientbound replacement of the actively used stack. */
	public void recordActiveItemReplacement(User user, Material replacementType) {
		recordActiveItemReplacement(user, replacementType, null);
	}

	public void recordActiveItemReplacement(User user, Material replacementType, @Nullable MinecraftKey replacementKey) {
		MovementRecording movementRecording = recordingSessionOf(user);
		if (movementRecording != null) {
			movementRecording.insertAction(ActiveItemReplacementAction.at(
				replacementType, replacementKey, movementRecording.ticks()
			));
		}
	}

	public void recordItemCooldown(User user, MinecraftKey group, int duration) {
		MovementRecording recording = recordingSessionOf(user);
		if (recording != null) recording.insertAction(new ItemCooldownAction(group, duration, recording.ticks()));
	}

	public void recordRain(User user, boolean raining) {
		MovementRecording recording = recordingSessionOf(user);
		if (recording != null && recording.frameCount() > 0) {
			recording.insertAction(new RainChangeAction(raining, recording.ticks()));
		}
	}

	public void recordInactiveHandMetadata(User user) {
		MovementRecording recording = recordingSessionOf(user);
		if (recording != null) recording.insertAction(ItemUsePacketAction.inactiveHandMetadata(recording.ticks()));
	}

	public void recordItemUseCompletion(User user) {
		MovementRecording recording = recordingSessionOf(user);
		if (recording != null) recording.insertAction(ItemUsePacketAction.completeItemUse(recording.ticks()));
	}

	public static final class VelocityCapture {
		private final MovementRecording recording;
		private final MovementRecording.VelocityToken velocity;

		private VelocityCapture(MovementRecording recording, MovementRecording.VelocityToken velocity) {
			this.recording = recording;
			this.velocity = velocity;
		}
	}

	public @Nullable MovementRecording recordingSessionOf(User user) {
		return isRecording(user) ? recordingData.get(user) : null;
	}

	public void setRecordingStatus(User user, boolean recording) {
		boolean wasRecording = this.recording.get(user).getAndSet(recording);
		if (wasRecording && !recording) recordingData.get(user).finishVehicleTick();
	}

	public boolean isRecording(User user) {
		return recording.get(user).get();
	}
}
