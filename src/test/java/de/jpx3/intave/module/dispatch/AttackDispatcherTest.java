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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.check.movement.update.Reduce;
import de.jpx3.intave.command.TypeTranslators;
import de.jpx3.intave.command.stages.BaseStage;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.debug.DebugBoxRenderer;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.AttributeTracker;
import de.jpx3.intave.module.tracker.player.EffectTracker;
import de.jpx3.intave.module.tracker.player.MetadataTracker;
import de.jpx3.intave.module.tracker.player.PlayerHandTracker;
import de.jpx3.intave.module.tracker.player.PlayerVitalsTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.EntityAttributesPacket;
import de.jpx3.intave.packet.contract.mutable.MutableArmAnimationPacket;
import de.jpx3.intave.packet.contract.mutable.MutableAttackEntityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityEffectPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityInteraction;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.chat.TitleWirePacket;
import de.jpx3.intave.packet.wire.item.HeldItemSlotWirePacket;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static de.jpx3.intave.check.movement.environment.MoveMetric.ATTACK_REDUCE;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.module.feedback.NativeFeedbackTestSupport.acknowledgement;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_EFFECT;
import static de.jpx3.intave.packet.contract.PacketType.Server.UPDATE_ATTRIBUTES;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static org.junit.jupiter.api.Assertions.*;

final class AttackDispatcherTest {
  @Test
  void cooldownDebugTogglesPreAttackAndStabReportsAndCoalescesPossibleResets() throws Exception {
    var wire = titleChannel();
    try (var runtime = new NativeFeedbackTestSupport(); var binding = Binding.bind(wire)) {
      setPlayProtocol(binding, 775);
      runtime.register(new DebugBoxRenderer());
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      User base = sprintingAttacker(775);
      var channels = EnumSet.noneOf(MessageChannel.class);
      List<String> messages = new ArrayList<>();
      List<BaseComponent> readings = new ArrayList<>();
      User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
        (proxy, method, args) -> {
          switch (method.getName()) {
            case "binding": return binding;
            case "receives": return channels.contains(args[0]);
            case "toggleReceive":
              var channel = (MessageChannel) args[0];
              if (!channels.remove(channel)) channels.add(channel);
              return null;
            case "sendTranslatedMessage", "translation", "language": return InvocationHandler.invokeDefault(proxy, method, args);
            case "sendMessage": messages.add((String) args[0]); return null;
            case "sendRichMessage": readings.add((BaseComponent) args[0]); return null;
            default: return method.invoke(base, args);
          }
        });
      MutableAttackEntityPacket attack = WirePackets.createPlayPacket(ATTACK_ENTITY, 775);
      attack.setEntityId(99);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
      assertTrue(messages.isEmpty());
      assertTrue(readings.isEmpty());
      assertNull(wire.readOutbound());

      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(user.player(), BaseStage.DebugType.class, "cooldown", "");
      BaseStage.singletonInstance().debug(user, type);
      assertTrue(user.receives(MessageChannel.DEBUG_COOLDOWN));
      assertTrue(messages.get(0).contains("§d| certain  §6| possible  §8| §7empty. Hover for details."));
      messages.clear();
      dispatch(user, ARM_ANIMATION); // Paired with the attack in the same tick.
      dispatch(user, LOOK);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 775), true));
      assertNull(wire.readOutbound());
      for (int tick = 0; tick < 5; tick++) {
        dispatch(user, CLIENT_TICK_END);
        if (tick == 0) assertSubtitleActivated(wire);
        assertSubtitle(wire, user.meta().attack().attackCooldown().debugSummary(4.0, true));
      }
      assertTrue(readings.isEmpty());
      dispatch(user, ARM_ANIMATION);
      dispatch(user, ARM_ANIMATION);
      assertEquals(1, readings.size());
      assertEquals("||||||||||  ⚔ Swing", readings.get(0).toPlainText());
      assertNull(wire.readOutbound());
      dispatch(user, CLIENT_TICK_END);
      assertSubtitle(wire, "§d|||§6|||||||");

      MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, 775);
      dig.setAction(PlayerDigAction.ABORT_DESTROY_BLOCK);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, dig));
      assertEquals("||||||||||  ⚔ Dig abort", readings.get(1).toPlainText());
      dig.setAction(PlayerDigAction.STAB);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, dig));
      assertEquals("||||||||||  ⚔ Stab", readings.get(2).toPlainText());
      String details = hoverText(readings.get(2));
      assertTrue(details.contains("Last confirmed reset  Attack"));
      assertTrue(details.contains("Elapsed client ticks  0–6"));
      assertTrue(details.contains("An air miss resets charge."));
      assertTrue(details.contains("Stopping a dig can reset charge."));
      for (int tick = 0; tick < 4; tick++) {
        dispatch(user, CLIENT_TICK_END);
        assertSubtitle(wire, user.meta().attack().attackCooldown().debugSummary(4.0, true));
      }
      PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
      assertEquals("||||||||||  ⚔ Attack", readings.get(3).toPlainText());
      assertTrue(hoverText(readings.get(3)).contains("Last confirmed reset  Stab"));

      for (int tick = 0; tick < 5; tick++) {
        dispatch(user, CLIENT_TICK_END);
        assertSubtitle(wire, user.meta().attack().attackCooldown().debugSummary(4.0, true));
      }
      for (int tick = 1; tick < 20; tick++) {
        dispatch(user, CLIENT_TICK_END);
        assertSubtitle(wire, "§d||||||||||");
      }
      dispatch(user, CLIENT_TICK_END);
      assertTitlePacket(wire, Server.CLEAR_TITLES, payload -> assertTrue(payload.readBoolean()));
      dispatch(user, CLIENT_TICK_END);
      assertNull(wire.readOutbound());
      dispatch(user, ARM_ANIMATION);
      dispatch(user, CLIENT_TICK_END);
      assertSubtitleActivated(wire);
      assertSubtitle(wire, "§d|||§6|||||||");

      BaseStage.singletonInstance().debug(user, type);
      messages.clear();
      readings.clear();
      PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
      dispatch(user, CLIENT_TICK_END);
      assertTitlePacket(wire, Server.CLEAR_TITLES, payload -> assertTrue(payload.readBoolean()));
      dispatch(user, CLIENT_TICK_END);
      assertNull(wire.readOutbound());
      assertTrue(messages.isEmpty());
      assertTrue(readings.isEmpty());
    } finally {
      wire.finishAndReleaseAll();
    }
  }

  @Test
  void cooldownDebugReportsExistingAndAcknowledgedGroupsInChat() throws Exception {
    var wire = titleChannel();
    try (var runtime = new NativeFeedbackTestSupport(); var binding = Binding.bind(wire)) {
      int protocol = 775;
      setPlayProtocol(binding, protocol);
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new PlayerHandTracker());
      User base = sprintingAttacker(protocol);
      AtomicBoolean enabled = new AtomicBoolean();
      List<String> messages = new ArrayList<>();
      User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "binding" -> binding;
          case "receives" -> enabled.get() && args[0] == MessageChannel.DEBUG_COOLDOWN;
          case "toggleReceive" -> { enabled.set(!enabled.get()); yield null; }
          case "sendTranslatedMessage", "translation", "language" -> InvocationHandler.invokeDefault(proxy, method, args);
          case "sendMessage" -> { messages.add((String) args[0]); yield null; }
          default -> method.invoke(base, args);
        });

      PacketEventBus.dispatch(acknowledgement(user, sendCooldown(user, "test:guard", 2).get(1)));
      assertTrue(messages.isEmpty());
      user.meta().inventory().tickComplete();
      BaseStage.singletonInstance().debug(user, BaseStage.DebugType.COOLDOWN);
      assertEquals("§7Cooldown group  §btest:guard  §f1t", messages.get(1));
      messages.clear();
      var sent = sendCooldown(user, "minecraft:shield", 100);
      assertTrue(messages.isEmpty());
      PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));
      assertEquals(List.of("§7Cooldown group  §bminecraft:shield  §f100t"), messages);
      dispatch(user, CLIENT_TICK_END);
      assertSubtitleActivated(wire);
      var attack = user.meta().attack().attackCooldown();
      assertSubtitle(wire, attack.debugSummary(4.0, true));

      user.meta().inventory().tickComplete();
      dispatch(user, CLIENT_TICK_END);
      assertSubtitle(wire, attack.debugSummary(4.0, true));
      PacketEventBus.dispatch(acknowledgement(user, sendCooldown(user, "minecraft:shield", 0).get(1)));
      assertEquals(List.of("§7Cooldown group  §bminecraft:shield  §f100t", "§7Cooldown group  §bminecraft:shield  §fcleared"), messages);
      user.meta().inventory().tickComplete();
      dispatch(user, CLIENT_TICK_END);
      assertSubtitle(wire, attack.debugSummary(4.0, true));
    } finally {
      wire.finishAndReleaseAll();
    }
  }

  private static List<Packet> sendCooldown(User user, String group, int ticks) {
    var packet = roundTrip(CLIENTBOUND, Server.SET_COOLDOWN, user.protocolVersion(), out -> {
      VARINT_STRING.encode(out, group);
      VARINT.encode(out, ticks);
    });
    return PacketEventBus.dispatch(new PacketSendEvent(user, packet));
  }

  @Test
  void olderClientsSeeThePossibleRangeOnMovementWhenItChanges() throws Exception {
    try (var runtime = new NativeFeedbackTestSupport()) {
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      for (int protocol : new int[]{47, 107, 315, 754, 755, 764, 765, 767}) {
        var wire = titleChannel();
        try (var binding = Binding.bind(wire)) {
          setPlayProtocol(binding, protocol);
          User base = sprintingAttacker(protocol);
          AtomicBoolean enabled = new AtomicBoolean(true);
          User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
            (proxy, method, args) -> switch (method.getName()) {
              case "binding" -> binding;
              case "receives" -> enabled.get() && args[0] == MessageChannel.DEBUG_COOLDOWN;
              default -> method.invoke(base, args);
            });
          dispatch(user, LOOK);
          if (protocol == 47) {
            assertNull(wire.readOutbound()); // This client has titles but no attack cooldown.
            continue;
          }
          assertSent(wire, protocol, TitleWirePacket.animation(protocol, 0, 20, 0));
          assertSent(wire, protocol, TitleWirePacket.title(protocol, ChatComponent.legacy("")));
          assertSent(wire, protocol, TitleWirePacket.subtitle(protocol, ChatComponent.legacy("§d|||§6|||||||")));
          for (int tick = 2; tick <= 5; tick++) {
            dispatch(user, LOOK);
            assertSent(wire, protocol, TitleWirePacket.title(protocol, ChatComponent.legacy("")));
            var range = user.meta().attack().attackCooldown().debugSummary(4.0, false);
            assertSent(wire, protocol, TitleWirePacket.subtitle(protocol, ChatComponent.legacy(range)));
          }
          dispatch(user, LOOK);
          assertNull(wire.readOutbound());
          enabled.set(false);
          dispatch(user, LOOK);
          assertSent(wire, protocol, TitleWirePacket.clear(protocol, true));
          assertNull(wire.readOutbound());
        } finally {
          wire.finishAndReleaseAll();
        }
      }
    }
  }

  private static EmbeddedChannel titleChannel() {
    var wire = new EmbeddedChannel();
    wire.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
    wire.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    return wire;
  }

  private static void setPlayProtocol(Binding binding, int version) throws ReflectiveOperationException {
    var state = Binding.class.getDeclaredField("connectionState");
    state.setAccessible(true);
    state.set(binding, PLAY);
    var protocol = Binding.class.getDeclaredField("protocolVersion");
    protocol.setAccessible(true);
    protocol.setInt(binding, version);
  }

  private static void assertSent(EmbeddedChannel wire, int protocol, Packet packet) {
    ByteBuf actual = wire.readOutbound();
    assertNotNull(actual, packet.type() + " on " + protocol);
    ByteBuf expected = Unpooled.buffer();
    try {
      WirePackets.encodePacket(PLAY, packet, protocol, expected);
      assertEquals(expected, actual);
    } finally {
      actual.release();
      expected.release();
    }
  }

  private static void assertSubtitleActivated(EmbeddedChannel wire) {
    assertTitlePacket(wire, Server.SET_TITLES_ANIMATION, payload -> {
      assertEquals(0, payload.readInt());
      assertTrue(payload.readInt() >= 20);
      assertEquals(0, payload.readInt());
    });
    assertTitlePacket(wire, Server.SET_TITLE_TEXT, payload -> assertEquals("\"\"", ChatComponent.NBT_CODEC.decode(payload).json()));
  }

  private static void assertSubtitle(EmbeddedChannel wire, String range) {
    assertTitlePacket(wire, Server.SET_SUBTITLE_TEXT, payload ->
      assertEquals(ChatComponent.legacy(range).json(), ChatComponent.NBT_CODEC.decode(payload).json()));
    assertNull(wire.readOutbound());
  }

  private static void assertTitlePacket(EmbeddedChannel wire, Server type, Consumer<ByteBuf> check) {
    ByteBuf payload = wire.readOutbound();
    assertNotNull(payload, type.name());
    try {
      assertEquals(PacketTypeRegistries.clientbound().idOf(PLAY, type, 775), VARINT.decode(payload));
      check.accept(payload);
      assertFalse(payload.isReadable());
    } finally {
      payload.release();
    }
  }

  private static String hoverText(BaseComponent reading) {
    var hover = reading.getHoverEvent();
    assertEquals(HoverEvent.Action.SHOW_TEXT, hover.getAction());
    Text text = (Text) hover.getContents().get(0);
    return BaseComponent.toPlainText((BaseComponent[]) text.getValue());
  }

  @Test
  void onlyTheNextMainHandSwingCanPairWithADigStartOrStop() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      for (int protocol : new int[]{107, 775, 777}) {
        var wire = titleChannel();
        User user = sprintingAttacker(protocol);
        try (Binding binding = Binding.bind(wire)) {
          setPlayProtocol(binding, protocol);
          var boundUser = Binding.class.getDeclaredField("user");
          boundUser.setAccessible(true);
          boundUser.set(binding, user);
          assertDigSwingPairing(user, new IncomingPackets(wire, protocol));
        } finally {
          wire.finishAndReleaseAll();
        }
      }
    }
  }

  private static void assertDigSwingPairing(User user, IncomingPackets packets) {
    int protocol = user.protocolVersion();
    var cooldown = user.meta().attack().attackCooldown();
    Client tick = protocol >= 768 ? CLIENT_TICK_END : LOOK;
    Client swing = protocol >= 777 ? PUNCH : ARM_ANIMATION;
    for (int i = 0; i < 5; i++) packets.send(tick);

    for (var action : List.of(PlayerDigAction.START_DESTROY_BLOCK, PlayerDigAction.STOP_DESTROY_BLOCK)) {
      int beforeDig = cooldown.minimumTicksSinceLastAttack();
      packets.dig(action);
      packets.send(swing);
      assertEquals(beforeDig, cooldown.minimumTicksSinceLastAttack());

      packets.send(swing);
      assertEquals(0, cooldown.minimumTicksSinceLastAttack());
      assertTrue(cooldown.possiblyCharged(4.0));
      packets.send(tick);
    }

    packets.dig(PlayerDigAction.START_DESTROY_BLOCK);
    packets.send(tick);
    packets.send(swing);
    assertEquals(0, cooldown.minimumTicksSinceLastAttack());

    packets.send(tick);
    packets.dig(PlayerDigAction.STOP_DESTROY_BLOCK);
    packets.send(HELD_ITEM_SLOT_IN);
    packets.send(swing);
    assertEquals(0, cooldown.minimumTicksSinceLastAttack());

    packets.send(tick);
    packets.dig(PlayerDigAction.START_DESTROY_BLOCK);
    // Even a packet without a wire decoder must break the dig/swing pair.
    int boatMoveId = PacketTypeRegistries.serverbound().idOf(PLAY, BOAT_MOVE, protocol);
    assertTrue(boatMoveId >= 0);
    assertFalse(WirePackets.packetIdKnown(SERVERBOUND, PLAY, boatMoveId, protocol));
    ByteBuf boatMove = Unpooled.buffer();
    VARINT.encode(boatMove, boatMoveId);
    packets.send(boatMove.writeBoolean(false).writeBoolean(true));
    packets.send(swing);
    assertEquals(0, cooldown.minimumTicksSinceLastAttack());
    assertTrue(cooldown.possiblyCharged(4.0));

    if (swing == ARM_ANIMATION) {
      packets.send(tick);
      packets.dig(PlayerDigAction.START_DESTROY_BLOCK);
      MutableArmAnimationPacket offHand = WirePackets.createPlayPacket(swing, protocol);
      offHand.setHand(PlayerHand.OFF_HAND);
      packets.send(swing, offHand);
      assertEquals(1, cooldown.minimumTicksSinceLastAttack());
      packets.send(swing);
      assertEquals(0, cooldown.minimumTicksSinceLastAttack());
    }
  }

  private record IncomingPackets(EmbeddedChannel wire, int protocol) {
    void dig(PlayerDigAction action) {
      MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, protocol);
      dig.setAction(action);
      send(BLOCK_DIG, dig);
    }

    void send(Client type) {
      send(type, WirePackets.createPlayPacket(type, protocol));
    }

    void send(Client type, Packet packet) {
      assertSame(type, packet.type());
      ByteBuf frame = wire.alloc().buffer();
      WirePackets.encodePacket(PLAY, packet, protocol, frame);
      send(frame);
    }

    void send(ByteBuf frame) {
      assertTrue(wire.writeInbound(frame));
      wire.<ByteBuf>readInbound().release();
    }
  }

  @Test
  void sprintHitsRespectPossibleMissesAndConfirmedCooldownResets() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      MinecraftVersion.setCurrent(new MinecraftVersion("26.1.2"));
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      User user = sprintingAttacker(775);
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        var movement = user.meta().movement();
        MutableAttackEntityPacket attack = WirePackets.createPlayPacket(ATTACK_ENTITY, 775);
        attack.setEntityId(42);
        for (int tick = 0; tick < 5; tick++) dispatch(user, CLIENT_TICK_END);
        dispatch(user, ARM_ANIMATION);
        for (int tick = 0; tick < 4; tick++) dispatch(user, CLIENT_TICK_END);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
        assertEquals(1, movement.allTickAmbiguousUpdates().size());
        assertFalse(((Reduce) movement.allTickAmbiguousUpdates().get(0)).mandatory());
        movement.recordTickMovement(false, true);
        assertEquals(1, movement.allTickAmbiguousUpdates().size());
        movement.recordTickMovement(true, false);
        assertTrue(movement.allTickAmbiguousUpdates().isEmpty());

        dispatch(user, ARM_ANIMATION); // The swing paired with the hit.
        for (int tick = 0; tick < 4; tick++) dispatch(user, CLIENT_TICK_END);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
        assertTrue(movement.allTickAmbiguousUpdates().isEmpty());

        for (int tick = 0; tick < 5; tick++) dispatch(user, CLIENT_TICK_END);
        MutableArmAnimationPacket swing = WirePackets.createPlayPacket(ARM_ANIMATION, 775);
        swing.setHand(PlayerHand.OFF_HAND);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, swing));
        PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
        assertTrue(((Reduce) movement.allTickAmbiguousUpdates().get(0)).mandatory());

        for (int tick = 0; tick < 5; tick++) dispatch(user, CLIENT_TICK_END);
        MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, 775);
        dig.setAction(PlayerDigAction.ABORT_DESTROY_BLOCK);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, dig));
        var cooldown = user.meta().attack().attackCooldown();
        assertFalse(cooldown.definitelyCharged(4.0));
        assertTrue(cooldown.possiblyCharged(4.0));
        dig.setAction(PlayerDigAction.STAB);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, dig));
        assertFalse(cooldown.possiblyCharged(4.0));
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void stabChargeStaysUnknownUntilAttackSpeedIsAcknowledged() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new AttributeTracker());
      User user = sprintingAttacker(775);
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        var cooldown = user.meta().attack().attackCooldown();
        MutableBlockDigPacket stab = WirePackets.createPlayPacket(BLOCK_DIG, 775);
        stab.setAction(PlayerDigAction.STAB);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, stab));
        EntityAttributesPacket speed = roundTrip(CLIENTBOUND, UPDATE_ATTRIBUTES, 775, out -> {
          VARINT.encode(out, user.entityId());
          VARINT.encode(out, 1);
          VARINT.encode(out, 4); // minecraft:attack_speed
          out.writeDouble(20.0).writeByte(0);
        });
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, speed));
        dispatch(user, CLIENT_TICK_END);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, stab));
        assertTrue(Float.isNaN(cooldown.lastStabCharge()));
        PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));
        dispatch(user, CLIENT_TICK_END);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, stab));
        assertEquals(1.0F, cooldown.lastStabCharge());
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void modernClientOn18ServerUsesAttackSpeedAfterAcknowledgement() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new AttributeTracker());
      User user = sprintingAttacker(775);
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        EntityAttributesPacket attributes = roundTrip(CLIENTBOUND, UPDATE_ATTRIBUTES, 775, out -> {
          VARINT.encode(out, user.entityId());
          VARINT.encode(out, 1);
          VARINT.encode(out, 4); // minecraft:attack_speed
          out.writeDouble(4.0);
          VARINT.encode(out, 1);
          VARINT_STRING.encode(out, "plugin:attack_speed_bonus");
          out.writeDouble(11.9).writeByte(0);
        });
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, attributes));
        MutableAttackEntityPacket attack = WirePackets.createPlayPacket(ATTACK_ENTITY, 775);
        attack.setEntityId(42);
        assertEquals(4.0, user.meta().abilities().attackSpeed());
        dispatch(user, CLIENT_TICK_END);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
        assertTrue(user.meta().movement().allTickAmbiguousUpdates().isEmpty());

        PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));
        assertEquals(15.9, user.meta().abilities().attackSpeed());
        dispatch(user, CLIENT_TICK_END);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
        assertTrue(((Reduce) user.meta().movement().allTickAmbiguousUpdates().get(0)).mandatory());
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void hasteIn263ChangesSprintHitChargeThroughTheAttackSpeedSnapshot() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new AttributeTracker());
      runtime.linker.linkSubscriptionsIn(new EffectTracker());
      User user = sprintingAttacker(777);
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        MutableEntityEffectPacket haste = WirePackets.createPlayPacket(ENTITY_EFFECT, 777);
        haste.setEntityId(user.entityId());
        haste.setEffectType(MinecraftKey.withDefaultNamespace("haste"));
        haste.setEffectAmplifier(0);
        haste.setEffectDuration(200);
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, haste));
        PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));
        assertEquals(4.0, user.meta().abilities().attackSpeed());

        var movement = user.meta().movement();
        MutableAttackEntityPacket attack = WirePackets.createPlayPacket(ATTACK_ENTITY, 777);
        attack.setEntityId(42);
        attackAfterFourTicks(user, attack);
        assertTrue(movement.allTickAmbiguousUpdates().isEmpty());

        acknowledgeHasteAttribute(user, true);
        assertEquals(4.0 * (1.0 + 0.1F), user.meta().abilities().attackSpeed());
        attackAfterFourTicks(user, attack);
        assertEquals(1, movement.allTickAmbiguousUpdates().size());
        assertTrue(((Reduce) movement.allTickAmbiguousUpdates().get(0)).mandatory());

        acknowledgeHasteAttribute(user, false);
        assertEquals(4.0, user.meta().abilities().attackSpeed());
        attackAfterFourTicks(user, attack);
        assertEquals(1, movement.allTickAmbiguousUpdates().size());
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  private static void acknowledgeHasteAttribute(User user, boolean hasHaste) {
    EntityAttributesPacket attributes = roundTrip(CLIENTBOUND, UPDATE_ATTRIBUTES, 777, out -> {
      VARINT.encode(out, user.entityId());
      VARINT.encode(out, 1);
      VARINT.encode(out, 5); // minecraft:attack_speed in protocol 777
      out.writeDouble(4.0);
      VARINT.encode(out, hasHaste ? 1 : 0);
      if (hasHaste) {
        VARINT_STRING.encode(out, "minecraft:effect.haste");
        out.writeDouble(0.1F).writeByte(2); // ADD_MULTIPLIED_TOTAL
      }
    });
    var sent = PacketEventBus.dispatch(new PacketSendEvent(user, attributes));
    PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));
  }

  private static void attackAfterFourTicks(User user, Packet attack) {
    for (int tick = 0; tick < 4; tick++) dispatch(user, CLIENT_TICK_END);
    PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
  }

  @Test
  void legacyClientOnModernServerCanSprintHitImmediately() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      User user = sprintingAttacker(47);
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, 47);
        attack.setAction(EntityUseAction.ATTACK);
        attack.setEntityId(42);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
        assertTrue(((Reduce) user.meta().movement().allTickAmbiguousUpdates().get(0)).mandatory());
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void acknowledgedLegacySprintClearAffectsOnlyTheCurrentAttackTick() throws Exception {
    try (var runtime = new NativeFeedbackTestSupport()) {
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new MetadataTracker());
      User user = sprintingAttacker(47);
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        var movement = user.meta().movement();
        MutableEntityMetadataPacket metadata = WirePackets.createPlayPacket(Server.ENTITY_METADATA, 47);
        metadata.setEntityId(user.entityId());
        metadata.setEntityFlags((byte) 0);
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, metadata));
        PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));
        assertTrue(movement.isSprinting());
        MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, 47);
        attack.setAction(EntityUseAction.ATTACK);
        attack.setEntityId(42);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
        assertTrue(movement.allTickAmbiguousUpdates().stream().noneMatch(Reduce.class::isInstance));
        movement.tickComplete(false, true, true);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
        assertTrue(movement.allTickAmbiguousUpdates().stream()
          .anyMatch(update -> update instanceof Reduce reduce && reduce.mandatory()));
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void legacySprintClearIsSupersededByNewSprintState() throws Exception {
    try (var runtime = new NativeFeedbackTestSupport()) {
      var movement = sprintingAttacker(47).meta().movement();
      movement.observeSelfSprintFlag(false);
      assertFalse(movement.sprintingAtAttack());
      movement.setSprinting(true);
      assertTrue(movement.sprintingAtAttack());
      movement.observeSelfSprintFlag(false);
      movement.observeSelfSprintFlag(true);
      assertTrue(movement.sprintingAtAttack());
      movement.setSprinting(false);
      movement.observeSelfSprintFlag(true);
      assertTrue(movement.sprintingAtAttack());
      assertFalse(movement.isSprinting());
      movement.tickComplete(true, true, true);
      assertFalse(movement.sprintingAtAttack());
    }
  }

  @Test
  void acknowledgedSprintMetadataControlsTheNextChargedHit() throws Exception {
    try (var runtime = new NativeFeedbackTestSupport()) {
      MinecraftVersion.setCurrent(new MinecraftVersion("1.8.8"));
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new MetadataTracker());
      for (int protocol : new int[]{107, 763, 767, 774, 775, 777, 779}) {
        for (boolean serverSprint : new boolean[]{false, true}) {
          User user = sprintingAttacker(protocol);
          UserRepository.manuallyRegisterUser(user.player(), user);
          try {
            var movement = user.meta().movement();
            movement.setSprinting(!serverSprint);
            for (int tick = 0; tick < 6; tick++) {
              dispatch(user, user.meta().protocol().sendsClientTickEnd() ? CLIENT_TICK_END : POSITION);
            }
            assertTrue(user.meta().attack().attackCooldown().definitelyCharged(user.meta().abilities().attackSpeed()));
            MutableEntityMetadataPacket metadata = WirePackets.createPlayPacket(Server.ENTITY_METADATA, protocol);
            metadata.setEntityId(user.entityId());
            metadata.setEntityFlags((byte) (serverSprint ? 8 : 0));
            var sent = PacketEventBus.dispatch(new PacketSendEvent(user, metadata));
            assertEquals(!serverSprint, movement.sprintingAtAttack());
            PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));

            // Player.attack runs before LocalPlayer.aiStep can reapply the held sprint key.
            assertEquals(serverSprint ? Slowdown.MANDATORY : Slowdown.NONE, attackPlayer(user), "protocol " + protocol);
            assertEquals(!serverSprint, movement.isSprinting());
            movement.setSprinting(!serverSprint);
            assertEquals(!serverSprint, movement.sprintingAtAttack());
          } finally {
            UserRepository.unregisterUser(user.player());
          }
        }
      }
    }
  }

  @Test
  void unrelatedMetadataKeepsSprintReductionMandatory() throws Exception {
    try (var runtime = new NativeFeedbackTestSupport()) {
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new MetadataTracker());
      for (int scenario = 0; scenario < 4; scenario++) {
        User user = sprintingAttacker(47);
        UserRepository.manuallyRegisterUser(user.player(), user);
        try {
          MutableEntityMetadataPacket metadata = WirePackets.createPlayPacket(Server.ENTITY_METADATA, 47);
          metadata.setEntityId(user.entityId() + (scenario == 0 ? 1 : 0));
          if (scenario == 1) {
            metadata.setHealth(19);
          } else {
            metadata.setEntityFlags((byte) (scenario == 2 ? 8 : 0));
          }
          var sent = PacketEventBus.dispatch(new PacketSendEvent(user, metadata));
          if (scenario != 0 && scenario != 3) {
            PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));
          }
          assertTrue(user.meta().movement().sprintingAtAttack(), "scenario " + scenario);
          assertEquals(Slowdown.MANDATORY, attackPlayer(user));
        } finally {
          UserRepository.unregisterUser(user.player());
        }
      }
    }
  }

  @Test
  void acknowledgedLegacySprintStartRequiresAttackSlowdownBeforeLocalStart() throws Exception {
    try (var runtime = new NativeFeedbackTestSupport()) {
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new MetadataTracker());
      User user = sprintingAttacker(47);
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        var movement = user.meta().movement();
        movement.setSprinting(false);
        MutableEntityMetadataPacket metadata = WirePackets.createPlayPacket(Server.ENTITY_METADATA, 47);
        metadata.setEntityId(user.entityId());
        metadata.setEntityFlags((byte) 8);
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, metadata));
        PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));
        assertFalse(movement.isSprinting());
        MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, 47);
        attack.setEntityId(42);
        attack.setAction(EntityUseAction.ATTACK);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
        assertTrue(movement.allTickAmbiguousUpdates().stream()
          .anyMatch(update -> update instanceof Reduce reduce && reduce.mandatory()));
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void legacyKnockbackFollowsTheSelectedPacketSlot() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new PlayerHandTracker());
      // Numeric NBT, named NBT, components, then the 1.21 client boundary.
      for (int protocol : new int[]{47, 765, 766, 767}) {
        User user = sprintingAttacker(protocol);
        user.meta().movement().setSprinting(false);
        setHotbarItem(user, 1, "diamond_sword", "knockback");
        UserRepository.manuallyRegisterUser(user.player(), user);
        try {
          assertEquals(Slowdown.NONE, attackPlayer(user));
          PacketEventBus.dispatch(new PacketReceiveEvent(user, new HeldItemSlotWirePacket(1)));
          assertEquals(protocol == 767 ? Slowdown.NONE : Slowdown.MANDATORY, attackPlayer(user), "protocol " + protocol);
          PacketEventBus.dispatch(new PacketReceiveEvent(user, new HeldItemSlotWirePacket(0)));
          assertEquals(Slowdown.NONE, attackPlayer(user));
        } finally {
          UserRepository.unregisterUser(user.player());
        }
      }
    }
  }

  @Test
  void legacyKnockbackIsOptionalUntilTheHandIsCertain() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      User user = sprintingAttacker(47);
      user.meta().movement().setSprinting(false);
      var inventory = user.meta().inventory().playerInventory();
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        inventory.selectHotbarSlot(1);
        assertEquals(Slowdown.OPTIONAL, attackPlayer(user));
        setHotbarItem(user, 1, "diamond_sword", "knockback");
        assertEquals(Slowdown.MANDATORY, attackPlayer(user));
        var clearHand = inventory.updateHandEquipment(PlayerHand.MAIN_HAND, null);
        assertEquals(Slowdown.OPTIONAL, attackPlayer(user));
        clearHand.getAsBoolean();
        assertEquals(Slowdown.NONE, attackPlayer(user));
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void pendingHandUpdateDoesNotRemoveAKnownSprintSlowdown() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      User user = sprintingAttacker(47);
      setHotbarItem(user, 0, "diamond_sword", "knockback");
      var inventory = user.meta().inventory().playerInventory();
      var clearSlot = inventory.update(47, 0, false, Collections.singletonMap(36, null), false, null);
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        assertEquals(Slowdown.MANDATORY, attackPlayer(user));
        // A second hit in this tick could only slow the player through Knockback.
        assertEquals(Slowdown.OPTIONAL, attackPlayer(user));
        clearSlot.run();
        assertEquals(Slowdown.NONE, attackPlayer(user));
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void legacySprintHitWithZeroAttackDamageNeedsSharpnessAgainstPlayers() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      User user = sprintingAttacker(47);
      user.meta().abilities().modifyBaseValue(AttributeType.ATTACK_DAMAGE, 0);
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        for (String enchantment : new String[]{"smite", "bane_of_arthropods", "knockback"}) {
          setHotbarItem(user, 0, "diamond_sword", enchantment);
          assertEquals(Slowdown.NONE, attackPlayer(user), enchantment);
        }
        setHotbarItem(user, 0, "enchanted_book", "sharpness");
        assertEquals(Slowdown.NONE, attackPlayer(user));
        setHotbarItem(user, 0, "diamond_sword", "sharpness");
        assertEquals(Slowdown.MANDATORY, attackPlayer(user));
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  private enum Slowdown { NONE, OPTIONAL, MANDATORY }

  private static Slowdown attackPlayer(User user) {
    var updates = user.meta().movement().allTickAmbiguousUpdates();
    int before = updates.size();
    if (user.protocolVersion() >= 775) {
      MutableAttackEntityPacket attack = WirePackets.createPlayPacket(ATTACK_ENTITY, user.protocolVersion());
      attack.setEntityId(42);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
    } else {
      MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, user.protocolVersion());
      attack.setEntityId(42);
      attack.setAction(EntityUseAction.ATTACK);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
    }
    if (updates.size() == before) {
      return Slowdown.NONE;
    }
    assertEquals(before + 1, updates.size());
    Reduce reduce = assertInstanceOf(Reduce.class, updates.get(before));
    return reduce.mandatory() ? Slowdown.MANDATORY : Slowdown.OPTIONAL;
  }

  @Test
  void switchingToAKnockbackSwordBoundsTheSprintHitChargeToOneTick() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      MinecraftVersion.setCurrent(new MinecraftVersion("1.21.10"));
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new PlayerHandTracker());
      User user = sprintingAttacker(773);
      setHotbarItem(user, 1, "netherite_sword", "knockback");
      setHotbarItem(user, 2, "netherite_sword");
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        for (int tick = 0; tick < 5; tick++) {
          dispatch(user, CLIENT_TICK_END);
        }
        PacketEventBus.dispatch(new PacketReceiveEvent(user, new HeldItemSlotWirePacket(1)));
        assertEquals(Slowdown.OPTIONAL, attackPlayer(user));
        user.meta().abilities().modifyBaseValue(AttributeType.ATTACK_SPEED, 1.6);
        var cooldown = user.meta().attack().attackCooldown();
        for (int tick = 1; tick <= 12; tick++) {
          dispatch(user, CLIENT_TICK_END);
          assertEquals(tick - 1, cooldown.minimumTicksSinceLastAttack());
          assertEquals(tick, cooldown.sample(1.6, true).maxTicks());
          assertEquals(tick >= 11, cooldown.possiblyCharged(1.6));
          assertEquals(tick >= 12, cooldown.definitelyCharged(1.6));
        }
        // A different enchantment on the same item type keeps the charge.
        PacketEventBus.dispatch(new PacketReceiveEvent(user, new HeldItemSlotWirePacket(2)));
        assertEquals(Slowdown.MANDATORY, attackPlayer(user));
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void onlyTheFirstHotbarSelectionCanHaveResetChargeLastTick() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      MinecraftVersion.setCurrent(new MinecraftVersion("26.3"));
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new PlayerHandTracker());
      User user = sprintingAttacker(777);
      setHotbarItem(user, 1, null);
      setHotbarItem(user, 2, "netherite_sword", "knockback");
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        var cooldown = user.meta().attack().attackCooldown();
        for (int tick = 0; tick < 5; tick++) {
          dispatch(user, CLIENT_TICK_END);
        }
        // The carried slot sync still shows an empty hand. The sword is selected later in this tick.
        PacketEventBus.dispatch(new PacketReceiveEvent(user, new HeldItemSlotWirePacket(1)));
        PacketEventBus.dispatch(new PacketReceiveEvent(user, new HeldItemSlotWirePacket(2)));
        assertTrue(cooldown.definitelyCharged(4.0));
        dispatch(user, CLIENT_TICK_END);
        assertEquals(0, cooldown.sample(4.0, true).maxTicks());

        // A switch away and back can span two player ticks or fall entirely between them.
        for (int tick = 0; tick < 11; tick++) {
          dispatch(user, CLIENT_TICK_END);
        }
        PacketEventBus.dispatch(new PacketReceiveEvent(user, new HeldItemSlotWirePacket(1)));
        PacketEventBus.dispatch(new PacketReceiveEvent(user, new HeldItemSlotWirePacket(2)));
        dispatch(user, CLIENT_TICK_END);
        assertEquals(0, cooldown.minimumTicksSinceLastAttack());
        assertEquals(12, cooldown.sample(1.6, true).maxTicks());
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void knockbackSwordStillRequiresAChargedSprintHitOnModernClients() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      MinecraftVersion.setCurrent(new MinecraftVersion("26.4"));
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      User user = sprintingAttacker(773);
      setHotbarItem(user, 0, "netherite_sword", "knockback");
      user.meta().abilities().modifyBaseValue(AttributeType.ATTACK_SPEED, 1.6);
      UserRepository.manuallyRegisterUser(user.player(), user);
      try {
        dispatch(user, CLIENT_TICK_END); // Equip the sword.
        // At 1.6 attack speed the charge first exceeds 0.9 on tick 11.
        for (int tick = 0; tick < 10; tick++) dispatch(user, CLIENT_TICK_END);
        assertEquals(Slowdown.NONE, attackPlayer(user));

        for (int tick = 0; tick < 11; tick++) dispatch(user, CLIENT_TICK_END);
        assertEquals(Slowdown.MANDATORY, attackPlayer(user));
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void attackKnockbackAttributeReducesWalkingMotionAfterAcknowledgement() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      MinecraftVersion.setCurrent(new MinecraftVersion("26.4"));
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new AttributeTracker());
      // Check both the 1.21 generic.attack_knockback key and the later unprefixed key.
      for (int protocol : new int[]{767, 773}) {
        User user = sprintingAttacker(protocol);
        user.meta().movement().setSprinting(false);
        UserRepository.manuallyRegisterUser(user.player(), user);
        try {
          EntityAttributesPacket attributes = roundTrip(CLIENTBOUND, UPDATE_ATTRIBUTES, protocol, out -> {
            VARINT.encode(out, user.entityId());
            VARINT.encode(out, 1);
            VARINT.encode(out, 3); // attack_knockback
            out.writeDouble(1.0);
            VARINT.encode(out, 0);
          });
          var sent = PacketEventBus.dispatch(new PacketSendEvent(user, attributes));
          assertEquals(0.0, user.meta().abilities().attackKnockback());
          assertEquals(Slowdown.NONE, attackPlayer(user));

          PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));
          assertEquals(1.0, user.meta().abilities().attackKnockback());
          assertEquals(Slowdown.MANDATORY, attackPlayer(user));
        } finally {
          UserRepository.unregisterUser(user.player());
        }
      }
    }
  }

  private static User sprintingAttacker(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    User user = UserFactory.createTestUserFor(player, protocol);
    setHotbarItem(user, 0, null);
    user.meta().movement().setSprinting(true);
    user.meta().connection().enterEntity(new Entity(42,
      new EntityTypeData("Player", HitboxSize.playerDefault(), 0, true, 11), true));
    return user;
  }

  @Test
  void usesTheClientsTickBoundaryAndCancelsEntityUseFromDeadPlayers() throws ReflectiveOperationException {
    try (var runtime = new NativeFeedbackTestSupport()) {
      MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
      runtime.linker.linkSubscriptionsIn(new AttackDispatcher());
      runtime.linker.linkSubscriptionsIn(new MetadataTracker());
      runtime.linker.linkSubscriptionsIn(new PlayerVitalsTracker());
      for (int protocol : new int[]{47, 767, 768, 776, 777}) {
        var world = FakeWorldFactory.createWorld((name, args) -> null);
        var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
          case "getWorld" -> world;
          case "getLocation" -> new Location(world, 0, 64, 0);
          default -> null;
        });
        User user = UserFactory.createTestUserFor(player, protocol);
        setHotbarItem(user, 0, null);
        var cooldown = user.meta().attack().attackCooldown();
        user.meta().movement().activeTick(ATTACK_REDUCE);
        dispatch(user, LOOK);
        if (protocol >= 768) {
          assertEquals(0, cooldown.minimumTicksSinceLastAttack());
          assertEquals(0, user.meta().movement().ticksPast(ATTACK_REDUCE));
          dispatch(user, CLIENT_TICK_END);
          assertEquals(1, user.meta().movement().ticksPast(ATTACK_REDUCE));
        } else if (protocol >= 107) {
          dispatch(user, VEHICLE_MOVE);
        }
        assertEquals(1, cooldown.minimumTicksSinceLastAttack());
        MutableEntityUsePacket interact = WirePackets.createPlayPacket(USE_ENTITY, protocol);
        interact.setAction(protocol >= 775 ? EntityUseAction.INTERACT_AT : EntityUseAction.INTERACT);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, interact));
        assertEquals(1, cooldown.minimumTicksSinceLastAttack());

        Client type = protocol >= 775 ? ATTACK_ENTITY : USE_ENTITY;
        var attack = (Packet & MutableEntityInteraction) WirePackets.createPlayPacket(type, protocol);
        attack.setAction(EntityUseAction.ATTACK);
        MutableEntityMetadataPacket metadata = WirePackets.createPlayPacket(Server.ENTITY_METADATA, protocol);
        metadata.setEntityId(player.getEntityId());
        metadata.setHealth(0);
        var death = PacketEventBus.dispatch(new PacketSendEvent(user, metadata));
        assertTrue(user.isDeadOnServer());
        assertFalse(user.isDead());
        var cancelled = new PacketReceiveEvent(user, attack);
        PacketEventBus.dispatch(cancelled);
        assertTrue(cancelled.isCancelled());
        assertEquals(1, cooldown.minimumTicksSinceLastAttack());
        PacketEventBus.dispatch(acknowledgement(user, death.get(1)));
        PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(Server.RESPAWN, protocol)));
        assertTrue(user.isDead());
        assertFalse(user.isDeadOnServer());
        var allowed = new PacketReceiveEvent(user, attack);
        PacketEventBus.dispatch(allowed);
        assertFalse(allowed.isCancelled());
        assertEquals(0, cooldown.minimumTicksSinceLastAttack());
        dispatch(user, protocol >= 768 ? CLIENT_TICK_END : LOOK);
        dispatch(user, protocol >= 777 ? PUNCH : ARM_ANIMATION);
        assertEquals(protocol == 47 ? 1 : 0, cooldown.minimumTicksSinceLastAttack());
      }
    }
  }

  private static void dispatch(User user, Client type) {
    PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(type, user.protocolVersion())));
  }
}
