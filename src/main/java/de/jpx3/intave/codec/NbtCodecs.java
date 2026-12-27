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
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.transform.QuadFunction;
import de.jpx3.intave.codec.transform.TriFunction;

import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Function;

public final class NbtCodecs {
  public static final NbtCodec<Byte> BYTE = of(NumberTag.class, ByteTag::new, NumberTag::asByte);
  public static final NbtCodec<Short> SHORT = of(NumberTag.class, ShortTag::new, NumberTag::asShort);
  public static final NbtCodec<Integer> INTEGER = of(NumberTag.class, IntTag::new, NumberTag::asInt);
  public static final NbtCodec<Long> LONG = of(NumberTag.class, LongTag::new, NumberTag::asLong);
  public static final NbtCodec<Float> FLOAT = of(NumberTag.class, FloatTag::new, NumberTag::asFloat);
  public static final NbtCodec<Double> DOUBLE = of(NumberTag.class, DoubleTag::new, NumberTag::asDouble);
  public static final NbtCodec<Boolean> BOOLEAN = of(NumberTag.class, ByteTag::new, NumberTag::asBoolean);
  public static final NbtCodec<String> STRING = of(StringTag.class, StringTag::new, StringTag::getValue);

  private NbtCodecs() {
  }

  public static <N extends Tag, T> NbtCodec<T> of(
    Class<N> type, Function<T, ? extends N> encoder, Function<N, T> decoder
  ) {
    return of(encoder, tag -> type.isInstance(tag) ? decoder.apply(type.cast(tag)) : null);
  }

  public static <T> NbtCodec<T> of(Function<T, ? extends Tag> encoder, Function<Tag, T> decoder) {
    return new NbtCodec<T>() {
      @Override
      public Tag encode(T value) {
        return encoder.apply(value);
      }

      @Override
      public T decodeOrNull(@Nullable Tag tag) {
        return tag == null ? null : decoder.apply(tag);
      }
    };
  }

  public static <T> NbtField<T, Byte> byteField(String name, Function<T, Byte> getter) {
    return optionalField(name, BYTE, getter, (byte) 0);
  }

  public static <T> NbtField<T, Short> shortField(String name, Function<T, Short> getter) {
    return optionalField(name, SHORT, getter, (short) 0);
  }

  public static <T> NbtField<T, Integer> intField(String name, Function<T, Integer> getter) {
    return optionalField(name, INTEGER, getter, 0);
  }

  public static <T> NbtField<T, Long> longField(String name, Function<T, Long> getter) {
    return optionalField(name, LONG, getter, 0L);
  }

  public static <T> NbtField<T, Float> floatField(String name, Function<T, Float> getter) {
    return optionalField(name, FLOAT, getter, 0.0F);
  }

  public static <T> NbtField<T, Double> doubleField(String name, Function<T, Double> getter) {
    return optionalField(name, DOUBLE, getter, 0.0);
  }

  public static <T> NbtField<T, Boolean> booleanField(String name, Function<T, Boolean> getter) {
    return booleanField(name, getter, false);
  }

  public static <T> NbtField<T, Boolean> booleanField(String name, Function<T, Boolean> getter, boolean defaultValue) {
    return optionalField(name, BOOLEAN, getter, defaultValue);
  }

  public static <T> NbtField<T, String> stringField(String name, Function<T, String> getter) {
    return optionalField(name, STRING, getter, null);
  }

  public static <T, V> NbtField<T, V> requiredField(String name, NbtCodec<V> codec, Function<T, V> getter) {
    return new NbtField<>(name, codec, getter, true, null);
  }

  public static <T, V> NbtField<T, V> optionalField(
    String name, NbtCodec<V> codec, Function<T, V> getter, @Nullable V defaultValue
  ) {
    return new NbtField<>(name, codec, getter, false, defaultValue);
  }

  public static <T, A, B> NbtCompoundCodec<T> compound(
    NbtField<T, A> first, NbtField<T, B> second, BiFunction<A, B, T> constructor
  ) {
    return compound(values -> constructor.apply(values.value(0), values.value(1)), first, second);
  }

  public static <T, A, B, C> NbtCompoundCodec<T> compound(
    NbtField<T, A> first, NbtField<T, B> second, NbtField<T, C> third, TriFunction<A, B, C, T> constructor
  ) {
    return compound(values -> constructor.apply(values.value(0), values.value(1), values.value(2)),
      first, second, third);
  }

  public static <T, A, B, C, D> NbtCompoundCodec<T> compound(
    NbtField<T, A> first, NbtField<T, B> second, NbtField<T, C> third, NbtField<T, D> fourth,
    QuadFunction<A, B, C, D, T> constructor
  ) {
    return compound(values -> constructor.apply(values.value(0), values.value(1), values.value(2), values.value(3)),
      first, second, third, fourth);
  }

  @SafeVarargs
  public static <T> NbtCompoundCodec<T> compound(Function<NbtValues, T> constructor, NbtField<T, ?>... fields) {
    return new NbtCompoundCodec<>(constructor, fields.clone());
  }

  public static <T> NbtCodec<List<T>> listCodecOf(NbtCodec<T> elementCodec) {
    return of(ListTag.class, values -> {
      ListTag<Tag> list = new ListTag<>(Collections.emptyList());
      for (T value : values) {
        list.add(elementCodec.encode(value));
      }
      return list;
    }, tag -> {
      ListTag<?> list = tag;
      List<T> values = new ArrayList<>(list.size());
      for (Tag element : list) {
        T value = elementCodec.decodeOrNull(element);
        if (value == null) {
          return null;
        }
        values.add(value);
      }
      return values;
    });
  }

  public static <K, V> NbtEntryListCodec<K, V> entryListCodec(
    String keyName, NbtCodec<K> keyCodec, String valueName, NbtCodec<V> valueCodec, @Nullable V defaultValue
  ) {
    return new NbtEntryListCodec<>(
      requiredField(keyName, keyCodec, Map.Entry::getKey),
      optionalField(valueName, valueCodec, Map.Entry::getValue, defaultValue)
    );
  }

  public static final class NbtEntryListCodec<K, V> implements NbtCodec<Map<K, V>> {
    private final NbtField<Map.Entry<K, V>, K> keyField;
    private final NbtField<Map.Entry<K, V>, V> valueField;

    private NbtEntryListCodec(NbtField<Map.Entry<K, V>, K> keyField, NbtField<Map.Entry<K, V>, V> valueField) {
      if (keyField.name.equals(valueField.name)) {
        throw new IllegalArgumentException("Duplicate NBT field: " + keyField.name);
      }
      this.keyField = keyField;
      this.valueField = valueField;
    }

    @Override
    public ListTag<CompoundTag> encode(Map<K, V> values) {
      ListTag<CompoundTag> list = new ListTag<>(CompoundTag.class);
      for (Map.Entry<K, V> entry : values.entrySet()) {
        CompoundTag tag = new CompoundTag();
        keyField.encode(tag, entry);
        valueField.encode(tag, entry);
        list.add(tag);
      }
      return list;
    }

    @Override
    public Map<K, V> decodeOrNull(@Nullable Tag tag) {
      if (!(tag instanceof ListTag<?>)) {
        return null;
      }
      Map<K, V> values = new LinkedHashMap<>();
      for (Tag element : (ListTag<?>) tag) {
        if (!(element instanceof CompoundTag)) {
          return null;
        }
        CompoundTag entry = (CompoundTag) element;
        K key = keyField.decode(entry);
        if (key != null) {
          values.put(key, valueField.decode(entry));
        }
      }
      return values;
    }
  }

  public static final class NbtCompoundCodec<T> implements NbtCodec<T> {
    private final Function<NbtValues, T> constructor;
    private final NbtField<T, ?>[] fields;

    private NbtCompoundCodec(Function<NbtValues, T> constructor, NbtField<T, ?>[] fields) {
      this.constructor = constructor;
      this.fields = fields;
      Set<String> names = new HashSet<>();
      for (NbtField<T, ?> field : fields) {
        if (!names.add(field.name)) {
          throw new IllegalArgumentException("Duplicate NBT field: " + field.name);
        }
      }
    }

    @Override
    public CompoundTag encode(T value) {
      return encodeInto(null, value);
    }

    @Override
    public CompoundTag encodeInto(@Nullable Tag existing, T value) {
      CompoundTag output = existing instanceof CompoundTag ? (CompoundTag) existing : new CompoundTag();
      for (NbtField<T, ?> field : fields) {
        field.encode(output, value);
      }
      return output;
    }

    @Override
    public T decodeOrNull(@Nullable Tag tag) {
      if (!(tag instanceof CompoundTag)) {
        return null;
      }
      Object[] values = new Object[fields.length];
      for (int i = 0; i < fields.length; i++) {
        NbtField<T, ?> field = fields[i];
        values[i] = field.decode((CompoundTag) tag);
        if (values[i] == null && field.required) {
          return null;
        }
      }
      return constructor.apply(new NbtValues(values));
    }
  }

  public static final class NbtValues {
    private final Object[] values;

    private NbtValues(Object[] values) {
      this.values = values;
    }

    @SuppressWarnings("unchecked")
    public <T> T value(int index) {
      return (T) values[index];
    }
  }

  public static final class NbtField<T, V> {
    private final String name;
    private final NbtCodec<V> codec;
    private final Function<T, V> getter;
    private final boolean required;
    private final V defaultValue;

    private NbtField(String name, NbtCodec<V> codec, Function<T, V> getter, boolean required, V defaultValue) {
      if (name == null || name.isEmpty()) {
        throw new IllegalArgumentException("NBT field name cannot be empty");
      }
      this.name = name;
      this.codec = codec;
      this.getter = getter;
      this.required = required;
      this.defaultValue = defaultValue;
    }

    private V decode(CompoundTag tag) {
      return codec.decodeOrDefault(tag.get(name), defaultValue);
    }

    private void encode(CompoundTag tag, T owner) {
      V value = getter.apply(owner);
      if (value != null) {
        tag.put(name, codec.encodeInto(tag.get(name), value));
      } else if (required) {
        throw new IllegalArgumentException("Missing required NBT field: " + name);
      } else {
        tag.remove(name);
      }
    }
  }
}
