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

package de.jpx3.intave.check.interaction.interaction;

import ac.intave.access.event.CorrectionType;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.dispatch.AttackDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.correction.CorrectionListener;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.MetadataTracker;
import de.jpx3.intave.module.tracker.player.PlayerHandTracker;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableAttackEntityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemOnPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.Language;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_METADATA;
import static de.jpx3.intave.packet.contract.PacketType.Server.SET_SLOT;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setOffhandItem;
import static de.jpx3.intave.share.PlayerDigAction.*;
import static de.jpx3.intave.share.PlayerHand.MAIN_HAND;
import static de.jpx3.intave.share.PlayerHand.OFF_HAND;
import static org.junit.jupiter.api.Assertions.*;

final class MultiActionsTest {
  private final EmbeddedChannel channel = new EmbeddedChannel();
  private Binding binding;
  private Object previousExecutor;
  private NativeFeedbackTestSupport modules;
  private Server previousServer;
  private World world;
  private Interaction interaction;
  private User user;
  private TrustFactor trust = TrustFactor.YELLOW;
  private int reports;
  private int inventoryUpdates;

  @BeforeEach
  void setUp() throws Exception {
    modules = new NativeFeedbackTestSupport();
    modules.register(new ViolationProcessor());
    ItemProperties.setup();
    channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    binding = Binding.bind(channel);
    field(Binding.class, "connectionState").set(binding, PLAY);
    var executor = field(Synchronizer.class, "synchronizationExecutor");
    previousExecutor = executor.get(null);
    executor.set(null, (Executor) Runnable::run);
    world = FakeWorldFactory.createWorld((name, args) -> null);
    previousServer = Bukkit.getServer();
    // The real violation processor looks up each reported player once before its offline exit.
    field(Bukkit.class, "server").set(null, Proxy.newProxyInstance(Server.class.getClassLoader(),
      new Class<?>[]{Server.class}, (proxy, method, args) -> {
        if (method.getName().equals("getWorlds")) return List.of(world);
        if (method.getName().equals("getPlayer")) reports++;
        return null;
      }));
    var checks = new InteractionTestSupport();
    interaction = checks.interaction;
    modules.linker.linkSubscriptionsIn(new PlayerHandTracker());
    modules.linker.linkSubscriptionsIn(new MetadataTracker());
    modules.linker.linkSubscriptionsIn(new AttackDispatcher());
    modules.linker.linkSubscriptionsIn(checks.multiActions);
  }

  @AfterEach
  void tearDown() throws Exception {
    if (user != null) UserRepository.unregisterUser(user.player());
    binding.close();
    channel.finishAndReleaseAll();
    field(Synchronizer.class, "synchronizationExecutor").set(null, previousExecutor);
    field(Bukkit.class, "server").set(null, previousServer);
    modules.close();
  }

  @Test
  void eachConflictIsTranslatedInTheMessageAndLeavesDetailsUnchanged() throws Exception {
    connect(779);
    assertConflict(MultiActions.Conflict.ATTACKING_WHILE_USING, "attacking while using",
      "attacked while using an item", "SHIELD in OFF_HAND");
    assertConflict(MultiActions.Conflict.BREAKING_WHILE_USING, "breaking while using",
      "broke a block while using an item", "GOLDEN_APPLE START_DESTROY_BLOCK");
    assertConflict(MultiActions.Conflict.PLACING_WHILE_BREAKING, "placing while breaking",
      "placed a block while breaking another", "STONE in MAIN_HAND");
  }

  private void assertConflict(MultiActions.Conflict conflict, String type, String english, String detail) {
    var violation = conflict.buildViolation(user, detail);
    assertEquals(english, violation.message());
    assertEquals(detail, violation.details());
    assertEquals(type, violation.granular().get("type"));
    for (Language language : Language.values()) {
      if (language != Language.ENGLISH) {
        assertNotEquals(english, violation.messageFor(language), language.name());
      }
    }
  }

  @Test
  void movementDenialStopsAttacksAndJabsUntilExpiry() throws Exception {
    for (int protocol : new int[]{47, 774, 779}) {
      connect(protocol);
      assertFalse(receive(attack()).isCancelled());
      var violations = user.meta().violationLevel();
      violations.denyPlacementAndAttacksUntilNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
      assertTrue(receive(attack()).isCancelled());
      MutableEntityUsePacket interact = WirePackets.createPlayPacket(USE_ENTITY, protocol);
      interact.setAction(EntityUseAction.INTERACT_AT);
      assertFalse(receive(interact).isCancelled());
      assertFalse(receive(dig(DROP_ITEM)).isCancelled());
      if (protocol >= 774) {
        assertTrue(receive(dig(STAB)).isCancelled());
      }

      violations.denyPlacementAndAttacksUntilNanos = System.nanoTime();
      assertFalse(receive(attack()).isCancelled());
      if (protocol >= 774) {
        assertFalse(receive(dig(STAB)).isCancelled());
      }
    }
    assertEquals(0, reports);
  }

  @Test
  void movementVetoOnlyAppliesToTheMatchingMeleeHitOnce() throws Exception {
    connect(779);
    var actions = new MultiActions(interaction);
    var target = FakePlayerFactory.createPlayer((name, args) -> name.equals("getEntityId") ? 42 : null);
    var other = FakePlayerFactory.createPlayer((name, args) -> name.equals("getEntityId") ? 43 : null);
    var violations = user.meta().violationLevel();
    violations.denyPlacementAndAttacksUntilNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    var requests = new ArrayList<CorrectionType>();
    try (var listener = new CorrectionListener(modules, event -> {
      requests.add(event.type());
      event.setCancelled(requests.size() == 1);
    })) {
      assertFalse(receive(attack()).isCancelled());
      var unrelated = new EntityDamageByEntityEvent(user.player(), other, DamageCause.ENTITY_ATTACK, null, 2.0);
      actions.preventAttackDamage(unrelated);
      assertTrue(unrelated.isCancelled());
      var hit = new EntityDamageByEntityEvent(user.player(), target, DamageCause.ENTITY_ATTACK, null, 2.0);
      actions.preventAttackDamage(hit);
      assertFalse(hit.isCancelled());
      assertEquals(List.of(CorrectionType.ATTACK_PREVENTION, CorrectionType.ATTACK_PREVENTION), requests);
      var next = new EntityDamageByEntityEvent(user.player(), target, DamageCause.ENTITY_ATTACK, null, 2.0);
      actions.preventAttackDamage(next);
      assertTrue(next.isCancelled());
      assertEquals(3, requests.size());
    }
  }

  @Test
  void delayedMeleeDamageIsDeniedOnlyForTheFlaggedAttacker() throws Exception {
    connect(779);
    var actions = new MultiActions(interaction);
    var attacker = user.player();
    UUID targetId = UUID.randomUUID();
    var target = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> method.getName().equals("getUniqueId") ? targetId : null);
    user.meta().violationLevel().denyPlacementAndAttacksUntilNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    for (var cause : List.of(DamageCause.ENTITY_ATTACK, DamageCause.ENTITY_SWEEP_ATTACK, DamageCause.THORNS)) {
      var hit = new EntityDamageByEntityEvent(attacker, target, cause, null, 2.0);
      actions.preventAttackDamage(hit);
      assertEquals(cause != DamageCause.THORNS, hit.isCancelled());
    }
    var incoming = new EntityDamageByEntityEvent(target, attacker, DamageCause.ENTITY_ATTACK, null, 2.0);
    actions.preventAttackDamage(incoming);
    assertFalse(incoming.isCancelled());
  }

  @Test
  void disablingInteractionLeavesOnlyMovementDenialActive() throws Exception {
    field(Check.class, "enabled").setBoolean(interaction, false);
    connect(779);
    use("shield", OFF_HAND);
    assertFalse(receive(attack()).isCancelled());
    user.meta().violationLevel().denyPlacementAndAttacksUntilNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    assertTrue(receive(attack()).isCancelled());
    assertTrue(receive(dig(STAB)).isCancelled());
    assertEquals(0, reports);

    connect(779);
    assertFalse(receive(attack()).isCancelled());
  }

  @Test
  void cancelledAttackPreventionReportsConflictWithoutReleasingItem() throws Exception {
    connect(779);
    use("golden_apple", OFF_HAND);
    int before = reports;
    try (var listener = new CorrectionListener(modules, event -> {
      assertEquals(CorrectionType.ATTACK_PREVENTION, event.type());
      event.setCancelled(true);
    })) {
      assertFalse(receive(attack()).isCancelled());
      assertTrue(user.meta().inventory().handActive());
      assertEquals(0, inventoryUpdates);
      assertEquals(before + 1, reports);
    }
  }

  @Test
  void attackBeforeEatingIsLegalButEatingBlocksSameAndLaterTickAttacks() throws Exception {
    for (int protocol : new int[]{5, 47, 107, 477, 767, 768, 774, 775, 777, 779}) {
      for (PlayerHand hand : PlayerHand.values()) {
        if (protocol < 107 && hand == OFF_HAND) continue;
        connect(protocol);
        int before = reports;
        assertFalse(receive(attack()).isCancelled());
        use("golden_apple", hand);
        var target = new Entity(42, new EntityTypeData("Player", HitboxSize.playerDefault(), 0, true, 11), true);
        user.meta().connection().enterEntity(target);
        assertTrue(receive(attack()).isCancelled(), "same tick " + protocol + " " + hand);
        assertNull(user.meta().attack().lastAttackedEntity());
        assertImmediateRelease();

        use("golden_apple", hand);
        user.meta().inventory().tickComplete();
        receive(WirePackets.createPlayPacket(protocol >= 768 ? CLIENT_TICK_END : POSITION, protocol));
        assertTrue(receive(attack()).isCancelled(), "later tick " + protocol + " " + hand);
        assertNull(user.meta().attack().lastAttackedEntity());
        assertImmediateRelease();
        assertFalse(receive(attack()).isCancelled());
        assertSame(target, user.meta().attack().lastAttackedEntity());
        assertEquals(before + 2, reports);
      }
    }
  }

  @Test
  void stationaryPlayerReleasesImmediatelyWithoutInterruptingTheNextUse() throws Exception {
    connect(779);
    use("golden_apple", OFF_HAND);
    var inventory = user.meta().inventory();
    long use = inventory.activeItemUseSequence();
    inventory.releaseItemNextTick();
    assertTrue(receive(attack()).isCancelled());

    // No position, look, or tick-end packet has arrived since the flag.
    assertImmediateRelease();
    assertEquals(1, inventoryUpdates);
    assertNotEquals(use, inventory.activeItemUseSequence());
    assertFalse(inventory.deactivatedItemThisTick);
    assertEquals(0.2F, inventory.forcedReleaseThisTick().speedMultiplier());
    use("shield", OFF_HAND);
    assertFalse(inventory.applyClientItemUseFlags(use, false));
    inventory.tickComplete();
    assertNull(inventory.forcedReleaseThisTick());
    assertNull(inventory.deferScheduledItemReleaseUntilTickEnd(true));
    assertTrue(inventory.handActive());
    assertEquals(OFF_HAND, inventory.activeHand());
    assertNull(channel.readInbound());
  }

  private void assertImmediateRelease() {
    var inventory = user.meta().inventory();
    assertFalse(inventory.handActive());
    assertEquals(Material.AIR, inventory.activeItemType());
    assertFalse(inventory.releaseItemNextTick);
    assertTrue(inventory.lastFoodConsumptionBlockRequest > 0);
    ByteBuf bytes = channel.readInbound();
    assertNotNull(bytes);
    try {
      BlockDigPacket release = WirePackets.decodeServerboundPacket(PLAY, user.protocolVersion(), bytes);
      assertEquals(RELEASE_USE_ITEM, release.action());
      assertTrue(release.isCanonicalItemUseRelease());
    } finally {
      bytes.release();
    }
    assertNull(channel.readInbound());
  }

  @Test
  void attacksAndMiningExcludeSwingsInteractionsAndCancelledPackets() throws Exception {
    connect(779);
    use("shield", OFF_HAND);
    MutableEntityUsePacket interact = WirePackets.createPlayPacket(USE_ENTITY, 779);
    interact.setAction(EntityUseAction.INTERACT_AT);
    assertFalse(receive(interact).isCancelled());
    assertFalse(receive(WirePackets.createPlayPacket(PUNCH, 779)).isCancelled());
    PacketEventBus.dispatch(new PacketReceiveEvent(user, attack(), true));
    assertEquals(0, reports);
    assertFalse(user.meta().inventory().releaseItemNextTick);
    assertTrue(receive(dig(STAB)).isCancelled());
    assertImmediateRelease();
    use("shield", OFF_HAND);
    assertTrue(receive(dig(CHANGE_DESTROY_DIRECTION)).isCancelled());
    assertImmediateRelease();
    use("shield", OFF_HAND);
    assertFalse(receive(dig(ABORT_DESTROY_BLOCK)).isCancelled());
    assertTrue(user.meta().inventory().handActive());
    assertFalse(user.meta().inventory().releaseItemNextTick);
    assertFalse(receive(dig(CANCEL_USE_ITEM)).isCancelled());
    assertFalse(receive(dig(STAB)).isCancelled());
    assertEquals(2, reports);
  }

  @Test
  void handTrackerDecidesWhetherSwitchingSlotsEndsUse() throws Exception {
    connect(768);
    use("golden_apple", MAIN_HAND);
    setHotbarItem(user, 1, "diamond_sword");
    user.meta().inventory().receiveHeldItemSlot(1);
    assertFalse(receive(attack()).isCancelled());
    use("shield", OFF_HAND);
    user.meta().inventory().receiveHeldItemSlot(0);
    assertTrue(receive(attack()).isCancelled());
    assertImmediateRelease();
    assertEquals(1, reports);
  }

  @Test
  void completionAndRefusalOnlyExemptTheAffectedUseWhileFeedbackIsPending() throws Exception {
    connect(777);
    var inventory = user.meta().inventory();
    use("golden_apple", MAIN_HAND);
    long firstUse = inventory.markServerItemUseCompleted();
    assertTrue(inventory.handActive());
    assertFalse(receive(attack()).isCancelled());
    assertFalse(inventory.releaseItemNextTick);
    use("golden_apple", MAIN_HAND);
    assertFalse(inventory.applyClientItemUseFlags(firstUse, false));
    assertTrue(receive(attack()).isCancelled());
    assertImmediateRelease();
    use("golden_apple", MAIN_HAND);
    inventory.markServerItemUseRefused(OFF_HAND);
    assertTrue(receive(attack()).isCancelled());
    assertImmediateRelease();
    use("golden_apple", MAIN_HAND);
    inventory.markServerItemUseRefused(MAIN_HAND);
    assertFalse(receive(attack()).isCancelled());
    assertTrue(inventory.handActive());
    assertNull(channel.readInbound());
    receive(dig(RELEASE_USE_ITEM));
    use("golden_apple", MAIN_HAND);
    assertTrue(receive(attack()).isCancelled());
    assertImmediateRelease();
    assertEquals(3, reports);
  }

  @Test
  void clearedShieldMetadataExemptsCounterAttacksBeforeFeedbackOnlyForEndedUse() throws Exception {
    connect(777);
    use("shield", OFF_HAND);
    sendLivingFlags((byte) 0);
    assertTrue(user.meta().inventory().handActive());
    assertFalse(receive(attack()).isCancelled());
    assertFalse(receive(dig(START_DESTROY_BLOCK)).isCancelled());
    assertEquals(0, reports);

    // Raising the shield again starts a new use sequence that is not exempted by the earlier clear.
    receive(dig(RELEASE_USE_ITEM));
    use("shield", OFF_HAND);
    assertTrue(receive(attack()).isCancelled());
    assertImmediateRelease();
    assertEquals(1, reports);

    // An unrelated inactive-flag update before server confirmation must not exempt unconfirmed food use.
    use("golden_apple", MAIN_HAND);
    sendLivingFlags((byte) 0);
    assertTrue(receive(attack()).isCancelled());
    assertImmediateRelease();
    assertEquals(2, reports);
  }

  @Test
  void activeItemReplacementExemptsAttacksBeforeFeedbackOnlyWhenItemChanges() throws Exception {
    connect(777);
    use("shield", OFF_HAND);
    sendSlot(0, 45, null);
    assertTrue(user.meta().inventory().handActive());
    assertFalse(receive(attack()).isCancelled());
    assertFalse(receive(dig(START_DESTROY_BLOCK)).isCancelled());
    assertEquals(0, reports);

    // On 1.14+ replacing the active slot with the same item type does not end client item use.
    receive(dig(RELEASE_USE_ITEM));
    use("golden_apple", MAIN_HAND);
    sendSlot(0, 36, new ItemStack(MinecraftKey.withDefaultNamespace("golden_apple"), 1, 777));
    assertTrue(receive(attack()).isCancelled());
    assertImmediateRelease();
    assertEquals(1, reports);
  }

  private void sendLivingFlags(byte flags) {
    MutableEntityMetadataPacket metadata = WirePackets.createPlayPacket(ENTITY_METADATA, user.protocolVersion());
    metadata.setEntityId(user.entityId());
    metadata.setLivingFlags(flags);
    PacketEventBus.dispatch(new PacketSendEvent(user, metadata, false));
  }

  private void sendSlot(int windowId, int slot, ItemStack item) {
    int protocol = user.protocolVersion();
    Packet packet = roundTrip(CLIENTBOUND, SET_SLOT, protocol, out -> {
      VARINT.encode(out, windowId);
      VARINT.encode(out, 1);
      out.writeShort(slot);
      ItemStack.codecFor(protocol).encode(out, item);
    });
    PacketEventBus.dispatch(new PacketSendEvent(user, packet, false));
  }

  @Test
  void aUsePacketForAnItemWithoutAnActiveUseDoesNotBlockAttacks() throws Exception {
    connect(778);
    setHotbarItem(user, 0, "stone");
    MutableUseItemPacket use = WirePackets.createPlayPacket(USE_ITEM, 778);
    use.setHand(MAIN_HAND);
    assertFalse(receive(use).isCancelled());
    assertFalse(user.meta().inventory().handActive());
    assertFalse(receive(attack()).isCancelled());
    assertFalse(receive(dig(START_DESTROY_BLOCK)).isCancelled());
    assertEquals(0, reports);
  }

  @Test
  void bypassSpectatorAndDisabledInteractionDoNotCancelOrReport() throws Exception {
    connect(774);
    use("golden_apple", MAIN_HAND);
    trust = TrustFactor.BYPASS;
    assertFalse(receive(attack()).isCancelled());
    trust = TrustFactor.YELLOW;
    user.meta().abilities().setGameMode(GameMode.SPECTATOR);
    assertFalse(receive(attack()).isCancelled());
    user.meta().abilities().setGameMode(GameMode.SURVIVAL);
    field(Check.class, "enabled").set(interaction, false);
    assertFalse(receive(attack()).isCancelled());
    assertEquals(0, reports);
    assertTrue(user.meta().inventory().handActive());
    assertFalse(user.meta().inventory().releaseItemNextTick);
    assertEquals(0, user.meta().inventory().lastFoodConsumptionBlockRequest);
    assertNull(channel.readInbound());
  }

  private void connect(int protocol) throws ReflectiveOperationException {
    if (user != null) UserRepository.unregisterUser(user.player());
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "updateInventory" -> ++inventoryUpdates;
      default -> null;
    });
    user = UserFactory.createTestUserFor(player, (ignored, name) -> switch (name) {
      case "binding" -> binding;
      case "protocolVersion" -> protocol;
      case "trustFactor" -> trust;
      default -> null;
    });
    field(Binding.class, "user").set(binding, user);
    field(Binding.class, "protocolVersion").set(binding, protocol);
    UserRepository.manuallyRegisterUser(player, user);
  }

  private void use(String item, PlayerHand hand) {
    if (hand == MAIN_HAND) setHotbarItem(user, 0, item);
    else setOffhandItem(user, item);
    if (user.protocolVersion() < 107) {
      MutableUseItemOnPacket legacy = WirePackets.createPlayPacket(USE_ITEM_ON, user.protocolVersion());
      legacy.setBlockPosition(new BlockPosition(-1, -1, -1));
      legacy.clearDirection();
      assertFalse(receive(legacy).isCancelled());
    } else {
      MutableUseItemPacket use = WirePackets.createPlayPacket(USE_ITEM, user.protocolVersion());
      use.setHand(hand);
      assertFalse(receive(use).isCancelled());
    }
    assertTrue(user.meta().inventory().handActive());
    assertEquals(hand, user.meta().inventory().activeHand());
  }

  private Packet attack() {
    if (user.protocolVersion() >= 775) {
      MutableAttackEntityPacket attack = WirePackets.createPlayPacket(ATTACK_ENTITY, user.protocolVersion());
      attack.setEntityId(42);
      return attack;
    }
    MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, user.protocolVersion());
    attack.setAction(EntityUseAction.ATTACK);
    attack.setEntityId(42);
    return attack;
  }

  private MutableBlockDigPacket dig(PlayerDigAction action) {
    MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, user.protocolVersion());
    dig.setAction(action);
    return dig;
  }

  private PacketReceiveEvent receive(Packet packet) {
    var event = new PacketReceiveEvent(user, packet);
    PacketEventBus.dispatch(event);
    return event;
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    var field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}
