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

import ac.intave.samples.event.*;
import ac.intave.samples.share.Item;
import ac.intave.samples.share.Position;
import ac.intave.samples.share.Rotation;
import ac.intave.samples.share.SlotUpdate;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packet.PacketEventSubscriber;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.ClientCommand;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.InventoryMetadata;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ListenerPriority.LAST;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerStage.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public final class PacketEventDispatch implements PacketEventSubscriber {
  private static volatile Method attackCooldownMethod;
  private static volatile boolean attackCooldownMethodResolved;

  private final BiConsumer<? super User, ? super Event> eventEmitter;
  private final Predicate<User> recordingActive;

  public PacketEventDispatch(BiConsumer<? super User, ? super Event> eventEmitter) {
    this(eventEmitter, user -> true);
  }

  PacketEventDispatch(BiConsumer<? super User, ? super Event> eventEmitter, Predicate<User> recordingActive) {
    this.eventEmitter = eventEmitter;
    this.recordingActive = recordingActive;
  }

  @OnReceive
  public void onClick(User user, ArmSwing packet) {
    PlayerHand hand = user.protocolVersion() < VER_1_9 ? PlayerHand.MAIN_HAND : packet.hand();
    eventEmitter.accept(user, ClickEvent.create(SampleTypes.hand(hand)));
  }

  @OnReceive(stage = BEFORE)
  public void onEntityUse(User user, EntityInteraction packet, PacketReceiveEvent event) {
    if (event.isCancelled()) return;
    EntityUseAction useAction = packet.action();
    if (useAction == EntityUseAction.ATTACK) {
      MetadataBundle meta = user.meta();
      AttackEvent.Cooldown cooldown = meta.protocol().hasAttackCooldown()
        ? meta.attack().attackCooldown().sample(meta.abilities().attackSpeed(), meta.protocol().sendsClientTickEnd())
        : null;
      eventEmitter.accept(user, AttackEvent.create(user.entityId(), packet.entityId(), attackStrength(user.player()), cooldown));
      return;
    }
    EntityInteractEvent.Action action = useAction == EntityUseAction.INTERACT_AT
      ? EntityInteractEvent.Action.INTERACT_AT
      : useAction == EntityUseAction.INTERACT
        ? EntityInteractEvent.Action.INTERACT
        : EntityInteractEvent.Action.UNKNOWN;
    eventEmitter.accept(user, new EntityInteractEvent(
      user.entityId(), packet.entityId(), action,
      SampleTypes.hand(user.protocolVersion() < VER_1_9 ? PlayerHand.MAIN_HAND : packet.hand()),
      action == EntityInteractEvent.Action.INTERACT_AT
        ? SampleTypes.vector(packet.hitPosition())
        : null
    ));
  }

  // Placement emulation can replace the clicked state during the mutable stage.
  @OnReceive(stage = BEFORE)
  public void receiveBlockInteraction(User user, UseItemOnPacket packet, PacketReceiveEvent event) {
    if (event.isCancelled() || packet.isDirectItemUseRequest() || !recordingActive.test(user)) {
      return;
    }
    BlockPosition target = packet.blockPosition();
    if (target == null) {
      return;
    }
    BlockCacheEntry state = user.canInspectBlockTarget(target)
      ? user.blockCache().stateAt(target.getX(), target.getY(), target.getZ()) : null;
    PlayerHand hand = packet.hand() == null ? PlayerHand.MAIN_HAND : packet.hand();
    EquipmentSlot slot = hand.equipmentSlot();
    PlayerInventory items = user.meta().inventory().playerInventory();
    ItemStack held;
    String heldName;
    String otherName = null;
    synchronized (items) {
      held = items.equipped(slot);
      heldName = itemName(held, items.isKnownEmpty(slot));
      if (user.protocolVersion() >= VER_1_9) {
        EquipmentSlot opposite = hand == PlayerHand.MAIN_HAND ? EquipmentSlot.OFF_HAND : EquipmentSlot.MAIN_HAND;
        otherName = itemName(items.equipped(opposite), items.isKnownEmpty(opposite));
      }
    }
    MovementMetadata movement = user.meta().movement();
    OptionalInt sequence = packet.sequenceNumber();
    RawVector3d hit = packet.hitPosition();
    if (hit != null && (!Float.isFinite((float) hit.x())
      || !Float.isFinite((float) hit.y()) || !Float.isFinite((float) hit.z()))) {
      hit = null;
    }
    eventEmitter.accept(user, new BlockInteractEvent(
      new Position(target.x(), target.y(), target.z()), SampleTypes.rotation(movement.interactionFacing()), false,
      SampleTypes.hand(hand), state == null ? null : state.type().name(),
      heldName, held == null ? 0 : held.amount(),
      SampleTypes.direction(packet.direction()), SampleTypes.vector(hit), packet.inside(),
      sequence.isPresent() ? sequence.getAsInt() : null,
      state == null ? null : SampleTypes.stringProperties(state.properties()),
      SampleTypes.position(movement.interactionPosition().add(0, movement.eyeHeight(), 0)),
      otherName
    ));
  }

  private static String itemName(ItemStack stack, boolean knownEmpty) {
    if (stack == null) {
      return knownEmpty ? "AIR" : null;
    }
    return stack.type().path().toUpperCase(Locale.ROOT);
  }

  @OnReceive(priority = LAST)
  public void receiveItemUse(User user, ItemUseRequest packet) {
    if (!packet.isItemUseRequest()) {
      return;
    }
    InventoryMetadata inventory = user.meta().inventory();
    PlayerHand hand = packet.hand();
    if (hand == null) {
      hand = inventory.activeHand();
    }
    eventEmitter.accept(user, new ItemActionEvent(
      ItemActionEvent.Action.USE,
      SampleTypes.hand(hand),
      itemInHand(inventory, hand)
    ));
  }

  @OnReceive(priority = LAST)
  public void receiveItemReleaseOrStab(User user, BlockDigPacket packet) {
    InventoryMetadata inventory = user.meta().inventory();
    if (packet.action() == PlayerDigAction.STAB) {
      PlayerHand hand = PlayerHand.MAIN_HAND;
      eventEmitter.accept(user, new ItemActionEvent(
        ItemActionEvent.Action.STAB,
        SampleTypes.hand(hand),
        itemInHand(inventory, hand),
        attackStrength(user.player())
      ));
      return;
    }
    if (packet.action() != PlayerDigAction.RELEASE_USE_ITEM) {
      return;
    }
    PlayerHand hand = inventory.activeHand();
    eventEmitter.accept(user, new ItemActionEvent(
      ItemActionEvent.Action.RELEASE_USE,
      SampleTypes.hand(hand),
      itemInHand(inventory, hand)
    ));
  }

  private static Item itemInHand(InventoryMetadata inventory, PlayerHand hand) {
    PlayerInventory items = inventory.playerInventory();
    EquipmentSlot slot = hand.equipmentSlot();
    synchronized (items) {
      return items.isKnownEmpty(slot) ? Item.air() : SampleTypes.wireItem(items.equipped(slot));
    }
  }

  private static Item sampledItem(PlayerInventory items, int slot) {
    synchronized (items) {
      if (items.isKnownEmpty(slot)) return Item.air();
      return SampleTypes.wireItem(items.item(slot));
    }
  }

  private static Float attackStrength(Player player) {
    if (MinecraftVersions.VER1_9_0.below()) {
      return null;
    }
    Method method = attackCooldownMethod();
    if (method == null) {
      return null;
    }
    float strength;
    try {
      Object value = method.invoke(player);
      if (!(value instanceof Number)) {
        return null;
      }
      strength = ((Number) value).floatValue();
    } catch (ReflectiveOperationException exception) {
      return null;
    }
    if (!Float.isFinite(strength)) {
      return null;
    }
    return Math.max(0.0F, Math.min(1.0F, strength));
  }

  private static Method attackCooldownMethod() {
    if (!attackCooldownMethodResolved) {
      try {
        attackCooldownMethod = Player.class.getMethod("getAttackCooldown");
      } catch (NoSuchMethodException ignored) {
        attackCooldownMethod = null;
      }
      attackCooldownMethodResolved = true;
    }
    return attackCooldownMethod;
  }

  @OnSend(priority = LATER)
  public void sendEntityStatus(User user, EntityStatusPacket packet, PacketSendEvent event) {
    Byte status = packet.status();
    if (status == null || status != 35) {
      return;
    }
    int entityId = packet.entityId();
    Modules.feedback().synchronize(user, event, () ->
      eventEmitter.accept(user, new TotemPopEvent(entityId))
    );
  }

  @OnReceive(stage = MUTABLE, priority = LATER)
  public void receiveMovement(User user, MutablePlayerMovement packet) {
    if (user.meta().movement().ignoresMovement(packet) || user.meta().movement().isRiderLook(packet)) return;
    MovementMetadata movement = user.meta().movement();
    double x = movement.positionX;
    double y = movement.positionY;
    double z = movement.positionZ;
    float yaw = movement.rotationYaw;
    float pitch = movement.rotationPitch;
    int keyStrafe = movement.keyStrafe;
    int keyForward = movement.keyForward;

    boolean collidedHorizontally = movement.collidedHorizontally;
    boolean collidedVertically = movement.collidedVertically || movement.onGround();
    boolean inWater = movement.inWater();
    boolean inLava = movement.inLava();

    boolean inVehicle = movement.isInVehicle();
    boolean sneaking = movement.isSneaking();
    boolean recentlyTeleported = movement.ticksPast(TELEPORT) <= 3;
    boolean jumped = movement.physicsJumped;
    boolean sprinting = movement.isSprinting();
    String pose = movement.pose().name();

    PlayerMoveEvent movementEvent = PlayerMoveEvent.create(
      keyStrafe, keyForward,
      new Position(x, y, z), new Rotation(yaw, pitch),
      collidedHorizontally, collidedVertically, inWater, inLava,
      inVehicle, sneaking, recentlyTeleported, jumped,
      sprinting, sneaking, pose
    );
    eventEmitter.accept(user, movementEvent);
  }

  @OnReceive(stage = AFTER, priority = LAST)
  public void receiveClientTickEnd(User user, ClientTickEndPacket packet) {
    eventEmitter.accept(user, new ClientTickEndEvent());
  }

  @OnReceive
  public void receiveHeldItemSlot(User user, HeldItemSlot packet) {
    int slot = packet.slot();
    if (slot < 0 || slot >= 9) return;
    Item item = sampledItem(user.meta().inventory().playerInventory(), slot);
    SlotSwitchEvent slotSwitchEvent = SlotSwitchEvent.create(
      slot, item == null ? null : item.type(), item == null ? 0 : item.amount()
    );
    eventEmitter.accept(user, slotSwitchEvent);
    eventEmitter.accept(user, InventoryActionEvent.simple(
      0, InventoryActionEvent.Action.SELECT_HOTBAR, -1, slot, null
    ));
  }

  @OnReceive
  public void receiveClientInventoryOpen(User user, ClientCommandPacket packet) {
    if (packet.command() != ClientCommand.OPEN_INVENTORY
      || user.meta().connection().assumeWindowOpen) {
      return;
    }
    user.meta().connection().assumeWindowOpen = true;
    user.meta().connection().assumedWindowId = 0;
    eventEmitter.accept(user, new InventoryOpenEvent(0, "minecraft:inventory", false));
  }

  @OnReceive(priority = LATER)
  public void receiveWindowClick(User user, WindowClickPacket packet) {
    recordWindowClick(user, packet, SampleTypes.slotUpdates(packet.itemMap()),
      packet.hasCarriedItem(), SampleTypes.wireItem(packet.carriedItem()));
  }

  @OnReceive(priority = LATER)
  public void receiveHashedWindowClick(User user, HashedWindowClickPacket packet) {
    int protocol = user.protocolVersion();
    recordWindowClick(user, packet, SampleTypes.slotUpdates(packet.hashedItemMap(), stack -> SampleTypes.hashedItem(stack, protocol)),
      true, SampleTypes.hashedItem(packet.hashedCarriedItem(), protocol));
  }

  private void recordWindowClick(
    User user, WindowClickHeaderPacket packet, List<SlotUpdate> predictedSlots, boolean carriedKnown, Item carriedItem
  ) {
    int containerId = packet.containerId();
    if (!user.meta().connection().assumeWindowOpen) {
      user.meta().connection().assumeWindowOpen = true;
      user.meta().connection().assumedWindowId = containerId;
      InventoryOpenEvent openEvent = new InventoryOpenEvent(
        containerId, containerId == 0 ? "minecraft:inventory" : "unknown", true
      );
      eventEmitter.accept(user, openEvent);
    }
    InventoryActionEvent clickEvent = new InventoryActionEvent(
      containerId, SampleTypes.clickAction(packet.clickType(), packet.slot(), packet.button()),
      packet.slot(), packet.button(), packet.hasRevision() ? packet.revision().getAsInt() : null,
      predictedSlots, carriedKnown, carriedItem
    );
    eventEmitter.accept(user, clickEvent);
  }

  @OnReceive
  public void receiveWindowClose(User user, WindowClose packet) {
    int containerId = packet.containerId();
    eventEmitter.accept(user, new InventoryCloseEvent(
      containerId, InventoryCloseEvent.Source.CLIENT
    ));
    user.meta().connection().assumeWindowOpen = false;
    user.meta().connection().assumedWindowId = 0;
  }

  @OnSend
  public void sentWindowClose(User user, WindowClose packet) {
    eventEmitter.accept(user, new InventoryCloseEvent(
      packet.containerId(), InventoryCloseEvent.Source.SERVER
    ));
    user.meta().connection().assumeWindowOpen = false;
    user.meta().connection().assumedWindowId = 0;
  }

  @OnSend(priority = LATER)
  public void sentWindowOpen(User user, WindowOpen packet) {
    int containerId = packet.containerId();
    String menuType = packet.menuType();
    if (user.meta().connection().assumeWindowOpen
      && user.meta().connection().assumedWindowId != containerId) {
      eventEmitter.accept(user, new InventoryCloseEvent(
        user.meta().connection().assumedWindowId, InventoryCloseEvent.Source.INFERRED
      ));
    }
    user.meta().connection().assumeWindowOpen = true;
    user.meta().connection().assumedWindowId = containerId;
    eventEmitter.accept(user, new InventoryOpenEvent(
      containerId, menuType.isEmpty() ? "unknown" : menuType, false
    ));
  }

  @OnSend(priority = LATER)
  public void sendWindowItems(User user, WindowItemUpdates packet) {
    int packetContainer = packet.containerId();
    int container = packetContainer == -1 && user.meta().connection().assumeWindowOpen
      ? user.meta().connection().assumedWindowId
      : packetContainer < 0 ? 0 : packetContainer;
    InventoryUpdateEvent event = new InventoryUpdateEvent(
      container, packet.full(), packet.hasRevision() ? packet.revision().getAsInt() : null,
      packet.hasCarriedItem() && !packet.full() ? Collections.emptyList() : SampleTypes.slotUpdates(packet.itemMap()),
      packet.hasCarriedItem(), SampleTypes.wireItem(packet.carriedItem())
    );
    eventEmitter.accept(user, event);
  }

  @OnReceive
  public void receiveHeldItemAction(User user, BlockDigPacket packet) {
    InventoryActionEvent.Action action;
    PlayerDigAction digType = packet.action();
    if (digType == PlayerDigAction.DROP_ITEM) {
      action = InventoryActionEvent.Action.DROP_HELD_ONE;
    } else if (digType == PlayerDigAction.DROP_ALL_ITEMS) {
      action = InventoryActionEvent.Action.DROP_HELD_STACK;
    } else if (digType == PlayerDigAction.SWAP_HELD_ITEMS) {
      action = InventoryActionEvent.Action.SWAP_HANDS;
    } else {
      return;
    }
    eventEmitter.accept(user, InventoryActionEvent.simple(0, action, -1, -1, null));
  }

  @OnReceive(priority = LATER)
  public void receiveCreativeSlot(User user, CreativeSlotPacket packet) {
    int slot = packet.slot();
    InventoryActionEvent.Action action = slot < 0
      ? InventoryActionEvent.Action.CREATIVE_DROP
      : InventoryActionEvent.Action.CREATIVE_SET_SLOT;
    eventEmitter.accept(user, new InventoryActionEvent(
      0, action, slot, -1, null,
      Collections.singletonList(new SlotUpdate(slot, SampleTypes.wireItem(packet.item()))),
      false, null
    ));
  }

  @OnReceive
  public void receiveMenuButton(User user, MenuButtonPacket packet) {
    eventEmitter.accept(user, InventoryActionEvent.simple(
      packet.containerId(), InventoryActionEvent.Action.MENU_BUTTON, -1, packet.button(), null
    ));
  }

  @OnReceive
  public void receivePlaceRecipe(User user, PlaceRecipePacket packet) {
    eventEmitter.accept(user, InventoryActionEvent.simple(
      packet.containerId(), InventoryActionEvent.Action.PLACE_RECIPE, -1, packet.placeAll() ? 1 : 0, null
    ));
  }

  @OnReceive
  public void receivePickItem(User user, PickItemPacket packet) {
    eventEmitter.accept(user, InventoryActionEvent.simple(
      0, InventoryActionEvent.Action.PICK_ITEM, packet.slot(), -1, null
    ));
  }
}
