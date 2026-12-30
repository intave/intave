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

package de.jpx3.intave.check.combat.autoclicker;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.combat.Autoclicker;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.version.ProtocolVersions;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;

public final class ClickSpeedLimiter extends MetaCheckPart<Autoclicker, ClickSpeedLimiter.ClickSpeedLimiterMeta> {
  private static final Correction EXCESSIVE_ATTACKS = Correction.builderFor(Autoclicker.class)
    .withType(CorrectionType.ATTACK_PREVENTION)
    .withReason("click_speed")
    .build();

  private static final Correction EXCESSIVE_INTERACTIONS = Correction.builderFor(Autoclicker.class)
    .withType(CorrectionType.PACKET_CANCELLATION)
    .withReason("click_speed")
    .build();

  private final int maxCPS;
  private final LongSupplier millis;

  public ClickSpeedLimiter(Autoclicker parent, int maxCps) {
    this(parent, maxCps, System::currentTimeMillis);
  }

  ClickSpeedLimiter(Autoclicker parent, int maxCps, LongSupplier millis) {
    super(parent, ClickSpeedLimiterMeta.class);
    this.maxCPS = maxCps;
    this.millis = millis;
  }

  @OnReceive(priority = LATER, cancellationPolicy = RECEIVE_CANCELLED)
  public void attackEntity(User user, Cancellable cancellable, EntityInteraction packet) {
    ClickSpeedLimiterMeta meta = metaOf(user);
    // Older clients also send ATTACK when a spectator selects a camera target.
    if (packet.action() == ATTACK && !user.meta().abilities().inGameModeIncludePending(GameMode.SPECTATOR)) {
      if (user.protocolVersion() <= ProtocolVersions.VER_1_8) {
        meta.attackCountArray[meta.attackArrayIndex]++;
      } else {
        meta.attacksDuringFlyingPackets.add(millis.getAsLong());
      }
    }
    double timeDiff = (millis.getAsLong() - meta.lastFlag) / 1000d;
    if (timeDiff < 1d && !cancellable.isCancelled()) {
      Correction correction = packet.action() == ATTACK ? EXCESSIVE_ATTACKS : EXCESSIVE_INTERACTIONS;
      Modules.correctionProcessor().apply(user, correction, () -> cancellable.setCancelled(true));
    }
  }

  @OnReceive(stage = AFTER, priority = EARLY)
  public void clientMovementUpdate(User user, PacketReceiveEvent event, PlayerMovement packet) {
    if (!user.meta().movement().countsAsClientTick(packet)) return;
    clientTickUpdate(user, event.packetId(), packet);
  }

  @OnReceive(stage = AFTER, priority = EARLY)
  public void clientTickEnd(User user, ClientTickEndPacket packet) {
    clientTickUpdate(user, CLIENT_TICK_END, null);
  }

  private void clientTickUpdate(User user, Client pt, @Nullable PlayerMovement packet) {
    // TODO: Check rod right click spam
    ClickSpeedLimiterMeta meta = metaOf(user);
    ProtocolMetadata protocol = user.meta().protocol();

    AbilityMetadata abilities = user.meta().abilities();

    if (abilities.inGameModeIncludePending(GameMode.SPECTATOR)) {
      // Discard this tick's input and let previous combat clicks age out normally.
      meta.attackCountArray[meta.attackArrayIndex] = 0;
      prepareNextTick(meta, pt);
      return;
    }

    boolean positionReminderPacket = user.protocolVersion() > ProtocolVersions.VER_1_8
      && packet != null
      && isPositionReminderPacket(packet, meta, protocol);

    if (user.protocolVersion() <= ProtocolVersions.VER_1_8) {
      // 1.8
      meta.countAccuratePositionPackets = 20;
    } else if (pt == CLIENT_TICK_END) {
      meta.attackCountArray[meta.attackArrayIndex] = meta.attacksDuringFlyingPackets.size();
      meta.countAccuratePositionPackets++;
    } else if (meta.lastMovePacketType != null) {
      // 1.9+
      SimulationEnvironment movementData = user.meta().movement();
      long now = millis.getAsLong();
      // A stationary client can turn after several silent ticks, before its position reminder.
      boolean lookAfterGap = pt == LOOK && now - meta.lastTickTimeStamp >= 100L;

      if (positionReminderPacket
        || lookAfterGap
        || movementData.receivedFlyingPacketIn(0)
        || meta.lastMovePacketType == FLYING || meta.lastMovePacketType == LOOK
      ) {
        meta.countAccuratePositionPackets = 0;
        // prepareNextTick already advanced one slot after the previous packet.
        // Only silent ticks need additional slots. A full reminder still expires the window.
        int ticksToAdvance = positionReminderPacket
          ? 20
          : (int) Math.max(0, Math.min(20, (now - meta.lastTickTimeStamp) / 50L - 1));
        redistributeAttacks(meta, now, ticksToAdvance);
      } else {
        meta.attackCountArray[meta.attackArrayIndex] = meta.attacksDuringFlyingPackets.size();
        meta.countAccuratePositionPackets++;
      }
    }

    int sum = 0;
    for (int attacks : meta.attackCountArray) {
      sum += attacks;
    }
    if (sum > maxCPS) {
      int addedVL = 1;
      if (meta.countAccuratePositionPackets > 20) {
        // punishment can be 100% sure here
        addedVL = 3;
      }

      Violation violation = Violation.builderFor(Autoclicker.class)
        .withCustomThreshold("speed-limit.thresholds")
        .forUser(user)
        .withTranslatedMessage("violation.attackSpeed")
        .withDetails(sum + " c/s")
        .withVL(addedVL)
        .build();
      ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
      if (violationContext.shouldCounterThreat()) {
        meta.lastFlag = millis.getAsLong();
      }
    }

    prepareNextTick(meta, pt);
  }

  private boolean isPositionReminderPacket(
    PlayerMovement packet, ClickSpeedLimiterMeta meta, ProtocolMetadata protocol
  ) {
    Position position = packet.position();
    if (position == null) {
      return false;
    }

    double positionX = position.getX();
    double positionY = position.getY();
    double positionZ = position.getZ();
    boolean reminder = meta.hasReportedPosition && isWithinPositionReminderThreshold(
      protocol.protocolVersion(),
      positionX - meta.lastReportedPositionX,
      positionY - meta.lastReportedPositionY,
      positionZ - meta.lastReportedPositionZ
    );
    meta.hasReportedPosition = true;
    meta.lastReportedPositionX = positionX;
    meta.lastReportedPositionY = positionY;
    meta.lastReportedPositionZ = positionZ;
    return reminder;
  }

  static boolean isWithinPositionReminderThreshold(
    int protocolVersion, double offsetX, double offsetY, double offsetZ
  ) {
    double distanceSquared = offsetX * offsetX + offsetY * offsetY + offsetZ * offsetZ;
    // This mirrors the client threshold; a regular update below it is the forced 20-tick reminder.
    double movementThresholdSquared = protocolVersion >= ProtocolVersions.VER_1_18_2
      ? 0.0002 * 0.0002
      : 9.0E-4;
    return distanceSquared <= movementThresholdSquared;
  }

  static void redistributeAttacks(ClickSpeedLimiterMeta meta, long now, int ticksToAdvance) {
    int newIndex = meta.attackArrayIndex + ticksToAdvance;
    while (newIndex > 19)
      newIndex -= 20;
    while (newIndex < 0)
      newIndex += 20;
    meta.attackArrayIndex = newIndex;

    // Clear each newly entered slot, including the one receiving this tick's attacks.
    for (int i = 0; i < ticksToAdvance; i++) {
      int index = meta.attackArrayIndex - i;

      while (index > 19)
        index -= 20;
      while (index < 0)
        index += 20;

      meta.attackCountArray[index] = 0;
    }

    for (long timeStampFromAttack : meta.attacksDuringFlyingPackets) {
      long timeDiff = now - timeStampFromAttack;
      int ticks = (int) (timeDiff / 50f);

      if (ticks < 20) {
        int index = meta.attackArrayIndex - ticks;

        while (index > 19)
          index -= 20;
        while (index < 0)
          index += 20;

        meta.attackCountArray[index]++;
      }
    }
  }

  private void prepareNextTick(ClickSpeedLimiterMeta meta, Client pt) {
    meta.attacksDuringFlyingPackets.clear();
    meta.lastMovePacketType = pt;

    meta.attackArrayIndex++;
    if (meta.attackArrayIndex > 19)
      meta.attackArrayIndex = 0;

    meta.attackCountArray[meta.attackArrayIndex] = 0;
    meta.lastTickTimeStamp = millis.getAsLong();
  }

  public static final class ClickSpeedLimiterMeta extends CheckCustomMetadata {
    private long lastFlag;
    Client lastMovePacketType;
    List<Long> attacksDuringFlyingPackets = new ArrayList<>();
    int[] attackCountArray = new int[20];
    int attackArrayIndex = 0;
    long lastTickTimeStamp;
    int countAccuratePositionPackets;
    boolean hasReportedPosition;
    double lastReportedPositionX;
    double lastReportedPositionY;
    double lastReportedPositionZ;
  }
}
