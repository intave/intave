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

package de.jpx3.intave.module.correction;

import de.jpx3.intave.user.i18n.Language;

public enum CorrectionType {
  MOVEMENT_SETBACK("correction.movementSetback"),
  VEHICLE_SETBACK("correction.vehicleSetback"),
  VELOCITY_MODIFICATION("correction.velocityModification"),
  ROTATION_MODIFICATION("correction.rotationModification"),
  ATTACK_PREVENTION("correction.attackPrevention"),
  DAMAGE_REDUCTION("correction.damageReduction"),
  DAMAGE_INCREASE("correction.damageIncrease"),
  HEALING_PREVENTION("correction.healingPrevention"),
  BURN_EXTENSION("correction.burnExtension"),
  KNOCKBACK_MODIFICATION("correction.knockbackModification"),
  BLOCK_PLACEMENT_PREVENTION("correction.blockPlacementPrevention"),
  BLOCK_PLACEMENT_REDIRECTION("correction.blockPlacementRedirection"),
  BLOCK_BREAK_PREVENTION("correction.blockBreakPrevention"),
  BLOCK_INTERACTION_PREVENTION("correction.blockInteractionPrevention"),
  ITEM_USE_PREVENTION("correction.itemUsePrevention"),
  INVENTORY_ACTION_PREVENTION("correction.inventoryActionPrevention"),
  INVENTORY_MODIFICATION("correction.inventoryModification"),
  PACKET_CANCELLATION("correction.packetCancellation"),
  PACKET_MODIFICATION("correction.packetModification");

  private final String messageKey;

  CorrectionType(String messageKey) {
    this.messageKey = messageKey;
  }

  String messageFor(Language language, String playerName) {
    return language.text(messageKey, playerName);
  }
}
