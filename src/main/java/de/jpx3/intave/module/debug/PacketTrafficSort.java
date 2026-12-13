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

import de.jpx3.intave.packet.injection.PacketCounter;

import java.util.Comparator;
import java.util.function.ToLongFunction;

public enum PacketTrafficSort {
  BYTES("Most bytes", PacketCounter::bytes, PacketCounter::count),
  COUNT("Most packets", PacketCounter::count, PacketCounter::bytes);

  final String label;
  final Comparator<PacketCounter> order;

  PacketTrafficSort(String label, ToLongFunction<PacketCounter> primary, ToLongFunction<PacketCounter> secondary) {
    this.label = label;
    this.order = Comparator.comparingLong(primary).thenComparingLong(secondary).reversed()
      .thenComparing(row -> row.type().direction()).thenComparing(row -> row.type().registryName());
  }
}
