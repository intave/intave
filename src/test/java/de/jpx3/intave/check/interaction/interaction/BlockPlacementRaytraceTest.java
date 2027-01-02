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

import de.jpx3.intave.block.access.FakeFallbackBlock;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.PositionAndRotation;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.check.interaction.interaction.BlockRaytraceCheck.Decision.ALLOW;
import static de.jpx3.intave.check.interaction.interaction.BlockRaytraceCheck.Decision.CORRECT;
import static de.jpx3.intave.check.interaction.interaction.BlockRaytraceCheck.PreprocessResult.FAILED_CRITICAL;
import static de.jpx3.intave.check.interaction.interaction.BlockRaytraceCheck.PreprocessResult.OK;
import static de.jpx3.intave.version.MinecraftVersions.VER1_8_0;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_17;
import static org.junit.jupiter.api.Assertions.*;

final class BlockPlacementRaytraceTest {
  private static final BlockPosition SUPPORT = new BlockPosition(0, 63, 0);
  private static final Rotation TOWARD_FACE = new Rotation(180, 77);
  private final MockFullBlockStaticPlane blocks = new MockFullBlockStaticPlane();
  private final List<BlockPosition> worldReads = new ArrayList<>();
  private boolean supportRemoved;
  private NativeFeedbackTestSupport modules;
  private List<UUID> reports;
  private User user;
  private BlockRaytraceCheck check;
  private BlockInteraction placement;

  @BeforeEach
  void setUp() throws ReflectiveOperationException {
    modules = new NativeFeedbackTestSupport();
    reports = modules.captureReports();
    MinecraftVersion.setCurrent(VER1_8_0);
    blocks.setStone(SUPPORT.getX(), SUPPORT.getY(), SUPPORT.getZ());
    var world = FakeWorldFactory.createWorld((method, args) -> switch (method) {
      case "isChunkLoaded" -> true;
      case "getBlockAt" -> {
        var pos = new BlockPosition((int) args[0], (int) args[1], (int) args[2]);
        worldReads.add(pos);
        yield new FakeFallbackBlock(null) {
          @Override
          public Material getType() {
            return supportRemoved && pos.equals(SUPPORT) ? Material.AIR : blocks.typeAt(pos);
          }
        };
      }
      default -> null;
    });
    var player = FakePlayerFactory.createPlayer((method, args) -> method.equals("getWorld") ? world : null);
    user = UserFactory.createTestUserFor(player, (ignored, key) -> switch (key) {
      case "protocolVersion" -> VER_1_17;
      case "blockCache" -> blocks;
      default -> null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    var movement = user.meta().movement();
    movement.setPosition(0.5, 64, 1.5);
    movement.setLastPosition(0.5, 64, 1.2);
    movement.setRotation(0, 0);
    check = new InteractionTestSupport(true).raytrace;
    placement = new BlockInteraction(0, null, world, player, SUPPORT, Direction.SOUTH.getIndex(),
      InteractionType.PLACE, Material.DIRT, null, PlayerHand.MAIN_HAND, null, 0.5f, 0.5f, 1, -1);
  }

  @AfterEach
  void tearDown() throws Exception {
    if (user != null) {
      UserRepository.unregisterUser(user.player());
    }
    modules.close();
  }

  @Test
  void itemUseFacingAloneCannotConfirmAMovingPlacement() {
    user.meta().movement().noteItemUseFacing(TOWARD_FACE);
    assertEquals(FAILED_CRITICAL, check.preprocess(user, placement));
    assertTrue(reports.isEmpty());
    var view = new PositionAndRotation(user.meta().movement().position(), user.meta().movement().rotation());
    assertEquals(CORRECT, check.check(user, placement, view, view));
    assertEquals(List.of(user.id()), reports);
  }

  @Test
  void finalMissInEmptySpaceOnlyInspectsTheSupport() {
    assertEquals(FAILED_CRITICAL, check.preprocess(user, placement));
    var view = new PositionAndRotation(user.meta().movement().position(), user.meta().movement().rotation());
    assertEquals(CORRECT, check.check(user, placement, view, view));
    assertEquals(List.of(user.id()), reports);
    assertEquals(List.of(SUPPORT), worldReads);
  }

  @Test
  void lookingAtAnotherSolidBlockStillReportsThePlacement() {
    var other = new BlockPosition(0, 65, 3);
    blocks.setStone(other.getX(), other.getY(), other.getZ());
    assertEquals(FAILED_CRITICAL, check.preprocess(user, placement));
    var view = new PositionAndRotation(user.meta().movement().position(), user.meta().movement().rotation());
    assertEquals(CORRECT, check.check(user, placement, view, view));
    assertEquals(other, placement.raytraceResult().getBlockPos());
    assertEquals(List.of(user.id()), reports);
    assertEquals(List.of(SUPPORT, other), worldReads);
  }

  @Test
  void aSupportRemovedBeforeTheFinalCheckDoesNotAccuseThePlayer() {
    assertEquals(FAILED_CRITICAL, check.preprocess(user, placement));
    supportRemoved = true;
    var view = new PositionAndRotation(user.meta().movement().position(), user.meta().movement().rotation());
    assertEquals(CORRECT, check.check(user, placement, view, view));
    assertTrue(reports.isEmpty());
  }

  @Test
  void theNextLookCanConfirmThePlacement() {
    assertEquals(FAILED_CRITICAL, check.preprocess(user, placement));
    var turned = new PositionAndRotation(user.meta().movement().position(), TOWARD_FACE);
    // Keep the accepted ray on the prediction path without writing to a Bukkit world.
    placement.setEmulated();
    assertEquals(ALLOW, check.check(user, placement, turned, turned.withYaw(0)));
    assertEquals(SUPPORT, placement.raytraceResult().getBlockPos());
    assertEquals(Direction.SOUTH, placement.raytraceResult().sideHit);
    assertTrue(reports.isEmpty());
  }

  @Test
  void nonPlacementInteractionsKeepTheirItemUseFacing() {
    placement.overrideType(InteractionType.INTERACT);
    user.meta().movement().noteItemUseFacing(TOWARD_FACE);
    assertEquals(OK, check.preprocess(user, placement));
    assertTrue(reports.isEmpty());
  }

  @Test
  void aViewOnTheSupportFacePassesImmediately() {
    user.meta().movement().setRotation(TOWARD_FACE.yaw(), TOWARD_FACE.pitch());
    assertEquals(OK, check.preprocess(user, placement));
    assertTrue(reports.isEmpty());
  }
}
