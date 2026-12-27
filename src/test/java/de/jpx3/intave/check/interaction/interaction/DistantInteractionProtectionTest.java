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

package de.jpx3.intave.check.interaction.interaction;

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.check.interaction.Scaffold;
import de.jpx3.intave.check.interaction.scaffold.BlockRotation;
import de.jpx3.intave.check.interaction.scaffold.RotationFlick;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemOnPacket;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Proxy;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class DistantInteractionProtectionTest {
  private static final BlockPosition DISTANT = new BlockPosition(100_000, 64, 100_000);

  @Test
  void interactionChecksIgnoreAndCancelDistantTargetsWithoutWorldAccess() throws Exception {
    try (var modules = new NativeFeedbackTestSupport()) {
      InteractionTestSupport support = new InteractionTestSupport();
      User user = userWithGuardedWorld(769);

      // Distant block placement must be cancelled before any world/cache lookup.
      MutableUseItemOnPacket place = WirePackets.createPlayPacket(Client.USE_ITEM_ON, 769);
      place.setBlockPosition(DISTANT);
      place.setDirection(Direction.UP);
      place.setHand(PlayerHand.MAIN_HAND);
      place.setHitPosition(new RawVector3d(0.5, 1.0, 0.5));
      PacketReceiveEvent placeEvent = new PacketReceiveEvent(user, place);
      FlagCancellable placeCancel = new FlagCancellable();
      support.interaction.receiveInteractionAndPlace(user, placeCancel, place, placeEvent);
      assertTrue(placeCancel.isCancelled());

      // Distant block break must be cancelled before any world/cache lookup.
      MutableBlockDigPacket breakStart = WirePackets.createPlayPacket(Client.BLOCK_DIG, 769);
      breakStart.setAction(PlayerDigAction.START_DESTROY_BLOCK);
      breakStart.setBlockPosition(DISTANT);
      breakStart.setDirection(Direction.UP);
      FlagCancellable breakCancel = new FlagCancellable();
      support.interaction.receiveBreak(user, breakCancel, breakStart);
      assertTrue(breakCancel.isCancelled());

      // Non-block dig packet with spoofed distant position must not touch world/cache or cancel drop.
      MutableBlockDigPacket drop = WirePackets.createPlayPacket(Client.BLOCK_DIG, 769);
      drop.setAction(PlayerDigAction.DROP_ITEM);
      drop.setBlockPosition(DISTANT);
      drop.setDirection(Direction.DOWN);
      FlagCancellable dropCancel = new FlagCancellable();
      support.interaction.receiveBreak(user, dropCancel, drop);
      assertFalse(dropCancel.isCancelled());

      // Legitimate 1.8 direct item use (face 255, target -1,-1,-1) must not touch world/cache or cancel even far from origin.
      User legacyUser = userWithGuardedWorld(47);
      legacyUser.meta().movement().setPosition(new Position(100_000.5, 64.0, 100_000.5));
      legacyUser.meta().movement().setLastPosition(100_000.5, 64.0, 100_000.5);
      MutableUseItemOnPacket legacyUse = WirePackets.createPlayPacket(Client.USE_ITEM_ON, 47);
      legacyUse.setBlockPosition(new BlockPosition(-1, -1, -1));
      legacyUse.setDirection(null);
      legacyUse.setHitPosition(new RawVector3d(0, 0, 0));
      PacketReceiveEvent legacyEvent = new PacketReceiveEvent(legacyUser, legacyUse);
      FlagCancellable legacyCancel = new FlagCancellable();
      support.interaction.receiveInteractionAndPlace(legacyUser, legacyCancel, legacyUse, legacyEvent);
      assertFalse(legacyCancel.isCancelled());

      // Scaffold sub-checks that inspect blocks must ignore distant targets without world access.
      Scaffold scaffold = (Scaffold) ReflectionFactory.getReflectionFactory()
        .newConstructorForSerialization(Scaffold.class, Object.class.getConstructor()).newInstance();
      new BlockRotation(user, scaffold).receivePlacementPacket(user, place);
      new RotationFlick(user, scaffold).receivePlacementPacket(user, place);

      // Distant breakingTarget after teleport must be treated as disappeared without touching blockCache.
      assertTrue(support.breaking.targetDisappeared(user, DISTANT));
    }
  }

  private static User userWithGuardedWorld(int protocol) {
    World world = FakeWorldFactory.createWorld((method, args) -> switch (method) {
      case "getMinHeight" -> -64;
      case "getMaxHeight" -> 320;
      case "isChunkLoaded", "getBlockAt", "getChunkAt" ->
        throw new AssertionError("Unexpected world/chunk access: " + method);
      default -> null;
    });
    UUID id = UUID.randomUUID();
    Player player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0.5, 64.0, 0.5);
      case "getUniqueId" -> id;
      case "getName" -> "Tester";
      case "isOnline" -> true;
      default -> null;
    });
    BlockCache guardedCache = (BlockCache) Proxy.newProxyInstance(
      BlockCache.class.getClassLoader(),
      new Class<?>[]{BlockCache.class},
      (proxy, method, args) -> {
        throw new AssertionError("Unexpected BlockCache access: " + method.getName());
      }
    );
    User user = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> guardedCache;
      case "binding" -> playBinding(protocol);
      default -> null;
    });
    user.meta().movement().setPosition(new Position(0.5, 64.0, 0.5));
    user.meta().movement().setLastPosition(0.5, 64.0, 0.5);
    return user;
  }

  private static Binding playBinding(int protocol) {
    EmbeddedChannel channel = new EmbeddedChannel();
    channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    Binding binding = Binding.bind(channel);
    try {
      var state = Binding.class.getDeclaredField("connectionState");
      state.setAccessible(true);
      state.set(binding, ConnectionState.PLAY);
      var version = Binding.class.getDeclaredField("protocolVersion");
      version.setAccessible(true);
      version.set(binding, protocol);
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
    return binding;
  }

  private static final class FlagCancellable implements Cancellable {
    private boolean cancelled;

    @Override
    public boolean isCancelled() {
      return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
      this.cancelled = cancel;
    }
  }
}
