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

package de.jpx3.intave.check.network.protocol;

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.cache.PlaybackBlockCacheView;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.check.interaction.Scaffold;
import de.jpx3.intave.check.interaction.interaction.BlockInteraction;
import de.jpx3.intave.check.interaction.interaction.BlockRaytraceCheck;
import de.jpx3.intave.check.interaction.interaction.InteractionType;
import de.jpx3.intave.check.interaction.interaction.MultiActions;
import de.jpx3.intave.check.interaction.scaffold.Facing;
import de.jpx3.intave.module.dispatch.MovementDispatcherTestSupport;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.test.record.MaterialVariantStore;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.module.tracker.block.BlockUpdateTracker;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.ItemUseRequest;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.PositionAndRotation;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.trustfactor.TrustFactorTestSupport;
import de.jpx3.intave.version.MinecraftVersion;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.function.ThrowingConsumer;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.packet.contract.PacketType.Client.ARM_ANIMATION;
import static de.jpx3.intave.packet.contract.PacketType.Client.FLYING;
import static de.jpx3.intave.packet.contract.PacketType.Client.POSITION;
import static de.jpx3.intave.packet.contract.PacketType.Client.TRANSACTION_IN;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.share.Direction.NORTH;
import static de.jpx3.intave.share.PlayerDigAction.ABORT_DESTROY_BLOCK;
import static de.jpx3.intave.share.PlayerDigAction.START_DESTROY_BLOCK;
import static de.jpx3.intave.version.MinecraftVersions.VER1_13_0;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static org.junit.jupiter.api.Assertions.*;

final class LegacyBlockScenarios extends LegacyPacketScenarios {
  private static final BlockPosition TARGET = new BlockPosition(0, 65, 6);
  private final PlaybackBlockCacheView blocks;
  private final List<ItemUseRequest> forwarded = new ArrayList<>();
  private Interaction interaction;
  private BlockRaytraceCheck raytrace;
  private MultiActions multiActions;

  LegacyBlockScenarios() {
    var recording = MovementRecording.create(VER_1_8, VER1_13_0);
    recording.collisionShapes().put(Material.STONE, Map.of(0, BlockShapes.originCube()));
    recording.collisionShapes().put(Material.RED_BED, Map.of(0, BlockShapes.column(16, 0, 9)));
    recording.collisionShapes().put(Material.CHEST, Map.of(0, BlockShapes.column(14, 0, 14)));
    blocks = new PlaybackBlockCacheView(recording);
  }

  static DynamicTest block(String setting, ThrowingConsumer<LegacyBlockScenarios> test) {
    return scenario(setting, LegacyBlockScenarios::new, session -> {
      session.linkInteractions();
      test.accept(session);
    });
  }

  private void linkInteractions() throws ReflectiveOperationException {
    // This server version reads the material via Bukkit without requiring a live native world.
    MinecraftVersion.setCurrent(VER1_13_0);
    var support = new InteractionTestSupport();
    interaction = support.interaction;
    raytrace = support.raytrace;
    multiActions = support.multiActions;
    field(Check.class, "plugin").set(interaction, TrustFactorTestSupport.pluginWithBundledSettings());
    field(Interaction.class, "raytraceEnabled").setBoolean(interaction, true);
    linker.linkSubscriptionsIn(new BlockUpdateTracker());
    linker.linkSubscriptionsIn(new Facing(enabledCheck(Scaffold.class)));
    linker.linkSubscriptionsIn(interaction);
    setHotbarItem(client, 0, null);
  }

  @Override
  BlockCache worldBlocks() {
    return blocks;
  }

  @Override
  World createWorld() {
    return (World) Proxy.newProxyInstance(World.class.getClassLoader(), new Class<?>[]{World.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "isChunkLoaded" -> true;
        case "getBlockAt" -> blockAt((int) args[0], (int) args[1], (int) args[2]);
        case "equals" -> proxy == args[0];
        case "hashCode" -> System.identityHashCode(proxy);
        default -> throw new UnsupportedOperationException(method.toString());
      });
  }

  private Block blockAt(int x, int y, int z) {
    return (Block) Proxy.newProxyInstance(Block.class.getClassLoader(), new Class<?>[]{Block.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getX" -> x;
        case "getY" -> y;
        case "getZ" -> z;
        case "getType" -> blocks.typeAt(x, y, z);
        case "getWorld" -> client.player().getWorld();
        default -> throw new AssertionError(method);
      });
  }

  private void standAt(double z) {
    var movement = client.meta().movement();
    movement.setPosition(0.5, 64, z);
    movement.setLastPosition(0.5, 64, z);
    movement.setVerifiedLastPosition(movement.position(), "facing block");
    movement.setOnGround(true);
    movement.setRotation(0, 0);
    movement.setLastRotation(0, 0);
  }

  private void control(Material material) {
    blocks.updateBlocks(Map.of(TARGET, MaterialVariantStore.of(material, 0)));
    standAt(3.5);
    assertFalse(prevented(TARGET, NORTH), "ordinary right click");
    tick();
    assertClean();
  }

  private RawVector3d cursor(Direction face) {
    double inset = blocks.typeAt(TARGET) == Material.CHEST ? 0.0625 : 0;
    return new RawVector3d(0.5, 0.5625, face == NORTH ? inset : 1 - inset);
  }

  private void click(String stack, BlockPosition target, Direction face, RawVector3d cursor) {
    var event = use(stack, target, face, cursor);
    if (!event.isCancelled()) {
      forwarded.add(assertInstanceOf(ItemUseRequest.class, event.packet()));
    }
  }

  private void finishClicks() {
    interaction.receiveMovement(client);
    drainReplays(packet -> forwarded.add(assertInstanceOf(ItemUseRequest.class, packet)));
  }

  private void sendAndResolve(String stack, BlockPosition target, Direction face, RawVector3d cursor) {
    forwarded.clear();
    click(stack, target, face, cursor);
    finishClicks();
  }

  private boolean prevented(BlockPosition target, Direction face) {
    sendAndResolve(null, target, face, cursor(face));
    // A cursor adjustment alone does not prevent the original block interaction.
    return forwarded.stream().noneMatch(request -> target.equals(request.blockPosition()) && request.direction() == face);
  }

  void atReachLimit(Material type) {
    control(type);
    standAt(TARGET.getZ() + cursor(NORTH).z() - 4.5);
    assertFalse(prevented(TARGET, NORTH), "legal survival reach");
    assertClean();
  }

  void outOfRange(Material type, double distance) {
    control(type);
    // Both positions are known. Compare with nominal survival reach even inside the
    // speculative position tolerance used by the general raytrace.
    standAt(TARGET.getZ() + cursor(NORTH).z() - distance);
    assertDetected(prevented(TARGET, NORTH), "a stationary click at " + distance + " blocks");
  }

  boolean clickAfterMovement(double distance, Client... updates) throws ReflectiveOperationException {
    return movementClick(distance, false, POSITION, updates);
  }

  boolean heldClickReplayed(double distance, Client resolution, Client... updates) throws ReflectiveOperationException {
    return movementClick(distance, true, resolution, updates);
  }

  private boolean movementClick(double distance, boolean delayedRotation, Client resolution, Client[] updates)
    throws ReflectiveOperationException {
    control(Material.CHEST);
    standAt(TARGET.getZ() + cursor(NORTH).z() - distance);
    var movement = client.meta().movement();
    blocks.updateBlocks(Map.of(movement.position().toBlockPosition().down(), MaterialVariantStore.of(Material.STONE, 0)));
    client.meta().connection().pendingClientChunkLoad(0, 0).run();
    var facing = new Rotation(delayedRotation ? 90 : 0, 0);
    movement.setRotation(facing);
    movement.setLastRotation(facing);
    try (var dispatcher = new MovementDispatcherTestSupport()) {
      MinecraftVersion.setCurrent(VER1_13_0);
      dispatcher.link(interaction);
      var position = movement.position();
      for (Client update : updates) {
        sendMovement(update, facing);
      }
      assertEquals(position, movement.verifiedLastPosition(), "only the position reporting changes");
      assertClean();
      forwarded.clear();
      click(null, TARGET, NORTH, cursor(NORTH));
      if (delayedRotation) {
        assertTrue(forwarded.isEmpty(), "hold until the rotation arrives");
      }
      sendMovement(resolution, Rotation.zero());
      assertFalse(interaction.receiveMovement(client), "the dispatcher must have resolved every held click");
      drainReplays(packet -> forwarded.add(assertInstanceOf(ItemUseRequest.class, packet)));
    }
    if (forwarded.isEmpty()) {
      return false;
    }
    assertClean();
    assertEquals(1, forwarded.size());
    assertEquals(TARGET, forwarded.getFirst().blockPosition());
    assertEquals(NORTH, forwarded.getFirst().direction());
    return true;
  }

  private void sendMovement(Client type, Rotation facing) {
    var movement = client.meta().movement();
    long before = movement.currentTick();
    assertFalse(move(type, movement.position(), facing, true).isCancelled(), type.name());
    assertEquals(before + 1, movement.currentTick(), type.name());
  }

  void reachAcrossRespawn() throws ReflectiveOperationException {
    control(Material.CHEST);
    double surface = TARGET.getZ() + cursor(NORTH).z();
    standAt(surface - 4.52);
    var movement = client.meta().movement();
    blocks.updateBlocks(Map.of(movement.position().toBlockPosition().down(), MaterialVariantStore.of(Material.STONE, 0)));
    client.meta().connection().pendingClientChunkLoad(0, 0).run();
    try (var dispatcher = new MovementDispatcherTestSupport()) {
      MinecraftVersion.setCurrent(VER1_13_0);
      dispatcher.link(interaction);
      sendMovement(FLYING, Rotation.zero());
      assertEquals(1, movement.lastPositionUpdate);
      requestRespawn(client);
      assertTrue(sendRespawn(client, true).isEmpty());
      assertFalse(prevented(TARGET, NORTH), "the previous position is still uncertain");
      assertClean();

      var sent = sendRespawn(client, false);
      assertEquals(1, movement.lastPositionUpdate, "wait for the client to process the respawn");
      movement.setRotation(90, 0);
      movement.setLastRotation(90, 0);
      assertTrue(use(null, TARGET, NORTH, cursor(NORTH)).isCancelled(), "hold a click awaiting rotation");
      var reply = NativeFeedbackTestSupport.acknowledgement(client, sent.getLast());
      assertTrue(receive(client, TRANSACTION_IN, reply.packet()).isCancelled());
      blocks.updateBlocks(Map.of(TARGET, MaterialVariantStore.of(Material.CHEST, 0)));
      standAt(surface - 4.5);
      assertFalse(interaction.receiveMovement(client), "the previous player's held click must be gone");
      assertFalse(prevented(TARGET, NORTH), "legal reach after respawn");
      assertClean();
      standAt(surface - 4.52);
      assertTrue(prevented(TARGET, NORTH), "the previous life cannot extend reach");
    }
  }

  void obstructedChest() {
    control(Material.CHEST);
    blocks.updateBlocks(Map.of(new BlockPosition(0, 65, 5), MaterialVariantStore.of(Material.STONE, 0)));
    assertDetected(prevented(TARGET, NORTH), "a chest click through solid stone");
  }

  void bedMining(double distance, boolean obstructed) {
    blocks.updateBlocks(Map.of(TARGET, MaterialVariantStore.of(Material.RED_BED, 0)));
    assertTrue(startBedMining(4.5), "the visible bed face is within survival reach");
    assertFalse(dig(ABORT_DESTROY_BLOCK, TARGET, Direction.DOWN).isCancelled());
    tick();
    assertClean();
    if (obstructed) {
      blocks.updateBlocks(Map.of(new BlockPosition(0, 65, 5), MaterialVariantStore.of(Material.STONE, 0)));
    }
    assertDetected(!startBedMining(distance), obstructed ? "mining a bed through stone" : "mining a bed at " + distance);
  }

  private boolean startBedMining(double distance) {
    var movement = client.meta().movement();
    double y = TARGET.getY() + 0.5 - movement.eyeHeight();
    double z = TARGET.getZ() - distance;
    movement.setPosition(0.5, y, z);
    movement.setLastPosition(0.5, y, z);
    movement.setVerifiedLastPosition(movement.position(), "facing bed");
    movement.setRotation(0, 0);
    movement.setLastRotation(0, 0);
    assertFalse(receive(client, ARM_ANIMATION).isCancelled());
    var start = dig(START_DESTROY_BLOCK, TARGET, NORTH);
    var forwardedDigs = new ArrayList<BlockDigPacket>();
    if (!start.isCancelled()) {
      forwardedDigs.add(assertInstanceOf(BlockDigPacket.class, start.packet()));
    }
    interaction.receiveMovement(client);
    drainReplays(packet -> {
      if (packet instanceof BlockDigPacket dig) {
        forwardedDigs.add(dig);
      }
    });
    return forwardedDigs.stream().anyMatch(dig -> dig.action() == START_DESTROY_BLOCK && TARGET.equals(dig.blockPosition()));
  }

  void hiddenFace() {
    control(Material.STONE);
    assertDetected(prevented(TARGET, Direction.SOUTH), "a click on the hidden block face");
  }

  void placementReach(double distance) {
    blocks.updateBlocks(Map.of(TARGET, MaterialVariantStore.of(Material.STONE, 0)));
    setHotbarItem(client, 0, "stone");
    standAt(TARGET.getZ() - 4.5);
    assertEquals(BlockRaytraceCheck.PreprocessResult.OK, raytrace.preprocess(client, stonePlacement(TARGET)));
    assertClean();

    standAt(TARGET.getZ() - distance);
    assertDetected(placementPrevented(TARGET), "a block placement at " + distance);
  }

  void chainedPlacements(int count) {
    setHotbarItem(client, 0, "stone");
    standAt(0.5);
    var movement = client.meta().movement();
    var first = new BlockPosition(0, 63, count);
    float pitch = (float) Math.toDegrees(Math.atan2(movement.eyeHeight() + 1 - 0.5625, count - 0.5));
    movement.setRotation(0, pitch);
    movement.setLastRotation(0, pitch);
    blocks.updateBlocks(Map.of(first, MaterialVariantStore.of(Material.STONE, 0)));
    assertFalse(placementPrevented(first), "first placement faces the support");
    assertClean();

    // Each new support is closer to the player. No intervening movement changed the aim.
    for (int z = count - 1; z > 0; z--) {
      var support = new BlockPosition(0, 63, z);
      blocks.updateBlocks(Map.of(support, MaterialVariantStore.of(Material.STONE, 0)));
      if (placementPrevented(support) || reports > 0) {
        return;
      }
    }
    fail("Allowed " + count + " placements requiring different pitches in one tick");
  }

  private boolean placementPrevented(BlockPosition target) {
    var placement = stonePlacement(target);
    if (raytrace.preprocess(client, placement) == BlockRaytraceCheck.PreprocessResult.OK) {
      return false;
    }
    var movement = client.meta().movement();
    var origin = new PositionAndRotation(movement.position(), movement.rotation());
    var decision = raytrace.check(client, placement, origin, origin);
    var hit = placement.raytraceResult();
    return switch (decision) {
      case DISCARD, CANCEL -> true;
      case CORRECT -> hit == null || !target.equals(hit.getBlockPos()) || hit.sideHit != NORTH;
      case ALLOW -> false;
    };
  }

  private BlockInteraction stonePlacement(BlockPosition target) {
    // Classification of a block item requires Bukkit's live material registry.
    var stack = client.meta().inventory().playerInventory().interactionItem(PlayerHand.MAIN_HAND);
    var placement = new BlockInteraction(1, null, client.player().getWorld(), client.player(), target,
      NORTH.getIndex(), InteractionType.PLACE, Material.STONE, stack, PlayerHand.MAIN_HAND, null,
      0.5F, 0.5625F, 0, -1);
    placement.capturePositionUncertainty(client);
    return placement;
  }

  void mismatchedPlacements() {
    control(Material.STONE);
    var lower = new BlockPosition(0, 62, 3);
    blocks.updateBlocks(Map.of(lower, MaterialVariantStore.of(Material.STONE, 0),
      lower.up(), MaterialVariantStore.of(Material.STONE, 0)));
    forwarded.clear();
    click("water_bucket", AIR_USE, null, new RawVector3d(0, 0.5, 0));
    click("stone", lower, Direction.UP, new RawVector3d(0, 0.9375, 0));
    finishClicks();
    boolean sentBoth = forwarded.stream().anyMatch(ItemUseRequest::isDirectItemUseRequest)
      && forwarded.stream().anyMatch(request -> lower.equals(request.blockPosition()) && request.direction() == Direction.UP);
    assertDetected(!sentBoth, "inconsistent use and placement below a solid floor");
  }

  void distantBlockFace(Direction face) {
    control(Material.STONE);
    sendAndResolve(null, AIR_USE, face, RawVector3d.ZERO);
    assertDetected(forwarded.stream().noneMatch(request -> AIR_USE.equals(request.blockPosition()) && request.hasDirection()),
      "a block face on the distant air-use sentinel");
  }

  void invalidBlockCursor(RawVector3d cursor) {
    control(Material.STONE);
    sendAndResolve(null, TARGET, NORTH, cursor);
    boolean valid = forwarded.stream().allMatch(request -> {
      var hit = request.hitPosition();
      return hit.x() <= 1 && hit.y() <= 1 && hit.z() <= 1;
    });
    assertDetected(valid, "an out-of-range block cursor " + cursor);
  }

  void nonCanonicalAirUse(String item, BlockPosition target, RawVector3d cursor) {
    setHotbarItem(client, 0, item);
    sendAndResolve(item, AIR_USE, null, RawVector3d.ZERO);
    assertEquals(1, forwarded.size(), "ordinary use in air");
    assertTrue(canonicalAirUse(forwarded.getFirst()));
    tick();
    assertClean();
    sendAndResolve(item, target, null, cursor);
    assertTrue(forwarded.isEmpty(), "invalid direct use must not be forwarded or replayed");
    assertEquals(1, reports);
  }

  private boolean canonicalAirUse(ItemUseRequest request) {
    return request.isDirectItemUseRequest() && AIR_USE.equals(request.blockPosition()) && request.hitPosition().lengthSqr() == 0;
  }

  void nearbyAirUse(String item) {
    var movement = client.meta().movement();
    movement.setPosition(0.5, 3, 0.5);
    movement.setLastPosition(0.5, 3, 0.5);
    movement.setVerifiedLastPosition(movement.position(), "near the origin");
    assertTrue(client.canInspectBlockTarget(BlockPosition.ORIGIN));
    nonCanonicalAirUse(item, BlockPosition.ORIGIN, RawVector3d.ZERO);
  }

  void placeWhileMining() {
    control(Material.STONE);
    setHotbarItem(client, 0, "stone");
    assertFalse(receive(client, ARM_ANIMATION).isCancelled());
    assertFalse(dig(START_DESTROY_BLOCK, TARGET, NORTH).isCancelled());
    tick();
    assertTrue(interaction.isBreakingBlock(client));
    assertClean();

    var placement = stonePlacement(TARGET);
    var event = new Cancellable() {
      private boolean cancelled;

      @Override public boolean isCancelled() { return cancelled; }
      @Override public void setCancelled(boolean value) { cancelled = value; }
    };
    assertTrue(multiActions.cancelInvalidPlacement(client, event, placement));
    assertTrue(event.isCancelled());
    assertEquals(1, reports);
    assertFalse(dig(ABORT_DESTROY_BLOCK, TARGET, Direction.DOWN).isCancelled());
    tick();
    assertFalse(interaction.isBreakingBlock(client));
    event.setCancelled(false);
    assertFalse(multiActions.cancelInvalidPlacement(client, event, placement));
    assertFalse(event.isCancelled(), "the same placement is legal after aborting");
    assertEquals(1, reports);
  }

  void mineDuringUse(String item) {
    control(Material.STONE);
    equipForUse(item);
    linker.linkSubscriptionsIn(multiActions);
    assertFalse(use(item, AIR_USE, null, RawVector3d.ZERO).isCancelled());
    tick();
    assertTrue(client.meta().inventory().handActive());
    assertFalse(receive(client, ARM_ANIMATION).isCancelled());
    assertClean();
    assertTrue(dig(START_DESTROY_BLOCK, TARGET, NORTH).isCancelled(), "mining during use of " + item);
    assertEquals(1, reports);
    assertFalse(interaction.isBreakingBlock(client));
  }

  void digInAir() {
    control(Material.STONE);
    BlockPosition feet = new BlockPosition(0, 64, 3);
    assertEquals(Material.AIR, blocks.typeAt(feet));
    boolean held = dig(START_DESTROY_BLOCK, feet, Direction.UP).isCancelled();
    interaction.receiveMovement(client);
    channel.runPendingTasks();
    assertDetected(held && channel.inboundMessages().isEmpty(), "starting a dig in empty space");
  }
}
