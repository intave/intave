/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.nayoro;

import ac.intave.samples.event.EntityEquipmentEvent;
import ac.intave.samples.event.EntityMoveEvent;
import ac.intave.samples.event.EntityShieldBlockingEvent;
import ac.intave.samples.event.EntitySpawnEvent;
import ac.intave.samples.event.Event;
import ac.intave.samples.event.InventoryActionEvent.Action;
import ac.intave.samples.share.*;
import de.jpx3.intave.item.HashedItemStack;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.EntityEquipmentPacket;
import de.jpx3.intave.share.*;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.HitboxSize;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

/** Converts Intave runtime values at the boundary of the samples API. */
public final class SampleTypes {
  private SampleTypes() {
  }

  public static ac.intave.samples.share.Position position(
    de.jpx3.intave.share.Position position
  ) {
    if (position == null) {
      return null;
    }
    return new ac.intave.samples.share.Position(
      position.getX(), position.getY(), position.getZ()
    );
  }

  public static de.jpx3.intave.share.Position position(
    ac.intave.samples.share.Position position
  ) {
    if (position == null) {
      return null;
    }
    return new de.jpx3.intave.share.Position(position.x(), position.y(), position.z());
  }

  public static ac.intave.samples.share.Rotation rotation(
    de.jpx3.intave.share.Rotation rotation
  ) {
    if (rotation == null) {
      return null;
    }
    return new ac.intave.samples.share.Rotation(rotation.yaw(), rotation.pitch());
  }

  public static de.jpx3.intave.share.Rotation rotation(
    ac.intave.samples.share.Rotation rotation
  ) {
    if (rotation == null) {
      return null;
    }
    return new de.jpx3.intave.share.Rotation(rotation.yaw(), rotation.pitch());
  }

  public static ac.intave.samples.share.HitboxSize hitboxSize(HitboxSize size) {
    return new ac.intave.samples.share.HitboxSize(size.width(), size.height());
  }

  public static HitboxSize hitboxSize(ac.intave.samples.share.HitboxSize size) {
    return size == null ? null : HitboxSize.of(size.width(), size.height());
  }

  public static void emitEntitySpawn(Entity entity, Consumer<Event> emit) {
    emitEntitySpawn(entity, null, emit);
  }

  public static void emitEntitySpawn(Entity entity, Boolean initialSnapshot, Consumer<Event> emit) {
    ac.intave.samples.share.Position position = position(entity.position.toPosition());
    de.jpx3.intave.share.Rotation angles = entity.rotation();
    emit.accept(new EntitySpawnEvent(
      entity.entityUuid(), entity.entityId(), entity.entityName(), hitboxSize(entity.typeData().size()),
      entity.playerName(), position, initialSnapshot
    ));
    // Entity spawns start at zero rotation. Seed a stationary target even if it never moves.
    if (!angles.isZero()) {
      emit.accept(new EntityMoveEvent(entity.entityId(), position, position, rotation(angles), ac.intave.samples.share.Rotation.ZERO));
    }
    if (entity.isPlayer) {
      for (EntityEquipmentEvent.Slot slot : EntityEquipmentEvent.Slot.values()) {
        Item item = entity.equipment(slot);
        if (item != null) {
          emit.accept(new EntityEquipmentEvent(entity.entityId(), slot, item));
        }
      }
    }
    PlayerHand blockingHand = entity.blockingHand();
    if (blockingHand != null) {
      emit.accept(new EntityShieldBlockingEvent(entity.entityId(), hand(blockingHand)));
    }
  }

  public static ac.intave.samples.share.Direction direction(Direction direction) {
    return direction == null
      ? null
      : ac.intave.samples.share.Direction.valueOf(direction.name());
  }

  public static Hand hand(PlayerHand hand) {
    return hand == null ? null : Hand.valueOf(hand.name());
  }

  public static EntityEquipmentEvent.Slot equipmentSlot(EntityEquipmentPacket.Slot slot) {
    if (slot == EntityEquipmentPacket.Slot.BODY || slot == EntityEquipmentPacket.Slot.SADDLE) {
      return null;
    }
    return EntityEquipmentEvent.Slot.valueOf(slot.name());
  }

  static PlayerHand playerHand(Hand hand) {
    return hand == null ? null : PlayerHand.valueOf(hand.name());
  }

  public static ac.intave.samples.share.Vector3d vector(RawVector3d vector) {
    return vector == null
      ? null
      : new ac.intave.samples.share.Vector3d(vector.x(), vector.y(), vector.z());
  }

  public static Item item(ItemStack itemStack) {
    return itemStack == null ? Item.air() : wireItem(itemStack);
  }

  private static Item item(Inventory.Item item) {
    return new Item(
      item.type(), item.amount(), ItemCategory.valueOf(item.category().name()),
      item.glowing(), item.baseQuality(), item.enchantmentQuality(), item.durabilityFraction()
    );
  }

  public static List<SlotUpdate> slotUpdates(Map<Integer, ItemStack> itemStacks) {
    return slotUpdates(itemStacks, SampleTypes::wireItem);
  }

  public static Item wireItem(ItemStack stack) {
    return stack == null ? null : item(Inventory.Item.fromWireItem(stack));
  }

  static Item hashedItem(HashedItemStack stack, int protocol) {
    if (stack == null || stack.amount() <= 0 || "minecraft:air".equals(stack.type().fullKey())) return null;
    return item(Inventory.Item.fromHashedItem(stack, protocol));
  }

  static <T> List<SlotUpdate> slotUpdates(Map<Integer, T> itemStacks, Function<T, Item> convert) {
    List<SlotUpdate> updates = new ArrayList<>(itemStacks.size());
    itemStacks.entrySet().stream()
      .sorted(Comparator.comparingInt(Map.Entry::getKey))
      .forEach(entry -> updates.add(new SlotUpdate(entry.getKey(), convert.apply(entry.getValue()))));
    return updates;
  }

  static Action clickAction(WindowClickType type, int slot, int button) {
    switch (type) {
      case PICKUP:
        if (button == 0) return slot == -999 ? Action.DROP_CURSOR_STACK : Action.CLICK_PRIMARY;
        if (button == 1) return slot == -999 ? Action.DROP_CURSOR_ONE : Action.CLICK_SECONDARY;
        return Action.UNKNOWN;
      case QUICK_MOVE: return Action.QUICK_MOVE;
      case SWAP:
        if (button >= 0 && button <= 8) return Action.SWAP_HOTBAR;
        return button == 40 ? Action.SWAP_OFFHAND : Action.UNKNOWN;
      case CLONE: return Action.CLONE;
      case THROW:
        if (button == 0) return Action.DROP_SLOT_ONE;
        return button == 1 ? Action.DROP_SLOT_STACK : Action.UNKNOWN;
      case QUICK_CRAFT:
        switch (button & 3) {
          case 0: return Action.DRAG_START;
          case 1: return Action.DRAG_ADD_SLOT;
          case 2: return Action.DRAG_END;
          default: return Action.UNKNOWN;
        }
      case PICKUP_ALL: return Action.COLLECT_TO_CURSOR;
      default: return Action.UNKNOWN;
    }
  }

  public static Item[] items(ItemStack[] itemStacks) {
    if (itemStacks == null) {
      return null;
    }
    Item[] items = new Item[itemStacks.length];
    for (int index = 0; index < itemStacks.length; index++) {
      items[index] = item(itemStacks[index]);
    }
    return items;
  }

  public static Block block(BlockCacheEntry state, int blockX, int blockY, int blockZ) {
    ArrayList<ac.intave.samples.share.BoundingBox> boxes = new ArrayList<>();
    for (BoundingBox box : state.collisionShape()
      .normalized(blockX, blockY, blockZ)
      .elementaryBoxes()) {
      boxes.add(new ac.intave.samples.share.BoundingBox(
        box.minX, box.minY, box.minZ,
        box.maxX, box.maxY, box.maxZ
      ));
    }
    return new Block(state.type().name(), stringProperties(state.properties()), boxes);
  }

  static Map<String, String> stringProperties(
    Map<String, ? extends Comparable<?>> properties
  ) {
    if (properties.isEmpty()) {
      return Collections.emptyMap();
    }
    if (properties.size() == 1) {
      Map.Entry<String, ?> property = properties.entrySet().iterator().next();
      return Collections.singletonMap(property.getKey(), String.valueOf(property.getValue()));
    }
    SortedMap<String, String> converted = new TreeMap<>();
    for (Map.Entry<String, ? extends Comparable<?>> property : properties.entrySet()) {
      converted.put(property.getKey(), String.valueOf(property.getValue()));
    }
    return converted;
  }
}
