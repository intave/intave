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

package de.jpx3.intave.check.combat;

import ac.intave.samples.event.AttackEvent;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.check.interaction.interaction.BlockInteraction;
import de.jpx3.intave.check.interaction.interaction.InteractionType;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.environment.PostTickSimulation;
import de.jpx3.intave.check.movement.update.SetOrAddMotion;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.nayoro.PacketEventDispatch;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.module.tracker.player.PlayerHandTracker;
import de.jpx3.intave.module.trustfactor.TrustFactorTestSupport;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemOnPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.event.PacketSubscription;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.item.HeldItemSlotWirePacket;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.raytrace.Raytrace;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.check.combat.HitboxTestSupport.equip;
import static de.jpx3.intave.check.combat.HitboxTestSupport.range;
import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.REL_ENTITY_MOVE;
import static de.jpx3.intave.packet.contract.PacketType.Server.SPAWN_ENTITY;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static org.junit.jupiter.api.Assertions.*;

final class AttackRaytracePacketTest {
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private final EmbeddedChannel channel = new EmbeddedChannel();
  private MinecraftVersion previousVersion;
  private Binding binding;

  @BeforeEach
  void setUp() throws ReflectiveOperationException {
    Field version = field(MinecraftVersion.class, "currentVersion");
    previousVersion = (MinecraftVersion) version.get(null);
    version.set(null, MinecraftVersions.VER1_21_4);
    channel.pipeline().addLast("via-decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    binding = Binding.bind(channel);
    field(Binding.class, "connectionState").set(binding, PLAY);

    linker.linkSubscriptionsIn(HitboxTestSupport.create());
  }

  @AfterEach
  void tearDown() throws ReflectiveOperationException {
    linker.disable();
    binding.close();
    channel.finishAndReleaseAll();
    field(MinecraftVersion.class, "currentVersion").set(null, previousVersion);
  }

  @Test
  void attackBeforeSpawnFeedbackIsCancelledOnceAndNeverReplayed() throws ReflectiveOperationException {
    User user = user(777);
    user.meta().movement().setPast(TELEPORT, 5);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.register(TrustFactorTestSupport.withSettings((key, trust) -> 10));
      feedback.linker.linkSubscriptionsIn(new EntityTracker());
      var reports = feedback.captureReports();
      var reply = NativeFeedbackTestSupport.queueAcknowledgement(user, () -> {});
      var spawn = roundTrip(CLIENTBOUND, SPAWN_ENTITY, 777, out -> {
        VARINT.encode(out, 43);
        out.writeZero(16);
        VARINT.encode(out, 159); // Player
        out.writeDouble(0).writeDouble(64).writeDouble(2.5).writeZero(5);
      });
      PacketEventBus.dispatch(new PacketSendEvent(user, spawn));
      var connection = user.meta().connection();
      Entity target = connection.serverEntityById(43);
      assertNotNull(target);
      assertNull(connection.clientEntityById(43));
      target.health = 20;
      var actions = ((Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class)).queuedActions;

      assertFalse(channel.writeInbound(packet(ATTACK_ENTITY).writeByte(43)));
      assertEquals(List.of(user.id()), reports);
      assertTrue(actions.isEmpty());

      PacketEventBus.dispatch(reply);
      assertSame(target, connection.clientEntityById(43));
      ByteBuf tick = packet(CLIENT_TICK_END);
      byte[] expected = ByteBufUtil.getBytes(tick);
      assertTrue(channel.writeInbound(tick));
      assertNextPacket(expected);
      assertNull(channel.readInbound());

      ByteBuf attack = packet(ATTACK_ENTITY).writeByte(43);
      expected = ByteBufUtil.getBytes(attack);
      assertTrue(channel.writeInbound(attack));
      assertNextPacket(expected);
      assertEquals(1, actions.size());
      assertEquals(List.of(user.id()), reports);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void reusedIdStillTracesTheEntityVisibleToTheClient() throws ReflectiveOperationException {
    User user = user(777);
    try (var feedback = new NativeFeedbackTestSupport()) {
      var reports = feedback.captureReports();
      var connection = user.meta().connection();
      Entity visible = connection.clientEntityById(42);
      visible.setPositionAndRotationSpawnMob(0, 64, 3.25, 64);
      Entity replacement = new Entity(42, visible.typeData(), false);
      replacement.health = 20;
      replacement.setPositionAndRotationSpawnMob(0, 64, 6, 64);
      connection.enterServerEntity(replacement);

      // The fixture holds visible attacks for reach validation during a teleport.
      assertFalse(channel.writeInbound(packet(ATTACK_ENTITY).writeByte(42)));
      var meta = (Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class);
      assertEquals(1, meta.queuedActions.size());
      var attack = assertInstanceOf(Hitbox.Attack.class, meta.queuedActions.get(0));
      assertEquals(2.95, attack.raytrace(user, 0).reach(), 1e-6);
      assertTrue(reports.isEmpty());
    }
  }

  @Test
  void legacyUseEntityOnlyRejectsAttacksOnUnconfirmedTargets() throws ReflectiveOperationException {
    User user = user(47);
    try (var feedback = new NativeFeedbackTestSupport()) {
      var reports = feedback.captureReports();
      var connection = user.meta().connection();
      var target = connection.clientEntityById(42);
      connection.removeClientEntity(target);

      ByteBuf interact = packet(USE_ENTITY).writeByte(42).writeByte(0);
      byte[] expected = ByteBufUtil.getBytes(interact);
      assertTrue(channel.writeInbound(interact));
      assertNextPacket(expected);
      ByteBuf unknown = packet(USE_ENTITY).writeByte(43).writeByte(1);
      expected = ByteBufUtil.getBytes(unknown);
      assertTrue(channel.writeInbound(unknown));
      assertNextPacket(expected);
      assertTrue(reports.isEmpty());

      assertFalse(channel.writeInbound(packet(USE_ENTITY).writeByte(42).writeByte(1)));
      assertEquals(List.of(user.id()), reports);
      assertTrue(((Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class)).queuedActions.isEmpty());
    }
  }

  @Test
  void unknownHandSkipsItemReachUntilTheSlotIsConfirmed() throws ReflectiveOperationException {
    User user = user(777);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      user.meta().inventory().playerInventory().selectHotbarSlot(1);
      ByteBuf packet = packet(ATTACK_ENTITY).writeByte(42);
      byte[] expected = ByteBufUtil.getBytes(packet);
      assertTrue(channel.writeInbound(packet));
      assertNextPacket(expected);
      var actions = ((Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class)).queuedActions;
      assertTrue(actions.isEmpty());

      setHotbarItem(user, 1, "iron_spear");
      assertFalse(channel.writeInbound(packet(ATTACK_ENTITY).writeByte(42)));
      var attack = (Hitbox.Attack) actions.get(0);
      setHotbarItem(user, 1, null);
      assertEquals(4.625, attack.maximumReach());
      assertEquals(0.125, attack.hitboxMargin());
      assertEquals(3.0, new Hitbox.Attack(42, 0, user.meta().movement().pose(), user).maximumReach());
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void aJabDoesNotQueueAClientSelectedTarget() throws ReflectiveOperationException {
    User user = user(779);
    setHotbarItem(user, 0, "netherite_spear");
    MutableBlockDigPacket jab = WirePackets.createPlayPacket(BLOCK_DIG, 779);
    jab.setAction(PlayerDigAction.STAB);
    var event = new PacketReceiveEvent(user, jab);
    PacketEventBus.dispatch(event);
    assertFalse(event.isCancelled());
    assertTrue(((Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class)).queuedActions.isEmpty());
  }

  @Test
  void aSpearMarginHitIsMeasuredOnTheTargetSurfaceOnlyOnce() throws ReflectiveOperationException {
    User user = user(779);
    setHotbarItem(user, 0, "iron_spear");
    for (GameMode mode : new GameMode[]{GameMode.SURVIVAL, GameMode.CREATIVE}) {
      user.meta().abilities().setGameMode(mode);
      double maximum = mode == GameMode.CREATIVE ? 6.625 : 4.625;
      assertEquals(Hitbox.RaytraceResult.VALID, trace(user, 0, maximum - 0.01));
      assertNotEquals(Hitbox.RaytraceResult.VALID, trace(user, 0, maximum + 0.01));
      assertEquals(Hitbox.RaytraceResult.VALID, trace(user, 0.41, 4));
      assertEquals(Hitbox.RaytraceResult.MISS, trace(user, 0.44, 4));
      assertEquals(Hitbox.RaytraceResult.VALID, trace(user, 0, 1.8));
      assertNotEquals(Hitbox.RaytraceResult.VALID, trace(user, 0, 1.2));
    }
  }

  @Test
  void aMarginOnlyPickIsProjectedBeforeTheHeldItemChecksDistance() throws ReflectiveOperationException {
    User user = user(774);
    setHotbarItem(user, 0, "iron_spear");
    setHotbarItem(user, 1, "diamond_sword");
    // The projected point is lower than the eye and just outside the held spear's distance limit.
    assertNotEquals(Hitbox.RaytraceResult.VALID, trace(user, 0, 4.623));
    new PlayerHandTracker().receiveSlotSwitch(user, new HeldItemSlotWirePacket(1));
    assertEquals(Hitbox.RaytraceResult.VALID, trace(user, 0, 4.623));
    assertNotEquals(Hitbox.RaytraceResult.VALID, trace(user, 0, 4.626));
  }

  @Test
  void onlyMotionAlongThePickExtendsTheRayAndBlocksBeforeItsStartOccludeIt() throws ReflectiveOperationException {
    User user = user(779);
    setHotbarItem(user, 0, "iron_spear");
    setHotbarItem(user, 1, null);
    new PlayerHandTracker().receiveSlotSwitch(user, new HeldItemSlotWirePacket(1));
    var movement = user.meta().movement();
    movement.setBaseMotion(0.5, 0.4, -0.5);
    assertNotEquals(Hitbox.RaytraceResult.VALID, trace(user, 0, 4.85));
    assertEquals(Hitbox.RaytraceResult.VALID, trace(user, 0, 4.4));
    Entity target = user.meta().connection().clientEntityById(42);
    target.setPosition(0, 70.47, 0);
    var attack = new Hitbox.Attack(42, 0, movement.pose(), user);
    movement.setRotation(0, -90);
    assertEquals(Hitbox.RaytraceResult.VALID, Hitbox.RaytraceResult.of(attack.raytrace(user, 0.04f), attack.maximumReach()));
    ((MockFullBlockStaticPlane) user.blockCache()).horizontalFill(67);
    assertTrue(attack.raytrace(user, 0.04f).missed());
  }

  @Test
  void aMovingPickCanOutlastTheSpearButCannotExtendAHeldItemsLimit() throws ReflectiveOperationException {
    User user = user(777);
    setHotbarItem(user, 0, "iron_spear");
    setHotbarItem(user, 1, "diamond_sword");
    var movement = user.meta().movement();
    movement.setBaseMotion(0, 0, 0.4);
    assertNotEquals(Hitbox.RaytraceResult.VALID, trace(user, 0, 4.85));
    new PlayerHandTracker().receiveSlotSwitch(user, new HeldItemSlotWirePacket(1));
    Entity target = user.meta().connection().clientEntityById(42);
    target.setPosition(0, 64, 5.15);
    assertFalse(channel.writeInbound(packet(ATTACK_ENTITY).writeByte(42)));
    var actions = ((Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class)).queuedActions;
    var held = (Hitbox.Attack) actions.get(0);
    movement.setBaseMotion(0, 0, -0.4);
    movement.setRotation(90, 0);
    user.meta().inventory().clearPreviousSpearThisTick();
    assertEquals(Hitbox.RaytraceResult.VALID, Hitbox.RaytraceResult.of(held.raytrace(user, 0.04f), held.maximumReach()));
    assertEquals(4.85, held.raytrace(user, 0.04f).reach(), 1e-6);
  }

  @Test
  void historyUsesTheClicksPossibleMotionWithoutConsumingPendingVelocity() throws ReflectiveOperationException {
    User user = user(779);
    setHotbarItem(user, 0, "iron_spear");
    setHotbarItem(user, 1, "diamond_sword");
    new PlayerHandTracker().receiveSlotSwitch(user, new HeldItemSlotWirePacket(1));
    var movement = user.meta().movement();
    movement.setPostTickMotionCandidates(List.of(new PostTickSimulation(new Motion(0, 0, 0.3), true)));
    var impulse = SetOrAddMotion.pendingAddition(new Motion(0, 0, 0.3));
    impulse.activate(movement);
    Entity target = user.meta().connection().clientEntityById(42);
    target.setPosition(0, 64, 5.35);
    target.setPosition(5, 64, 5.35);
    var attack = new Hitbox.Attack(42, 0, movement.pose(), user);
    assertEquals(0, movement.baseMotionZ());
    assertTrue(impulse.possible(movement));
    impulse.corrected();
    movement.clearPostTickMotionCandidates();
    user.meta().inventory().clearPreviousSpearThisTick();
    Raytrace miss = attack.raytrace(user, 0.25f);
    assertTrue(miss.missed());
    Raytrace retried = attack.traceHistory(user, movement.position(), 0, miss);
    assertEquals(Hitbox.RaytraceResult.VALID, Hitbox.RaytraceResult.of(retried, attack.maximumReach()));
    assertEquals(5.045, retried.reach(), 1e-6);
  }

  @Test
  void thePreviousSpearAndTheCurrentHandKeepSeparatePickGeometry() throws ReflectiveOperationException {
    User user = user(779);
    setHotbarItem(user, 0, "iron_spear");
    equip(user, 1, "stick", range(7, 7, 0));
    new PlayerHandTracker().receiveSlotSwitch(user, new HeldItemSlotWirePacket(1));
    assertEquals(Hitbox.RaytraceResult.VALID, trace(user, 0.41, 4));
    assertEquals(Hitbox.RaytraceResult.MISS, trace(user, 0.41, 6));
    assertEquals(Hitbox.RaytraceResult.VALID, trace(user, 0, 6));
  }

  private Hitbox.RaytraceResult trace(User user, double centerX, double frontZ) {
    Entity target = user.meta().connection().clientEntityById(42);
    target.setPosition(centerX, 64, frontZ + 0.3);
    var attack = new Hitbox.Attack(42, 0, user.meta().movement().pose(), user);
    return Hitbox.RaytraceResult.of(attack.raytrace(user, 0.04f), attack.maximumReach());
  }

  @Test
  void heldAttackKeepsTheEyeHeightAtTheClick() throws ReflectiveOperationException {
    User user = user(777);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      Entity target = user.meta().connection().clientEntityById(42);
      target.setPosition(0, 65.4, 3);
      assertFalse(channel.writeInbound(packet(ATTACK_ENTITY).writeByte(42)));
      var actions = ((Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class)).queuedActions;
      var attack = (Hitbox.Attack) actions.get(0);
      Raytrace original = attack.raytrace(user, 0);
      assertFalse(original.missed());
      user.meta().movement().setPose(Pose.SWIMMING);
      assertEquals(original.reach(), attack.raytrace(user, 0).reach());
      assertTrue(new Hitbox.Attack(42, 0, user.meta().movement().pose(), user).raytrace(user, 0).missed());
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void heldAttackRetriesOnlyTheHitboxesFromItsOwnHistory() throws ReflectiveOperationException {
    User user = user(777);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      Entity target = user.meta().connection().clientEntityById(42);
      target.setPosition(0, 64, 3);
      target.setPosition(5, 64, 3);
      assertFalse(channel.writeInbound(packet(ATTACK_ENTITY).writeByte(42)));
      var actions = ((Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class)).queuedActions;
      var attack = (Hitbox.Attack) actions.get(0);
      Position from = user.meta().movement().position();
      Raytrace miss = attack.raytrace(user, 0);
      assertTrue(miss.missed());
      double reach = attack.traceHistory(user, from, 0, miss).reach();
      assertTrue(reach < 3);
      target.setTypeData(target.typeData().withSize(HitboxSize.of(0.3F, 0.9F)));
      assertEquals(reach, attack.traceHistory(user, from, 0, miss).reach());
      for (int i = 0; i < 26; i++) target.setPosition(5, 64, 3 + i);
      assertEquals(reach, attack.traceHistory(user, from, 0, miss).reach());
      var laterAttack = new Hitbox.Attack(42, 0, user.meta().movement().pose(), user);
      target.setTypeData(target.typeData().withSize(HitboxSize.playerDefault()));
      target.setPosition(0, 64, 3);
      target.setPosition(5, 64, 3);
      assertTrue(laterAttack.traceHistory(user, from, 24, miss).missed());
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void attackOnTheCornerOfASteppedPathKeepsThatTicksReach() throws ReflectiveOperationException {
    linker.linkSubscriptionsIn(new EntityTracker());
    User user = user(777);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      var spawn = roundTrip(CLIENTBOUND, SPAWN_ENTITY, 777, out -> {
        VARINT.encode(out, 42);
        out.writeZero(16);
        VARINT.encode(out, 159); // Player
        out.writeDouble(-1).writeDouble(64).writeDouble(3.25).writeZero(5);
      });
      PacketEventBus.dispatch(new PacketSendEvent(user, spawn));
      Entity target = user.meta().connection().clientEntityById(42);
      target.health = 20;
      var move = roundTrip(CLIENTBOUND, REL_ENTITY_MOVE, 777, out -> {
        VARINT.encode(out, 42);
        out.writeByte(4);
        out.writeByte(1).writeShort(4096).writeZero(4);
        out.writeByte(1).writeZero(4).writeShort(8192);
      });
      PacketEventBus.dispatch(new PacketSendEvent(user, move));
      user.meta().movement().setPast(TELEPORT, 5);
      assertTrue(channel.writeInbound(packet(CLIENT_TICK_END)));
      ((ByteBuf) channel.readInbound()).release();
      assertEquals(new Position(0, 64, 3.25), target.position.toPosition());

      user.meta().movement().activeTick(TELEPORT); // Force the held-attack path.
      assertFalse(channel.writeInbound(packet(ATTACK_ENTITY).writeByte(42)));
      var meta = (Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class);
      var attack = (Hitbox.Attack) meta.queuedActions.remove(0);
      assertTrue(channel.writeInbound(packet(CLIENT_TICK_END)));
      ((ByteBuf) channel.readInbound()).release();
      assertEquals(new Position(0, 64, 5.25), target.position.toPosition());
      assertEquals(2.95, attack.raytrace(user, 0).reach(), 1e-6);
      assertEquals(4.95, target.reachHitbox(false).minZ, 1e-6);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void queuedAttacksSeeTheHitboxBeforeTheClientTicksTheTarget() throws ReflectiveOperationException {
    linker.linkSubscriptionsIn(new EntityTracker());
    for (int protocol : new int[]{47, 775}) {
      User user = user(protocol);
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        Entity target = user.meta().connection().clientEntityById(42);
        target.setPositionAndRotationSpawnMob(0, 64, 3.25, 64);
        target.setPositionAndRotationEntityLiving(0, 64, 4, 3);
        if (protocol == 47) assertFalse(channel.writeInbound(packet(USE_ENTITY).writeByte(42).writeByte(1)));
        else assertFalse(channel.writeInbound(packet(ATTACK_ENTITY).writeByte(42)));
        var meta = (Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class);
        var attack = (Hitbox.Attack) meta.queuedActions.remove(0);
        user.meta().movement().setPast(TELEPORT, 5);
        ByteBuf tick = protocol >= 768 ? packet(CLIENT_TICK_END) : packet(FLYING).writeByte(1);
        assertTrue(channel.writeInbound(tick));
        ((ByteBuf) channel.readInbound()).release();
        assertEquals(3.20, target.boundingBox().minZ, 1e-6);
        user.meta().movement().positionZ = -1;
        assertEquals(2.95, attack.raytrace(user, 0).reach(), 1e-6);
        var liveBox = target.boundingBox();
        Position from = user.meta().movement().position();
        Raytrace history = attack.traceHistory(user, from, 0, new Raytrace(from, null, Raytrace.MISS_DISTANCE));
        assertEquals(3.82, history.reach(), 1e-6);
        assertSame(liveBox, target.boundingBox());
        assertEquals(3.5, target.position.posZ);
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void replaysTheHeldWirePacketsOnceInOrderBeforeTheClientTick() throws ReflectiveOperationException {
    for (int protocol : new int[]{47, 107, 769, 775, 777}) {
      User user = user(protocol);
      Client type = protocol >= 775 ? ATTACK_ENTITY : USE_ENTITY;
      ByteBuf attack = packet(type).writeByte(42);
      if (type == USE_ENTITY) attack.writeByte(1);
      if (protocol >= 735 && type == USE_ENTITY) attack.writeBoolean(true);
      byte[] expectedAttack = ByteBufUtil.getBytes(attack);
      assertFalse(channel.writeInbound(attack));
      ByteBuf swing = packet(protocol >= 777 ? PUNCH : ARM_ANIMATION);
      if (protocol >= 107 && protocol < 777) swing.writeByte(1); // off hand
      byte[] expectedSwing = ByteBufUtil.getBytes(swing);
      assertFalse(channel.writeInbound(swing));

      // The target disappears before validation. Only held actions should be forwarded.
      user.meta().connection().removeClientEntity(user.meta().connection().clientEntityById(42));
      user.meta().movement().inactiveTick(TELEPORT);
      user.meta().movement().inactiveTick(TELEPORT);
      // A hit that already passed the preliminary trace stays queued for validation only.
      var meta = (Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class);
      meta.queuedActions.add(new Hitbox.Attack(42, 0, user.meta().movement().pose(), user));
      if (protocol >= 768) {
        ByteBuf move = packet(FLYING).writeByte(1);
        byte[] expectedMove = ByteBufUtil.getBytes(move);
        assertTrue(channel.writeInbound(move));
        assertNextPacket(expectedMove);
        assertNull(channel.readInbound());
      }
      ByteBuf tick = protocol >= 768 ? packet(CLIENT_TICK_END) : packet(FLYING).writeByte(1);
      byte[] expectedTick = ByteBufUtil.getBytes(tick);
      assertTrue(channel.writeInbound(tick));
      assertNextPacket(expectedAttack);
      assertNextPacket(expectedSwing);
      assertNextPacket(expectedTick);
      assertTrue(channel.writeInbound(Unpooled.wrappedBuffer(expectedTick)));
      assertNextPacket(expectedTick);
      assertNull(channel.readInbound());
    }
  }

  @Test
  void notifiesPlacementPredictionAndTheAttackRecorderBeforeHoldingPackets() throws ReflectiveOperationException {
    User user = user(769);
    linker.linkSubscriptionsIn(new InteractionTestSupport().interaction);
    var attacks = new ArrayList<AttackEvent>();
    linker.linkSubscriptionsIn(new PacketEventDispatch((ignored, event) -> {
      if (event instanceof AttackEvent attack) attacks.add(attack);
    }));
    var meta = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
    var placement = new BlockInteraction(1, null, null, user.player(), null, 0, InteractionType.PLACE,
      null, null, null, null, 0, 0, 0, 0);
    meta.speculativeInteraction = placement;
    assertFalse(channel.writeInbound(packet(USE_ENTITY).writeByte(42).writeByte(1).writeBoolean(false)));
    assertEquals(1, attacks.size());
    assertNull(meta.speculativeInteraction);
    assertEquals(InteractionType.INTERACT, placement.type());

    placement.overrideType(InteractionType.PLACE);
    meta.speculativeInteraction = placement;
    assertFalse(channel.writeInbound(packet(ARM_ANIMATION).writeByte(1)));
    assertNull(meta.speculativeInteraction);
    assertEquals(InteractionType.PLACE, placement.type());
  }

  @Test
  void placementBookkeepingUsesTheClientSequenceEvenWithoutABlockTarget() throws ReflectiveOperationException {
    linker.linkSubscriptionsIn(new InteractionTestSupport().interaction);
    for (int protocol : new int[]{107, 759, 769}) {
      User user = user(protocol);
      var inventory = user.meta().inventory();
      var connection = user.meta().connection();
      connection.simulatedBlockAckNum = 14;
      MutableUseItemPacket use = WirePackets.createPlayPacket(USE_ITEM, protocol);
      if (protocol >= 759) use.setSequenceNumber(83);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, use));
      assertEquals(protocol >= 759 ? 83 : 14, inventory.lastBlockSequenceNumber);
      assertEquals(protocol >= 759 ? 14 : 15, connection.simulatedBlockAckNum);

      inventory.lastBlockSequenceNumber = -1;
      PacketEventBus.dispatch(new PacketReceiveEvent(user, use, true));
      assertEquals(-1, inventory.lastBlockSequenceNumber);
    }

    User legacy = user(315);
    legacy.meta().protocol().setProtocolVersion(315);
    MutableUseItemOnPacket place = WirePackets.createPlayPacket(USE_ITEM_ON, 315);
    place.setHitPosition(new RawVector3d(0.5, Float.NaN, 0));
    var invalid = new PacketReceiveEvent(legacy, place);
    PacketEventBus.dispatch(invalid);
    assertTrue(invalid.isCancelled());
    assertNull(channel.readOutbound());
  }

  @Test
  void replaysTheCapturedPlacementOnceWithOnlyTheRequestedTargetChanges() throws ReflectiveOperationException {
    linker.linkSubscriptionsIn(new InteractionTestSupport().interaction);
    BlockPosition original = new BlockPosition(-3, 64, 5);
    BlockPosition corrected = new BlockPosition(-4, 65, 6);
    for (int protocol : new int[]{47, 769}) {
      User user = user(protocol);
      for (boolean retarget : new boolean[]{false, true}) {
        var interaction = new BlockInteraction(1, null, null, user.player(), original, 1, InteractionType.PLACE,
          null, null, null, null, 0, 0, 0, 0);
        ByteBuf input = placementBytes(protocol, original, Direction.UP);
        ByteBuf expected = placementBytes(protocol, retarget ? corrected : original, retarget ? Direction.WEST : Direction.UP);
        try {
          MutableUseItemOnPacket place = WirePackets.decodeServerboundPacket(PLAY, protocol, input);
          interaction.holdPlacement(binding, place);
          place.setHitPosition(RawVector3d.ZERO);
          if (retarget) interaction.replay(corrected, Direction.WEST);
          else interaction.replay();
          interaction.replay();
          assertNextPacket(ByteBufUtil.getBytes(expected));
          assertNull(channel.readInbound());
        } finally {
          input.release();
          expected.release();
        }
      }
    }
  }

  private ByteBuf placementBytes(int protocol, BlockPosition position, Direction face) {
    ByteBuf out = packet(USE_ITEM_ON);
    if (protocol == 47) {
      BlockPosition.LEGACY_STREAM_CODEC.encode(out, position);
      out.writeByte(face.getIndex()).writeShort(276).writeByte(1).writeShort(7).writeByte(0);
      return out.writeByte(8).writeByte(4).writeByte(12);
    }
    out.writeByte(1); // offhand
    BlockPosition.WIRE_STREAM_CODEC.encode(out, position);
    return out.writeByte(face.getIndex()).writeFloat(0.5f).writeFloat(0.25f).writeFloat(0.75f)
      .writeBoolean(true).writeBoolean(true).writeByte(83);
  }

  @Test
  @SuppressWarnings("unchecked")
  void discardsHeldPlacementsWhenTheClientLeavesPlay() throws ReflectiveOperationException {
    User user = user(769);
    linker.linkSubscriptionsIn(new InteractionTestSupport().interaction);
    var meta = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
    var held = new BlockInteraction(1, (position, direction) -> fail("Replayed a placement from the previous session"),
      null, user.player(), null, 0, InteractionType.PLACE, null, null, null, null, 0, 0, 0, 0);
    var pending = (List<BlockInteraction>) field(meta.getClass(), "interactionList").get(meta);
    pending.add(held);
    meta.speculativeInteraction = held;
    meta.remainingBlockStart = 1;
    meta.isBreakingBlock = user.meta().attack().inBreakProcess = true;
    ByteBuf startConfig = channel.alloc().buffer();
    ByteBufStreamCodecs.VARINT.encode(startConfig, PacketTypeRegistries.clientbound().idOf(PLAY, PacketType.Server.START_CONFIGURATION, 769));
    assertTrue(channel.writeOutbound(startConfig));
    ((ByteBuf) channel.readOutbound()).release();
    assertTrue(channel.writeInbound(packet(CONFIGURATION_ACK)));
    ((ByteBuf) channel.readInbound()).release();
    assertTrue(pending.isEmpty());
    assertNull(meta.speculativeInteraction);
    assertEquals(0, meta.remainingBlockStart);
    assertFalse(meta.isBreakingBlock);
    assertFalse(user.meta().attack().inBreakProcess);
  }

  @Test
  void passesInteractionsAndDropsHeldAttacksDuringTeleport() throws ReflectiveOperationException {
    User user = user(769);
    ByteBuf interact = packet(USE_ENTITY).writeByte(42).writeByte(0).writeByte(1).writeBoolean(false);
    byte[] expected = ByteBufUtil.getBytes(interact);
    assertTrue(channel.writeInbound(interact));
    assertNextPacket(expected);
    ByteBuf attack = packet(USE_ENTITY).writeByte(42).writeByte(1).writeBoolean(true);
    expected = ByteBufUtil.getBytes(attack);
    var cancel = PacketSubscription.mutable((event, cancellation) -> cancellation.setCancelled(true));
    PacketEventBus.addListener(cancel, USE_ENTITY);
    try {
      assertFalse(channel.writeInbound(attack));
    } finally {
      PacketEventBus.removeListener(cancel);
    }
    var meta = (Hitbox.HitboxMeta) user.checkMetadata(Hitbox.HitboxMeta.class);
    assertTrue(meta.queuedActions.isEmpty());
    assertFalse(channel.writeInbound(Unpooled.wrappedBuffer(expected)));
    assertFalse(channel.writeInbound(packet(ARM_ANIMATION).writeByte(0)));
    assertEquals(2, meta.queuedActions.size());
    ByteBuf tick = packet(CLIENT_TICK_END);
    byte[] expectedTick = ByteBufUtil.getBytes(tick);
    assertTrue(channel.writeInbound(tick));
    assertNextPacket(expectedTick);
    assertNull(channel.readInbound());
    assertTrue(meta.queuedActions.isEmpty());
  }

  private User user(int protocol) throws ReflectiveOperationException {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    var blocks = new MockFullBlockStaticPlane();
    User user = UserFactory.createTestUserFor(FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    }), (ignored, method) -> switch (method) {
      case "binding" -> binding;
      case "blockCache" -> blocks;
      case "protocolVersion" -> protocol;
      default -> null;
    });
    field(Binding.class, "user").set(binding, user);
    field(Binding.class, "protocolVersion").setInt(binding, protocol);
    setHotbarItem(user, 0, null);
    user.meta().movement().activeTick(TELEPORT);
    user.meta().abilities().unsynchronizedHealth = 20;
    var entity = new Entity(42, new EntityTypeData("Zombie", HitboxSize.playerDefault(), 1, true, 0), false);
    entity.health = 20;
    user.meta().connection().enterEntity(entity);
    return user;
  }

  private ByteBuf packet(Client type) {
    ByteBuf bytes = Unpooled.buffer();
    VARINT.encode(bytes, PacketTypeRegistries.serverbound().idOf(PLAY, type, binding.protocolVersion()));
    return bytes;
  }

  private void assertNextPacket(byte[] expected) {
    ByteBuf next = channel.readInbound();
    assertNotNull(next);
    try {
      assertArrayEquals(expected, ByteBufUtil.getBytes(next));
    } finally {
      next.release();
    }
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}
