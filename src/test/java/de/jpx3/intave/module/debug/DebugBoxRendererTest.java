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

package de.jpx3.intave.module.debug;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.block.view.MockFullBlockStaticPlane;
import de.jpx3.intave.block.view.PacketBlockView;
import de.jpx3.intave.check.movement.environment.MoveMetric;
import de.jpx3.intave.command.TypeTranslators;
import de.jpx3.intave.command.stages.BaseStage;
import de.jpx3.intave.command.stages.InternalsStage;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.item.ItemComponentPatch;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.module.tracker.entity.HitboxChangeCause;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.CameraPacket;
import de.jpx3.intave.packet.contract.immutable.EntityAnimationPacket;
import de.jpx3.intave.packet.contract.immutable.EntityDestroyPacket;
import de.jpx3.intave.packet.contract.immutable.EntityEquipmentPacket;
import de.jpx3.intave.packet.contract.immutable.EntityMetadataPacket;
import de.jpx3.intave.packet.contract.immutable.EntityPositionUpdate;
import de.jpx3.intave.packet.contract.immutable.EntitySpawnData;
import de.jpx3.intave.packet.contract.immutable.EntityStatusPacket;
import de.jpx3.intave.packet.contract.immutable.EntityVelocityPacket;
import de.jpx3.intave.packet.contract.immutable.HurtAnimationPacket;
import de.jpx3.intave.packet.contract.immutable.MountEntityPacket;
import de.jpx3.intave.packet.contract.immutable.NamedEntitySpawnPacket;
import de.jpx3.intave.packet.contract.immutable.OutboundChat;
import de.jpx3.intave.packet.contract.immutable.PingPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerInfoPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerInfoRemovePacket;
import de.jpx3.intave.packet.contract.immutable.Rotated;
import de.jpx3.intave.packet.contract.immutable.SetActionBarTextPacket;
import de.jpx3.intave.packet.contract.immutable.SingleBlockChangePacket;
import de.jpx3.intave.packet.contract.immutable.SwingAnimationPacket;
import de.jpx3.intave.packet.contract.immutable.UpdateHealthPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityPositionUpdate;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerActionPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInputPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.HandshakeWirePacket;
import de.jpx3.intave.packet.wire.entity.AttackEntityWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityMetadataEntries;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.world.DimensionTypes;
import de.jpx3.intave.world.PacketTerrain;
import de.jpx3.intave.world.raytrace.Raytracing;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.chat.ComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.ConnectionState.HANDSHAKING;
import static de.jpx3.intave.packet.ConnectionState.LOGIN;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_METADATA;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_TELEPORT;
import static de.jpx3.intave.packet.contract.PacketType.Server.REL_ENTITY_MOVE;
import static de.jpx3.intave.packet.contract.PacketType.Server.RESPAWN;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.user.MessageChannel.DEBUG_HITBOXES;
import static de.jpx3.intave.user.MessageChannel.DEBUG_HITBOX_CHANGES;
import static de.jpx3.intave.user.MessageChannel.DEBUG_WATER;
import static org.junit.jupiter.api.Assertions.*;

class DebugBoxRendererTest {
  @Test
  void replayTargetsOnlyTheNamedPlayerAndRestoresTheCameraIfTheKickIsCancelled() throws Exception {
    var server = Bukkit.class.getDeclaredField("server");
    server.setAccessible(true);
    var previousServer = Bukkit.getServer();
    var executor = Synchronizer.class.getDeclaredField("synchronizationExecutor");
    executor.setAccessible(true);
    var previous = executor.get(null);
    executor.set(null, (Executor) Runnable::run);
    var normalSounds = new ArrayList<Packet>();
    var listener = PacketEventBus.addListener(event -> normalSounds.add(event.packet()), Server.NAMED_SOUND_EFFECT);
    try (var modules = new NativeFeedbackTestSupport(); var other = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var world = FakeWorldFactory.createWorld((method, args) -> switch (method) {
        case "getMinHeight" -> -64;
        case "getMaxHeight" -> 320;
        case "isChunkLoaded" -> true;
        default -> null;
      });
      var events = new ArrayList<String>();
      var profile = Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{org.bukkit.profile.PlayerProfile.class},
        (proxy, method, args) -> Map.of("properties", List.of(Map.of("name", "textures", "value", "skin", "signature", "signed"))));
      var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
        case "getWorld" -> world;
        case "getPlayerProfile" -> profile;
        case "isOnline", "hasPermission" -> true;
        case "stopAllSounds", "kickPlayer" -> events.add(method);
        case "playSound" -> throw new AssertionError("Bukkit sounds can be buffered while the camera is detached");
        default -> null;
      });
      var copy = ReplayAnimation.copyProfile(player);
      assertNotEquals(player.getUniqueId(), copy.id());
      assertEquals(player.getUniqueId().hashCode(), copy.id().hashCode());
      assertEquals(List.of(new PlayerProfile.Property("textures", "skin", "signed")), copy.properties());
      var messages = new ArrayList<String>();
      var console = (ConsoleCommandSender) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{ConsoleCommandSender.class},
        (proxy, method, args) -> {
          assertEquals("sendMessage", method.getName());
          return messages.add((String) args[0]);
        });
      server.set(null, Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{org.bukkit.Server.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "getPlayerExact" -> player.getName().equals(args[0]) ? player : null;
          case "getWorlds" -> List.of(world);
          default -> null;
        }));
      InternalsStage.singletonInstance();
      var root = BaseStage.singletonInstance();
      String command = "internals animation 1 " + player.getName();
      var boundUser = Binding.class.getDeclaredField("user");
      boundUser.setAccessible(true);
      for (int protocol : new int[]{761, 762, 764, 768, 773, 777, 778}) {
        try (var viewer = new Viewer(protocol)) {
          events.clear();
          normalSounds.clear();
          messages.clear();
          var chat = new ArrayList<String>();
          boolean lowCeiling = protocol == 778;
          var blocks = lowCeiling ? MockFullBlockStaticPlane.createWithHorizontalPlaneAt(66) : new MockFullBlockStaticPlane();
          var user = debugUser(viewer.user, player, blocks, chat::add);
          boundUser.set(viewer.binding, user);
          UserRepository.manuallyRegisterUser(player, user);
          var wire = viewer.wire;
          wire.freezeTime();
          viewer.meta.movement().setPosition(0, 64, 0);
          root.execute(player, command);
          assertTrue(chat.remove(0).contains("do not have permission"));
          root.execute(console, "internals animation 1 TEST");
          assertTrue(messages.remove(0).contains("Unable to locate player"));
          assertNull(wire.readOutbound());
          root.execute(console, command);
          assertTrue(chat.isEmpty());
          if (protocol < 762) {
            assertTrue(messages.remove(0).contains("1.19.4"));
            assertNull(wire.readOutbound());
            assertTrue(events.isEmpty());
            continue;
          }
          root.execute(console, command);
          var packets = new ArrayList<Packet>();
          var sounds = new ArrayList<ReplaySound>();
          int soundId = PacketTypeRegistries.clientbound().idOf(PLAY, Server.NAMED_SOUND_EFFECT, protocol);
          for (int tick = 1; tick <= 208; tick++) {
            viewer.meta.movement().setPosition(0, 64, tick / 10.0);
            wire.advanceTimeBy(50, TimeUnit.MILLISECONDS);
            wire.runScheduledPendingTasks();
            if (tick < 192) assertFalse(events.contains("kickPlayer"));
            while (!wire.outboundMessages().isEmpty()) {
              ByteBuf frame = ((ByteBuf) wire.outboundMessages().element()).duplicate();
              if (VARINT.decode(frame) == soundId) {
                var sound = ReplaySound.read(frame);
                sounds.add(sound);
                events.add(sound.name());
              }
              packets.add((Packet) read(wire, protocol));
            }
            if (tick == 49) {
              // Twenty-four ticks into half-speed playback, only twelve recorded frames have advanced.
              int actorId = packets.stream().filter(EntitySpawnData.class::isInstance).map(EntitySpawnData.class::cast)
                .filter(s -> s.entityType().path().equals("player")).findFirst().orElseThrow().entityId();
              assertEquals(12, packets.stream().filter(p -> p instanceof EntityPositionUpdate move && move.entityId() == actorId).count());
            }
            if (tick == 95) assertTrue(packets.stream().noneMatch(p -> p.type() == Server.ENTITY_LOOK));
          }

          var spawns = packets.stream().filter(EntitySpawnData.class::isInstance).map(EntitySpawnData.class::cast).toList();
          var actor = spawns.stream().filter(s -> s.entityType().path().equals("player")).findFirst().orElseThrow();
          assertEquals(new Position(0, 64, 0), actor.position());
          var cameras = packets.stream().filter(CameraPacket.class::isInstance).map(CameraPacket.class::cast).toList();
          assertEquals(2, cameras.size());
          int camera = cameras.get(0).entityId();
          assertTrue(spawns.stream().anyMatch(s -> s.entityId() == camera && s.entityType().path().equals("text_display")));
          assertEquals(player.getEntityId(), cameras.get(1).entityId());
          var moves = packets.stream().filter(EntityPositionUpdate.class::isInstance).map(EntityPositionUpdate.class::cast).toList();
          var path = moves.stream().filter(p -> p.entityId() == actor.entityId()).map(EntityPositionUpdate::position).toList();
          assertEquals(24, path.size());
          assertEquals(new Position(0, 64, 2.4), path.getLast());
          var shots = moves.stream().filter(p -> p.entityId() == camera).map(EntityPositionUpdate::position).toList();
          var eyes = path.getLast().add(0, 1.62, 0);
          var paused = shots.get(shots.size() - 2);
          assertEquals(3.4, paused.distance(eyes), 1e-5);
          assertEquals(lowCeiling, paused.getY() < 66);
          assertEquals(0.53, shots.getLast().distance(eyes), 1e-5);
          assertReplaySequence(protocol, packets, spawns.getFirst(), actor);
          assertTrue(packets.stream().anyMatch(p -> p instanceof PlayerInfoRemovePacket removal
            && removal.playerIds().equals(List.of(actor.entityUuid()))));
          assertEquals(spawns.size(), assertInstanceOf(EntityDestroyPacket.class, packets.getLast()).entityCount());
          assertEquals(List.of("stopAllSounds", "stopAllSounds", "block.deepslate.step", "block.deepslate.step",
            "entity.warden.heartbeat", "stopAllSounds", "block.deepslate.step", "entity.warden.attack_impact",
            "entity.enderman.scream", "stopAllSounds", "kickPlayer"), events);
          assertEquals(List.of(0.4f, 0.55f, 0.55f, 0.75f, 0.85f, 0.5f), sounds.stream().map(ReplaySound::volume).toList());
          assertEquals(List.of(0.7f, 0.7f, 0.8f, 0.7f, 0.65f, 0.7f), sounds.stream().map(ReplaySound::pitch).toList());
          // Each coordinate is truncated to one eighth of a block on the wire.
          assertTrue(sounds.get(2).source().distance(paused) < 0.22);
          assertTrue(sounds.get(4).source().distance(shots.getLast()) < 0.22);
          assertEquals(sounds.get(4).source(), sounds.get(5).source());
          double lastDistance = Double.POSITIVE_INFINITY;
          for (var sound : sounds) {
            if (!sound.name().equals("block.deepslate.step")) continue;
            Position step = sound.source();
            assertTrue(step.distance(paused) < lastDistance);
            lastDistance = step.distance(paused);
            assertTrue(step.distance(eyes) > paused.distance(eyes));
          }
          assertNull(other.wire.readOutbound());

          // Normal sounds reach PacketDelayer's event path. Replay sounds must already be on the wire.
          assertTrue(normalSounds.isEmpty());
          var control = packets.stream().filter(p -> p.type() == Server.NAMED_SOUND_EFFECT).findFirst().orElseThrow();
          assertTrue(viewer.binding.send(control).isSuccess());
          assertEquals(1, normalSounds.size());
          assertEquals(Server.NAMED_SOUND_EFFECT, ((Packet) read(wire, protocol)).type());

          // Changing worlds during playback must not kick the player later.
          events.clear();
          root.execute(console, command);
          for (int tick = 1; tick <= 208; tick++) {
            wire.advanceTimeBy(50, TimeUnit.MILLISECONDS);
            wire.runScheduledPendingTasks();
            if (tick == 30) renderer.respawn(user, WirePackets.createPlayPacket(RESPAWN, protocol));
          }
          assertEquals(List.of("stopAllSounds"), events);
          while (!wire.outboundMessages().isEmpty()) assertNotEquals(Server.NAMED_SOUND_EFFECT, ((Packet) read(wire, protocol)).type());
        } finally {
          UserRepository.unregisterUser(player);
        }
      }
      renderer.disable();
    } finally {
      PacketEventBus.removeListener(listener);
      server.set(null, previousServer);
      executor.set(null, previous);
    }
  }

  private record ReplaySound(String name, Position source, float volume, float pitch) {
    static ReplaySound read(ByteBuf frame) {
      assertEquals(0, VARINT.decode(frame)); // Inline holder
      var key = MinecraftKey.STREAM_CODEC.decode(frame);
      assertEquals("minecraft", key.namespace());
      assertFalse(frame.readBoolean()); // No range override
      assertEquals(0, VARINT.decode(frame)); // Master
      var source = new Position(frame.readInt() / 8.0, frame.readInt() / 8.0, frame.readInt() / 8.0);
      var sound = new ReplaySound(key.path(), source, frame.readFloat(), frame.readFloat());
      frame.readLong(); // Variation seed
      assertFalse(frame.isReadable());
      return sound;
    }
  }

  private static void assertReplaySequence(int protocol, List<Packet> packets, EntitySpawnData label, EntitySpawnData actor) {
    var captions = new ArrayList<String>();
    var opacity = new ArrayList<Integer>();
    var visibility = new ArrayList<Byte>();
    var mount = packets.stream().filter(MountEntityPacket.class::isInstance).map(MountEntityPacket.class::cast).findFirst().orElseThrow();
    assertEquals(4, mount.passengerCount());
    int[] overlays = mount.passengerIds();
    int top = overlays[1], bottom = overlays[2], curtain = overlays[3];
    var seeThrough = new HashSet<Integer>();
    int turns = 0;
    for (Packet packet : packets) {
      if (packet instanceof EntityMetadataEntries metadata && metadata.entityId() != actor.entityId()) {
        metadata.collectMetadata(protocol, label.typeData(), (index, field, value, description) -> {
          if (metadata.entityId() == label.entityId() && field.name.equals("text")) captions.add(description.get());
          if (metadata.entityId() == curtain && field.name.equals("background_color")) opacity.add((Integer) value >>> 24);
          if (field.name.equals("style_flags") && ((Byte) value & 0x02) != 0) seeThrough.add(metadata.entityId());
        });
      }
      if (packet instanceof EntityMetadataPacket metadata && metadata.entityId() == actor.entityId() && metadata.entityFlags() != null) {
        visibility.add(metadata.entityFlags());
        assertEquals(metadata.entityFlags() == 0 ? 0 : 255, opacity.getLast());
      }
      if (packet.type() == Server.ENTITY_LOOK) {
        assertTrue(captions.getLast().contains("PAUSED"));
        assertTrue(visibility.isEmpty());
        turns++;
      }
    }
    assertEquals(Set.of(top, bottom), seeThrough, "Only the letterbox bars should ignore terrain depth");
    assertEquals(51, captions.size());
    for (int frame = 0; frame < 25; frame++) {
      String timecode = String.format(Locale.ROOT, "00:%02d:%02d", frame / 20, frame % 20);
      assertTrue(captions.get(frame).contains("REC") && captions.get(frame).contains(timecode));
      assertTrue(captions.get(frame + 25).contains("REPLAY") && captions.get(frame + 25).contains(timecode));
    }
    assertTrue(captions.getLast().contains("00:01:04"));
    assertEquals(28, turns);
    assertEquals(List.of((byte) 0x20, (byte) 0), visibility);
    assertEquals(List.of(0, 51, 102, 153, 204, 255, 204, 153, 102, 51, 0, 255), opacity);
  }

  @Test
  void attackBotStaysPutAndUsesNormalVelocityFeedbackOnlyInReachWithClearSight() throws Exception {
    var tracked = new ArrayList<Packet>();
    var listener = PacketEventBus.addListener(event -> tracked.add(event.packet()),
      Server.UPDATE_HEALTH, Server.HURT_ANIMATION, Server.ENTITY_STATUS);
    try (var modules = new NativeFeedbackTestSupport()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(renderer);
      modules.linker.linkSubscriptionsIn(new MovementDispatcher());
      renderer.enable();
      var boundUser = Binding.class.getDeclaredField("user");
      boundUser.setAccessible(true);
      var world = FakeWorldFactory.createWorld((method, args) -> switch (method) {
        case "getMinHeight" -> -64;
        case "getMaxHeight" -> 320;
        case "isChunkLoaded" -> true;
        default -> null;
      });
      var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
        case "getEntityId" -> 71;
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        default -> null;
      });
      var walls = new HashSet<BlockPosition>();
      var cache = new BlockView() {
        @Override
        public BlockShape outlineShapeAt(int x, int y, int z) {
          return walls.contains(new BlockPosition(x, y, z)) ? BlockShapes.cubeAt(x, y, z) : BlockShapes.emptyShape();
        }
      };
      for (int protocol : new int[]{5, 47, 107, 761, 762, 764, 776, 777, 778}) {
        try (var viewer = new Viewer(protocol, true)) {
          var session = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
            case "binding" -> viewer.binding;
            case "protocolVersion" -> protocol;
            default -> null;
          });
          var chat = new ArrayList<String>();
          var user = debugUser(session, player, cache, chat::add);
          boundUser.set(viewer.binding, user);
          var abilities = user.meta().abilities();
          // A food update has reached the wire but its acknowledgement is still pending.
          abilities.synchronizeVitals(20, 6, 0);
          abilities.unsynchronizedHealth = 20;
          abilities.unsynchronizedFoodLevel = 13;
          abilities.unsynchronizedSaturation = 3.25F;
          user.meta().protocol().setProtocolVersion(protocol);
          BaseStage.singletonInstance().debug(user, BaseStage.DebugType.FEEDBACK);
          chat.clear();
          var movement = user.meta().movement();
          movement.setPosition(0.5, 64, 0.25);
          movement.setRotation(0, 0);
          var wire = viewer.wire;
          wire.freezeTime();
          renderer.toggleAttackBot(user);
          assertTrue(chat.remove(0).contains("/intave diagnostics attackbot"));
          if (protocol >= 47) {
            var profile = assertInstanceOf(PlayerInfoPacket.class, read(wire, protocol));
            var names = new ArrayList<String>();
            profile.forEachAddedProfile((id, name) -> names.add(name));
            assertEquals(List.of("AttackBot"), names);
          }
          var spawn = assertInstanceOf(EntitySpawnData.class, read(wire, protocol));
          assertEquals(2.75, spawn.position().getZ(), 1e-4);
          if (protocol == 5) assertEquals("AttackBot", ((NamedEntitySpawnPacket) spawn).profileName());
          if (protocol < 764) assertEquals(Server.ENTITY_HEAD_ROTATION, ((Packet) read(wire, protocol)).type());
          if (protocol >= 47 && protocol < 761) {
            assertTrue(assertInstanceOf(PlayerInfoPacket.class, read(wire, protocol)).hasAction(PlayerInfoAction.REMOVE_PLAYER));
          }
          Runnable second = () -> {
            wire.advanceTimeBy(1, TimeUnit.SECONDS);
            wire.runScheduledPendingTasks();
          };
          wire.advanceTimeBy(499, TimeUnit.MILLISECONDS);
          wire.runScheduledPendingTasks();
          assertNull(wire.readOutbound());
          wire.advanceTimeBy(1, TimeUnit.MILLISECONDS);
          wire.runScheduledPendingTasks();
          var after = readBotHit(user, wire, spawn.entityId(), 0, -0.4, 90, 18F);
          assertEquals(20, abilities.unsynchronizedHealth);
          assertEquals(20, abilities.health);
          assertEquals(6, abilities.foodLevel);
          assertEquals(0, abilities.saturation);
          wire.advanceTimeBy(250, TimeUnit.MILLISECONDS);
          wire.runScheduledPendingTasks();
          assertBotHealth(wire, protocol, 20);
          second.run();
          assertNull(wire.readOutbound(), "An unacknowledged hit must not stack with the next hit");
          PacketEventBus.dispatch(after);
          assertEquals(0, movement.pendingVelocityPackets.get());
          assertTrue(chat.remove(0).contains("RTT change"));
          movement.setPosition(0.5, 64, -1);
          second.run();
          assertNull(wire.readOutbound(), "Bot followed the player");
          movement.setPosition(0.5, 64, 0.25);
          walls.add(new BlockPosition(0, 65, 1));
          second.run();
          assertNull(wire.readOutbound(), "Bot attacked through a wall");
          walls.clear();
          movement.setPosition(2.5, 64, 2.75);
          movement.setRotation(-45, 0);
          abilities.unsynchronizedHealth = 2.5F;
          second.run();
          PacketEventBus.dispatch(readBotHit(user, wire, spawn.entityId(), 0.4, 0, -135, 1F));
          abilities.unsynchronizedHealth = 1;
          wire.advanceTimeBy(250, TimeUnit.MILLISECONDS);
          wire.runScheduledPendingTasks();
          assertNull(wire.readOutbound(), "A real hit must supersede the simulated damage");
          second.run();
          PacketEventBus.dispatch(readBotHit(user, wire, spawn.entityId(), 0.4, 0, -135, null));
          abilities.unsynchronizedHealth = 17.5F;
          second.run();
          PacketEventBus.dispatch(readBotHit(user, wire, spawn.entityId(), 0.4, 0, -135, 15.5F));
          if (protocol == 776) {
            PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CONFIGURATION_ACK, protocol)));
          } else {
            if (protocol == 777) renderer.respawn(user, WirePackets.createPlayPacket(RESPAWN, protocol));
            else if (protocol == 778) renderer.disable();
            else renderer.toggleAttackBot(user);
            assertBotHealth(wire, protocol, 17.5F);
            assertEquals(spawn.entityId(), assertInstanceOf(EntityDestroyPacket.class, read(wire, protocol)).entityId(0));
            if (protocol >= 761) assertInstanceOf(PlayerInfoRemovePacket.class, read(wire, protocol));
          }
          second.run();
          assertNull(wire.readOutbound());
          assertTrue(tracked.isEmpty(), "Simulated damage must bypass packet listeners");
        }
      }
      renderer.disable();
    } finally {
      PacketEventBus.removeListener(listener);
    }
  }

  private static void assertBotHealth(EmbeddedChannel wire, int protocol, float health) {
    var packet = assertInstanceOf(UpdateHealthPacket.class, read(wire, protocol));
    assertEquals(health, packet.health());
    assertEquals(13, packet.foodLevel());
    assertEquals(3.25F, packet.saturation());
  }

  private static PacketReceiveEvent readBotHit(User user, EmbeddedChannel wire, int bot, double x, double z, float yaw, Float health) {
    int protocol = user.protocolVersion();
    if (protocol < 777) {
      var swing = assertInstanceOf(EntityAnimationPacket.class, read(wire, protocol));
      assertEquals(bot, swing.entityId());
      assertEquals(EntityAnimation.SWING, swing.animation());
    } else {
      var swing = assertInstanceOf(SwingAnimationPacket.class, read(wire, protocol));
      assertEquals(bot, swing.entityId());
      assertEquals(PlayerHand.MAIN_HAND, swing.hand());
      assertEquals(SwingAnimationPacket.Animation.WHACK, swing.animation());
      assertEquals(6, swing.duration());
    }
    if (protocol < 762) {
      var hurt = assertInstanceOf(EntityStatusPacket.class, read(wire, protocol));
      assertEquals(user.entityId(), hurt.entityId());
      assertEquals((byte) 2, hurt.status());
    } else {
      var hurt = assertInstanceOf(HurtAnimationPacket.class, read(wire, protocol));
      assertEquals(user.entityId(), hurt.entityId());
      assertEquals(yaw, hurt.yaw(), 1e-3);
    }
    if (health != null) assertBotHealth(wire, protocol, health);
    if (protocol >= 762) {
      var outside = assertInstanceOf(PingPacket.class, read(wire, protocol));
      assertEquals(Server.BUNDLE_DELIMITER, ((Packet) read(wire, protocol)).type());
      var reply = NativeFeedbackTestSupport.acknowledgement(user, outside);
      PacketEventBus.dispatch(reply);
      assertTrue(reply.isCancelled());
    }
    var first = (Packet) read(wire, protocol);
    if (protocol >= 762) assertInstanceOf(PingPacket.class, first);
    var before = NativeFeedbackTestSupport.acknowledgement(user, first);
    var velocity = assertInstanceOf(EntityVelocityPacket.class, read(wire, protocol));
    assertEquals(user.entityId(), velocity.entityId());
    var motion = velocity.motionSnapshot();
    assertEquals(x, motion.motionX(), 1e-3);
    assertEquals(0.4, motion.motionY(), 1e-3);
    assertEquals(z, motion.motionZ(), 1e-3);
    var last = (Packet) read(wire, protocol);
    if (protocol >= 762) {
      assertInstanceOf(PingPacket.class, last);
      assertEquals(Server.BUNDLE_DELIMITER, ((Packet) read(wire, protocol)).type());
    }
    var after = NativeFeedbackTestSupport.acknowledgement(user, last);
    assertEquals(1, user.meta().movement().pendingVelocityPackets.get());
    PacketEventBus.dispatch(before);
    assertNull(wire.readOutbound());
    return after;
  }

  @Test
  void shieldBotIsPrivateAndPendingRecoveryEndsWithTheViewerSession() throws Exception {
    var linker = new PacketPerfectSubscriptionLinker();
    var renderer = new DebugBoxRenderer();
    renderer.enable();
    linker.linkSubscriptionsIn(renderer);
    try (var viewer = new Viewer(); var other = new Viewer()) {
      var user = debugUser(viewer, null, null);
      viewer.wire.freezeTime();
      var axe = new ItemStack(MinecraftKey.withDefaultNamespace("iron_axe"), 1, 777);
      viewer.meta.inventory().playerInventory().updateHandEquipment(PlayerHand.MAIN_HAND, axe).getAsBoolean();
      Runnable respawn = () -> PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(RESPAWN, 777)));
      Runnable reconfigure = () -> PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CONFIGURATION_ACK, 777)));
      for (Runnable end : List.of(respawn, reconfigure, renderer::disable)) {
        viewer.meta.movement().setPosition(0, 64, 0);
        renderer.toggleShieldBot(user);
        assertInstanceOf(PlayerInfoPacket.class, read(viewer.wire));
        int id = assertInstanceOf(EntitySpawnData.class, read(viewer.wire)).entityId();
        assertInstanceOf(EntityEquipmentPacket.class, read(viewer.wire));
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        var otherAttack = new PacketReceiveEvent(other.user, new AttackEntityWirePacket(id));
        PacketEventBus.dispatch(otherAttack);
        assertFalse(otherAttack.isCancelled());
        assertNull(other.wire.readOutbound());
        assertNull(viewer.wire.readOutbound());

        var attack = new PacketReceiveEvent(user, new AttackEntityWirePacket(id));
        PacketEventBus.dispatch(attack);
        assertTrue(attack.isCancelled());
        assertEquals((byte) 0, assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).livingFlags());
        viewer.meta.movement().setPosition(-2, 64, 2.5);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
        assertShieldBotLook(viewer.wire, 777, id, 64, 0, true);
        end.run();
        if (end != reconfigure) {
          assertEquals(id, assertInstanceOf(EntityDestroyPacket.class, read(viewer.wire)).entityId(0));
          assertInstanceOf(PlayerInfoRemovePacket.class, read(viewer.wire));
        }
        viewer.wire.advanceTimeBy(5, TimeUnit.SECONDS);
        viewer.wire.runScheduledPendingTasks();
        assertNull(viewer.wire.readOutbound());
      }
    } finally {
      linker.disable();
    }
  }

  @Test
  void shieldBotSpawnsFacingItsViewerWithTheShieldEquippedBeforeBlocking() throws Exception {
    var renderer = new DebugBoxRenderer();
    renderer.enable();
    for (int protocol : PacketTypeRegistries.clientbound().supportedProtocolVersions()) {
      try (var viewer = new Viewer(protocol)) {
        var chat = new ArrayList<String>();
        User user = debugUser(viewer.user, null, null, chat::add);
        viewer.meta.movement().setPosition(10, 64, 15);
        viewer.meta.movement().setRotation(90, -70);
        renderer.toggleShieldBot(user);
        if (protocol < 107) {
          assertTrue(chat.get(0).contains("1.9"));
          assertNull(viewer.wire.readOutbound());
          continue;
        }

        var profile = assertInstanceOf(PlayerInfoPacket.class, read(viewer.wire, protocol));
        var spawn = assertInstanceOf(EntitySpawnData.class, read(viewer.wire, protocol));
        assertEquals(List.of(spawn.entityUuid()), profile.playerIds());
        assertEquals("player", spawn.entityType().path());
        assertTrue(spawn.typeData().isLivingEntity(), "protocol " + protocol);
        assertEquals(7.5, spawn.position().getX(), 1e-4);
        assertEquals(64, spawn.position().getY());
        assertEquals(15, spawn.position().getZ(), 1e-4);
        if (protocol < 764) {
          assertEquals(Server.ENTITY_HEAD_ROTATION, ((Packet) read(viewer.wire, protocol)).type());
        } else if (spawn instanceof Rotated rotated) {
          assertEquals(-90, rotated.rotation().yaw());
        }
        var equipment = assertInstanceOf(EntityEquipmentPacket.class, read(viewer.wire, protocol));
        assertEquals(spawn.entityId(), equipment.entityId());
        assertEquals(EntityEquipmentPacket.Slot.OFF_HAND, equipment.equipment().get(0).slot());
        assertEquals("shield", equipment.equipment().get(0).item().type().path());
        var raised = assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire, protocol));
        assertEquals(spawn.entityId(), raised.entityId());
        assertEquals((byte) 3, raised.livingFlags());
        if (protocol < 761) {
          var removal = assertInstanceOf(PlayerInfoPacket.class, read(viewer.wire, protocol));
          assertTrue(removal.hasAction(PlayerInfoAction.REMOVE_PLAYER));
          assertEquals(profile.playerIds(), removal.playerIds());
        }
        Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(
          protocol >= 768 ? CLIENT_TICK_END : POSITION, protocol));
        viewer.meta.movement().setRotation(-90, 0);
        tick.run();
        assertNull(viewer.wire.readOutbound(), "Looking around without moving must not turn the bot");

        Position origin = spawn.position();
        viewer.meta.movement().setPosition(origin.getX() - 2, 66, origin.getZ());
        tick.run();
        assertShieldBotLook(viewer.wire, protocol, spawn.entityId(), 64, -32, true);
        viewer.meta.movement().setPosition(origin.getX() - 2, 62, origin.getZ());
        tick.run();
        assertShieldBotLook(viewer.wire, protocol, spawn.entityId(), 64, 32, false);
        viewer.meta.movement().setPosition(origin.getX(), 66, origin.getZ());
        tick.run();
        assertShieldBotLook(viewer.wire, protocol, spawn.entityId(), 64, -64, false);
        tick.run();
        assertNull(viewer.wire.readOutbound());
        renderer.toggleShieldBot(user);
        var destroy = assertInstanceOf(EntityDestroyPacket.class, read(viewer.wire, protocol));
        assertEquals(spawn.entityId(), destroy.entityId(0));
        if (protocol >= 761) {
          var removal = assertInstanceOf(PlayerInfoRemovePacket.class, read(viewer.wire, protocol));
          assertEquals(profile.playerIds(), removal.playerIds());
        }
        assertNull(viewer.wire.readOutbound());
      }
    }
    renderer.disable();
  }

  private static void assertShieldBotLook(EmbeddedChannel wire, int protocol, int id, int yaw, int pitch, boolean headTurns) {
    var registry = PacketTypeRegistries.clientbound();
    ByteBuf look = wire.readOutbound();
    assertNotNull(look, "Missing body rotation on protocol " + protocol);
    try {
      assertEquals(registry.idOf(PLAY, Server.ENTITY_LOOK, protocol), VARINT.decode(look));
      assertEquals(id, VARINT.decode(look));
      if (protocol >= 777) assertTrue(look.readBoolean());
      assertEquals(yaw, look.readByte());
      assertEquals(pitch, look.readByte());
      if (protocol < 777) assertTrue(look.readBoolean());
      assertFalse(look.isReadable());
    } finally {
      look.release();
    }
    if (headTurns) {
      ByteBuf head = wire.readOutbound();
      assertNotNull(head, "Missing head rotation on protocol " + protocol);
      try {
        assertEquals(registry.idOf(PLAY, Server.ENTITY_HEAD_ROTATION, protocol), VARINT.decode(head));
        assertEquals(id, VARINT.decode(head));
        assertEquals(yaw, head.readByte());
        assertFalse(head.isReadable());
      } finally {
        head.release();
      }
    }
    assertNull(wire.readOutbound());
  }

  @Test
  void actionsCommandShowsTrackedStateAndTheSixNewestRequests() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(new MovementDispatcher());
      renderer.enable();
      var player = FakePlayerFactory.createPlayer();
      var messages = new ArrayList<String>();
      var user = debugUser(viewer.user, player, null, messages::add);
      viewer.meta.protocol().setProtocolVersion(777);
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "actions", "");
      assertEquals(BaseStage.DebugType.ACTIONS, type);
      var options = TypeTranslators.findTabCompletes(player, BaseStage.DebugType.class, "", "");
      assertTrue(options.contains("actions"));
      assertFalse(options.contains("playeractions"));
      var command = BaseStage.singletonInstance();
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      try {
        command.debug(user, type);
        messages.clear();
        tick.run();
        var panel = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertEquals("text_display", panel.entityType().path());
        int id = panel.entityId();
        assertEquals(id, assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        viewer.meta.attack().attackPastTicks = 7;
        playerAction(user, PlayerAction.STOP_SLEEPING);
        playerAction(user, PlayerAction.START_SPRINTING);
        viewer.meta.movement().activeTick(MoveMetric.SPRINTING);
        playerAction(user, PlayerAction.STOP_SPRINTING);
        playerAction(user, PlayerAction.START_RIDING_JUMP);
        playerAction(user, PlayerAction.OPEN_INVENTORY);
        playerAction(user, PlayerAction.START_FALL_FLYING);
        sneakInput(user, true);
        sneakInput(user, true);
        tick.run();
        String text = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0].toPlainText();
        assertEquals(List.of("Player actions", "Sprint off    Sneak on", "Press sneak", "Request gliding",
          "Open mount inventory", "Start mount jump", "Stop sprint  Duration 1 tick  Attack timer 7 ticks",
          "Start sprint  Attack timer 7 ticks"), Arrays.asList(text.split("\n")));
        assertTrue(messages.isEmpty());
        tick.run();
        assertNull(viewer.wire.readOutbound());
        command.debug(user, type);
        assertRemoved(viewer.wire, Set.of(id));
        playerAction(user, PlayerAction.STOP_SLEEPING);
        tick.run();
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void actionsCommandLabelsLegacySneakDurationAndCancellationInChat() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(761)) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(new MovementDispatcher());
      renderer.enable();
      var messages = new ArrayList<String>();
      var user = debugUser(viewer.user, FakePlayerFactory.createPlayer(), null,
        message -> messages.add(ChatColor.stripColor(message)));
      try {
        BaseStage.singletonInstance().debug(user, BaseStage.DebugType.ACTIONS);
        messages.clear();
        viewer.meta.punishment().timeLastSneakToggleCancel = System.currentTimeMillis();
        playerAction(user, PlayerAction.PRESS_SHIFT_KEY);
        viewer.meta.movement().activeTick(MoveMetric.SNEAKING);
        viewer.meta.movement().activeTick(MoveMetric.SNEAKING);
        playerAction(user, PlayerAction.RELEASE_SHIFT_KEY);
        assertEquals(List.of("[Actions] Press sneak  Cancelled", "[Actions] Release sneak  Duration 2 ticks"), messages);
        renderer.onOverlayTick(user, WirePackets.createPlayPacket(FLYING, 761));
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  private static void playerAction(User user, PlayerAction action) {
    MutablePlayerActionPacket packet = WirePackets.createPlayPacket(ENTITY_ACTION_IN, user.protocolVersion());
    packet.setPlayerAction(action);
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
  }

  @Test
  void blockCacheCommandAddsTemporaryLabelsToNearbyPredictions() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var player = FakePlayerFactory.createPlayer((name, args) -> null);
      var cache = new PacketBlockView(viewer.user);
      var chat = new ArrayList<String>();
      var user = debugUser(viewer.user, player, cache, chat::add);
      var command = BaseStage.singletonInstance();
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "blockcache", "");
      viewer.meta.movement().setPosition(-2, 64, 0);
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      UserRepository.manuallyRegisterUser(player, user);
      try {
        command.debug(user, type);
        chat.clear();
        var near = new BlockPosition(-3, 64, 0);
        var far = new BlockPosition(80, 64, 0);
        PacketTerrain.put(user, near, Material.STONE);
        PacketTerrain.put(user, far, Material.STONE);
        user.predictBlock(far, Blocks.AIR.defaultBlockState(), -1);
        user.predictBlock(near, Blocks.AIR.defaultBlockState(), -1);
        assertEquals(2, chat.size());
        assertTrue(chat.get(0).contains("Predict AIR"));
        assertTrue(chat.get(1).contains("Predict AIR"));
        tick.run();
        var label = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertEquals("text_display", label.entityType().path());
        assertEquals(Position.of(-2.5, 65.08, 0.5), label.position());
        var metadata = assertInstanceOf(EntityMetadataEntries.class, read(viewer.wire));
        assertEquals(label.entityId(), metadata.entityId());
        assertNull(viewer.wire.readOutbound());

        user.discardBlockPrediction(near);
        tick.run();
        String text = readInspectionTextUpdate(viewer.wire, label.entityId());
        assertTrue(text.contains("Restore STONE") && text.indexOf("Restore STONE") < text.indexOf("Predict AIR"));
        for (int i = 0; i < 40; i++) {
          tick.run();
        }
        assertRemoved(viewer.wire, Set.of(label.entityId()));

        user.predictBlock(near, Blocks.AIR.defaultBlockState(), 5);
        tick.run();
        var next = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        user.predictBlock(near, Blocks.AIR.defaultBlockState(), 6);
        tick.run();
        text = readInspectionTextUpdate(viewer.wire, next.entityId());
        assertTrue(text.contains("Predict AIR #6"));
        assertTrue(text.contains("Predict AIR #5"));
        command.debug(user, type);
        assertRemoved(viewer.wire, Set.of(next.entityId()));
        user.discardBlockPrediction(near);
        tick.run();
        assertNull(viewer.wire.readOutbound());
      } finally {
        UserRepository.unregisterUser(player);
        renderer.disable();
      }
    }
  }

  @Test
  void blockCacheCommandKeepsChatOnClientsWithoutDisplays() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(761)) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var player = FakePlayerFactory.createPlayer((name, args) -> null);
      var cache = new PacketBlockView(viewer.user);
      var chat = new ArrayList<String>();
      var user = debugUser(viewer.user, player, cache, chat::add);
      UserRepository.manuallyRegisterUser(player, user);
      try {
        BaseStage.singletonInstance().debug(user, BaseStage.DebugType.BLOCK_CACHE);
        chat.clear();
        PacketTerrain.put(user, BlockPosition.ORIGIN, Material.STONE);
        user.predictBlock(BlockPosition.ORIGIN, Blocks.AIR.defaultBlockState(), 3);
        renderer.onOverlayTick(user, WirePackets.createPlayPacket(FLYING, 761));
        assertEquals(1, chat.size());
        assertTrue(chat.get(0).contains("Predict AIR #3"));
        assertNull(viewer.wire.readOutbound());
      } finally {
        UserRepository.unregisterUser(player);
        renderer.disable();
      }
    }
  }

  @Test
  void positionCommandPairsTheServerSampleWithTheTrackedCoordinatesAndStopsOnDisable() throws Exception {
    var executor = Synchronizer.class.getDeclaredField("synchronizationExecutor");
    executor.setAccessible(true);
    var previous = executor.get(null);
    var scheduled = new ArrayDeque<Runnable>();
    executor.set(null, (Executor) scheduled::add);
    try (var modules = new NativeFeedbackTestSupport()) {
      for (int protocol : new int[]{777, 761}) {
        try (var viewer = new Viewer(protocol)) {
          var renderer = new DebugBoxRenderer();
          modules.register(renderer);
          renderer.enable();
          var player = FakePlayerFactory.createPlayer((method, args) -> method.equals("getLocation")
            ? new Location(null, 6, 60, -4) : null);
          var user = debugUser(viewer, player, null);
          var movement = viewer.meta.movement();
          var command = BaseStage.singletonInstance();
          var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "position", "");
          Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(protocol == 777 ? CLIENT_TICK_END : FLYING, protocol));
          try {
            command.debug(user, type);
            movement.setPosition(3, 64, -4);
            tick.run();
            movement.setPosition(6, 63, -8);
            for (int i = 0; i < 10; i++) tick.run();
            assertEquals(1, scheduled.size());
            assertNull(viewer.wire.readOutbound());
            scheduled.remove().run();
            tick.run();
            if (protocol == 777) {
              var panel = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
              assertEquals("text_display", panel.entityType().path());
              assertEquals(movement.position().add(0, movement.eyeHeight(), 0), panel.position());
              var metadata = assertInstanceOf(EntityMetadataEntries.class, read(viewer.wire));
              assertEquals(panel.entityId(), metadata.entityId());
              var fields = new HashMap<String, Object>();
              metadata.collectMetadata(protocol, panel.typeData(), (index, field, value, description) ->
                fields.put(field.name, field.name.equals("translation") || field.name.equals("scale") ? description.get() : value));
              assertEquals((byte) 0x08, fields.get("style_flags")); // Left aligned, with depth writes for clouds.
              assertTrue(fields.get("translation").toString().endsWith("0.0, 0.6, -2.0"));
              assertTrue(fields.get("scale").toString().endsWith("0.25, 0.25, 0.25"));
              tick.run();
              scheduled.remove().run();
              movement.setPosition(7, 64, 3);
              tick.run();
              assertEquals(panel.entityId(), assertInstanceOf(EntityPositionUpdate.class, read(viewer.wire)).entityId());
              String text = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, panel.entityId()))[0].toPlainText();
              assertTrue(text.contains("Intave   6.000, 63.000, -8.000"), text);
              assertTrue(text.contains("Server   6.000, 60.000, -4.000"), text);
              assertTrue(text.contains("Offset 0.000, 3.000, -4.000"), text);
              assertTrue(text.contains("Gap 5.000 blocks"), text);
              for (int i = 0; i < 3; i++) tick.run();
              command.debug(user, type);
              assertRemoved(viewer.wire, Set.of(panel.entityId()));
            } else {
              var bar = assertInstanceOf(SetActionBarTextPacket.class, read(viewer.wire, protocol));
              String text = ChatColor.stripColor(bar.message().legacyText());
              assertEquals("Intave Y 64.000   Server Y 60.000   Gap 5.000 blocks", text);
              tick.run();
              command.debug(user, type);
              var cleared = assertInstanceOf(SetActionBarTextPacket.class, read(viewer.wire, protocol));
              assertEquals("", ChatColor.stripColor(cleared.message().legacyText()));
            }
            scheduled.remove().run();
            tick.run();
            assertNull(viewer.wire.readOutbound());
          } finally {
            renderer.disable();
          }
        }
      }
    } finally {
      executor.set(null, previous);
    }
  }

  @Test
  void inputCommandShowsHeldKeysAndUpdatesOnlyChangedKeycaps() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var player = FakePlayerFactory.createPlayer();
      var user = debugUser(viewer, player, null);
      viewer.meta.protocol().setProtocolVersion(777);
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "input", "");
      var dispatcher = new MovementDispatcher();
      MutablePlayerInputPacket packet = WirePackets.createPlayPacket(PLAYER_INPUT, 777);
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      try {
        packet.setInput(new Input(true, true, false, false, true, false, true));
        dispatcher.onInput(user, packet);
        BaseStage.singletonInstance().debug(user, type);
        tick.run();

        int pressed = 0xFF167456, released = 0xE019222C;
        var ids = new HashMap<String, Integer>();
        for (String label : List.of("W", "A", "S", "D", "Sneak", "Jump", "Sprint")) {
          var keycap = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
          assertEquals("text_display", keycap.entityType().path());
          ids.put(label, keycap.entityId());
          var metadata = assertInstanceOf(EntityMetadataEntries.class, read(viewer.wire));
          assertEquals(keycap.entityId(), metadata.entityId());
          var fields = new HashMap<String, Object>();
          metadata.collectMetadata(777, keycap.typeData(), (index, field, value, description) ->
            fields.put(field.name, field.name.equals("text") ? description.get() : value));
          assertTrue(fields.get("text").toString().contains(" " + label + " "));
          assertEquals((byte) 0x02, fields.get("style_flags"), "Key must remain visible through blocks: " + label);
          assertEquals(Set.of("W", "S", "Jump", "Sprint").contains(label) ? pressed : released, fields.get("background_color"));
        }
        tick.run();
        assertNull(viewer.wire.readOutbound());

        packet.setInput(new Input(false, true, true, true, false, true, true));
        dispatcher.onInput(user, packet);
        tick.run();
        var changes = new HashMap<Integer, Integer>();
        for (int i = 0; i < 5; i++) {
          var delta = assertInstanceOf(EntityMetadataEntries.class, read(viewer.wire));
          delta.collectMetadata(777, new EntityTypeData("TextDisplay", null, 0, false, 0), (index, field, value, description) -> {
            assertEquals("background_color", field.name);
            changes.put(delta.entityId(), (Integer) value);
          });
        }
        assertEquals(Map.of(ids.get("W"), released, ids.get("A"), pressed, ids.get("D"), pressed,
          ids.get("Sneak"), pressed, ids.get("Jump"), released), changes);
        assertNull(viewer.wire.readOutbound());

        var movement = viewer.meta.movement();
        movement.setPosition(3, 70, 1);
        tick.run();
        var all = new HashSet<>(ids.values());
        assertDisplayMoves(viewer.wire, all, movement.position().add(0, movement.eyeHeight(), 0));
        BaseStage.singletonInstance().debug(user, type);
        assertRemoved(viewer.wire, all);
        tick.run();
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void inputCommandRequiresAClientThatReportsMovementKeys() throws Exception {
    try (var viewer = new Viewer(767)) {
      var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
      BaseStage.singletonInstance().debug(user, BaseStage.DebugType.INPUT);
      assertFalse(user.receives(MessageChannel.DEBUG_INPUT));
      assertNull(viewer.wire.readOutbound());
    }
  }

  @Test
  void reachCommandPlotsTheLast4096MeasuredDistancesAndClearsTheDisplay() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var player = FakePlayerFactory.createPlayer();
      var user = debugUser(viewer, player, null);
      var command = BaseStage.singletonInstance();
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "reach", "");
      assertFalse(TypeTranslators.findTabCompletes(player, BaseStage.DebugType.class, "", "").contains("attackraytrace"));
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      try {
        command.debug(user, type);
        tick.run();
        var panel = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        int id = panel.entityId();
        assertEquals("text_display", panel.entityType().path());
        var metadata = assertInstanceOf(EntityMetadataEntries.class, read(viewer.wire));
        assertEquals(id, metadata.entityId());
        var fields = new HashMap<String, String>();
        metadata.collectMetadata(777, panel.typeData(), (index, field, value, description) -> fields.put(field.name, description.get()));
        assertTrue(fields.get("translation").endsWith("0.9375, -0.75, -2.0"));
        assertTrue(fields.get("scale").endsWith("0.28125, 0.28125, 0.28125"));
        renderer.recordReach(user, Double.POSITIVE_INFINITY);
        tick.run();
        assertNull(viewer.wire.readOutbound());

        renderer.recordReach(user, 6); // Evicted by the 4,096 measurements below.
        for (int quarter = 0; quarter < 16; quarter++) renderer.recordReach(user, quarter / 4.0);
        for (int i = 0; i < 4096 - 16 - 3; i++) renderer.recordReach(user, 3.0);
        renderer.recordReach(user, Math.nextDown(3.0));
        renderer.recordReach(user, Math.nextUp(4.0));
        renderer.recordReach(user, 4.0);
        user.meta().movement().setPosition(1, 65, 2);
        tick.run();
        assertEquals(id, assertInstanceOf(EntityPositionUpdate.class, read(viewer.wire)).entityId());
        String histogram = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0].toPlainText();
        String[] rows = histogram.split("\n");
        assertEquals("Latest 4.000 blocks", rows[1]);
        assertEquals("4096 measured attacks    Above 4 blocks   1", rows[2]);
        assertEquals(16, rows.length - 3);
        for (int i = 0; i < 16; i++) {
          int expected = i == 12 ? 4078 : i == 11 || i == 15 ? 2 : 1;
          String range = String.format(Locale.ROOT, "%.2f%s%.2f", i / 4.0, i == 15 ? "–" : "–<", (i + 1) / 4.0);
          assertTrue(rows[i + 3].endsWith(range + "   " + expected), rows[i + 3]);
        }
        tick.run();
        assertNull(viewer.wire.readOutbound());
        command.debug(user, type);
        assertRemoved(viewer.wire, Set.of(id));
        tick.run();
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void reachCommandAlsoEnablesChatOnClientsWithoutDisplays() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(761)) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
      try {
        BaseStage.singletonInstance().debug(user, BaseStage.DebugType.REACH);
        assertTrue(user.receives(MessageChannel.DEBUG_REACH));
        renderer.recordReach(user, 3);
        renderer.onOverlayTick(user, WirePackets.createPlayPacket(FLYING, 761));
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void packetPanelSortsAndScrollsTwentyTypesWithPlayerPitch() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
      viewer.meta.protocol().setProtocolVersion(777);
      var type = BaseStage.DebugType.PACKETS;
      var movement = viewer.meta.movement();
      movement.setRotation(0, 45);
      var command = BaseStage.singletonInstance();
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      try {
        var types = List.of(Server.PING, Server.KEEP_ALIVE_OUT, Server.EXPERIENCE, Server.UPDATE_HEALTH, Server.UPDATE_TIME,
          Server.CLOSE_WINDOW, Server.ENTITY_STATUS, Server.TICKING_STATE, Server.BUNDLE_DELIMITER, Server.CAMERA,
          Server.CLEAR_TITLES, Server.CHUNK_BATCH_START, Server.CHUNK_BATCH_FINISHED, Server.HELD_ITEM_SLOT_OUT,
          Server.INITIALIZE_BORDER, Server.SET_BORDER_CENTER, Server.SET_BORDER_LERP_SIZE, Server.SET_BORDER_SIZE,
          Server.SET_BORDER_WARNING_DELAY, Server.SET_BORDER_WARNING_DISTANCE, Server.SET_TITLES_ANIMATION);
        var packets = new ArrayList<>(types);
        packets.addAll(Collections.nCopies(7, Server.PING));
        for (var packetType : packets) {
          var packet = WirePackets.createPlayPacket(packetType, 777);
          assertTrue(viewer.binding.sendSilently(packet).isSuccess());
          read(viewer.wire);
        }
        command.debug(user, type);
        tick.run();
        int id = readTrafficPanel(viewer.wire);
        assertNull(viewer.wire.readOutbound());
        for (int i = 0; i < 20; i++) tick.run();
        var top = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0];
        String[] first = top.toPlainText().split("\n");
        assertEquals(22, first.length);
        assertEquals("Packet traffic    Most bytes    1–20 of 23", first[0]);
        assertEquals("↑    ↓", first[1]);
        assertTrue(first[2].contains("entity_metadata") && first[2].endsWith("KiB"), first[2]);
        var rail = top.getExtra().stream().filter(c -> c.toPlainText().contains("▌")).collect(Collectors.toList());
        assertEquals(20, rail.size());
        assertEquals(ChatColor.of("#8DE8FF"), rail.get(0).getColor());
        assertEquals(ChatColor.of("#465B6C"), rail.get(19).getColor());

        movement.setRotation(0, 0);
        tick.run();
        assertNull(viewer.wire.readOutbound());
        movement.setRotation(0, 69.9f);
        tick.run();
        assertNull(viewer.wire.readOutbound());
        movement.setRotation(0, 70);
        tick.run();
        var down = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0];
        assertTrue(down.toPlainText().contains("2–21 of 23"));
        assertTrue(down.toPlainText().contains("Scrolling down"));
        assertEquals(ChatColor.of("#8DE8FF"), down.getExtra().stream().filter(c -> c.toPlainText().contains("↓")).findFirst().orElseThrow().getColor());
        movement.setRotation(0, 45);
        tick.run();
        String paused = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0].toPlainText();
        assertTrue(paused.contains("2–21 of 23"), paused);
        assertEquals("↑    ↓", paused.split("\n")[1]);
        movement.setRotation(0, 90);
        tick.run();
        var bottom = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0];
        rail = bottom.getExtra().stream().filter(c -> c.toPlainText().contains("▌")).collect(Collectors.toList());
        assertEquals(ChatColor.of("#465B6C"), rail.get(0).getColor());
        assertEquals(ChatColor.of("#8DE8FF"), rail.get(19).getColor());
        assertTrue(bottom.toPlainText().contains("4–23 of 23"));
        assertTrue(bottom.toPlainText().contains("At bottom"));
        movement.setRotation(0, -0.1f);
        tick.run();
        var up = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0];
        assertTrue(up.toPlainText().contains("3–22 of 23") && up.toPlainText().contains("Scrolling up"));
        assertEquals(ChatColor.of("#8DE8FF"), up.getExtra().stream().filter(c -> c.toPlainText().contains("↑")).findFirst().orElseThrow().getColor());
        movement.setRotation(0, 45);
        tick.run();
        readInspectionTextUpdate(viewer.wire, id);
        movement.setRotation(0, -85);
        tick.run();
        String atTop = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0].toPlainText();
        assertTrue(atTop.contains("1–20 of 23") && atTop.contains("At top"), atTop);

        movement.setRotation(0, 45);
        command.debug(user, type, PacketTrafficSort.COUNT);
        tick.run();
        String byCount = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0].toPlainText();
        assertTrue(byCount.startsWith("Packet traffic    Most packets"), byCount);
        assertTrue(byCount.indexOf("ping   8 pkts   40 B") < byCount.indexOf("initialize_border"), byCount);
        assertTrue(byCount.contains("ping   8 pkts   40 B"), byCount);
        command.debug(user, BaseStage.DebugType.PING);
        tick.run();
        int ping = assertInstanceOf(EntitySpawnData.class, read(viewer.wire)).entityId();
        assertEquals(ping, assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        String compact = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0].toPlainText();
        assertEquals(12, compact.split("\n").length);
        assertTrue(compact.contains("1–10 of 23"));
        command.debug(user, BaseStage.DebugType.PING);
        assertRemoved(viewer.wire, Set.of(ping));
        tick.run();
        assertTrue(ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0].toPlainText().contains("1–20 of 24"));
        command.debug(user, type);
        assertRemoved(viewer.wire, Set.of(id));
      } finally {
        renderer.disable();
      }
    }
  }

  private static int readTrafficPanel(EmbeddedChannel wire) {
    var panel = assertInstanceOf(EntitySpawnData.class, read(wire));
    var metadata = assertInstanceOf(EntityMetadataEntries.class, read(wire));
    var fields = new HashMap<String, String>();
    metadata.collectMetadata(777, panel.typeData(), (index, field, value, description) -> fields.put(field.name, description.get()));
    assertTrue(fields.get("translation").endsWith("-1.0375, -1.3125, -2.0"));
    assertTrue(fields.get("scale").endsWith("0.3, 0.3, 0.3"));
    return panel.entityId();
  }

  @Test
  void packetSizesRoundToReadableBinaryUnits() {
    assertEquals("0 B", PacketTrafficOverlay.formatBytes(0));
    assertEquals("1023 B", PacketTrafficOverlay.formatBytes(1023));
    assertEquals("1.0 KiB", PacketTrafficOverlay.formatBytes(1024));
    assertEquals("1.5 KiB", PacketTrafficOverlay.formatBytes(1536));
    assertEquals("1.0 MiB", PacketTrafficOverlay.formatBytes(1024 * 1024 - 1));
    assertEquals("1.0 GiB", PacketTrafficOverlay.formatBytes(1L << 30));
    assertEquals("8.0 EiB", PacketTrafficOverlay.formatBytes(Long.MAX_VALUE));
  }

  @Test
  void feedbackDebugComparesTheOutsideAndBundledRepliesAndIgnoresMissingAndLateReplies() throws Exception {
    for (int protocol : new int[]{47, 777}) {
      try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(protocol)) {
        var renderer = new DebugBoxRenderer();
        modules.register(renderer);
        modules.linker.linkSubscriptionsIn(new MovementDispatcher());
        renderer.enable();
        var world = FakeWorldFactory.createWorld((method, args) -> null);
        var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
          case "getEntityId" -> 1;
          case "getWorld" -> world;
          case "getLocation" -> new Location(world, 0, 64, 0);
          default -> null;
        });
        var session = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
          case "binding" -> viewer.binding;
          case "protocolVersion" -> protocol;
          default -> null;
        });
        var chat = new ArrayList<String>();
        var user = debugUser(session, player, null, chat::add);
        var command = BaseStage.singletonInstance();
        var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "feedback", "");
        assertEquals(BaseStage.DebugType.FEEDBACK, type);
        try {
          command.debug(user, type);
          assertTrue(user.receives(MessageChannel.DEBUG_FEEDBACK));
          chat.clear();
          PacketEventBus.dispatch(NativeFeedbackTestSupport.queueAcknowledgement(user, () -> {}));
          MutableEntityVelocityPacket velocity = WirePackets.createPlayPacket(Server.ENTITY_VELOCITY, protocol);
          velocity.setEntityId(2);
          velocity.setMotion(new Motion(0.1, 0.3, -0.2));
          assertEquals(List.of(velocity), PacketEventBus.dispatch(new PacketSendEvent(user, velocity)));
          velocity.setEntityId(1);
          var sent = PacketEventBus.dispatch(new PacketSendEvent(user, velocity));
          assertEquals(3, sent.size());
          assertSame(velocity, sent.get(1));
          if (protocol == 777) {
            var outside = assertInstanceOf(PingPacket.class, read(viewer.wire));
            PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, outside));
            assertTrue(chat.isEmpty());
            assertEquals(1, user.meta().movement().pendingVelocityPackets.get());
          }
          var first = NativeFeedbackTestSupport.acknowledgement(user, sent.get(0));
          var second = NativeFeedbackTestSupport.acknowledgement(user, sent.get(2));
          PacketEventBus.dispatch(first);
          assertTrue(chat.isEmpty());
          assertEquals(1, user.meta().movement().pendingVelocityPackets.get());
          int id = 0;
          Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
          if (protocol == 777) {
            tick.run();
            id = assertInstanceOf(EntitySpawnData.class, read(viewer.wire)).entityId();
            assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
            for (int i = 0; i < 4; i++) tick.run();
            String pending = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0].toPlainText();
            assertTrue(pending.contains("1 pending    Oldest #3"), pending);
            assertTrue(pending.contains("Outside → Before    RTT change"), pending);
            assertTrue(pending.contains("Before → After    Waiting for replies"), pending);
          }
          PacketEventBus.dispatch(second);
          assertTrue(first.isCancelled() && second.isCancelled());
          assertEquals(0, user.meta().movement().pendingVelocityPackets.get());
          assertEquals(1, chat.size());
          String summary = chat.get(0);
          assertTrue(summary.contains("Entity 1") && summary.contains("Motion "), summary);
          if (protocol == 777) {
            assertTrue(summary.contains("Outside #1 PING") && summary.contains("Before #2 PING") && summary.contains("After #3 PING"), summary);
            assertTrue(summary.contains("Outside → Before    RTT change") && summary.contains("Before → After    RTT change"), summary);
          } else {
            assertFalse(summary.contains("Outside"), summary);
            assertTrue(summary.contains("Before #1") && summary.contains("After #2"), summary);
          }
          assertTrue(summary.contains("RTT change") && summary.contains("Reply gap"), summary);
          if (protocol == 47) assertTrue(summary.contains("TRANSACTION"), summary);
          for (int i = 0; i < 10; i++) {
            PacketEventBus.dispatch(NativeFeedbackTestSupport.queueAcknowledgement(user, () -> {}));
          }
          if (protocol == 777) {
            for (int i = 0; i < 4; i++) tick.run();
            String text = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0].toPlainText();
            assertTrue(text.contains("ENTITY_VELOCITY") && text.contains("Before    #2") && text.contains("After    #3"), text);
            assertTrue(text.contains("Prior    #0") && text.contains("Next    #4") && text.contains("Next    #5"), text);
            assertTrue(text.contains("Outside    #1") && text.contains("Outside → Before    RTT change"), text);
            assertTrue(text.contains("#13 ") && text.contains("0 pending"), text);
          }
          assertNull(viewer.wire.readOutbound());
          var skipped = new PacketSendEvent(user, WirePackets.createPlayPacket(Server.EXPLOSION, protocol));
          Modules.feedback().doubleSynchronize(user, skipped, () -> {}, () -> {});
          PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, skipped.sendAfter().get(0)));
          PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, skipped.sendBefore().get(0)));
          assertEquals(2, chat.size());
          assertTrue(chat.get(1).contains("emulated") && chat.get(1).contains("RTT change unavailable"), chat.get(1));
          assertFalse(chat.get(1).contains("Reply gap"));
          assertFalse(chat.get(1).contains("Outside"));

          if (protocol == 777) {
            var lost = PacketEventBus.dispatch(new PacketSendEvent(user, velocity));
            var late = NativeFeedbackTestSupport.acknowledgement(user, (Packet) read(viewer.wire));
            PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, lost.get(0)));
            PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, lost.get(2)));
            PacketEventBus.dispatch(late);
            assertEquals(3, chat.size());
            assertTrue(chat.get(2).contains("Outside → Before    Missing reply    RTT change unavailable"), chat.get(2));
            assertTrue(chat.get(2).contains("Before → After    RTT change"), chat.get(2));
          }

          command.debug(user, type);
          assertFalse(user.receives(MessageChannel.DEBUG_FEEDBACK));
          if (protocol == 777) assertRemoved(viewer.wire, Set.of(id));
          chat.clear();
          var off = PacketEventBus.dispatch(new PacketSendEvent(user, velocity));
          if (protocol == 777) {
            var outside = assertInstanceOf(PingPacket.class, read(viewer.wire));
            PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, outside));
          }
          PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, off.get(0)));
          PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, off.get(2)));
          assertTrue(chat.isEmpty());
          assertNull(viewer.wire.readOutbound());
        } finally {
          renderer.disable();
        }
      }
    }
  }

  @Test
  void pingPanelGraphsRecentRepliesAndSummarizesTheLast4096() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var world = FakeWorldFactory.createWorld((method, args) -> null);
      var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        default -> null;
      });
      var session = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
        case "binding" -> viewer.binding;
        case "protocolVersion" -> 777;
        default -> null;
      });
      var user = debugUser(session, player, null);
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      var command = BaseStage.singletonInstance();
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "ping", "");
      try {
        command.debug(user, type);
        tick.run();
        var panel = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertEquals("text_display", panel.entityType().path());
        int id = panel.entityId();
        var metadata = assertInstanceOf(EntityMetadataEntries.class, read(viewer.wire));
        assertEquals(id, metadata.entityId());
        var fields = new HashMap<String, Object>();
        metadata.collectMetadata(777, panel.typeData(), (index, field, value, description) ->
          fields.put(field.name, field.name.equals("translation") || field.name.equals("scale") ? description.get() : value));
        assertTrue(fields.get("translation").toString().endsWith("-0.975, -0.4, -2.0"));
        assertTrue(fields.get("scale").toString().endsWith("0.2625, 0.2625, 0.2625"));
        assertEquals(1, fields.get("pos_rot_interpolation_duration"));
        assertEquals((byte) 0x08, fields.get("style_flags"));

        var missed = NativeFeedbackTestSupport.queueAcknowledgement(user, () -> {});
        var matched = NativeFeedbackTestSupport.queueAcknowledgement(user, () -> {});
        PacketEventBus.dispatch(matched);
        PacketEventBus.dispatch(missed);
        PacketEventBus.dispatch(new PacketReceiveEvent(user, matched.packet()));
        tick.run();
        String first = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0].toPlainText();
        assertTrue(first.contains("Distribution    1 reply\n"), first);

        for (int i = 0; i < 4096 - 32; i++) NativeFeedbackTestSupport.recordLatency(user, 2000);
        for (int i = 0; i < 25; i++) NativeFeedbackTestSupport.recordLatency(user, 0);
        for (long millis : new long[]{10, 25, 50, 100, 200, 500, 1050}) NativeFeedbackTestSupport.recordLatency(user, millis);
        user.meta().movement().setPosition(-1.5, 65, 2);
        tick.run();
        var moved = assertInstanceOf(EntityPositionUpdate.class, read(viewer.wire));
        assertEquals(id, moved.entityId());
        assertEquals(-1.5, moved.position().getX());
        tick.run();
        tick.run();
        assertNull(viewer.wire.readOutbound());
        tick.run();
        String[] rows = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, id))[0].toPlainText().split("\n");
        assertEquals("Latest 1050 ms    P95 2000 ms", rows[1]);
        assertTrue(rows[2].contains("0–1050 ms"));
        assertEquals("▄".repeat(29) + "███", rows[6]);
        assertEquals("Distribution    4096 replies", rows[7]);
        assertTrue(rows[8].endsWith("0–9 ms   25"));
        assertTrue(rows[9].endsWith("10–24 ms   1"));
        assertTrue(rows[10].endsWith("25–49 ms   1"));
        assertTrue(rows[11].endsWith("50–99 ms   1"));
        assertTrue(rows[12].endsWith("100–199 ms   1"));
        assertTrue(rows[13].endsWith("200–499 ms   1"));
        assertTrue(rows[14].endsWith("500+ ms   4066"));
        command.debug(user, type);
        assertRemoved(viewer.wire, Set.of(id));
        tick.run();
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void chunkMapFollowsClientFeedbackAndRecentersAcrossZero() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
        case "getMinHeight" -> -64;
        case "getMaxHeight" -> 320;
        default -> null;
      });
      var player = FakePlayerFactory.createPlayer((name, args) -> name.equals("getWorld") ? world : null);
      var user = debugUser(viewer, player, null);
      user.world().enterDimension("test", DimensionTypes.OVERWORLD, true);
      viewer.meta.protocol().setProtocolVersion(777);
      var movement = viewer.meta.movement();
      movement.setPosition(-0.25, -0.25, -16.25);
      var connection = viewer.meta.connection();
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      var command = BaseStage.singletonInstance();
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "chunks", "");
      try {
        command.debug(user, type);
        tick.run();
        var map = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertEquals("text_display", map.entityType().path());
        assertEquals(map.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        var legend = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertEquals("text_display", legend.entityType().path());
        assertEquals(legend.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        var center = Position.of(-8, -8, -24);
        var chunk = readChunkBorder(viewer.wire, center, -64, 320, 1.0 / 16);
        var section = readChunkBorder(viewer.wire, center, -16, 0, 1.0 / 8);
        tick.run();
        assertNull(viewer.wire.readOutbound());

        // Even a small step supplies an interpolation target. The text is still current.
        movement.setPosition(-0.24, -0.25, -16.25);
        tick.run();
        for (int id : new int[]{map.entityId(), legend.entityId()}) {
          var move = assertInstanceOf(EntityPositionUpdate.class, read(viewer.wire));
          assertEquals(id, move.entityId());
          assertEquals(-0.24, move.position().getX());
        }
        assertNull(viewer.wire.readOutbound());

        var north = PacketTerrain.pendingChunk(user, -1, -3);
        PacketTerrain.pendingChunk(user, 0, -2).run();
        tick.run();
        String[] rows = chunkMapRows(viewer.wire, map.entityId());
        assertEquals('▄', rows[16].charAt(16));
        assertEquals('┼', rows[17].charAt(16));
        assertEquals('█', rows[17].charAt(17));
        north.run();
        tick.run();
        assertEquals('█', chunkMapRows(viewer.wire, map.entityId())[16].charAt(16));
        user.world().unloadChunk(-1, -3);
        tick.run();
        assertEquals('▐', chunkMapRows(viewer.wire, map.entityId())[16].charAt(16));

        movement.setPosition(0.25, -0.25, -16.25);
        movement.setRotation(-90, 0);
        tick.run();
        for (int id : new int[]{map.entityId(), legend.entityId()}) {
          var move = assertInstanceOf(EntityPositionUpdate.class, read(viewer.wire));
          assertEquals(id, move.entityId());
          assertEquals(0.25, move.position().getX());
        }
        rows = chunkMapRows(viewer.wire, map.entityId());
        assertEquals('┼', rows[17].charAt(16));
        assertEquals('▐', rows[17].charAt(17));
        String readout = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, legend.entityId()))[0].toPlainText();
        assertTrue(readout.contains("Chunk 0, -2   Loaded\nLocal 0, 15   Facing east"), readout);
        assertDisplayMoves(viewer.wire, chunk, Position.of(8, -8, -24));
        assertDisplayMoves(viewer.wire, section, Position.of(8, -8, -24));

        movement.setPosition(0.25, 0, -16.25);
        tick.run();
        assertInstanceOf(EntityPositionUpdate.class, read(viewer.wire));
        assertInstanceOf(EntityPositionUpdate.class, read(viewer.wire));
        assertDisplayMoves(viewer.wire, chunk, Position.of(8, 8, -24));
        // The column still spans the world limits after its display origins move up.
        for (int i = 0; i < 12; i++) assertTrue(chunk.contains(assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId()));
        assertDisplayMoves(viewer.wire, section, Position.of(8, 8, -24));
        assertNull(viewer.wire.readOutbound());

        command.debug(user, type);
        var all = new HashSet<>(Set.of(map.entityId(), legend.entityId()));
        all.addAll(chunk);
        all.addAll(section);
        assertRemoved(viewer.wire, all);
        tick.run();
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  private static Set<Integer> readChunkBorder(EmbeddedChannel wire, Position center, int bottom, int top, double thickness) {
    Set<Integer> ids = new HashSet<>();
    for (int edge = 0; edge < 12; edge++) {
      var spawn = assertInstanceOf(EntitySpawnData.class, read(wire));
      assertEquals("block_display", spawn.entityType().path());
      assertEquals(center, spawn.position());
      assertTrue(ids.add(spawn.entityId()));
      if (edge % 3 == 1) {
        double x = edge < 6 ? -8 : 8, z = edge % 6 == 1 ? -8 : 8;
        assertStroke(wire, spawn.entityId(), new RawVector3d(x, bottom - center.getY() - thickness / 2, z),
          new RawVector3d(x, top - center.getY() + thickness / 2, z));
      } else {
        assertEquals(spawn.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(wire)).entityId());
      }
    }
    return ids;
  }

  private static void assertDisplayMoves(EmbeddedChannel wire, Set<Integer> ids, Position target) {
    Set<Integer> remaining = new HashSet<>(ids);
    for (int i = 0; i < ids.size(); i++) {
      var move = assertInstanceOf(EntityPositionUpdate.class, read(wire));
      assertTrue(remaining.remove(move.entityId()));
      assertEquals(target, move.position());
    }
  }

  private static String[] chunkMapRows(EmbeddedChannel wire, int mapId) {
    String[] rows = ComponentSerializer.parse(readInspectionTextUpdate(wire, mapId))[0].toPlainText().split("\n");
    assertEquals(34, rows.length);
    for (int i = 1; i < rows.length; i++) assertEquals(33, rows[i].length());
    return rows;
  }

  @Test
  void textPanelsRequireADisplayCapableClient() throws Exception {
    try (var viewer = new Viewer(761)) {
      var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
      BaseStage.singletonInstance().debug(user, BaseStage.DebugType.CHUNKS);
      assertFalse(user.receives(MessageChannel.DEBUG_CHUNKS));
      BaseStage.singletonInstance().debug(user, BaseStage.DebugType.PING);
      assertFalse(user.receives(MessageChannel.DEBUG_PING));
      BaseStage.singletonInstance().debug(user, BaseStage.DebugType.PACKETS, PacketTrafficSort.COUNT);
      assertFalse(user.receives(MessageChannel.DEBUG_PACKETS));
      assertNull(viewer.wire.readOutbound());
    }
  }

  @Test
  void hitRayCommandDrawsTheLatestInteractionRayAndRetiresIt() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var player = FakePlayerFactory.createPlayer((name, args) -> null);
      var user = debugUser(viewer, player, MockFullBlockStaticPlane.createWithHorizontalPlaneAt(63));
      var previous = new PositionAndRotation(2, 64, 0.5, 0, 90);
      var current = new PositionAndRotation(3, 64, 0.5, 0, 90);
      var command = BaseStage.singletonInstance();
      Runnable trace = () -> assertEquals(new BlockPosition(2, 63, 0),
        Raytracing.blockRayTrace(user, current, previous, 4.5, 1.5, 0.5f).getBlockPos());
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      UserRepository.manuallyRegisterUser(player, user);
      try {
        trace.run();
        tick.run();
        assertNull(viewer.wire.readOutbound());
        command.debug(user, BaseStage.DebugType.HITRAY);
        Raytracing.blockRayTrace(user, previous, previous, 3.0, 1.5, 1.0f);
        trace.run();
        tick.run();
        var ray = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertEquals("block_display", ray.entityType().path());
        assertEquals(Position.of(2.5, 65.5, 0.5), ray.position());
        assertDownwardRay(viewer.wire, ray.entityId(), 4.5);
        assertNull(viewer.wire.readOutbound());

        trace.run();
        tick.run();
        assertNull(viewer.wire.readOutbound());
        Raytracing.blockRayTrace(user, current, current, 3.0, 1.5, 1.0f);
        tick.run();
        var move = assertInstanceOf(EntityPositionUpdate.class, read(viewer.wire));
        assertEquals(ray.entityId(), move.entityId());
        assertEquals(Position.of(3, 65.5, 0.5), move.position());
        assertDownwardRay(viewer.wire, ray.entityId(), 3);
        for (int i = 0; i < 20; i++) tick.run();
        assertRemoved(viewer.wire, Set.of(ray.entityId()));

        trace.run();
        tick.run();
        var next = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        command.debug(user, BaseStage.DebugType.HITRAY);
        assertRemoved(viewer.wire, Set.of(next.entityId()));
      } finally {
        UserRepository.unregisterUser(player);
        renderer.disable();
      }
    }
  }

  private static void assertDownwardRay(EmbeddedChannel wire, int entityId, double reach) {
    ByteBuf packet = wire.readOutbound();
    assertNotNull(packet);
    try {
      VARINT.decode(packet);
      assertEquals(entityId, VARINT.decode(packet));
      float width = 1f / 64;
      var fields = new HashSet<Integer>();
      int index;
      while ((index = packet.readUnsignedByte()) != 255) {
        fields.add(index);
        VARINT.decode(packet);
        switch (index) {
          case 11 -> assertArrayEquals(new double[]{-width / 2, -reach, -width / 2},
            new double[]{packet.readFloat(), packet.readFloat(), packet.readFloat()}, 1e-5);
          case 12 -> assertArrayEquals(new double[]{width, reach, width},
            new double[]{packet.readFloat(), packet.readFloat(), packet.readFloat()}, 1e-5);
          case 13 -> assertArrayEquals(new double[]{0, 0, 0, 1},
            new double[]{packet.readFloat(), packet.readFloat(), packet.readFloat(), packet.readFloat()}, 1e-5);
          case 16, 23 -> VARINT.decode(packet); // Brightness and block state
          default -> fail("Unexpected ray metadata " + index);
        }
      }
      assertEquals(Set.of(11, 12, 13, 16, 23), fields);
    } finally {
      packet.release();
    }
  }

  @Test
  void boxParticlesUseTheViewersRegistryAndPacketLayoutOnEveryProtocol() throws Exception {
    var box = new BoundingBox(-2.5, 65, 1.25, -1.5, 65.5, 2.25);
    for (int protocol : Blocks.supportedProtocolVersions()) {
      try (var viewer = new Viewer(protocol)) {
        DebugBoxRenderer.particles(viewer.user, box);
        assertHappyVillagerCorners(viewer, box);
        assertNull(viewer.wire.readOutbound());
      }
    }
  }

  private static void assertHappyVillagerCorners(Viewer viewer, BoundingBox box) {
    var corners = new HashSet<Position>();
    for (int i = 0; i < 8; i++) {
      corners.add(readHappyVillager(viewer));
    }
    assertEquals(Set.copyOf(box.vertices()), corners);
  }

  private static Position readHappyVillager(Viewer viewer) {
    int protocol = viewer.user.protocolVersion();
    ByteBuf packet = viewer.wire.readOutbound();
    assertNotNull(packet, "Missing particle on protocol " + protocol);
    try {
      assertEquals(PacketTypeRegistries.clientbound().idOf(PLAY, Server.WORLD_PARTICLES, protocol), VARINT.decode(packet));
      int expectedId = switch (protocol) {
        case 393, 401, 404 -> 24;
        case 477, 480, 485, 490, 498, 573, 575, 578 -> 28;
        case 735, 736, 751, 753, 754 -> 30;
        case 755, 756 -> 32;
        case 757, 758 -> 31;
        case 759, 760, 761 -> 35;
        case 762, 765 -> 38;
        case 763, 764 -> 36;
        case 766, 767, 768 -> 40;
        case 769 -> 41;
        case 770, 771, 772 -> 42;
        case 773, 774, 775 -> 43;
        case 776 -> 50;
        case 777 -> 53;
        case 778, 779 -> 54;
        default -> 21;
      };
      if (protocol == 5) {
        assertEquals("happyVillager", VARINT_STRING.decode(packet));
      } else {
        if (protocol < 759) {
          assertEquals(expectedId, packet.readInt());
        } else if (protocol <= 765 || protocol >= 777) {
          assertEquals(expectedId, VARINT.decode(packet));
        }
        assertFalse(packet.readBoolean());
        if (protocol >= 769) {
          assertFalse(packet.readBoolean());
        }
      }
      Position position = protocol < 573 ? Position.of(packet.readFloat(), packet.readFloat(), packet.readFloat())
        : Position.STREAM_CODEC.decode(packet);
      for (int axis = 0; axis < 3; axis++) {
        assertEquals(0f, packet.readFloat());
      }
      if (protocol >= 777) {
        for (int axis = 0; axis < 3; axis++) {
          assertEquals(1f, packet.readFloat());
        }
        assertEquals(1, VARINT.decode(packet));
        assertEquals(0, VARINT.decode(packet));
      } else {
        assertEquals(1f, packet.readFloat());
        assertEquals(1, packet.readInt());
        if (protocol >= 766) {
          assertEquals(expectedId, VARINT.decode(packet));
        }
      }
      assertFalse(packet.isReadable(), "Trailing bytes on protocol " + protocol);
      return position;
    } finally {
      packet.release();
    }
  }

  @Test
  void hitRayKeepsTheTenParticleSamplesBeforeDisplayEntities() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(761)) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
      try {
        BaseStage.singletonInstance().debug(user, BaseStage.DebugType.HITRAY);
        renderer.showHitRay(user, new RawVector3d(1, 2, 3), new RawVector3d(1, 2, 8));
        for (int i = 0; i < 10; i++) {
          assertEquals(Position.of(1, 2, 3 + i * 0.5), readHappyVillager(viewer));
        }
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void entityCommandFollowsTheNearestVisibleTrackedHitbox() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(renderer);
      renderer.enable();
      var unloaded = new HashSet<Integer>();
      var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
        case "getMinHeight" -> -64;
        case "getMaxHeight" -> 320;
        case "isChunkLoaded" -> !unloaded.contains(args[1]);
        default -> null;
      });
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "getEntityId" -> 99;
        default -> null;
      });
      var walls = new HashSet<BlockPosition>();
      var cache = new BlockView() {
        @Override
        public boolean isChunkLoaded(int x, int z) {
          return !unloaded.contains(z);
        }

        @Override
        public BlockShape outlineShapeAt(int x, int y, int z) {
          assertFalse(unloaded.contains(z >> 4));
          return walls.contains(new BlockPosition(x, y, z)) ? BlockShapes.cubeAt(x, y, z) : BlockShapes.emptyShape();
        }
      };
      var user = debugUser(viewer, player, cache);
      viewer.meta.protocol().setProtocolVersion(777);
      viewer.meta.movement().setPosition(0.5, 64, 14.5);
      viewer.meta.movement().setRotation(0, 0);
      trackedEntity(viewer, 99, 14.5); // The viewer's own hitbox encloses the eye.
      var far = trackedEntity(viewer, 1, 17);
      setDebugFlags(user, far, (byte) 32);
      trackedEntity(viewer, 2, 15.5);
      Runnable tick = () -> PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
      Runnable sample = () -> { tick.run(); tick.run(); };
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "entity", "");
      var command = BaseStage.singletonInstance();
      try {
        command.debug(user, type);
        sample.run();
        Set<Integer> ids = readDisplayIds(viewer.wire);
        var label = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertEquals("text_display", label.entityType().path());
        assertEquals(15.5, label.position().getZ());
        ids.add(label.entityId());
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        sample.run();
        assertNull(viewer.wire.readOutbound());

        viewer.meta.connection().removeClientEntity(viewer.meta.connection().clientEntityById(2));
        sample.run();
        var moved = new HashSet<Integer>();
        for (int i = 0; i < ids.size(); i++) moved.add(assertInstanceOf(EntityPositionUpdate.class, read(viewer.wire)).entityId());
        assertEquals(ids, moved);
        ByteBuf update = viewer.wire.readOutbound();
        try {
          VARINT.decode(update);
          assertEquals(label.entityId(), VARINT.decode(update));
          assertEquals(23, update.readUnsignedByte());
          assertEquals(5, VARINT.decode(update));
          var component = ComponentSerializer.parse(ChatComponent.NBT_CODEC.decode(update).json())[0];
          var title = component.getExtra().get(0);
          assertEquals("Zombie", title.toPlainText());
          assertEquals(ChatColor.AQUA, title.getColor());
          assertTrue(title.isBold());
          String text = component.toPlainText();
          for (String value : List.of("Zombie #1", "2.20 blocks", "Position 0.50, 64.00, 17.00", "Hitbox 0.60 × 1.95 × 0.60", "Metadata (1)\n#0 flags (byte) = 32 [invisible]")) {
            assertTrue(text.contains(value), text);
          }
        } finally {
          update.release();
        }

        walls.add(new BlockPosition(0, 65, 15));
        sample.run();
        assertRemoved(viewer.wire, ids);
        walls.clear();
        unloaded.add(1);
        sample.run();
        assertNull(viewer.wire.readOutbound());
        unloaded.clear();
        far.setPosition(0.5, 64, 18);
        sample.run();
        assertNull(viewer.wire.readOutbound());
        far.setPosition(0.5, 64, 14.5);
        sample.run();
        ids = readDisplayIds(viewer.wire);
        ids.add(assertInstanceOf(EntitySpawnData.class, read(viewer.wire)).entityId());
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        command.debug(user, type);
        assertRemoved(viewer.wire, ids);
      } finally {
        renderer.disable();
      }
    }
  }

  private static Entity trackedEntity(Viewer viewer, int id, double z) {
    var type = new EntityTypeData("Zombie", HitboxSize.of(0.6f, 1.95f), 154, true, 11);
    var entity = new Entity(id, type, false);
    entity.setPosition(0.5, 64, z);
    viewer.meta.connection().enterEntity(entity);
    return entity;
  }

  private static void setDebugFlags(User user, Entity entity, byte flags) {
    MutableEntityMetadataPacket packet = WirePackets.createPlayPacket(ENTITY_METADATA, user.protocolVersion());
    packet.setEntityId(entity.entityId());
    packet.setEntityFlags(flags);
    new EntityTracker().collectEntityMetadata(user, (EntityMetadataEntries) packet);
  }

  @Test
  void olderClientShowsEntityCornersAndReportsEachAcquisitionOnce() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(761)) {
      var player = FakePlayerFactory.createPlayer((name, args) -> name.equals("getEntityId") ? 99 : null);
      var messages = new ArrayList<String>();
      var user = debugUser(viewer.user, player, BlockView.EMPTY, messages::add);
      viewer.meta.protocol().setProtocolVersion(761);
      viewer.meta.movement().setPosition(0.5, 64, 0.5);
      viewer.meta.movement().setRotation(0, 0);
      var target = trackedEntity(viewer, 7, 2);
      var overlay = new EntityInspectionOverlay();
      Runnable sample = () -> {
        for (int i = 0; i < 4; i++) {
          overlay.update(user, count -> fail("Legacy client allocated a display"), ids -> fail());
        }
      };
      sample.run();
      assertHappyVillagerCorners(viewer, target.boundingBox());
      target.setPosition(0.5, 64, 2.5);
      sample.run();
      assertHappyVillagerCorners(viewer, target.boundingBox());
      assertEquals(1, messages.size());
      assertTrue(messages.get(0).contains("Zombie #7"));
      setDebugFlags(user, target, (byte) 1);
      sample.run();
      assertEquals(2, messages.size());
      assertTrue(messages.get(1).contains("#0 flags (byte) = 1 [on fire]"));
      setDebugFlags(user, target, (byte) 1);
      sample.run();
      assertEquals(2, messages.size());
      viewer.meta.movement().setRotation(180, 0);
      sample.run();
      viewer.meta.movement().setRotation(0, 0);
      sample.run();
      assertEquals(3, messages.size());
      assertNull(viewer.wire.readOutbound());
    }
  }

  @Test
  void inventorySlotsUsePersonalMenuIndicesAtTheClientGuiCoordinates() {
    var positions = InventoryLayout.CELLS.stream().collect(Collectors.toMap(cell -> cell.slot, cell -> List.of(cell.x, cell.y)));
    assertEquals(47, positions.size());
    for (int slot = -1; slot <= 45; slot++) assertTrue(positions.containsKey(slot), "Missing slot " + slot);
    assertEquals(List.of(154, 28), positions.get(0)); // Crafting result
    assertEquals(List.of(98, 18), positions.get(1));
    assertEquals(List.of(116, 36), positions.get(4));
    assertEquals(List.of(8, 8), positions.get(5)); // Helmet
    assertEquals(List.of(8, 62), positions.get(8)); // Boots
    assertEquals(List.of(77, 62), positions.get(45)); // Offhand
    assertEquals(List.of(8, 84), positions.get(9));
    assertEquals(List.of(152, 120), positions.get(35));
    assertEquals(List.of(8, 142), positions.get(36));
    assertEquals(List.of(152, 142), positions.get(44));
    assertEquals(List.of(154, 62), positions.get(-1)); // Carried stack
  }

  @Test
  void inventoryCommandTogglesAcknowledgedSlotPreviewOnEachSneakPress() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(renderer);
      modules.linker.linkSubscriptionsIn(new MovementDispatcher());
      renderer.enable();
      var player = FakePlayerFactory.createPlayer();
      var user = debugUser(viewer, player, null);
      viewer.meta.protocol().setProtocolVersion(777);
      var inventory = viewer.meta.inventory().playerInventory();
      var stack = new ItemStack(MinecraftKey.withDefaultNamespace("diamond"), 1, 777);
      var ack = inventory.update(777, 0, false, Map.of(36, stack), true, null);
      var command = BaseStage.singletonInstance();
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "inventory", "");
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      try {
        sneakInput(user, true);
        command.debug(user, type);
        sneakInput(user, true);
        tick.run();
        assertNull(viewer.wire.readOutbound());
        sneakInput(user, false);
        sneakInput(user, true);
        tick.run();
        var live = readInventoryDisplays(viewer.wire, 777);
        int anchor = assertInventoryMount(viewer.wire, 777, live.keySet());
        assertTrue(Collections.frequency(live.values(), "text_display") >= 48); // Panel, menu slots and cursor
        assertFalse(live.containsValue("item_display")); // Only tracked stacks spawn item displays.

        sneakInput(user, true);
        sneakInput(user, false);
        assertNull(viewer.wire.readOutbound());
        ack.run();
        tick.run();
        tick.run();
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)); // known empty cursor
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)); // known hotbar slot
        var single = readInventoryDisplays(viewer.wire, 777);
        assertEquals(List.of("item_display"), new ArrayList<>(single.values()));
        live.putAll(single);
        assertEquals(anchor, assertInventoryMount(viewer.wire, 777, live.keySet()));
        tick.run();
        tick.run();
        assertNull(viewer.wire.readOutbound());
        inventory.selectHotbarSlot(1);
        tick.run();
        tick.run();
        assertTrue(live.containsKey(assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId()));
        assertNull(viewer.wire.readOutbound());

        stack.setAmount(2);
        inventory.update(777, 0, false, Map.of(36, stack), false, null).run();
        tick.run();
        tick.run();
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        var count = readInventoryDisplays(viewer.wire, 777);
        assertEquals(List.of("text_display"), new ArrayList<>(count.values()));

        var movingParts = new HashSet<>(live.keySet());
        movingParts.addAll(count.keySet());
        assertEquals(anchor, assertInventoryMount(viewer.wire, 777, movingParts));
        var movement = viewer.meta.movement();
        var start = movement.position();
        for (var next : List.of(start.add(0.01, 0, 0), start.add(0.02, 0.42, 0.25), start.add(32, 8, -32), start)) {
          movement.setPosition(next.getX(), next.getY(), next.getZ());
          tick.run();
          assertDisplayMoves(viewer.wire, Set.of(anchor), next.add(0, movement.eyeHeight(), 0));
          assertNull(viewer.wire.readOutbound());
        }

        var bow = new ItemStack(MinecraftKey.withDefaultNamespace("bow"), 1, 777);
        var damage = MinecraftKey.withDefaultNamespace("damage");
        bow.setComponents(ItemComponentPatch.EMPTY.with(damage, ItemComponentValue.of(192)));
        inventory.update(777, 0, false, Map.of(36, bow), false, null).run();
        tick.run();
        tick.run();
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)); // bow replaces the diamond stack
        var track = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        float trackWidth = readDurabilityWidth(viewer.wire, track.entityId(), 0xff000000);
        var fill = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        float halfWidth = readDurabilityWidth(viewer.wire, fill.entityId(), 0xffebff00);
        assertEquals(7f / 13, halfWidth / trackWidth, 0.0001);
        var removedCount = assertInstanceOf(EntityDestroyPacket.class, read(viewer.wire));
        assertArrayEquals(new int[]{count.keySet().iterator().next()}, removedCount.entityIds());
        movingParts.removeAll(count.keySet());
        movingParts.add(track.entityId());
        movingParts.add(fill.entityId());
        assertEquals(anchor, assertInventoryMount(viewer.wire, 777, movingParts));

        bow.setComponents(ItemComponentPatch.EMPTY.with(damage, ItemComponentValue.of(320)));
        inventory.update(777, 0, false, Map.of(36, bow), false, null).run();
        tick.run();
        tick.run();
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        assertEquals(2f / 13, readDurabilityWidth(viewer.wire, fill.entityId(), 0xffff4e00) / trackWidth, 0.0001);
        assertNull(viewer.wire.readOutbound());
        bow.setComponents(ItemComponentPatch.EMPTY);
        inventory.update(777, 0, false, Map.of(36, bow), false, null).run();
        tick.run();
        tick.run();
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        assertRemoved(viewer.wire, Set.of(track.entityId(), fill.entityId()));

        inventory.update(777, 0, false, Collections.singletonMap(36, null), false, null).run();
        tick.run();
        tick.run();
        assertRemoved(viewer.wire, single.keySet());
        live.keySet().removeAll(single.keySet());
        sneakInput(user, true);
        assertRemoved(viewer.wire, live.keySet());
        sneakInput(user, true);
        sneakInput(user, false);
        tick.run();
        assertNull(viewer.wire.readOutbound());
        sneakInput(user, true);
        tick.run();
        live = readInventoryDisplays(viewer.wire, 777);
        assertInventoryMount(viewer.wire, 777, live.keySet());
        command.debug(user, type);
        assertRemoved(viewer.wire, live.keySet());
        tick.run();
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  private static void sneakInput(User user, boolean pressed) {
    MutablePlayerInputPacket packet = WirePackets.createPlayPacket(PLAYER_INPUT, user.protocolVersion());
    packet.setInput(new Input(false, false, false, false, false, pressed, false));
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
  }

  @Test
  void legacySneakCommandsToggleInventoryBetweenMovementPackets() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(762)) {
      viewer.meta.protocol().setProtocolVersion(762);
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(new MovementDispatcher());
      renderer.enable();
      var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
      try {
        BaseStage.singletonInstance().debug(user, BaseStage.DebugType.INVENTORY);
        MutablePlayerActionPacket action = WirePackets.createPlayPacket(ENTITY_ACTION_IN, 762);
        Runnable send = () -> PacketEventBus.dispatch(new PacketReceiveEvent(user, action));
        action.setPlayerAction(PlayerAction.PRESS_SHIFT_KEY);
        send.run();
        var displays = readInventoryDisplays(viewer.wire, 762);
        assertTrue(displays.size() >= InventoryLayout.CELLS.size());
        assertInventoryMount(viewer.wire, 762, displays.keySet());
        send.run();
        action.setPlayerAction(PlayerAction.RELEASE_SHIFT_KEY);
        send.run();
        assertNull(viewer.wire.readOutbound());
        action.setPlayerAction(PlayerAction.PRESS_SHIFT_KEY);
        send.run();
        ByteBuf packet = viewer.wire.readOutbound();
        try {
          var destroy = assertInstanceOf(EntityDestroyPacket.class, WirePackets.decodePacket(CLIENTBOUND, PLAY, 762, packet));
          assertEquals(displays.size(), destroy.entityCount());
        } finally {
          packet.release();
        }
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  private static float readDurabilityWidth(EmbeddedChannel wire, int id, int color) {
    ByteBuf packet = wire.readOutbound();
    try {
      VARINT.decode(packet);
      assertEquals(id, VARINT.decode(packet));
      float width = 0, depth = 0;
      int index;
      while ((index = packet.readUnsignedByte()) != 255) {
        VARINT.decode(packet);
        switch (index) {
          case 10 -> assertEquals(1, VARINT.decode(packet)); // One tick of position interpolation
          case 11 -> depth = -(float) RawVector3d.FLOAT_STREAM_CODEC.decode(packet).z();
          case 12 -> width = (float) RawVector3d.FLOAT_STREAM_CODEC.decode(packet).x();
          case 15 -> packet.readByte();
          case 16 -> VARINT.decode(packet);
          case 23 -> assertEquals("\" \"", ChatComponent.NBT_CODEC.decode(packet).json());
          case 25 -> assertEquals(color, VARINT.decode(packet));
          default -> fail("Unexpected bar metadata " + index);
        }
      }
      assertTrue(width > 0 && depth > 0);
      return width / depth; // Compare screen widths across the two billboard layers.
    } finally {
      packet.release();
    }
  }

  private static Map<Integer, String> readInventoryDisplays(EmbeddedChannel wire, int protocol) {
    Map<Integer, String> displays = new HashMap<>();
    while (wire.outboundMessages().size() > 1) { // The passenger list follows all spawns.
      var spawn = assertInstanceOf(EntitySpawnData.class, read(wire, protocol));
      assertNull(displays.put(spawn.entityId(), spawn.entityType().path()));
      assertEquals(spawn.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(wire, protocol)).entityId());
    }
    return displays;
  }

  private static int assertInventoryMount(EmbeddedChannel wire, int protocol, Set<Integer> displays) {
    var mount = assertInstanceOf(MountEntityPacket.class, read(wire, protocol));
    var passengers = new HashSet<>(displays);
    assertTrue(passengers.remove(mount.entityId()));
    assertEquals(passengers.size(), mount.passengerCount());
    for (int id : mount.passengerIds()) assertTrue(passengers.remove(id));
    return mount.entityId();
  }

  @Test
  void olderClientShowsCornersAndReportsTheBlockStateOnce() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(761)) {
      var cells = new HashMap<BlockPosition, BlockState>();
      cells.put(new BlockPosition(1, 65, 15), Blocks.get(Material.ICE).defaultBlockState());
      var cache = new BlockView() {
        @Override
        public boolean isChunkLoaded(int x, int z) {
          return z == 0;
        }

        @Override
        public BlockState stateAt(int x, int y, int z) {
          assertTrue(z < 16, "Inspector crossed into an unloaded chunk");
          return cells.getOrDefault(new BlockPosition(x, y, z), Blocks.AIR.defaultBlockState());
        }

        @Override
        public BlockShape collisionShapeAt(int x, int y, int z) {
          return stateAt(x, y, z).isAir() ? BlockShapes.emptyShape() : BlockShapes.cubeAt(x, y, z);
        }

        @Override
        public boolean hasSequencedPrediction(int x, int y, int z) {
          return true;
        }

        @Override
        public boolean hasPrediction(int x, int y, int z) {
          return true;
        }
      };
      var messages = new ArrayList<String>();
      var user = debugUser(viewer.user, FakePlayerFactory.createPlayer(), cache, messages::add);
      viewer.meta.protocol().setProtocolVersion(761);
      viewer.meta.movement().setPosition(1.5, 64, 13.5);
      viewer.meta.movement().setRotation(0, 0);
      var overlay = new BlockInspectionOverlay();
      Runnable sample = () -> overlay.update(user, count -> fail("Legacy client allocated a display"), ids -> assertEquals(0, ids.length));
      for (int i = 0; i < 5; i++) {
        sample.run();
      }
      assertHappyVillagerCorners(viewer, new BoundingBox(1, 65, 15, 2, 66, 16));
      assertEquals(1, messages.size());
      String info = messages.get(0);
      assertFalse(info.contains("·"), info);
      for (String value : List.of("Ice", "State index 0", "1, 65, 15", "north face", "Collision + selection   1 box",
        "Dry", "Slip 0.98", "client prediction + override")) {
        assertTrue(info.contains(value), info);
      }
      cells.clear();
      for (int i = 0; i < 4; i++) {
        sample.run();
      }
      assertEquals(1, messages.size());
      assertNull(viewer.wire.readOutbound());
    }
  }

  @Test
  void blockLegendUsesTheViewersSpriteAtlasAndIdentifiesSharedBoxes() {
    var hit = new MovingObjectPosition(new RawVector3d(0.5, 1, 0.5), Direction.UP, BlockPosition.ORIGIN);
    var water = Fluids.WATER_SOURCE;
    for (int protocol : List.of(762, 772, 773, 774)) {
      var stone = Blocks.forProtocol(protocol).get(Material.STONE).defaultBlockState();
      var text = new BlockInspectionText(protocol, stone, hit, Position.of(0.5, 2, 0.5));
      text.shapes(2, 3, 1);
      text.fluid(water, true);
      text.details(stone, hit);
      String json = text.component().json();
      assertFalse(json.contains("·"), json);
      assertTrue(json.contains("Selection   3 boxes (2 shared)"));
      assertTrue(json.contains("Water source"));
      assertEquals(protocol >= 773, json.contains("block/cyan_concrete"));
      assertEquals(protocol >= 773, json.contains("item/water_bucket"));
      assertEquals(protocol >= 774, json.contains("minecraft:items"));
    }
  }

  @Test
  void fakeGhostBlockSilentlyChangesOnlyTheTargetedBlockForTheViewer() throws Exception {
    var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
      case "getMinHeight" -> 0;
      case "getMaxHeight" -> 256;
      case "isChunkLoaded" -> true;
      default -> null;
    });
    var player = FakePlayerFactory.createPlayer((name, args) -> name.equals("getWorld") ? world : null);
    var cache = MockFullBlockStaticPlane.createWithHorizontalPlaneAt(63);
    var renderer = new DebugBoxRenderer();
    renderer.enable();
    var events = new ArrayList<Packet>();
    var listener = PacketEventBus.addListener(event -> events.add(event.packet()), Server.BLOCK_CHANGE);
    try (var modules = new NativeFeedbackTestSupport(); var other = new Viewer()) {
      for (int protocol : List.of(47, 777)) {
        try (var viewer = new Viewer(protocol)) {
          var messages = new ArrayList<String>();
          var user = debugUser(viewer.user, player, cache, messages::add);
          var boundUser = Binding.class.getDeclaredField("user");
          boundUser.setAccessible(true);
          boundUser.set(viewer.binding, user);
          viewer.meta.protocol().setProtocolVersion(protocol);
          viewer.meta.movement().setPosition(2.5, 64, 3.5);
          viewer.meta.movement().setRotation(0, 90);

          renderer.showFakeGhostBlock(user);
          var packet = assertInstanceOf(SingleBlockChangePacket.class, read(viewer.wire, protocol));
          assertEquals(new BlockPosition(2, 63, 3), packet.blockPosition());
          var material = Blocks.forProtocol(protocol).stateById(packet.blockUpdate().stateId()).material();
          assertFalse(material.isAir());
          assertNotEquals(cache.typeAt(packet.blockPosition()).name(), material.name());
          assertTrue(events.isEmpty());
          assertTrue(messages.isEmpty());
          assertNull(viewer.wire.readOutbound());
          assertNull(other.wire.readOutbound());

          viewer.meta.movement().setRotation(0, -90);
          renderer.showFakeGhostBlock(user);
          assertNull(viewer.wire.readOutbound());
          assertEquals(List.of(Language.ENGLISH.text("ghostblock.miss")), messages);

          // Check that the same packet sent normally reaches the listener.
          assertTrue(viewer.binding.send(packet).isSuccess());
          assertEquals(1, events.size());
          events.clear();
        }
      }
    } finally {
      PacketEventBus.removeListener(listener);
      renderer.disable();
    }
  }

  @Test
  void blockCheckUsesClientIdsAndParticlesOnEveryProtocolBeforeDisplays() throws Exception {
    try (var modules = new NativeFeedbackTestSupport()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      try {
        for (int protocol : Blocks.supportedProtocolVersions()) {
          if (protocol < 762) {
            checkParticlePreview(renderer, protocol);
          }
        }
      } finally {
        renderer.disable();
      }
    }
  }

  private static void checkParticlePreview(DebugBoxRenderer renderer, int protocol) throws Exception {
    try (var viewer = new Viewer(protocol)) {
      var messages = new ArrayList<String>();
      var user = debugUser(viewer.user, FakePlayerFactory.createPlayer(), null, messages::add);
      viewer.meta.protocol().setProtocolVersion(protocol);
      viewer.meta.movement().setPosition(-1.5, 64, 0.5);
      viewer.meta.movement().setRotation(0, 0);
      var anchor = new BlockPosition(-2, 65, 3);
      viewer.wire.freezeTime();
      Runnable tick = () -> {
        viewer.wire.advanceTimeBy(50, TimeUnit.MILLISECONDS);
        viewer.wire.runScheduledPendingTasks();
      };
      renderer.toggleBlockCheck(user, null, 1);
      assertBlockChange(viewer.wire, protocol, anchor, 0);
      assertBlockReadout(viewer.wire, protocol, messages, "#0  AIR");

      renderer.onOverlayTick(user, WirePackets.createPlayPacket(FLYING, protocol));
      assertNull(viewer.wire.readOutbound());
      tick.run();
      int stoneId = protocol < 393 ? 16 : 1;
      assertBlockChange(viewer.wire, protocol, anchor, stoneId);
      assertStationaryCorners(viewer.wire, protocol, new BoundingBox(-2, 65, 3, -1, 66, 4));
      assertBlockReadout(viewer.wire, protocol, messages, "#" + stoneId + "  STONE");
      // Changing material with identical geometry should not stack another set of sprites.
      tick.run();
      int next = protocol == 5 ? 32 : stoneId + 1;
      assertBlockChange(viewer.wire, protocol, anchor, next);
      assertBlockReadout(viewer.wire, protocol, messages, "#" + next + "  " + (protocol == 5 ? "GRASS_BLOCK" : "GRANITE"));

      renderer.toggleBlockCheck(user, null, 1);
      assertBlockChange(viewer.wire, protocol, anchor, 0);
      if (protocol >= 47) {
        var cleared = assertInstanceOf(OutboundChat.class, read(viewer.wire, protocol));
        assertTrue(cleared.isActionBar());
        assertEquals("", ChatColor.stripColor(cleared.message().legacyText()));
      }
      tick.run();
      assertNull(viewer.wire.readOutbound());
    }
  }

  private static void assertStationaryCorners(EmbeddedChannel wire, int protocol, BoundingBox box) {
    var corners = new HashSet<Position>();
    int packetId = PacketTypeRegistries.clientbound().idOf(PLAY, Server.WORLD_PARTICLES, protocol);
    for (int i = 0; i < 8; i++) {
      ByteBuf packet = wire.readOutbound();
      assertNotNull(packet, "Missing corner on protocol " + protocol);
      try {
        assertEquals(packetId, VARINT.decode(packet));
        if (protocol == 5) {
          assertEquals("largeexplode", VARINT_STRING.decode(packet));
        } else {
          int particleId = protocol >= 759 ? VARINT.decode(packet) : packet.readInt();
          int expectedId = switch (protocol) {
            case 393, 401, 404 -> 19;
            case 755, 756 -> 24;
            case 757, 758, 759, 760, 761 -> 23;
            default -> protocol < 393 ? 1 : 22;
          };
          assertEquals(expectedId, particleId, "Explosion sprite on protocol " + protocol);
          assertFalse(packet.readBoolean());
        }
        corners.add(protocol < 573 ? new Position(packet.readFloat(), packet.readFloat(), packet.readFloat())
          : Position.STREAM_CODEC.decode(packet));
        float offsetX = packet.readFloat();
        assertEquals(0f, packet.readFloat());
        assertEquals(0f, packet.readFloat());
        float speed = packet.readFloat();
        assertEquals(1f / 32, 2f - speed * offsetX, "Sprite half-width");
        assertEquals(0, packet.readInt(), "A positive count randomizes the position and size");
        assertFalse(packet.isReadable());
      } finally {
        packet.release();
      }
    }
    assertEquals(Set.copyOf(box.vertices()), corners, "Protocol " + protocol);
  }

  @Test
  void blockCheckRefreshesTheSameHalfSlabCornersBeforeTheyExpire() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(340)) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
      viewer.meta.protocol().setProtocolVersion(340);
      viewer.meta.movement().setPosition(0.5, 64, 0.5);
      viewer.meta.movement().setRotation(0, 0);
      var wire = viewer.wire;
      wire.freezeTime();
      try {
        int bottomSlab = 44 << 4;
        var slab = new BoundingBox(0, 65, 3, 1, 65.5, 4);
        renderer.toggleBlockCheck(user, bottomSlab, 10);
        assertBlockChange(wire, 340, new BlockPosition(0, 65, 3), bottomSlab);
        assertStationaryCorners(wire, 340, slab);
        assertInstanceOf(OutboundChat.class, read(wire, 340));
        for (int tick = 1; tick <= 5; tick++) {
          assertNull(wire.readOutbound());
          wire.advanceTimeBy(50, TimeUnit.MILLISECONDS);
          wire.runScheduledPendingTasks();
        }
        assertStationaryCorners(wire, 340, slab);
        assertInstanceOf(OutboundChat.class, read(wire, 340));
        assertNull(wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void idleClientSkipsUnusedBlockIdsWithoutWaitingForEachMetadataSlot() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(340)) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
      viewer.meta.protocol().setProtocolVersion(340);
      viewer.meta.movement().setPosition(40.5, 64, 0.5);
      viewer.meta.movement().setRotation(0, 0);
      var anchor = new BlockPosition(40, 65, 3);
      var wire = viewer.wire;
      wire.freezeTime();
      try {
        renderer.toggleBlockCheck(user, 4047, 2);
        assertBlockChange(wire, 340, anchor, 4047);
        assertStationaryCorners(wire, 340, new BoundingBox(40, 65, 3, 41, 66, 4));
        assertInstanceOf(OutboundChat.class, read(wire, 340));
        wire.advanceTimeBy(50, TimeUnit.MILLISECONDS);
        wire.runScheduledPendingTasks();
        wire.advanceTimeBy(49, TimeUnit.MILLISECONDS);
        wire.runScheduledPendingTasks();
        assertNull(wire.readOutbound());

        // IDs 253 and 254 have no blocks. The next valid state is 255 << 4.
        wire.advanceTimeBy(1, TimeUnit.MILLISECONDS);
        wire.runScheduledPendingTasks();
        assertBlockChange(wire, 340, anchor, 4080);
        assertInstanceOf(OutboundChat.class, read(wire, 340));
        renderer.leavePlay(user, null);
        wire.advanceTimeBy(1, TimeUnit.SECONDS);
        wire.runScheduledPendingTasks();
        assertNull(wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  private static void assertBlockReadout(EmbeddedChannel wire, int protocol, List<String> messages, String expected) {
    if (protocol == 5) {
      assertTrue(messages.stream().anyMatch(line -> line.contains(expected)), messages::toString);
    } else {
      var bar = assertInstanceOf(OutboundChat.class, read(wire, protocol));
      assertTrue(bar.isActionBar());
      assertTrue(bar.message().legacyText().contains(expected), bar.message()::legacyText);
    }
    assertNull(wire.readOutbound());
  }

  @Test
  void blockCheckStepsThroughWireIdsAtTheOriginalPositionAndStopsOnToggle() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(); var other = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
      viewer.meta.protocol().setProtocolVersion(777);
      var movement = viewer.meta.movement();
      movement.setPosition(0.5, 64, 0.5);
      movement.setRotation(0, 0);
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      try {
        renderer.toggleBlockCheck(user, null, 2);
        var anchor = new BlockPosition(0, 65, 3);
        assertBlockChange(viewer.wire, 777, anchor, 0);
        var label = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertEquals("text_display", label.entityType().path());
        assertEquals(label.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        var ids = new HashSet<>(Set.of(label.entityId()));

        movement.setPosition(30, 75, -15);
        movement.setRotation(180, 45);
        tick.run();
        assertNull(viewer.wire.readOutbound());
        tick.run();
        assertBlockChange(viewer.wire, 777, anchor, 1);
        for (int i = 0; i < DebugWireframe.EDGE_COUNT; i++) {
          var edge = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
          assertTrue(ids.add(edge.entityId()));
          assertTrue(edge.position().distanceSquared(0.5, 65.5, 3.5) < 1);
          assertEquals(edge.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        }
        String stone = readInspectionTextUpdate(viewer.wire, label.entityId());
        assertTrue(stone.contains("#1  STONE") && stone.contains("Collision + outline   1 box"), stone);
        tick.run();
        tick.run();
        assertBlockChange(viewer.wire, 777, anchor, 2);
        assertTrue(readInspectionTextUpdate(viewer.wire, label.entityId()).contains("#2  GRANITE"));
        PacketTerrain.put(user, anchor, Material.OAK_STAIRS);
        int originalId = user.world().confirmedBlockStateIdAt(0, 65, 3);
        assertTrue(originalId > 0);
        user.predictBlock(anchor, Blocks.AIR.defaultBlockState(), 7);
        renderer.toggleBlockCheck(user, null, 2);
        assertBlockChange(viewer.wire, 777, anchor, originalId);
        assertEquals(1, user.world().pendingPredictionCount());
        assertRemoved(viewer.wire, ids);
        tick.run();
        tick.run();
        assertNull(viewer.wire.readOutbound());
        assertNull(other.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void blockCheckShortensTheDelayForVariantsAndResetsItForTheNextMaterial() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
      viewer.meta.protocol().setProtocolVersion(777);
      viewer.meta.movement().setPosition(0.5, 64, 0.5);
      viewer.meta.movement().setRotation(0, 0);
      var anchor = new BlockPosition(0, 65, 3);
      var registry = Blocks.forProtocol(777);
      int stateId = registry.stateId(registry.get(de.jpx3.intave.block.type.Material.OAK_LOG).states().get(0));
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      try {
        renderer.toggleBlockCheck(user, stateId, 10);
        assertBlockChange(viewer.wire, 777, anchor, stateId);
        readDisplayIds(viewer.wire);
        var label = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));

        // The three oak log axes are followed by spruce logs.
        for (int delay : new int[]{10, 2, 2, 10}) {
          for (int i = 1; i < delay; i++) {
            tick.run();
            assertNull(viewer.wire.readOutbound());
          }
          tick.run();
          stateId++;
          assertBlockChange(viewer.wire, 777, anchor, stateId);
          readInspectionTextUpdate(viewer.wire, label.entityId());
        }
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void blockCheckDrawsSharedBoxesOnceAndDistinctOutlinesInCyan() throws Exception {
    for (int protocol : Blocks.supportedProtocolVersions()) {
      if (protocol < 762) {
        continue;
      }
      try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(protocol)) {
        var renderer = new DebugBoxRenderer();
        modules.register(renderer);
        renderer.enable();
        var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
        viewer.meta.protocol().setProtocolVersion(protocol);
        viewer.meta.movement().setPosition(-3.5, 64, 0.5);
        viewer.meta.movement().setRotation(90, 0);
        try {
          assertBlockCheckShapes(renderer, user, viewer.wire, de.jpx3.intave.block.type.Material.HOPPER, 7, 0);
          assertBlockCheckShapes(renderer, user, viewer.wire, de.jpx3.intave.block.type.Material.BAMBOO, 1, 1);
          assertBlockCheckShapes(renderer, user, viewer.wire, de.jpx3.intave.block.type.Material.DANDELION, 0, 1);
        } finally {
          renderer.disable();
        }
      }
    }
  }

  private static void assertBlockCheckShapes(DebugBoxRenderer renderer, User user, EmbeddedChannel wire,
                                             de.jpx3.intave.block.type.Material material, int collisions, int extraOutlines) {
    int protocol = user.protocolVersion();
    var registry = Blocks.forProtocol(protocol);
    int stateId = registry.defaultStateId(material);
    int orange = registry.defaultStateId(de.jpx3.intave.block.type.Material.ORANGE_CONCRETE);
    int cyan = registry.defaultStateId(de.jpx3.intave.block.type.Material.CYAN_CONCRETE);
    renderer.toggleBlockCheck(user, stateId, 1);
    var anchor = new BlockPosition(-7, 65, 0);
    assertBlockChange(wire, protocol, anchor, stateId);
    var ids = new HashSet<Integer>();
    for (int box = 0; box < collisions + extraOutlines; box++) {
      for (int edge = 0; edge < DebugWireframe.EDGE_COUNT; edge++) {
        var frame = assertInstanceOf(EntitySpawnData.class, read(wire, protocol));
        assertTrue(ids.add(frame.entityId()));
        assertDisplayState(wire, protocol, frame, box < collisions ? orange : cyan);
      }
    }
    var label = assertInstanceOf(EntitySpawnData.class, read(wire, protocol));
    assertEquals("text_display", label.entityType().path());
    ids.add(label.entityId());
    assertEquals(label.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(wire, protocol)).entityId());
    renderer.respawn(user, null);
    assertBlockChange(wire, protocol, anchor, 0);
    var removed = assertInstanceOf(EntityDestroyPacket.class, read(wire, protocol));
    assertEquals(ids, Arrays.stream(removed.entityIds()).boxed().collect(Collectors.toSet()));
    assertNull(wire.readOutbound());
  }

  @Test
  void blockCheckRestartsAndRetiresTheLastStateAfterItsFullInterval() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      renderer.enable();
      var user = debugUser(viewer, FakePlayerFactory.createPlayer(), null);
      viewer.meta.protocol().setProtocolVersion(777);
      viewer.meta.movement().setPosition(0.5, 64, 0.5);
      viewer.meta.movement().setRotation(0, 0);
      var registry = Blocks.forProtocol(777);
      int last = 0;
      while (registry.hasStateId(last + 1)) {
        last++;
      }
      Runnable tick = () -> renderer.onOverlayTick(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
      try {
        renderer.toggleBlockCheck(user, 1, 2);
        var first = new BlockPosition(0, 65, 3);
        assertBlockChange(viewer.wire, 777, first, 1);
        var firstIds = readDisplayIds(viewer.wire);
        var firstLabel = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        firstIds.add(firstLabel.entityId());
        assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire));
        viewer.meta.movement().setPosition(5.5, 64, 0.5);
        renderer.toggleBlockCheck(user, last, 2);
        assertBlockChange(viewer.wire, 777, first, 0);
        assertRemoved(viewer.wire, firstIds, false);
        var second = new BlockPosition(5, 65, 3);
        assertBlockChange(viewer.wire, 777, second, last);
        var ids = new HashSet<Integer>();
        while (!viewer.wire.outboundMessages().isEmpty()) {
          var entity = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
          assertTrue(ids.add(entity.entityId()));
          assertEquals(entity.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        }
        tick.run();
        assertNull(viewer.wire.readOutbound());
        tick.run();
        assertBlockChange(viewer.wire, 777, second, 0);
        assertRemoved(viewer.wire, ids);
        tick.run();
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  private static void assertBlockChange(EmbeddedChannel wire, int protocol, BlockPosition position, int stateId) {
    var packet = assertInstanceOf(SingleBlockChangePacket.class, read(wire, protocol));
    assertEquals(position, packet.blockPosition());
    assertEquals(stateId, packet.blockUpdate().stateId());
  }

  private static void assertDisplayState(EmbeddedChannel wire, int protocol, EntitySpawnData display, int stateId) {
    var metadata = assertInstanceOf(EntityMetadataEntries.class, read(wire, protocol));
    assertEquals(display.entityId(), metadata.entityId());
    var fields = new HashMap<String, Object>();
    metadata.collectMetadata(protocol, display.typeData(), (index, field, value, description) -> fields.put(field.name, value));
    assertEquals(stateId, fields.get("block_state"));
  }

  @Test
  void blocksCommandMergesAcrossChunksAndTracksNearbyTerrainWithoutFillingGaps() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(renderer);
      renderer.enable();
      var player = FakePlayerFactory.createPlayer();
      var user = debugUser(viewer, player, new PacketBlockView(viewer.user));
      viewer.meta.protocol().setProtocolVersion(777);
      viewer.meta.movement().setPosition(-0.5, 64, 0.5);
      PacketTerrain.put(user, new BlockPosition(-1, 63, 0), Material.STONE);
      PacketTerrain.put(user, new BlockPosition(0, 63, 0), Material.DIRT);
      PacketTerrain.put(user, new BlockPosition(1, 63, 0), Material.WATER);
      PacketTerrain.put(user, new BlockPosition(3, 65, 0), Material.STONE);
      Runnable tick = () -> PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
      var command = BaseStage.singletonInstance();
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "blocks", "");
      assertTrue(TypeTranslators.findTabCompletes(player, BaseStage.DebugType.class, "", "").containsAll(List.of("block", "blocks")));
      try {
        command.debug(user, type);
        assertTrue(user.receives(MessageChannel.DEBUG_BLOCKS));
        assertFalse(user.receives(MessageChannel.DEBUG_BLOCK));
        assertFalse(user.receives(MessageChannel.DEBUG_COLLISIONS));
        tick.run();
        var floor = readDisplayIds(viewer.wire);
        tick.run();
        tick.run();
        assertNull(viewer.wire.readOutbound());

        PacketTerrain.put(user, new BlockPosition(2, 63, 0), Material.STONE);
        tick.run();
        tick.run();
        var separate = readDisplayIds(viewer.wire);
        assertTrue(Collections.disjoint(floor, separate));
        assertNull(viewer.wire.readOutbound());

        viewer.meta.movement().setPosition(-1.5, 64, 0.5);
        tick.run();
        tick.run();
        assertRemoved(viewer.wire, separate);
        PacketTerrain.put(user, new BlockPosition(0, 63, 0), Material.AIR);
        tick.run();
        tick.run();
        assertEdgeUpdates(viewer.wire, floor, 8);
        command.debug(user, type);
        assertFalse(user.receives(MessageChannel.DEBUG_BLOCKS));
        assertRemoved(viewer.wire, floor);
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void privateBlocksOutlinesEachCellOfAnAllocatedLayerEvenAfterItReturnsToAir() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(renderer);
      renderer.enable();
      var player = FakePlayerFactory.createPlayer();
      var user = debugUser(viewer, player, new PacketBlockView(viewer.user));
      viewer.meta.protocol().setProtocolVersion(777);
      viewer.meta.movement().setPosition(1.5, 0, 2.5);
      var world = user.world();
      world.enterDimension("overworld", DimensionTypes.OVERWORLD, true);
      PacketTerrain.pendingChunk(user, -1, -1).run();
      var registry = Blocks.forProtocol(777);
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "privateblocks", "");
      assertTrue(TypeTranslators.findTabCompletes(player, BaseStage.DebugType.class, "", "").contains("privateblocks"));
      var command = BaseStage.singletonInstance();
      Runnable tick = () -> PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
      try {
        command.debug(user, type);
        assertTrue(user.receives(MessageChannel.DEBUG_PRIVATE_BLOCKS));
        assertFalse(user.receives(MessageChannel.DEBUG_BLOCKS));
        assertTrue(world.predictBlockState(-1, -1, -1, registry.get(Material.STONE).defaultBlockState(), 1));
        tick.run();
        assertNull(viewer.wire.readOutbound());
        world.acknowledgeBlockPredictions(world.epoch(), 1);

        // The edit is outside the scan. The same layer includes two nearby cells at x = -2 and -1.
        var edit = new BlockPosition(-16, -1, -16);
        PacketTerrain.put(user, edit, Material.STONE);
        PacketTerrain.put(user, edit, Material.AIR);
        tick.run();
        var ids = new HashSet<Integer>();
        var startsByX = new HashMap<Double, Integer>();
        for (int i = 0; i < 16; i++) {
          var line = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
          assertTrue(ids.add(line.entityId()));
          startsByX.merge(line.position().getX() + 1.0 / 128, 1, Integer::sum);
          assertDisplayState(viewer.wire, 777, line, registry.defaultStateId(Material.MAGENTA_CONCRETE));
        }
        // Four edges in the middle separate the two boxes.
        assertEquals(Map.of(-2.0, 8, -1.0, 4, 0.0, 4), startsByX);
        tick.run();
        assertNull(viewer.wire.readOutbound());

        world.unloadChunk(-1, -1);
        tick.run();
        assertRemoved(viewer.wire, ids);
        viewer.meta.movement().setPosition(2.5, 0, 2.5);
        PacketTerrain.put(user, edit, Material.STONE);
        tick.run();
        var single = readDisplayIds(viewer.wire);
        command.debug(user, type);
        assertFalse(user.receives(MessageChannel.DEBUG_PRIVATE_BLOCKS));
        assertRemoved(viewer.wire, single);
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void nearbySlabsShowOnlyTheMergedHalfHeightCornersBeforeDisplays() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer(761)) {
      var user = viewer.user;
      viewer.meta.protocol().setProtocolVersion(761);
      viewer.meta.movement().setPosition(0.5, 64, 0.5);
      PacketTerrain.put(user, new BlockPosition(1, 65, 2), Material.STONE_SLAB);
      PacketTerrain.put(user, new BlockPosition(2, 65, 2), Material.STONE_SLAB);
      var overlay = new NearbyBlocksOverlay();
      overlay.update(user, count -> fail("Legacy client allocated a display"), ids -> fail("Unexpected destroy"));
      assertHappyVillagerCorners(viewer, new BoundingBox(1, 65, 2, 3, 65.5, 3));
      assertNull(viewer.wire.readOutbound());
    }
  }

  @Test
  void blockCommandPicksTheVisibleShapeAndRefreshesAndClearsOnIdleTicks() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(renderer);
      renderer.enable();
      var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
        case "getMinHeight" -> -64;
        case "getMaxHeight" -> 320;
        case "isChunkLoaded" -> true;
        default -> null;
      });
      var player = FakePlayerFactory.createPlayer((name, args) -> name.equals("getWorld") ? world : null);
      var slab = new BoundingBox(0, 65, 1, 1, 65.5, 2);
      var cube = BlockShapes.cubeAt(0, 65, 2);
      var cells = new HashMap<BlockPosition, BlockState>();
      cells.put(new BlockPosition(0, 65, 1), Blocks.get(Material.STONE_SLAB).defaultBlockState());
      var pos = new BlockPosition(0, 65, 2);
      cells.put(pos, Blocks.get(Material.STONE).defaultBlockState());
      var cache = new BlockView() {
        @Override
        public BlockState stateAt(int x, int y, int z) {
          return cells.getOrDefault(new BlockPosition(x, y, z), Blocks.AIR.defaultBlockState());
        }

        @Override
        public BlockShape outlineShapeAt(int x, int y, int z) {
          BlockState state = stateAt(x, y, z);
          if (state.isAir()) {
            return BlockShapes.emptyShape();
          }
          return state.material() == Material.STONE_SLAB ? slab : cube;
        }

        @Override
        public BlockShape collisionShapeAt(int x, int y, int z) {
          return stateAt(x, y, z).material() == Material.VINE ? BlockShapes.emptyShape() : outlineShapeAt(x, y, z);
        }
      };
      var user = debugUser(viewer, player, cache);
      viewer.meta.protocol().setProtocolVersion(777);
      viewer.meta.movement().setPosition(0.5, 64, 0.5);
      viewer.meta.movement().setRotation(0, 0);
      Runnable tick = () -> PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "block", "");
      var command = BaseStage.singletonInstance();
      try {
        command.debug(user, type);
        tick.run();
        var frames = readDisplayIds(viewer.wire);
        var label = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertEquals("text_display", label.entityType().path());
        assertEquals(Position.of(0.5, 66.08, 2.5), label.position());
        assertEquals(label.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        var marker = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertEquals("block_display", marker.entityType().path());
        assertEquals(2 - 1.0 / 16, marker.position().getZ(), 1e-8);
        assertEquals(marker.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        tick.run();
        tick.run();
        assertNull(viewer.wire.readOutbound());

        // The target stays selectable after losing its collision geometry.
        cells.put(pos, Blocks.get(Material.VINE).defaultBlockState());
        tick.run();
        tick.run();
        var selection = readDisplayIds(viewer.wire);
        var removed = assertInstanceOf(EntityDestroyPacket.class, read(viewer.wire));
        assertEquals(frames, Arrays.stream(removed.entityIds()).boxed().collect(Collectors.toSet()));
        String compact = readInspectionTextUpdate(viewer.wire, label.entityId());
        for (String value : List.of("Vine", "No collision", "Selection   1 box", "block/cyan_concrete", "1.50 blocks")) {
          assertTrue(compact.contains(value), compact);
        }
        assertFalse(compact.contains("Local hit"));
        assertFalse(compact.contains("Slip"));

        viewer.meta.movement().setSneaking(true);
        tick.run();
        tick.run();
        String expanded = readInspectionTextUpdate(viewer.wire, label.entityId());
        for (String value : List.of("Local hit   0.50, 0.62, 0.00", "Climbable", "minecraft:items", "item/iron_boots")) {
          assertTrue(expanded.contains(value), expanded);
        }
        viewer.meta.movement().setSneaking(false);
        viewer.meta.movement().setPosition(0.75, 64, 0.5);
        tick.run();
        tick.run();
        assertEquals(compact, readInspectionTextUpdate(viewer.wire, label.entityId()));
        var moved = assertInstanceOf(EntityPositionUpdate.class, read(viewer.wire));
        assertEquals(marker.entityId(), moved.entityId());
        assertEquals(0.75 - 1.0 / 32, moved.position().getX(), 1e-6);
        selection.add(label.entityId());
        selection.add(marker.entityId());
        viewer.meta.movement().setRotation(180, 0);
        tick.run();
        tick.run();
        assertRemoved(viewer.wire, selection);

        viewer.meta.movement().setRotation(0, 0);
        tick.run();
        tick.run();
        selection = readDisplayIds(viewer.wire);
        for (String expected : List.of("text_display", "block_display")) {
          var spawn = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
          assertEquals(expected, spawn.entityType().path());
          assertTrue(selection.add(spawn.entityId()));
          assertEquals(spawn.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        }
        command.debug(user, type);
        assertRemoved(viewer.wire, selection);
      } finally {
        renderer.disable();
      }
    }
  }

  private static String readInspectionTextUpdate(EmbeddedChannel wire, int labelId) {
    ByteBuf update = wire.readOutbound();
    assertNotNull(update);
    try {
      VARINT.decode(update);
      assertEquals(labelId, VARINT.decode(update));
      assertEquals(23, update.readUnsignedByte());
      assertEquals(5, VARINT.decode(update));
      String json = ChatComponent.NBT_CODEC.decode(update).json();
      assertEquals(255, update.readUnsignedByte());
      return json;
    } finally {
      update.release();
    }
  }

  private static User debugUser(Viewer viewer, Player player, BlockView cache) {
    return debugUser(viewer.user, player, cache);
  }

  private static User debugUser(User delegate, Player player, BlockView cache) {
    return debugUser(delegate, player, cache, unused -> {});
  }

  private static User debugUser(User delegate, Player player, BlockView cache, Consumer<String> chat) {
    var enabled = EnumSet.noneOf(MessageChannel.class);
    return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class}, (proxy, method, args) -> switch (method.getName()) {
      case "player" -> player;
      case "blocks" -> cache == null ? delegate.blocks() : cache;
      case "receives" -> enabled.contains(args[0]);
      case "toggleReceive" -> {
        if (!enabled.remove(args[0])) {
          enabled.add((MessageChannel) args[0]);
        }
        yield null;
      }
      case "entityId", "sendTranslatedMessage", "translation", "language", "debugBlock", "predictBlock", "discardBlockPrediction" -> InvocationHandler.invokeDefault(proxy, method, args);
      case "sendMessage" -> {
        chat.accept((String) args[0]);
        yield null;
      }
      case "removeChannelConstraint", "unregister" -> null;
      default -> method.invoke(delegate, args);
    });
  }

  @Test
  void waterCommandShowsThePacketWaterCellOnAnIdleTickAndClearsItImmediately() throws Exception {
    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(renderer);
      renderer.enable();
      var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
        case "getMinHeight" -> -64;
        case "getMaxHeight" -> 320;
        case "isChunkLoaded" -> true;
        default -> null;
      });
      var player = FakePlayerFactory.createPlayer((name, args) -> name.equals("getWorld") ? world : null);
      viewer.meta.protocol().setProtocolVersion(777);
      var user = debugUser(viewer, player, new PacketBlockView(viewer.user));
      PacketTerrain.put(user, BlockPosition.ORIGIN, Material.WATER);
      try {
        var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "water", "");
        var command = BaseStage.singletonInstance();
        command.debug(user, type);
        assertTrue(user.receives(DEBUG_WATER));
        PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
        var dot = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
        assertEquals(Position.of(0.5, 0, 0.5), dot.position());
        assertEquals(dot.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
        assertNull(viewer.wire.readOutbound());
        command.debug(user, type);
        assertFalse(user.receives(DEBUG_WATER));
        assertRemoved(viewer.wire, Set.of(dot.entityId()));
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void legacyWaterMarkerSendsEachPointOncePerViewer() throws Exception {
    try (var first = new Viewer(340); var second = new Viewer(340)) {
      for (var viewer : List.of(first, second)) {
        var marker = new WaterFlowMarker(new BlockPosition(2, 63, -32), 0);
        for (int i = 0; i < 2; i++) {
          marker.update(viewer.user, 0, 0.5f, new Motion(), id -> fail("Unexpected display"));
        }
        assertEquals(Position.of(2.5, 63.5, -31.5), readHappyVillager(viewer));
        assertEquals(Position.of(2.5, 63.57f, -31.5), readHappyVillager(viewer));
        assertNull(viewer.wire.readOutbound());
      }
    }
  }

  @Test
  void waterMarkerChangesBetweenStillHorizontalAndFallingWithoutLeakingDisplays() throws Exception {
    try (var viewer = new Viewer()) {
      var marker = new WaterFlowMarker(new BlockPosition(20_000_000, 63, -32), -90);
      var retired = new ArrayList<Integer>();
      marker.update(viewer.user, 1, 0.5f, new Motion(), retired::add);
      var dot = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
      assertEquals(Position.of(20_000_000.5, 63, -31.5), dot.position());
      assertEquals(-90, dot.entityId());
      assertEquals(-90, assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
      assertArrayEquals(new int[]{-90}, marker.entityIds().toArray());

      marker.update(viewer.user, 1, 0.5f, new Motion(1, 0, 0), retired::add);
      assertStroke(viewer.wire, -90, new RawVector3d(-0.3, 0.535, 0), new RawVector3d(0.3, 0.535, 0));
      for (int id : new int[]{-89, -88}) {
        assertEquals(id, assertInstanceOf(EntitySpawnData.class, read(viewer.wire)).entityId());
        assertEquals(id, assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
      }
      marker.update(viewer.user, 1, 0.5f, new Motion(1, 0, 0), retired::add);
      assertNull(viewer.wire.readOutbound());

      marker.update(viewer.user, 1, 0.75f, new Motion(0, -1, 0), retired::add);
      var tip = new RawVector3d(0, 0.185, 0);
      assertStroke(viewer.wire, -90, tip, new RawVector3d(0, 0.785, 0));
      assertStroke(viewer.wire, -89, tip, new RawVector3d(0.12, 0.365, 0));
      assertStroke(viewer.wire, -88, tip, new RawVector3d(-0.12, 0.365, 0));
      assertTrue(retired.isEmpty());
      marker.update(viewer.user, 1, 0.75f, new Motion(), retired::add);
      assertEquals(-90, assertInstanceOf(EntityMetadataPacket.class, read(viewer.wire)).entityId());
      assertEquals(List.of(-89, -88), retired);
      assertArrayEquals(new int[]{-90}, marker.entityIds().toArray());
      assertNull(viewer.wire.readOutbound());
    }
  }

  // Apply the client's T * R * S transform to the centers of the bottom and top faces of a unit cube.
  private static void assertStroke(EmbeddedChannel wire, int entityId, RawVector3d from, RawVector3d to) {
    ByteBuf packet = wire.readOutbound();
    assertNotNull(packet);
    try {
      VARINT.decode(packet);
      assertEquals(entityId, VARINT.decode(packet));
      RawVector3d scale = null, translation = null, q = null;
      float qw = 0;
      int index;
      while ((index = packet.readUnsignedByte()) != 255) {
        VARINT.decode(packet);
        switch (index) {
          case 11 -> translation = RawVector3d.FLOAT_STREAM_CODEC.decode(packet);
          case 12 -> scale = RawVector3d.FLOAT_STREAM_CODEC.decode(packet);
          case 13 -> {
            q = RawVector3d.FLOAT_STREAM_CODEC.decode(packet);
            qw = packet.readFloat();
          }
          case 16, 23 -> VARINT.decode(packet);
          default -> fail("Unexpected display metadata " + index);
        }
      }
      assertNotNull(scale);
      assertNotNull(translation);
      assertNotNull(q);
      for (int end = 0; end <= 1; end++) {
        var face = new RawVector3d(scale.x() / 2, end * scale.y(), scale.z() / 2);
        var rotated = q.scale(2 * q.dotProduct(face)).add(face.scale(qw * qw - q.lengthSqr())).add(q.crossProduct(face).scale(2 * qw));
        assertEquals(0, translation.add(rotated).subtract(end == 0 ? from : to).length(), 1E-6);
      }
    } finally {
      packet.release();
    }
  }

  @Test
  void keepsCollisionEdgesAliveWhenNeighboringFloorBlocksMergeAndSplit() throws Exception {
    var renderer = new DebugBoxRenderer();
    renderer.enable();
    try (var viewer = new Viewer()) {
      var left = BlockShapes.cubeAt(20_000_000, 63, -32);
      var right = BlockShapes.cubeAt(20_000_001, 63, -32);
      var floor = BlockShapes.merge(left, right);
      renderer.renderCollisions(viewer.user, left);
      Set<Integer> ids = readDisplayIds(viewer.wire);

      renderer.renderCollisions(viewer.user, floor);
      assertEdgeUpdates(viewer.wire, ids, 8);
      renderer.renderCollisions(viewer.user, right);
      assertEdgeUpdates(viewer.wire, ids, 8);
      renderer.renderCollisions(viewer.user, right);
      assertNull(viewer.wire.readOutbound());

      renderer.renderCollisions(viewer.user, BlockShapes.emptyShape());
      assertRemoved(viewer.wire, ids);
    } finally {
      renderer.disable();
    }
  }

  @Test
  void keepsAnUnchangedCollisionBoxAndReanchorsAfterALongMove() throws Exception {
    var renderer = new DebugBoxRenderer();
    renderer.enable();
    try (var viewer = new Viewer()) {
      var fixed = BlockShapes.cubeAt(0, 0, 0);
      var other = BlockShapes.cubeAt(3, 0, 0);
      renderer.renderCollisions(viewer.user, fixed);
      Set<Integer> fixedIds = readDisplayIds(viewer.wire);
      renderer.renderCollisions(viewer.user, BlockShapes.merge(fixed, other));
      Set<Integer> otherIds = readDisplayIds(viewer.wire);
      assertTrue(Collections.disjoint(fixedIds, otherIds));
      renderer.renderCollisions(viewer.user, BlockShapes.merge(BlockShapes.cubeAt(4, 0, 0), fixed));
      assertEdgeUpdates(viewer.wire, otherIds, 12);

      renderer.renderCollisions(viewer.user, BlockShapes.cubeAt(-100, 0, 0));
      Set<Integer> retired = new HashSet<>(fixedIds);
      retired.addAll(otherIds);
      var destroy = assertInstanceOf(EntityDestroyPacket.class, read(viewer.wire));
      assertEquals(retired, Arrays.stream(destroy.entityIds()).boxed().collect(Collectors.toSet()));
      Set<Integer> replacements = readDisplayIds(viewer.wire);
      assertTrue(Collections.disjoint(retired, replacements));
      renderer.renderCollisions(viewer.user, BlockShapes.emptyShape());
      assertRemoved(viewer.wire, replacements);
    } finally {
      renderer.disable();
    }
  }

  private static void assertEdgeUpdates(EmbeddedChannel wire, Set<Integer> existing, int count) {
    Set<Integer> updated = new HashSet<>();
    for (int i = 0; i < count; i++) {
      int id = assertInstanceOf(EntityMetadataPacket.class, read(wire)).entityId();
      assertTrue(existing.contains(id));
      assertTrue(updated.add(id));
    }
    assertNull(wire.readOutbound());
  }

  @Test
  void removesExactlyTheViewerDisplaysWhenTheTargetDisappearsOrTheDebugEnds() throws Exception {
    var linker = new PacketPerfectSubscriptionLinker();
    var renderer = new DebugBoxRenderer();
    renderer.enable();
    linker.linkSubscriptionsIn(renderer);
    try (var first = new Viewer(); var second = new Viewer()) {
      EntityTypeData type = new EntityTypeData("Zombie", HitboxSize.of(0.6f, 1.95f), 154, true, 11);
      Entity target = new Entity(123, type, false);
      first.meta.connection().enterEntity(target);
      second.meta.connection().enterEntity(new Entity(123, type, false));
      first.tick();
      Set<Integer> ids = readDisplayIds(first.wire);
      assertNull(second.wire.readOutbound());
      second.tick();
      Set<Integer> otherIds = readDisplayIds(second.wire);
      first.tick();
      assertNull(first.wire.readOutbound());
      first.meta.connection().removeClientEntity(target);
      first.tick();
      assertRemoved(first.wire, ids);
      first.meta.connection().enterEntity(target);
      first.tick();
      ids = readDisplayIds(first.wire);
      renderer.channelDisabled(first.user, DEBUG_HITBOXES);
      assertRemoved(first.wire, ids);
      first.tick();
      ids = readDisplayIds(first.wire);
      PacketEventBus.dispatch(new PacketSendEvent(first.user, WirePackets.createPlayPacket(RESPAWN, 777)));
      assertRemoved(first.wire, ids);
      first.tick();
      readDisplayIds(first.wire);
      PacketEventBus.dispatch(new PacketReceiveEvent(first.user, WirePackets.createPlayPacket(CONFIGURATION_ACK, 777)));
      assertNull(first.wire.readOutbound());
      first.tick();
      ids = readDisplayIds(first.wire);
      assertNull(second.wire.readOutbound());
      renderer.disable();
      assertRemoved(first.wire, ids);
      assertRemoved(second.wire, otherIds);
      first.tick();
      assertNull(first.wire.readOutbound());
    } finally {
      linker.disable();
    }
  }

  private static final class Viewer implements AutoCloseable {
    final EmbeddedChannel wire = new EmbeddedChannel();
    final Binding binding;
    final User user;
    final MetadataBundle meta;

    Viewer() throws ReflectiveOperationException {
      this(777);
    }

    Viewer(int protocolVersion) throws ReflectiveOperationException {
      this(protocolVersion, false);
    }

    Viewer(int protocolVersion, boolean handshake) throws ReflectiveOperationException {
      wire.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
      wire.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
      binding = Binding.bind(wire);
      if (handshake) {
        ByteBuf bytes = wire.alloc().buffer();
        WirePackets.encodePacket(HANDSHAKING, new HandshakeWirePacket(protocolVersion, "localhost", 25565, LOGIN), protocolVersion, bytes);
        assertTrue(wire.writeInbound(bytes));
        wire.<ByteBuf>readInbound().release();
      }
      var state = Binding.class.getDeclaredField("connectionState");
      state.setAccessible(true);
      state.set(binding, PLAY);
      var protocol = Binding.class.getDeclaredField("protocolVersion");
      protocol.setAccessible(true);
      protocol.setInt(binding, protocolVersion);
      user = createUser();
      meta = new MetadataBundle(null, user);
    }

    private User createUser() {
      UUID id = UUID.randomUUID();
      return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "binding" -> binding;
          case "id" -> id;
          case "protocolVersion" -> binding.protocolVersion();
          case "hasPlayer" -> true;
          case "meta" -> meta;
          case "world" -> meta.connection().world;
          case "blocks" -> new PacketBlockView((User) proxy);
          case "receives" -> args[0] == DEBUG_HITBOXES;
          default -> throw new AssertionError(method);
        });
    }

    void tick() {
      PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
    }

    public void close() {
      binding.close();
      wire.finishAndReleaseAll();
    }
  }

  private static Set<Integer> readDisplayIds(EmbeddedChannel wire) {
    Set<Integer> ids = new HashSet<>();
    for (int i = 0; i < 12; i++) {
      EntitySpawnData spawn = assertInstanceOf(EntitySpawnData.class, read(wire));
      assertEquals("block_display", spawn.entityType().path());
      assertTrue(spawn.entityId() < 0);
      assertTrue(ids.add(spawn.entityId()));
      assertEquals(spawn.entityId(), assertInstanceOf(EntityMetadataPacket.class, read(wire)).entityId());
    }
    return ids;
  }

  @Test
  void hitboxChangesCommandRequiresDisplaysAndTracesAllTrackedEntities() throws Exception {
    try (var legacy = new Viewer(761)) {
      var chat = new ArrayList<String>();
      var player = FakePlayerFactory.createPlayer();
      var legacyUser = debugUser(legacy.user, player, null, chat::add);
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "hitboxchanges", "");
      assertEquals(BaseStage.DebugType.HITBOX_CHANGES, type);
      assertTrue(TypeTranslators.findTabCompletes(player, BaseStage.DebugType.class, "", "").contains("hitboxchanges"));
      BaseStage.singletonInstance().debug(legacyUser, type);
      assertFalse(legacyUser.receives(DEBUG_HITBOX_CHANGES));
      assertTrue(chat.get(0).contains("1.19.4"));
      assertNull(legacy.wire.readOutbound());
    }

    try (var modules = new NativeFeedbackTestSupport(); var viewer = new Viewer()) {
      var renderer = new DebugBoxRenderer();
      var tracker = new EntityTracker();
      modules.register(renderer);
      modules.linker.linkSubscriptionsIn(renderer);
      modules.linker.linkSubscriptionsIn(tracker);
      renderer.enable();
      var player = FakePlayerFactory.createPlayer((name, args) -> name.equals("getEntityId") ? 999 : null);
      var messages = new ArrayList<String>();
      var user = debugUser(viewer.user, player, null, messages::add);
      viewer.meta.protocol().setProtocolVersion(777);
      viewer.meta.movement().setPosition(0.5, 64, 0.5);
      var command = BaseStage.singletonInstance();
      var type = (BaseStage.DebugType) TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "hitboxchanges", "");
      Runnable tick = () -> PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777)));
      try {
        command.debug(user, type);
        assertTrue(user.receives(DEBUG_HITBOX_CHANGES));
        assertTrue(messages.get(0).contains("all tracked entities"));

        var near = trackedEntity(viewer, 11, 2.5);
        near.immediateServerPosition.setX(0.5);
        near.immediateServerPosition.setY(64.0);
        near.immediateServerPosition.setZ(2.5);
        near.immediateCodec.setBase(new Position(0.5, 64.0, 2.5));
        var far = trackedEntity(viewer, 22, 1000.0);
        far.immediateServerPosition.setX(0.5);
        far.immediateServerPosition.setY(64.0);
        far.immediateServerPosition.setZ(1000.0);
        far.immediateCodec.setBase(new Position(0.5, 64.0, 1000.0));

        var farSnap = (Packet & MutableEntityPositionUpdate) WirePackets.createPlayPacket(ENTITY_TELEPORT, 777);
        farSnap.setEntityId(far.entityId());
        farSnap.setPosition(new Position(100.5, 64, 1000.0));
        PacketEventBus.dispatch(new PacketSendEvent(user, farSnap));
        tick.run();
        var farDisplays = new HitboxDisplays();
        String farText = farDisplays.readChange(viewer.wire, far.boundingBox());
        assertTrue(farText.startsWith("Zombie #22    Change 1\n"), farText);
        assertTrue(farText.contains("Teleport   snap"), farText);
        assertNull(viewer.wire.readOutbound());

        // The nearby entity starts its own history while the distant box remains visible.
        Packet nearMove = roundTrip(CLIENTBOUND, REL_ENTITY_MOVE, 777, out -> {
          VARINT.encode(out, near.entityId());
          out.writeByte(1).writeShort(4096).writeZero(4);
        });
        PacketEventBus.dispatch(new PacketSendEvent(user, nearMove));
        assertNull(viewer.wire.readOutbound());

        tick.run();
        var displays = new HitboxDisplays();
        String lerp1 = displays.readChange(viewer.wire, near.boundingBox());
        assertTrue(lerp1.startsWith("Zombie #11    Change 1\n"), lerp1);
        assertTrue(lerp1.endsWith("Lerp (client tick)   2 left\nΔ  X +0.333"), lerp1);
        displays.assertEdges(de.jpx3.intave.block.type.Material.LIGHT_BLUE_CONCRETE, 12);
        assertEquals(13, displays.ids().size());
        assertTrue(Collections.disjoint(farDisplays.ids(), displays.ids()));
        assertNull(viewer.wire.readOutbound());

        tick.run();
        String lerp2 = displays.readChange(viewer.wire, near.boundingBox());
        assertTrue(lerp2.contains("1 left"), lerp2);
        displays.assertEdges(de.jpx3.intave.block.type.Material.LIGHT_BLUE_STAINED_GLASS, 12);
        assertEquals(25, displays.ids().size());
        assertNull(viewer.wire.readOutbound());

        tick.run();
        String lerp3 = displays.readChange(viewer.wire, near.boundingBox());
        assertTrue(lerp3.contains("final"), lerp3);
        assertFalse(lerp3.contains("Earlier"), lerp3);
        assertNull(viewer.wire.readOutbound());

        // Metadata resize (baby zombie) produces a resize entry with new Size.
        MutableEntityMetadataPacket babyPacket = WirePackets.createPlayPacket(ENTITY_METADATA, 777);
        babyPacket.setEntityId(near.entityId());
        babyPacket.setBaby(near.typeData(), true);
        PacketEventBus.dispatch(new PacketSendEvent(user, babyPacket));
        tick.run();
        String resize = displays.readChange(viewer.wire, near.boundingBox());
        assertTrue(resize.contains("Metadata resize"), resize);
        assertFalse(resize.contains("Δ"), resize);
        assertTrue(resize.contains("Size 0.60 × 1.95 × 0.60 → 0.49 × 0.98 × 0.49"), resize);
        assertTrue(resize.endsWith("Earlier  Lerp ×3"), resize);
        displays.assertEdges(de.jpx3.intave.block.type.Material.PURPLE_CONCRETE, 12);
        displays.assertEdges(de.jpx3.intave.block.type.Material.LIGHT_BLUE_STAINED_GLASS, 36);
        assertNull(viewer.wire.readOutbound());

        // Far teleport snaps immediately with Teleport + snap label.
        var teleport = (Packet & MutableEntityPositionUpdate) WirePackets.createPlayPacket(ENTITY_TELEPORT, 777);
        teleport.setEntityId(near.entityId());
        teleport.setPosition(new Position(100.5, 64, 2.5));
        PacketEventBus.dispatch(new PacketSendEvent(user, teleport));
        tick.run();
        String snap = displays.readChange(viewer.wire, near.boundingBox());
        assertTrue(snap.contains("Teleport   snap"), snap);
        assertTrue(snap.endsWith("Earlier  Lerp ×3  Resize"), snap);
        assertFalse(snap.contains("Size"), snap);
        displays.assertEdges(de.jpx3.intave.block.type.Material.RED_CONCRETE, 12);
        displays.assertEdges(de.jpx3.intave.block.type.Material.PURPLE_STAINED_GLASS, 12);
        assertNull(viewer.wire.readOutbound());

        // The seventh change reuses the first trail frame and changes its material.
        for (int i = 0; i < 2; i++) {
          var step = (Packet & MutableEntityPositionUpdate) WirePackets.createPlayPacket(ENTITY_TELEPORT, 777);
          step.setEntityId(near.entityId());
          step.setPosition(new Position(200.5 + i * 100.0, 64, 2.5));
          PacketEventBus.dispatch(new PacketSendEvent(user, step));
          tick.run();
          String stepText = displays.readChange(viewer.wire, near.boundingBox());
          assertTrue(stepText.contains("Change " + (6 + i)), stepText);
          if (i == 1) {
            assertTrue(stepText.endsWith("Earlier  Lerp ×2  Resize  TP ×2"), stepText);
          }
          assertEquals(6 * 12 + 1, displays.ids().size());
          assertNull(viewer.wire.readOutbound());
        }
        displays.assertEdges(de.jpx3.intave.block.type.Material.LIGHT_BLUE_STAINED_GLASS, 24);
        displays.assertEdges(de.jpx3.intave.block.type.Material.RED_STAINED_GLASS, 24);

        // A closer entity leaves both histories intact. Despawn and ID reuse retire only the affected displays.
        var closer = trackedEntity(viewer, 33, 1.0);
        tick.run();
        assertNull(viewer.wire.readOutbound());
        viewer.meta.connection().removeClientEntity(far);
        tick.run();
        assertRemoved(viewer.wire, farDisplays.ids());
        var replacement = trackedEntity(viewer, near.entityId(), 3.0);
        tick.run();
        assertRemoved(viewer.wire, displays.ids());

        // The new change expires after 60 ticks.
        var closerSnap = (Packet & MutableEntityPositionUpdate) WirePackets.createPlayPacket(ENTITY_TELEPORT, 777);
        closerSnap.setEntityId(closer.entityId());
        closerSnap.setPosition(new Position(100.5, 64, 1.0));
        PacketEventBus.dispatch(new PacketSendEvent(user, closerSnap));
        tick.run();
        var closerDisplays = new HitboxDisplays();
        String closerText = closerDisplays.readChange(viewer.wire, closer.boundingBox());
        assertTrue(closerText.contains("Zombie #33    Change 1"), closerText);
        assertNull(viewer.wire.readOutbound());
        for (int i = 0; i < 60; i++) {
          tick.run();
        }
        assertRemoved(viewer.wire, closerDisplays.ids());

        // Both entities change on the same tick. The replacement starts a fresh sequence.
        for (var entity : List.of(closer, replacement)) {
          var finalSnap = (Packet & MutableEntityPositionUpdate) WirePackets.createPlayPacket(ENTITY_TELEPORT, 777);
          finalSnap.setEntityId(entity.entityId());
          finalSnap.setPosition(new Position(200.5, 64, entity.position.posZ));
          PacketEventBus.dispatch(new PacketSendEvent(user, finalSnap));
        }
        tick.run();
        var finalIds = new HashSet<Integer>();
        var headings = new HashSet<String>();
        for (int i = 0; i < 2; i++) {
          finalIds.addAll(readDisplayIds(viewer.wire));
          var label = assertInstanceOf(EntitySpawnData.class, read(viewer.wire));
          assertEquals("text_display", label.entityType().path());
          finalIds.add(label.entityId());
          headings.add(readHitboxLabel(viewer.wire, label.entityId()).lines().findFirst().orElseThrow());
        }
        assertEquals(Set.of("Zombie #11    Change 1", "Zombie #33    Change 2"), headings);
        assertEquals(26, finalIds.size());

        // Disabling clears everything and leaves no stray packets on subsequent ticks.
        command.debug(user, type);
        assertFalse(user.receives(DEBUG_HITBOX_CHANGES));
        assertRemoved(viewer.wire, finalIds);
        tick.run();
        assertNull(viewer.wire.readOutbound());
      } finally {
        renderer.disable();
      }
    }
  }

  @Test
  void hitboxChangesKeepOneLabelForBurstsAndRecolorAnUnmovedBox() throws Exception {
    try (var viewer = new Viewer()) {
      var player = FakePlayerFactory.createPlayer((name, args) -> name.equals("getEntityId") ? 999 : null);
      var user = debugUser(viewer, player, null);
      var target = trackedEntity(viewer, 11, 2.5);
      var overlays = new ViewerDisplays();
      Runnable tick = () -> overlays.tick(user, OverlayKind.HITBOX_CHANGES);
      var initial = target.boundingBox();
      var moved = initial.offset(0, -0.5, 1.0 / 4096);
      overlays.recordHitboxChange(user, target, new Entity.HitboxChange(null, initial, HitboxChangeCause.SPAWN, null));
      overlays.recordHitboxChange(user, target, new Entity.HitboxChange(initial, moved, HitboxChangeCause.RELATIVE_MOVE, null));
      tick.run();
      var displays = new HitboxDisplays();
      String text = displays.readChange(viewer.wire, moved);
      assertTrue(text.contains("Change 2"), text);
      assertTrue(text.endsWith("Relative move\nΔ  Y -0.500  Z +0.000244\nEarlier  Spawn"), text);
      displays.assertEdges(de.jpx3.intave.block.type.Material.WHITE_STAINED_GLASS, 12);
      displays.assertEdges(de.jpx3.intave.block.type.Material.LIME_CONCRETE, 12);
      assertEquals(25, displays.ids().size());

      overlays.recordHitboxChange(user, target, new Entity.HitboxChange(initial, moved, HitboxChangeCause.POSITION_SYNC, "snap"));
      tick.run();
      String sync = displays.readChange(viewer.wire, moved);
      assertTrue(sync.contains("Position sync   snap"), sync);
      displays.assertEdges(de.jpx3.intave.block.type.Material.ORANGE_CONCRETE, 12);
      assertEquals(25, displays.ids().size());

      for (int i = 0; i < 58; i++) {
        tick.run();
      }
      assertNull(viewer.wire.readOutbound());
      tick.run();
      Set<Integer> trail = displays.edgesOf(de.jpx3.intave.block.type.Material.WHITE_STAINED_GLASS);
      assertRemoved(viewer.wire, trail, false);
      String remaining = ComponentSerializer.parse(readInspectionTextUpdate(viewer.wire, displays.labelId))[0].toPlainText();
      assertFalse(remaining.contains("Earlier"), remaining);
      assertTrue(remaining.contains("Position sync   snap"), remaining);
      tick.run();
      Set<Integer> current = displays.ids();
      current.removeAll(trail);
      assertRemoved(viewer.wire, current);
    }
  }

  private static final class HitboxDisplays {
    private final Map<Integer, EntitySpawnData> edges = new HashMap<>();
    private final Map<Integer, Integer> states = new HashMap<>();
    private Integer labelId;
    private Position labelPosition;

    Set<Integer> ids() {
      Set<Integer> ids = new HashSet<>(edges.keySet());
      assertTrue(ids.add(labelId));
      return ids;
    }

    Set<Integer> edgesOf(de.jpx3.intave.block.type.Material material) {
      int state = Blocks.forProtocol(777).defaultStateId(material);
      return states.entrySet().stream().filter(entry -> entry.getValue() == state).map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    void assertEdges(de.jpx3.intave.block.type.Material material, int count) {
      assertEquals(count, edgesOf(material).size(), material.name());
    }

    String readChange(EmbeddedChannel wire, BoundingBox expectedBox) {
      // The label's text comes last. Track all preceding display spawns and updates like the client.
      while (wire.outboundMessages().size() > 1) {
        Object packet = read(wire);
        if (packet instanceof EntitySpawnData spawn) {
          if (spawn.entityType().path().equals("text_display")) {
            assertNull(labelId, "Only the latest hitbox should have a label");
            labelId = spawn.entityId();
            labelPosition = spawn.position();
          } else {
            assertEquals("block_display", spawn.entityType().path());
            assertNull(edges.put(spawn.entityId(), spawn));
          }
        } else if (packet instanceof EntityPositionUpdate move) {
          if (Objects.equals(labelId, move.entityId())) {
            labelPosition = move.position();
          } else {
            assertTrue(edges.containsKey(move.entityId()));
          }
        } else {
          var metadata = assertInstanceOf(EntityMetadataEntries.class, packet);
          var edge = edges.get(metadata.entityId());
          assertNotNull(edge);
          metadata.collectMetadata(777, edge.typeData(), (index, field, value, description) -> {
            if (field.name.equals("block_state")) {
              states.put(edge.entityId(), (Integer) value);
            }
          });
        }
      }
      assertEquals(edges.keySet(), states.keySet());
      assertEquals(Position.of(expectedBox.centerX(), expectedBox.maxY + 0.12, expectedBox.centerZ()), labelPosition);
      return readHitboxLabel(wire, labelId);
    }
  }

  private static String readHitboxLabel(EmbeddedChannel wire, int labelId) {
    ByteBuf packet = wire.readOutbound();
    assertNotNull(packet);
    String text = null;
    try {
      VARINT.decode(packet);
      assertEquals(labelId, VARINT.decode(packet));
      int index;
      while ((index = packet.readUnsignedByte()) != 255) {
        int serializer = VARINT.decode(packet);
        switch (index) {
          case 12 -> {
            packet.readFloat();
            packet.readFloat();
            packet.readFloat();
          }
          case 15, 27 -> packet.readByte();
          case 16, 24 -> VARINT.decode(packet);
          case 23 -> {
            assertEquals(5, serializer);
            text = ComponentSerializer.parse(ChatComponent.NBT_CODEC.decode(packet).json())[0].toPlainText();
          }
          default -> fail("Unexpected text display metadata " + index);
        }
      }
    } finally {
      packet.release();
    }
    assertNotNull(text);
    return text;
  }

  private static void assertRemoved(EmbeddedChannel wire, Set<Integer> ids, boolean expectEmptyAfter) {
    EntityDestroyPacket destroy = assertInstanceOf(EntityDestroyPacket.class, read(wire));
    assertEquals(ids.size(), destroy.entityCount());
    assertEquals(ids, Arrays.stream(destroy.entityIds()).boxed().collect(Collectors.toSet()));
    if (expectEmptyAfter) assertNull(wire.readOutbound());
  }

  private static void assertRemoved(EmbeddedChannel wire, Set<Integer> ids) {
    assertRemoved(wire, ids, true);
  }

  private static Object read(EmbeddedChannel wire) {
    return read(wire, 777);
  }

  private static Object read(EmbeddedChannel wire, int protocol) {
    ByteBuf packet = wire.readOutbound();
    assertNotNull(packet);
    try {
      return WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, packet);
    } finally {
      packet.release();
    }
  }
}
