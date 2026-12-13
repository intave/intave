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

package de.jpx3.intave.diagnostic;

import de.jpx3.intave.packet.contract.PacketType;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

public final class PacketSynchronizations {
  private static final Map<String, AtomicLong> resynchronized = new ConcurrentHashMap<>();

  public static void enterResynchronization(PacketType type) {
    resynchronized.computeIfAbsent(type.lookupName(), ignored -> new AtomicLong()).incrementAndGet();
  }

  public static Map<String, Long> output() {
    return resynchronized.entrySet().stream()
      .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().get()));
  }
}
