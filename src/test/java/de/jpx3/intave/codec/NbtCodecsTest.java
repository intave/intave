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

package de.jpx3.intave.codec;

import com.viaversion.nbt.tag.*;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.jpx3.intave.codec.NbtCodecs.*;
import static org.junit.jupiter.api.Assertions.*;

final class NbtCodecsTest {
  private record Example(String name, int count, String note) {
  }

  private static final NbtCompoundCodec<Example> EXAMPLE = compound(
    requiredField("name", STRING, Example::name),
    optionalField("count", INTEGER, Example::count, 1),
    stringField("note", Example::note),
    Example::new
  );

  @Test
  void numbersAcceptOtherWidthsAndEncodeWithTheirDeclaredType() {
    assertEquals((byte) -1, BYTE.decode(new IntTag(255)));
    assertEquals((short) -2, SHORT.decode(new LongTag(-2)));
    assertEquals(42, INTEGER.decode(new ShortTag((short) 42)));
    assertEquals(42L, LONG.decode(new IntTag(42)));
    assertEquals(1.25F, FLOAT.decode(new DoubleTag(1.25)));
    assertEquals(1.25, DOUBLE.decode(new FloatTag(1.25F)));
    assertTrue(BOOLEAN.decode(new IntTag(1)));
    assertEquals(new ByteTag(false), BOOLEAN.encode(false));
    assertEquals(new IntTag(42), INTEGER.encode(42));
    assertNull(INTEGER.decodeOrNull(new StringTag("42")));
  }

  @Test
  void requiredFieldsRejectMissingOrIncompatibleValuesAndOptionalFieldsUseDefaults() {
    CompoundTag input = new CompoundTag();
    assertNull(EXAMPLE.decodeOrNull(null));
    assertNull(EXAMPLE.decodeOrNull(input));
    input.putInt("name", 42);
    assertThrows(IllegalArgumentException.class, () -> EXAMPLE.decode(input));
    assertThrows(IllegalArgumentException.class, () -> EXAMPLE.encode(new Example(null, 1, null)));

    input.putString("name", "test");
    input.putString("count", "wrong type");
    assertEquals(new Example("test", 1, null), EXAMPLE.decode(input));
    input.putShort("count", (short) 0);
    assertEquals(new Example("test", 0, null), EXAMPLE.decode(input));
  }

  @Test
  void updatesOnlyDeclaredFieldsAcrossNestedCompoundsAndTransformations() {
    NbtCodec<String> name = EXAMPLE.beforeAndAfter(Example::name, value -> new Example(value, 3, null));
    NbtCodec<String> nested = name.fieldOf("data");
    CompoundTag data = EXAMPLE.encode(new Example("before", 2, "remove me"));
    data.putLong("unknown", 12L);
    CompoundTag root = new CompoundTag();
    root.put("data", data);
    root.putString("other", "keep me");

    assertSame(root, nested.encodeInto(root, "after"));
    assertEquals("after", nested.decode(root));
    assertEquals("keep me", root.getString("other"));
    assertEquals(12L, root.getCompoundTag("data").getLong("unknown"));
    assertEquals(3, root.getCompoundTag("data").getInt("count"));
    assertFalse(root.getCompoundTag("data").contains("note"));
  }

  @Test
  void listsOfCompoundsRoundTripThroughTheExistingPacketCodec() {
    var codec = listCodecOf(EXAMPLE).fieldOf("examples");
    var values = List.of(new Example("a", 3, null), new Example("b", 0, "data"));
    var buffer = Unpooled.buffer();
    try {
      ByteBufStreamCodecs.TAG.encode(buffer, codec.encode(values));
      assertEquals(values, codec.decode(ByteBufStreamCodecs.TAG.decode(buffer)));
      assertFalse(buffer.isReadable());
    } finally {
      buffer.release();
    }
    assertEquals(List.of(), codec.decode(codec.encode(List.of())));
    assertNull(listCodecOf(EXAMPLE).decodeOrNull(new ListTag<>(List.of(new IntTag(1)))));
  }

  @Test
  void rejectsDuplicateFieldNamesAtConstruction() {
    assertThrows(IllegalArgumentException.class, () -> compound(
      stringField("name", Example::name), intField("count", Example::count),
      stringField("name", Example::note), Example::new
    ));
  }
}
