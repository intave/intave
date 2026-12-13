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

package de.jpx3.intave.packet.wire.entity;

import de.jpx3.intave.entity.type.EntityMetadataRegistry.Field;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.PrimaryEntityAddressed;

import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Metadata deltas carried by a standalone update or an older spawn packet, in wire order. */
public interface EntityMetadataEntries extends Packet, PrimaryEntityAddressed {
  void collectMetadata(int protocol, EntityTypeData type, MetadataConsumer fields);

  default void collectMetadata(int protocol, EntityTypeData type, BiConsumer<Integer, Supplier<String>> fields) {
    collectMetadata(protocol, type, (index, field, value, description) -> fields.accept(index, description));
  }

  /** Inline spawn metadata is immutable. Standalone mutable updates freeze their entries for deferred recovery. */
  default EntityMetadataEntries snapshot(int protocol) {
    return this;
  }

  interface MetadataConsumer {
    void accept(int index, Field field, Object value, Supplier<String> description);
  }
}
