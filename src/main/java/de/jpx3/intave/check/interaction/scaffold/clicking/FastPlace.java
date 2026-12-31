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

package de.jpx3.intave.check.interaction.scaffold.clicking;

import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.interaction.Scaffold;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.ClientChunkState;

import java.util.function.Consumer;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;

public final class FastPlace extends PlayerCheckPart<Scaffold> {
  private static final int TARGET_WINDOW = 40;
  private final Consumer<Violation> report;
  private final FastPlaceClickPattern clickPattern = new FastPlaceClickPattern();
  private long tick;
  private long lastChange = -TARGET_WINDOW;
  private long nextTargetReport;
  private boolean previousMovementAccepted;
  private int uses;
  private long expectedSwing;
  private BlockPosition pendingTarget;
  private Direction pendingFace;
  private BlockPosition firstTarget;
  private Direction firstFace;
  private boolean changed;

  public FastPlace(User user, Scaffold parent) {
    this(user, parent, violation -> Modules.violationProcessor().processViolation(violation));
  }

  FastPlace(User user, Scaffold parent, Consumer<Violation> report) {
    super(user, parent);
    this.report = report;
  }

  // Read the original requests before Interaction can defer them for ray tracing.
  @OnReceive(stage = BEFORE)
  public void use(User user, UseItemOnPacket packet, PacketReceiveEvent event) {
    if (!previousMovementAccepted) {
      return;
    }
    pendingTarget = null;
    if (event.isCancelled() || !(packet instanceof CarriedItem)) {
      reset();
      return;
    }
    ItemStack stack = ((CarriedItem) packet).carriedItem();
    if (stack == null || stack.amount() <= 0) {
      return;
    }
    Material held = user.meta().inventory().heldItemType();
    if (held.isAir() || !held.isBlock() || held != stack.material()) {
      reset();
      return;
    }
    // A failed block use can fall back to air without a swing. Count that press only once.
    if (packet.isDirectItemUseRequest()) {
      uses++;
      return;
    }
    BlockPosition target = packet.blockPosition();
    Direction face = packet.direction();
    if (target == null || face == null
      || !user.canInspectBlockTarget(target)
      || user.blocks().chunkLoadState(target.getX() >> 4, target.getZ() >> 4) != ClientChunkState.LOADED) {
      reset();
      return;
    }
    Material clicked = user.blocks().typeAt(target);
    if (clicked.isAir() || clicked.isInteractable()) {
      reset();
      return;
    }
    pendingTarget = target;
    pendingFace = face;
    expectedSwing = event.incomingPacketNumber() + 1;
  }

  @OnReceive(stage = BEFORE)
  public void swing(ArmAnimationPacket packet, PacketReceiveEvent event) {
    if (pendingTarget == null || !previousMovementAccepted) {
      return;
    }
    if (!event.isCancelled() && event.incomingPacketNumber() == expectedSwing) {
      uses++;
      if (firstTarget == null) {
        firstTarget = pendingTarget;
        firstFace = pendingFace;
      } else if (!firstTarget.equals(pendingTarget) || firstFace != pendingFace) {
        changed = true;
      }
    }
    pendingTarget = null;
  }

  // Cancelled movements never reach AFTER. Discard both adjacent intervals in that case.
  @OnReceive(stage = BEFORE)
  public void beforeMovement(User user, PlayerMovement packet) {
    if (user.protocolVersion() != VER_1_8) {
      return;
    }
    if (!previousMovementAccepted) {
      reset();
    }
    previousMovementAccepted = false;
  }

  @OnReceive(stage = AFTER)
  public void movement(User user, PlayerMovement packet) {
    if (user.protocolVersion() != VER_1_8) {
      return;
    }
    MovementMetadata movement = user.meta().movement();
    if (!movement.countsAsClientTick(packet) || movement.invalidMovement || movement.movementWithheldForTeleport
      || movement.isInVehicle() || movement.pendingVehicleMounts.get() != 0
      || movement.inRespawnScreen || movement.inRecovery || movement.isSleeping()
      || movement.awaitTeleport || movement.awaitOutgoingTeleport || !movement.pendingTeleports.get().isEmpty()
      || movement.ticksPast(TELEPORT) <= 3 || user.isDead() || user.isDeadOnServer()
      || user.meta().abilities().ignoringMovementPackets() || user.meta().abilities().inGameModeIncludePending(GameMode.ADVENTURE)
      || user.meta().inventory().inventoryOpen()
      || user.blocks().chunkLoadState(ClientMath.floor(movement.positionX()) >> 4,
        ClientMath.floor(movement.positionZ()) >> 4) != ClientChunkState.LOADED) {
      reset();
      return;
    }

    tick++;
    // Queued 1.8 clicks share the same mouse-over result until the next movement.
    if (changed && tick >= nextTargetReport) {
      if (tick - lastChange < TARGET_WINDOW) {
        flag("fast place target changed", "ticks apart", tick - lastChange);
        nextTargetReport = tick + TARGET_WINDOW;
      }
      lastChange = tick;
    }
    int activeTicks = clickPattern.sample(tick, uses, firstTarget != null);
    if (activeTicks > 0) {
      flag("fast place click pattern", "active ticks", activeTicks);
    }
    clearTick();
    previousMovementAccepted = true;
  }

  private void flag(String details, String metric, long value) {
    report.accept(Violation.builderFor(Scaffold.class)
      .forUser(owningUser())
      .withDefaultThreshold()
      .withTranslatedMessage(Scaffold.COMMON_FLAG_MESSAGE_KEY)
      .withDetails(details)
      .addGranular(metric, Long.toString(value))
      .experimental()
      .withVL(0)
      .build());
  }

  @OnReceive(stage = BEFORE)
  @OnSend
  public void slot(HeldItemSlot packet) {
    reset();
  }

  @OnSend
  public void teleport(PlayerTeleportPacket packet) {
    reset();
  }

  @OnSend
  public void dimension(DimensionChange packet) {
    reset();
  }

  @OnSend
  public void camera(CameraPacket packet) {
    reset();
  }

  private void reset() {
    previousMovementAccepted = false;
    lastChange = -TARGET_WINDOW;
    clickPattern.reset();
    clearTick();
  }

  private void clearTick() {
    pendingTarget = null;
    firstTarget = null;
    changed = false;
    uses = 0;
  }
}
