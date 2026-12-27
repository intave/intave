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

package de.jpx3.intave.module.nayoro;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.codec.JsonStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.item.HashedItemStack;
import de.jpx3.intave.item.ItemEnchantments;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.item.Itemlike;
import de.jpx3.intave.share.MinecraftKey;

import java.io.IOException;
import java.util.*;

import static de.jpx3.intave.codec.JsonStreamCodecs.*;

public class Inventory {
  private final int windowId;
  private final int size;

  private final Map<Integer, Item> items = new HashMap<>();

  public Inventory(int windowId, int size) {
    this.windowId = windowId;
    this.size = size;
  }

  public void setItems(Map<Integer, ? extends Item> items) {
    this.items.putAll(items);
  }

  public Map<Integer, Item> items() {
    return items;
  }

  public int windowId() {
    return windowId;
  }

  public int size() {
    return size;
  }

  public void clear() {
    items.clear();
  }

  public static class Item {
    private static final MinecraftKey PROTECTION = MinecraftKey.withDefaultNamespace("protection");
    private static final MinecraftKey SHARPNESS = MinecraftKey.withDefaultNamespace("sharpness");
    public static final StreamCodec<JsonReader, JsonWriter, Item> JSON_CODEC = object(
      values -> new Item(
        values.value(0), values.value(1), values.value(2),
        values.value(3), values.value(4), values.value(5), values.value(6)
      ),
      stringField("type", Item::type),
      integerField("amount", Item::amount),
      field("category", ItemCategory.JSON_CODEC, Item::category, ItemCategory.OTHER),
      booleanField("glowing", Item::glowing),
      doubleField("baseQuality", Item::baseQuality),
      doubleField("enchantmentQuality", Item::enchantmentQuality),
      field("durabilityFraction", nullable(FLOAT), Item::durabilityFraction, null)
    );
    public static final StreamCodec<JsonReader, JsonWriter, Map<Integer, Item>> SLOT_MAP_JSON_CODEC =
      slotMapJsonCodec();
    public static final StreamCodec<JsonReader, JsonWriter, java.util.List<Item>> NULLABLE_LIST_JSON_CODEC =
      listCodecOf(nullable(JSON_CODEC));

    private final String type;
    private final int amount;
    private final ItemCategory category;
    private final boolean glowing;
    private final double baseQuality;
    private final double enchantmentQuality;
    private final @Nullable Float durabilityFraction;

    public Item(
      String type, int amount, ItemCategory category,
      boolean glowing, double baseQuality, double enchantmentQuality
    ) {
      this(type, amount, category, glowing, baseQuality, enchantmentQuality, null);
    }

    public Item(
      String type, int amount, ItemCategory category,
      boolean glowing, double baseQuality, double enchantmentQuality,
      @Nullable Float durabilityFraction
    ) {
      this.type = type;
      this.amount = amount;
      this.category = category;
      this.glowing = glowing;
      this.baseQuality = baseQuality;
      this.enchantmentQuality = enchantmentQuality;
      this.durabilityFraction = durabilityFraction;
    }

    public String type() {
      return type;
    }

    public int amount() {
      return amount;
    }

    public ItemCategory category() {
      return category;
    }

    public boolean glowing() {
      return glowing;
    }

    public double baseQuality() {
      return baseQuality;
    }

    public double enchantmentQuality() {
      return enchantmentQuality;
    }

    public @Nullable Float durabilityFraction() {
      return durabilityFraction;
    }

    @Override
    public String toString() {
      if ("AIR".equalsIgnoreCase(type)) {
        return "Item{AIR}";
      }
      return "Item{" +
        "type='" + type + '\'' +
        ", amount=" + amount +
        ", category=" + category +
        ", glowing=" + glowing +
        ", baseQuality=" + baseQuality +
        ", enchantmentQuality=" + enchantmentQuality +
        ", durabilityFraction=" + durabilityFraction +
        '}';
    }

    static Item fromWireItem(ItemStack stack) {
      return fromStack(stack, stack.protocol(), stack.enchantments(), stack.durabilityFraction());
    }

    static Item fromHashedItem(HashedItemStack stack, int protocol) {
      // Click predictions carry only hashes for changed components, so wear is unknown.
      return fromStack(stack, protocol, ItemEnchantments.EMPTY, null);
    }

    private static Item fromStack(
      Itemlike stack, int protocol, ItemEnchantments enchantments, @Nullable Float durabilityFraction
    ) {
      String name = stack.type().path().toUpperCase(Locale.ROOT);
      Material material = Material.getMaterial(name);
      boolean block = material != null && stack.type().namespace().equals("minecraft") && Blocks.forProtocol(protocol).get(material) != null;
      ItemCategory category = ItemCategory.of(name, block);
      double[] strength;
      if (category.isArmor()) {
        strength = armorValueOf(name, enchantments.enchantmentLevel(PROTECTION));
      } else if (category.isTool() || category.isSword()) {
        strength = toolDamage(category, name, enchantments.enchantmentLevel(SHARPNESS));
      } else {
        strength = new double[]{1.0, 1.0};
      }
      return new Item(name, stack.amount(), category, enchantments.hasEnchantments(),
        strength[0], strength[1], durabilityFraction);
    }

    private static StreamCodec<JsonReader, JsonWriter, Map<Integer, Item>> slotMapJsonCodec() {
      return JsonStreamCodecs.of(
        (writer, items) -> {
          writer.beginObject();
          for (Map.Entry<Integer, Item> entry : new TreeMap<>(items).entrySet()) {
            writer.name(Integer.toString(entry.getKey()));
            JSON_CODEC.encode(writer, entry.getValue());
          }
          writer.endObject();
        },
        reader -> {
          Map<Integer, Item> items = new LinkedHashMap<>();
          reader.beginObject();
          while (reader.hasNext()) {
            if (items.size() >= 1024) {
              throw new IllegalStateException("Window item map exceeds maximum size of 1024");
            }
            int slot;
            try {
              slot = Integer.parseInt(reader.nextName());
            } catch (NumberFormatException exception) {
              throw new IOException("Invalid inventory slot", exception);
            }
            items.put(slot, JSON_CODEC.decode(reader));
          }
          reader.endObject();
          return items;
        }
      );
    }
  }

  public enum ItemCategory {
    SWORD(0, new double[]{6.4, 6.4, 8.0, 9.6, 11.2, 12.8}),
    PICKAXE(1, new double[]{2.4, 2.4, 3.6, 4.8, 6, 7.2, 8.4}),
    SHOVEL(2, new double[]{2.5, 2.5, 3.5, 4.5, 5.5, 10.4}),
    AXE(3, new double[]{5.6, 7.0, 7.2, 8.1, 9.0, 10.0}),
    BOW(4),

    HELMET(5),
    CHESTPLATE(6),
    LEGGINGS(7),
    BOOTS(8),

    BLOCK(9),

    OTHER(10)

    ;

    public static final StreamCodec<JsonReader, JsonWriter, ItemCategory> JSON_CODEC =
      enumCodec(ItemCategory.class);

    private final int id;
    private final double[] attackDamage;

    ItemCategory(int id, double[] attackDamage) {
      this.id = id;
      this.attackDamage = attackDamage;
    }

    ItemCategory(int id) {
      this.id = id;
      this.attackDamage = new double[]{1, 1, 1, 1, 1, 1};
    }

    public int id() {
      return id;
    }

    public double attackDamage(int slot) {
      if (slot < 0 || slot >= attackDamage.length) {
        return 0.0;
      }
      return attackDamage[slot];
    }

    private static ItemCategory of(String name, boolean block) {
      if (block) return BLOCK;
      if (name.endsWith("_HELMET") || name.endsWith("_CHESTPLATE") || name.endsWith("_LEGGINGS") || name.endsWith("_BOOTS")) {
        EquipmentSlot slot = EquipmentSlot.of(name);
        return slot == null ? OTHER : slot.category();
      }
      if (name.endsWith("_SWORD")) return SWORD;
      if (name.endsWith("_PICKAXE")) return PICKAXE;
      if (name.endsWith("_SHOVEL")) return SHOVEL;
      if (name.endsWith("_AXE")) return AXE;
      return OTHER;
    }

    private static final Map<Integer, ItemCategory> cache = new HashMap<>();

    public static ItemCategory of(int id) {
      ItemCategory category = cache.get(id);
      if (category == null) {
        for (ItemCategory value : values()) {
          if (value.id() == id) {
            category = value;
            break;
          }
        }
        cache.put(id, category);
      }
      return category;
    }

    public boolean isArmor() {
      return this == HELMET || this == CHESTPLATE || this == LEGGINGS || this == BOOTS;
    }

    public boolean isTool() {
      return this == PICKAXE || this == SHOVEL || this == AXE;
    }

    public boolean isSword() {
      return this == SWORD;
    }

    public boolean isBlock() {
      return this == BLOCK;
    }
  }

  private static double[] armorValueOf(String type, int protection) {
    EquipmentSlot slot = EquipmentSlot.of(type);
    ArmorMaterial material = ArmorMaterial.of(type);
    if (slot == null || material == null) {
      return new double[]{0.0, 0.0};
    }
    return new double[]{material.damageReductionAmount(slot), (1.0 - (protection / 25f))};
  }

  private static double[] toolDamage(ItemCategory itemCategory, String typeName, int sharpness) {
    int slot = 0;
    if (typeName.startsWith("NETHERITE")) {
      slot = 5;
    } else if (typeName.startsWith("IRON")) {
      slot = 4;
    } else if (typeName.startsWith("DIAMOND")) {
      slot = 3;
    } else if (typeName.startsWith("STONE")) {
      slot = 2;
    } else if (typeName.startsWith("GOLD")) {
      slot = 1;
    } else if (typeName.startsWith("WOOD")) {
      slot = 0;
    }
    return new double[]{itemCategory.attackDamage(slot), sharpness > 0 ? 0 : (1f+ sharpness * 0.5f)};
  }

  public enum ArmorMaterial {
    LEATHER(5, new int[]{1, 2, 3, 1}, 15, 0.0f),
    CHAIN(15, new int[]{1, 4, 5, 2}, 12, 0.0f),
    IRON(15, new int[]{2, 5, 6, 2}, 9, 0.0f),
    GOLD(7, new int[]{1, 3, 5, 2}, 25, 0.0f),
    DIAMOND(33, new int[]{3, 6, 8, 3}, 10, 2.0f),
    TURTLE(25, new int[]{2, 5, 6, 2}, 9, 0.0f),
    NETHERITE(37, new int[]{3, 6, 8, 3}, 15, 3.0f)

    ;

    private final int maxDamageFactor;
    private final int[] damageReductionAmountArray;
    private final int enchantability;
    private final float toughness;

    ArmorMaterial(int maxDamageFactor, int[] damageReductionAmountArray, int enchantability, float toughness) {
      this.maxDamageFactor = maxDamageFactor;
      this.damageReductionAmountArray = damageReductionAmountArray;
      this.enchantability = enchantability;
      this.toughness = toughness;
    }

    private static ArmorMaterial of(String name) {
      if (name.startsWith("GOLDEN_")) return GOLD;
      if (name.startsWith("CHAINMAIL_")) return CHAIN;
      int split = name.indexOf('_');
      if (split > 0) {
        try {
          return valueOf(name.substring(0, split));
        } catch (IllegalArgumentException ignored) {}
      }
      return null;
    }

    public int maxDamageFactor() {
      return maxDamageFactor;
    }

    public int damageReductionAmount(EquipmentSlot slot) {
      return damageReductionAmountArray[slot.index()];
    }
  }

  public enum EquipmentSlot {
    HELMET(3, ItemCategory.HELMET),
    CHESTPLATE(2, ItemCategory.CHESTPLATE),
    LEGGINGS(1, ItemCategory.LEGGINGS),
    BOOTS(0, ItemCategory.BOOTS),
    ;

    private final int index;
    private final ItemCategory category;

    EquipmentSlot(int index, ItemCategory category) {
      this.index = index;
      this.category = category;
    }

    public int index() {
      return index;
    }

    public ItemCategory category() {
      return category;
    }

    private static EquipmentSlot of(String name) {
      try {
        return valueOf(name.substring(name.indexOf('_') + 1));
      } catch (IllegalArgumentException ignored) {
        return null;
      }
    }
  }

  @Override
  public String toString() {
    return "Inventory{" +
      "windowId=" + windowId +
      ", size=" + size +
      ", items=" + items +
      '}';
  }
}
