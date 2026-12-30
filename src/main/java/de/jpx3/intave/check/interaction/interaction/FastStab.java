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

package de.jpx3.intave.check.interaction.interaction;

import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.InventoryMetadata;

import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.share.PlayerDigAction.STAB;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_11;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_4_1;

public final class FastStab extends CheckPart<Interaction> {
  private static final Correction FAST_STAB = Correction.builderFor(Interaction.class)
    .withType(CorrectionType.ATTACK_PREVENTION)
    .withReason("fast_stab")
    .build();

  public FastStab(Interaction parentCheck) {
    super(parentCheck);
  }

  @OnReceive(priority = EARLY)
  public void receiveStab(User user, BlockDigPacket packet, Cancellable cancellable) {
    if (packet.action() != STAB || user.protocolVersion() < VER_1_21_11 || user.protocolVersion() > VER_26_4_1
      || user.trustFactor() == TrustFactor.BYPASS || user.isDead() || user.isDeadOnServer()
      || user.meta().abilities().ignoringMovementPackets()) return;

    InventoryMetadata inventory = user.meta().inventory();
    if (inventory.pastSlotSwitch == 0) return;
    float required = inventory.playerInventory().minimumStabCharge();
    if (!(required > 0 && required <= 1)) return;
    float maximum = user.meta().attack().attackCooldown().lastStabCharge();
    if (!(maximum < required)) return;

    Modules.correctionProcessor().apply(user, FAST_STAB, () -> cancellable.setCancelled(true));
    Modules.violationProcessor().processViolation(Violation.builderFor(Interaction.class)
      .forUser(user)
      .withCustomThreshold("applicable-thresholds.fast-stab")
      .withTranslatedMessage("violation.unexpectedPacket")
      .withDetails("Spear jab at most " + maximum + " charged, requires " + required)
      .addGranular("type", "fast stab")
      .addGranular("attack speed", Double.toString(user.meta().abilities().attackSpeed()))
      .withVL(5)
      .build());
  }
}
