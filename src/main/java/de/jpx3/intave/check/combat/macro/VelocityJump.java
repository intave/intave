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

package de.jpx3.intave.check.combat.macro;

import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.combat.Macro;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.feedback.analysis.FeedbackPosition;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.ConfigurationAckPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerInputPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerLoadedPacket;
import de.jpx3.intave.packet.contract.immutable.RespawnPacket;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.user.User;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import static ac.intave.access.check.ViolationKey.MACRO_STATISTICS;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_VELOCITY;

public final class VelocityJump extends PlayerCheckPart<Macro> {
  private static final int REQUIRED_TAPS = 3;
  private static final long WINDOW_NANOS = TimeUnit.SECONDS.toNanos(60);
  private final LongSupplier nanoTime;
  private final Consumer<Violation> report;
  private final Deque<Long> taps = new ArrayDeque<>(REQUIRED_TAPS);
  private boolean jumpDown;
  private boolean jumpLastTick;
  private boolean velocityThisTick;
  private boolean awaitingRelease;

  public VelocityJump(User user, Macro parent) {
    this(user, parent, System::nanoTime, violation -> Modules.violationProcessor().processViolation(violation));
  }

  VelocityJump(User user, Macro parent, LongSupplier nanoTime, Consumer<Violation> report) {
    super(user, parent);
    this.nanoTime = nanoTime;
    this.report = report;
  }

  @BukkitEventSubscription
  public void on(PlayerJoinEvent join) {
    User user = owningUser();
    if (!user.hasPlayer() || user.protocolVersion() < ClientTickEndPacket.FIRST_PROTOCOL) {
      return;
    }
    Integer entityId = user.entityId();
    user.meta().connection().feedback().observe().source(ENTITY_VELOCITY)
      .filter(event -> enabled() && event.position() == FeedbackPosition.AFTER && entityId.equals(event.entityId()))
      .subscribe(reply -> velocityThisTick = true);
  }

  @OnReceive(stage = BEFORE)
  public void input(PlayerInputPacket packet) {
    Input input = packet.input();
    if (input != null) {
      jumpDown = input.jumpKey();
    }
  }

  @OnReceive(stage = BEFORE)
  public void endTick(ClientTickEndPacket packet) {
    // Input is sent on changes. A silent tick keeps the key down and expires the release window.
    boolean matched = awaitingRelease && !jumpDown;
    awaitingRelease = velocityThisTick && jumpDown && !jumpLastTick;
    jumpLastTick = jumpDown;
    velocityThisTick = false;
    if (!matched) {
      return;
    }

    long now = nanoTime.getAsLong();
    while (!taps.isEmpty() && now - taps.getFirst() > WINDOW_NANOS) {
      taps.removeFirst();
    }
    taps.addLast(now);
    if (taps.size() < REQUIRED_TAPS) {
      return;
    }

    taps.clear();
    report.accept(Violation.builderFor(Macro.class)
      .forUser(owningUser())
      .withCustomThreshold(MACRO_STATISTICS.threshold())
      .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
      .withTranslatedMessage("violation.velocityJump")
      .withVL(3)
      .build());
  }

  @OnSend
  public void respawn(RespawnPacket packet) {
    reset();
  }

  @OnReceive(stage = BEFORE)
  public void configure(ConfigurationAckPacket packet) {
    reset();
  }

  @OnReceive(stage = BEFORE)
  public void loaded(PlayerLoadedPacket packet) {
    reset();
  }

  private void reset() {
    jumpDown = jumpLastTick = velocityThisTick = awaitingRelease = false;
  }
}
