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

package de.jpx3.intave.test;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.cache.BlockCaches;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.interaction.interaction.BlockInteraction;
import de.jpx3.intave.check.interaction.interaction.InteractionType;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.CookieRequestPacket;
import de.jpx3.intave.packet.contract.immutable.PingPacket;
import de.jpx3.intave.packet.contract.immutable.ResourcePackPushPacket;
import de.jpx3.intave.packet.contract.immutable.ResourcePackStatusPacket;
import de.jpx3.intave.packet.contract.mutable.MutableArmAnimationPacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockChangedAckPacket;
import de.jpx3.intave.packet.contract.mutable.MutableKeepAliveInPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.PongWirePacket;
import de.jpx3.intave.packet.wire.connection.ResourcePackStatusWirePacket;
import de.jpx3.intave.packet.wire.cookie.CookieResponseWirePacket;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.version.ServerProtocolVersion;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import static de.jpx3.intave.packet.contract.PacketType.Client.ARM_ANIMATION;
import static de.jpx3.intave.packet.contract.PacketType.Server.BLOCK_CHANGED_ACK;
import static de.jpx3.intave.packet.contract.PacketType.Server.PING;

public final class NativePacketTests extends IntegrationTests {
  public NativePacketTests() {
    super("PR");
  }

  @Test(testCode = "use-effects", severity = Severity.ERROR)
  public void testEffectiveItemUseEffects() throws ReflectiveOperationException {
    if (new MinecraftVersion("1.21.11").below()) return;
    User user = UserFactory.createFallback();
    user.meta().protocol().setProtocolVersion(ProtocolMetadata.VER_1_21_11);
    ItemStack spear = new ItemStack(Material.valueOf("WOODEN_SPEAR"));
    ItemProperties.ItemUseProfile profile = ItemProperties.itemUseProfile(user, spear);
    assertNotNull(profile);
    assertTrue(profile.canSprint());
    assertEquals(1.0F, profile.speedMultiplier());
    java.lang.reflect.Method createItem = org.bukkit.inventory.ItemFactory.class.getMethod("createItemStack", String.class);
    ItemStack modified = (ItemStack) createItem.invoke(Bukkit.getItemFactory(),
      "minecraft:wooden_spear[minecraft:use_effects={can_sprint:false,speed_multiplier:0.5}]");
    profile = ItemProperties.itemUseProfile(user, modified);
    assertFalse(profile.canSprint());
    assertEquals(0.5F, profile.speedMultiplier());
    ItemStack removed = (ItemStack) createItem.invoke(Bukkit.getItemFactory(), "minecraft:wooden_spear[!minecraft:use_effects]");
    profile = ItemProperties.itemUseProfile(user, removed);
    assertFalse(profile.canSprint());
    assertEquals(0.2F, profile.speedMultiplier());
    profile = ItemProperties.itemUseProfile(user, new ItemStack(Material.valueOf("SHIELD")));
    assertFalse(profile.canSprint());
    assertEquals(0.2F, profile.speedMultiplier());
  }

  @Test(testCode = "native-protocol", severity = Severity.ERROR)
  public void testNativeProtocolMatchesSharedVersionResource() throws ReflectiveOperationException {
    if (MinecraftVersions.VER26_2.below()) return;
    Object version = Class.forName("net.minecraft.SharedConstants").getMethod("getCurrentVersion").invoke(null);
    int nativeProtocol = (int) Class.forName("net.minecraft.WorldVersion").getMethod("protocolVersion").invoke(version);
    assertEquals(nativeProtocol, ServerProtocolVersion.current());
  }

  @Test(testCode = "block-ack-routing", severity = Severity.ERROR)
  public void testNativeBlockAcknowledgementRouting() {
    if (MinecraftVersions.VER26_2.below()) return;
    org.bukkit.World world = Bukkit.getWorlds().get(0);
    org.bukkit.entity.Player player = FakePlayerFactory.createPlayer((name, args) ->
      name.equals("getWorld") ? world : null);
    BlockCache cache = BlockCaches.cacheForPlayerWithResolver(player, null);
    User user = UserFactory.createTestUserFor(player, (ignored, key) -> {
      if (key.equals("protocolVersion")) return ServerProtocolVersion.current();
      if (key.equals("blockCache")) return cache;
      return null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    try {
      cache.setClientSpeculationValue(world, 0, 64, 0, Material.AIR, 0, 37);
      cache.setClientSpeculationValue(world, 1, 64, 0, Material.AIR, 0, 38);
      de.jpx3.intave.item.ItemStack stone = new de.jpx3.intave.item.ItemStack(
        MinecraftKey.withDefaultNamespace("stone"), 1, user.protocolVersion());
      BlockInteraction placement = new BlockInteraction(0, null, world, player, null, 1,
        InteractionType.PLACE, Material.STONE, stone,
        PlayerHand.MAIN_HAND, null, 0.5F, 1F, 0.5F, 37);
      placement.setEmulated();
      placement.markPlacementEmulated();
      placement.setEmulationPosition(new BlockPosition(0, 64, 0));
      Interaction.InteractionMeta interactionMeta =
        (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
      interactionMeta.speculativeInteraction = placement;
      Interaction check = IntavePlugin.singletonInstance().checks().searchCheck(Interaction.class);
      // 26.2 sends a swing after successful placement. 26.3 proceeds without one.
      if (MinecraftVersions.VER26_3.below()) {
        MutableArmAnimationPacket swing = WirePackets.createPlayPacket(ARM_ANIMATION, user.protocolVersion());
        check.receiveSwingContext(user, swing, new PacketReceiveEvent(user, swing));
      }
      check.receivePong(user, new PongWirePacket(0));
      assertTrue(cache.isClientSpeculatingAt(0, 64, 0));
      assertFalse(cache.currentlyInOverride(0, 64, 0));
      MutableBlockChangedAckPacket ack = WirePackets.createPlayPacket(BLOCK_CHANGED_ACK, user.protocolVersion());
      ack.setSequenceNumber(37);
      PacketSendEvent event = new PacketSendEvent(user, ack);
      PacketEventBus.dispatch(event);
      assertEquals(1, event.sendAfter().size());
      Packet feedback = event.sendAfter().get(0);
      assertTrue(feedback instanceof PingPacket || feedback instanceof CookieRequestPacket || feedback instanceof ResourcePackPushPacket);
      assertTrue(cache.isClientSpeculatingAt(0, 64, 0));
      assertFalse(cache.currentlyInOverride(0, 64, 0));
      Packet replyPacket;
      if (feedback instanceof PingPacket) {
        replyPacket = new PongWirePacket(((PingPacket) feedback).id());
      } else if (feedback instanceof CookieRequestPacket) {
        replyPacket = new CookieResponseWirePacket(((CookieRequestPacket) feedback).key(), null);
      } else {
        replyPacket = new ResourcePackStatusWirePacket(((ResourcePackPushPacket) feedback).id(), ResourcePackStatusPacket.INVALID_URL);
      }
      PacketReceiveEvent reply = new PacketReceiveEvent(user, replyPacket);
      PacketEventBus.dispatch(reply);
      assertTrue(reply.isCancelled());
      assertFalse(cache.isClientSpeculatingAt(0, 64, 0));
      assertTrue(cache.currentlyInOverride(0, 64, 0));
      assertEquals(Material.AIR, cache.peekStateAt(0, 64, 0).type());
      assertTrue(cache.isClientSpeculatingAt(1, 64, 0));
      assertFalse(cache.currentlyInOverride(1, 64, 0));

      // Missing swings still cancel legacy predictions, but cannot cancel 26.3 placements.
      cache.setClientSpeculationValue(world, 0, 64, 0, Material.AIR, 0, 38);
      interactionMeta.speculativeInteraction = placement;
      check.receivePong(user, new PongWirePacket(0));
      assertEquals(MinecraftVersions.VER26_3.atOrAbove(), cache.isClientSpeculatingAt(0, 64, 0));

      BlockInteraction deferredPlacement = new BlockInteraction(1, null, world, player, null, 1,
        InteractionType.PLACE, Material.STONE, stone,
        PlayerHand.MAIN_HAND, null, 0.5F, 1F, 0.5F, 39);
      interactionMeta.speculativeInteraction = deferredPlacement;
      check.receivePong(user, new PongWirePacket(0));
      assertEquals(MinecraftVersions.VER26_3.atOrAbove() ? InteractionType.PLACE : InteractionType.INTERACT,
        deferredPlacement.type());
      assertTrue(interactionMeta.speculativeInteraction == null);
    } finally {
      UserRepository.unregisterUser(player);
    }
  }
}
