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

package de.jpx3.intave.module.debug;

import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.function.BiFunction;

enum BotKind {
  SHIELD("ShieldBot", "shield", ShieldBot::new),
  ATTACK("AttackBot", "attackbot", AttackBot::new);

  final String name, messageKey;
  final BiFunction<Integer, MovementMetadata, StationaryBot> factory;

  BotKind(String name, String messageKey, BiFunction<Integer, MovementMetadata, StationaryBot> factory) {
    this.name = name;
    this.messageKey = messageKey;
    this.factory = factory;
  }
}
