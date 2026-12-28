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
import de.jpx3.intave.module.feedback.analysis.FeedbackResult;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.user.User;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static ac.intave.access.check.ViolationKey.MACRO_STATISTICS;
import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.module.feedback.analysis.FeedbackPosition.BEFORE;
import static de.jpx3.intave.module.feedback.analysis.FeedbackPosition.PRE_BUNDLE;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_VELOCITY;
import static de.jpx3.intave.user.MessageChannel.DEBUG_FEEDBACK;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19_4;

public final class VelocityDelay extends PlayerCheckPart<Macro> {
  private static final long DELAY = TimeUnit.MILLISECONDS.toNanos(50);
  private static final long WINDOW = TimeUnit.SECONDS.toNanos(60);
  private final Consumer<Violation> report;
  private final Deque<Hit> hits = new ArrayDeque<>(3);
  private FeedbackResult outside;

  public VelocityDelay(User user, Macro parent) {
    this(user, parent, violation -> Modules.violationProcessor().processViolation(violation));
  }

  VelocityDelay(User user, Macro parent, Consumer<Violation> report) {
    super(user, parent);
    this.report = report;
  }

  @BukkitEventSubscription
  public void on(PlayerJoinEvent join) {
    User user = owningUser();
    if (!user.hasPlayer() || user.protocolVersion() < VER_1_19_4) {
      return;
    }
    Integer entityId = user.entityId();
    user.meta().connection().feedback().observe().source(ENTITY_VELOCITY)
      .filter(event -> enabled() && entityId.equals(event.entityId()))
      .subscribe(this::onReply);
  }

  private void onReply(FeedbackResult reply) {
    FeedbackResult previous = outside;
    outside = reply.position() == PRE_BUNDLE ? reply : null;
    if (reply.position() != BEFORE || previous == null || previous.context().groupId() != reply.context().groupId()) {
      return;
    }

    // Holding the whole bundle delays both inside replies, leaving their mutual gap unchanged.
    long delay = reply.rttNanos() - previous.rttNanos();
    if (delay <= DELAY) {
      return;
    }

    long now = reply.receivedNanos();
    while (!hits.isEmpty() && now - hits.getFirst().receivedNanos > WINDOW) {
      hits.removeFirst();
    }
    String delta = formatDouble(delay / 1_000_000.0, 2) + " ms";
    hits.addLast(new Hit(now, delta));
    User user = owningUser();
    if (user.receives(DEBUG_FEEDBACK)) {
      user.sendMessage("Velocity delay " + delta + "    " + hits.size() + "/3 in 60s");
    }
    if (hits.size() < 3) {
      return;
    }
    Violation.Builder violation = Violation.builderFor(Macro.class)
      .forUser(user)
      .withCustomThreshold(MACRO_STATISTICS.threshold())
      .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
      .withTranslatedMessage("violation.packetAlignedLag")
      .withDetails("RTT +" + delta)
      .withVL(3);
    int number = 1;
    for (Hit hit : hits) {
      violation.addGranular("RTT delta " + number++, "+" + hit.delta);
    }
    hits.clear();
    report.accept(violation.build());
  }

  private static final class Hit {
    private final long receivedNanos;
    private final String delta;

    private Hit(long receivedNanos, String delta) {
      this.receivedNanos = receivedNanos;
      this.delta = delta;
    }
  }
}
