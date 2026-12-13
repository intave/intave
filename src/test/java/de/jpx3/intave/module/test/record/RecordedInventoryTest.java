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

package de.jpx3.intave.module.test.record;

import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.MinecraftKey;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class RecordedInventoryTest {
  @Test
  void preservesItemComponentsAndDistinguishesEmptyFromUnobservedSlots() {
    var source = new PlayerInventory();
    var damage = MinecraftKey.withDefaultNamespace("damage");
    var tool = new ItemStack(MinecraftKey.withDefaultNamespace("diamond_pickaxe"), 1, 777);
    tool.setComponents(tool.components().with(damage, ItemComponentValue.of(17)));
    Map<Integer, ItemStack> contents = new HashMap<>();
    contents.put(12, tool);
    contents.put(13, null);
    source.restoreContents(contents);

    var buffer = Unpooled.buffer();
    try {
      RecordedInventory.STREAM_CODEC.encode(buffer, RecordedInventory.capture(source, 777));
      var replay = new PlayerInventory();
      RecordedInventory.STREAM_CODEC.decode(buffer).restore(replay, 777);
      assertFalse(buffer.isReadable());
      assertEquals(tool.type(), replay.item(12).type());
      assertEquals(17, replay.item(12).components().get(damage).number().intValue());
      assertTrue(replay.isKnown(13));
      assertNull(replay.item(13));
      assertFalse(replay.isKnown(14));
    } finally {
      buffer.release();
    }
  }
}
