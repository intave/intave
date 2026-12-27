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

import com.viaversion.nbt.tag.Tag;
import de.jpx3.intave.annotate.Nullable;

import java.util.function.Function;

public interface NbtCodec<T> {
  Tag encode(T value);

  default Tag encodeInto(@Nullable Tag existing, T value) {
    return encode(value);
  }

  @Nullable T decodeOrNull(@Nullable Tag tag);

  default T decode(Tag tag) {
    T value = decodeOrNull(tag);
    if (value == null) {
      throw new IllegalArgumentException("Missing or invalid NBT value");
    }
    return value;
  }

  default T decodeOrDefault(@Nullable Tag tag, T defaultValue) {
    T value = decodeOrNull(tag);
    return value == null ? defaultValue : value;
  }

  default NbtCodec<T> fieldOf(String fieldName) {
    NbtCodecs.NbtField<T, T> field = NbtCodecs.requiredField(fieldName, this, Function.identity());
    return NbtCodecs.compound(values -> values.value(0), field);
  }

  default <U> NbtCodec<U> beforeAndAfter(Function<T, U> afterDecode, Function<U, T> beforeEncode) {
    return new NbtCodec<U>() {
      @Override
      public Tag encode(U value) {
        return NbtCodec.this.encode(beforeEncode.apply(value));
      }

      @Override
      public Tag encodeInto(@Nullable Tag existing, U value) {
        return NbtCodec.this.encodeInto(existing, beforeEncode.apply(value));
      }

      @Override
      public U decodeOrNull(@Nullable Tag tag) {
        T value = NbtCodec.this.decodeOrNull(tag);
        return value == null ? null : afterDecode.apply(value);
      }
    };
  }
}
