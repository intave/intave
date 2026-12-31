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

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.nayoro.NayoroEventSubscriptionLinker;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.packet.contract.immutable.UseItemOnPacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.SlabType;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.PacketTerrain;
import de.jpx3.intave.world.permission.BlockPlacePermissionCheck;
import de.jpx3.intave.world.permission.WorldPermission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.block.type.Material.SCAFFOLDING;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.USE_ITEM_ON;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class ScaffoldingPlacementTest {
  private static final BlockPosition TARGET = new BlockPosition(4, 64, 4);

  @BeforeEach
  void setupVersion() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_4_1);
  }

  @Test
  void directPlacementRequiresSupportAndUsesTheDestinationFluid() {
    for (int protocol : new int[]{VER_1_14_4, VER_1_21_4, Blocks.LATEST_PROTOCOL}) {
      var user = PacketTerrain.client(protocol);
      PacketTerrain.put(user, TARGET, Material.STONE);
      assertNull(BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.NORTH, 0.5F));
      PacketTerrain.put(user, TARGET.up(), Material.WATER);
      var base = BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.UP, 1);
      assertEquals(TARGET.up(), base.position);
      assertSame(scaffold(user, 0).withProperty(WATERLOGGED, true), base.state);

      PacketTerrain.put(user, TARGET.up(), user.blocks().stateAt(TARGET.up()).withProperty(LEVEL, 2));
      assertSame(scaffold(user, 0), BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.UP, 1).state);
      PacketTerrain.put(user, TARGET.north().west(), scaffold(user, 3));
      var side = BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.NORTH, 0.5F);
      assertSame(scaffold(user, 4).withProperty(BOTTOM, true), side.state);
      PacketTerrain.put(user, TARGET.north().west(), scaffold(user, 6));
      assertNull(BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.NORTH, 0.5F));
    }
  }

  @Test
  void onlyAFullSupportingTopFaceStartsAColumn() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var slab = Blocks.forProtocol(user.protocolVersion()).get(Material.OAK_SLAB).defaultBlockState();
    PacketTerrain.put(user, TARGET, slab);
    assertNull(BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.UP, 0.5F));
    PacketTerrain.put(user, TARGET, Material.OAK_LEAVES);
    assertNull(BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.UP, 1));
    PacketTerrain.put(user, TARGET, slab.withProperty(SLAB_TYPE, SlabType.TOP));
    assertSame(scaffold(user, 0), BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.UP, 1).state);
  }

  @Test
  void supportShapesFollowTheClientProtocol() {
    for (int protocol : new int[]{VER_1_15_2, VER_1_16, VER_1_20_2, Blocks.LATEST_PROTOCOL}) {
      var user = PacketTerrain.client(protocol);
      PacketTerrain.put(user, TARGET, Material.SOUL_SAND);
      assertEquals(protocol >= VER_1_16, BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.UP, 1) != null);
      PacketTerrain.put(user, TARGET, Material.CHORUS_FLOWER);
      assertEquals(protocol < VER_1_20_2, BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.UP, 1) != null);
    }
  }

  @Test
  void sideClickGrowsPastTheWholeColumnAndUsesTheClosestSupport() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    for (int height = 0; height < 10; height++) {
      PacketTerrain.put(user, TARGET.up(height), scaffold(user, 4));
    }
    var top = TARGET.up(10);
    var extension = BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.EAST, 0.5F);
    assertEquals(top, extension.position);
    assertSame(scaffold(user, 4), extension.state);
    PacketTerrain.put(user, top.west(), scaffold(user, 1));
    assertSame(scaffold(user, 2), BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.DOWN, 0).state);
    PacketTerrain.put(user, top, Material.STONE);
    assertNull(BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.WEST, 0.5F));
    assertEquals(TARGET.east(), BlockPlacement.resolve(user, Material.STONE, TARGET, Direction.EAST, 0.5F).position);
  }

  @Test
  void adjacentScaffoldingAlsoStartsAnExtension() {
    var user = PacketTerrain.client(VER_1_14_4);
    PacketTerrain.put(user, TARGET, Material.STONE);
    PacketTerrain.put(user, TARGET.east(), scaffold(user, 0));
    var extension = BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.EAST, 0.5F);
    assertEquals(TARGET.east().up(), extension.position);
    assertSame(scaffold(user, 0), extension.state);
    assertNull(BlockPlacement.resolve(user, Material.DIRT, TARGET, Direction.EAST, 0.5F));
  }

  @Test
  void topClicksExtendAlongYawThroughPendingPredictionsIncludingTheFallingBlock() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    user.meta().movement().rotationYaw = -90;
    PacketTerrain.put(user, TARGET, scaffold(user, 0));
    PacketTerrain.put(user, TARGET.east(2), Material.WATER);
    for (int distance = 1; distance <= 7; distance++) {
      var extension = BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.UP, 1);
      assertEquals(TARGET.east(distance), extension.position);
      assertSame(scaffold(user, distance).withProperty(BOTTOM, true).withProperty(WATERLOGGED, distance == 2), extension.state);
      assertTrue(user.world().predictBlockState(extension.position, extension.state, distance));
    }
    assertNull(BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.UP, 1));
    assertSame(scaffold(user, 0), user.blocks().stateAt(TARGET));
    user.world().acknowledgeBlockPredictions(user.world().epoch(), 7);
    assertEquals(Material.WATER, user.blocks().typeAt(TARGET.east(2)));
  }

  @Test
  void sneakingUsesThePacketFaceAndReversesItForInsideHits() throws Exception {
    var permissions = WorldPermission.class.getDeclaredField("blockPlacePermissionCheck");
    permissions.setAccessible(true);
    var previous = permissions.get(null);
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.register(new Nayoro());
      feedback.register(new NayoroEventSubscriptionLinker(null));
      var checks = new InteractionTestSupport();
      var user = PacketTerrain.client(VER_1_21_5);
      user.meta().movement().setPosition(4.5, 63, 4.5);
      user.meta().movement().setSneaking(true);
      var item = new ItemStack(MinecraftKey.withDefaultNamespace("scaffolding"), 8, user.protocolVersion());
      user.meta().inventory().playerInventory().updateHandEquipment(PlayerHand.MAIN_HAND, item).getAsBoolean();
      var meta = new Interaction.InteractionMeta();
      PacketTerrain.put(user, TARGET, scaffold(user, 0));
      for (boolean inside : new boolean[]{true, false}) {
        var destination = inside ? TARGET.west() : TARGET.east();
        PacketTerrain.put(user, inside ? TARGET.east() : TARGET.west(), Material.STONE);
        PacketTerrain.put(user, destination, Material.AIR);
        UseItemOnPacket packet = roundTrip(SERVERBOUND, USE_ITEM_ON, user.protocolVersion(), out -> {
          out.writeByte(0);
          BlockPosition.WIRE_STREAM_CODEC.encode(out, TARGET);
          out.writeByte(Direction.EAST.getIndex()).writeFloat(inside ? 0.5F : 1).writeFloat(0.5F).writeFloat(0.5F);
          out.writeBoolean(inside).writeBoolean(false).writeByte(42);
        });
        var interaction = checks.placement.prepare(user, null, packet, meta);
        assertEquals(InteractionType.PLACE, interaction.type());
        permissions.set(null, (BlockPlacePermissionCheck) (player, mainHand, position, face, state) -> position.equals(destination));
        var emulator = checks.interaction.emulator();
        assertEquals(EmulationResult.SUCCEEDED, emulator.emulate(interaction));
        assertEquals(destination, interaction.emulationBlockPosition());
        assertSame(scaffold(user, 1).withProperty(BOTTOM, true), user.blocks().stateAt(destination));
        assertSame(scaffold(user, 0), user.blocks().stateAt(TARGET));
        emulator.undo(interaction);
        assertEquals(Material.AIR, user.blocks().typeAt(destination));
      }
    } finally {
      permissions.set(null, previous);
    }
  }

  @Test
  void modernPlacementIgnoresTheBottomPlateAtThePlayersFeet() {
    for (int protocol : new int[]{VER_1_21_4, VER_1_21_5, Blocks.LATEST_PROTOCOL}) {
      var user = PacketTerrain.client(protocol);
      user.meta().movement().setPosition(5.5, 64, 4.5);
      user.meta().movement().rotationYaw = -90;
      PacketTerrain.put(user, TARGET, scaffold(user, 0));
      var extension = BlockPlacement.resolve(user, SCAFFOLDING, TARGET, Direction.UP, 1);
      assertEquals(protocol < VER_1_21_5, extension.intersectsPlayer(user));
    }
  }

  @Test
  void extensionStopsAtTheBuildLimitAndAtUnloadedChunks() {
    var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
    var edge = new BlockPosition(15, 255, 4);
    PacketTerrain.put(user, edge, scaffold(user, 0));
    user.meta().movement().rotationYaw = -90;
    assertNull(BlockPlacement.resolve(user, SCAFFOLDING, edge, Direction.SOUTH, 0.5F));
    assertNull(BlockPlacement.resolve(user, SCAFFOLDING, edge, Direction.UP, 1));
    PacketTerrain.put(user, edge.east(), Material.AIR);
    assertEquals(edge.east(), BlockPlacement.resolve(user, SCAFFOLDING, edge, Direction.UP, 1).position);
    user.meta().movement().setSneaking(true);
    var bottom = new BlockPosition(4, 0, 4);
    PacketTerrain.put(user, bottom, scaffold(user, 0));
    assertNull(BlockPlacement.resolve(user, SCAFFOLDING, bottom, Direction.DOWN, 0));
  }

  private static BlockState scaffold(User user, int distance) {
    return Blocks.forProtocol(user.protocolVersion()).get(SCAFFOLDING).defaultBlockState().withProperty(STABILITY_DISTANCE, distance);
  }
}
