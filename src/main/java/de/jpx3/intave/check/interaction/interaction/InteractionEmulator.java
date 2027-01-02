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

import ac.intave.access.event.IntaveBucketActionPermissionEvent.BucketAction;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.block.access.BlockInteractionAccess;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.interact.BlockInteractionPatches;
import de.jpx3.intave.block.physics.MaterialMagic;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.block.type.MaterialSearch;
import de.jpx3.intave.block.variant.BlockVariant;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.block.variant.BlockVariantReverseLookup;
import de.jpx3.intave.check.EventProcessor;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.nayoro.SampleTypes;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import de.jpx3.intave.world.permission.WorldPermission;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static de.jpx3.intave.IntaveControl.DUMP_BLOCK_HITBOX_ON_RIGHT_CLICK;
import static de.jpx3.intave.IntaveControl.REMOVE_PLACED_BLOCKS_WITH_DELAY;
import static de.jpx3.intave.check.movement.environment.MoveMetric.BLOCK_PLACEMENT;
import static de.jpx3.intave.check.movement.environment.MoveMetric.NEARBY_COLLISION_INACCURACY;

public final class InteractionEmulator implements EventProcessor {
  private final IntavePlugin plugin;

  public InteractionEmulator(IntavePlugin plugin) {
    this.plugin = plugin;
    this.setup();
  }

  private void setup() {
    plugin.eventLinker().registerEventsIn(this);
  }

  @BukkitEventSubscription(ignoreCancelled = true)
  public void onPre(BlockPlaceEvent place) {
    if (place.getClass().equals(BlockPlaceEvent.class)) {
      Block block = place.getBlock();
      BlockCache blockStateAccess = userOf(place.getPlayer()).blockCache();
      blockStateAccess.invalidateCacheAround(block.getX(), block.getY(), block.getZ());
      //      blockStateAccess.invalidateOverride(block.getX(), block.getY(), block.getZ());
    }
    if (REMOVE_PLACED_BLOCKS_WITH_DELAY) {
      User user = userOf(place.getPlayer());
      Synchronizer.synchronizeDelayed(user, () -> {
        place.getBlock().setType(Material.AIR);
      }, 20 * 5);
    }
  }

  @BukkitEventSubscription
  public void on(PlayerBucketFillEvent fill) {
    Player player = fill.getPlayer();
    Block block = fill.getBlockClicked().getRelative(fill.getBlockFace());
    BlockCache blockStateAccess = userOf(player).blockCache();
    blockStateAccess.invalidateCacheAround(block.getX(), block.getY(), block.getZ());
    blockStateAccess.invalidateOverride(block.getX(), block.getY(), block.getZ());
  }

  @BukkitEventSubscription
  public void on(PlayerBucketEmptyEvent empty) {
    Player player = empty.getPlayer();
    Block block = empty.getBlockClicked().getRelative(empty.getBlockFace());
    BlockCache blockStateAccess = userOf(player).blockCache();
    blockStateAccess.invalidateCacheAround(block.getX(), block.getY(), block.getZ());
    blockStateAccess.invalidateOverride(block.getX(), block.getY(), block.getZ());
  }

  @BukkitEventSubscription(ignoreCancelled = true)
  public void onPre(BlockBreakEvent breeak) {
    if (breeak.getClass().equals(BlockBreakEvent.class)) {
      Block block = breeak.getBlock();
      BlockCache blockStateAccess = userOf(breeak.getPlayer()).blockCache();
      blockStateAccess.invalidateCacheAround(block.getX(), block.getY(), block.getZ());
      //      blockStateAccess.invalidateOverride(block.getX(), block.getY(), block.getZ());
    }
  }

  public EmulationResult emulate(BlockInteraction interaction) {
    if (interaction.hasBeenEmulated()) {
      return EmulationResult.FAILED_NON_CRITICAL;
    }
    interaction.setEmulated();
    Player player = interaction.player();
    InteractionType interactionType = interaction.type();
    switch (interactionType) {
      case PLACE:
        return emulatePlacement(player, interaction);
      case INTERACT:
        return emulateInteraction(player, interaction);
      case START_BREAK:
        return EmulationResult.SUCCEEDED;
      case EMPTY_INTERACT:
        return EmulationResult.SUCCEEDED;
      case BREAK:
        return emulateBreak(player, interaction);
      default:
        return EmulationResult.FAILED_NON_CRITICAL;
    }
  }

  public void undo(BlockInteraction interaction) {
    if (!interaction.hasBeenEmulated()) {
      return;
    }
    Player player = interaction.player();
    InteractionType interactionType = interaction.type();
    switch (interactionType) {
      case PLACE:
        undoPlacement(player, interaction);
        break;
      case START_BREAK:
      case INTERACT:
        break;
      case EMPTY_INTERACT:
        break;
      case BREAK:
        break;
    }
  }

  private EmulationResult emulateBreak(Player player, BlockInteraction interaction) {
    User user = userOf(player);
    // Adventure tools require a matching CanDestroy predicate. Wait for the server's block update.
    if (!interaction.breakPredictionAllowed() || user.meta().abilities().inGameMode(GameMode.ADVENTURE)
      || user.meta().abilities().inGameMode(GameMode.SPECTATOR)) {
      return EmulationResult.FAILED_NON_CRITICAL;
    }
    World world = interaction.world();
    BlockPosition blockPosition = interaction.targetBlock();
    Location blockBreakLocation = blockPosition.toLocation(world);
    boolean access =
      WorldPermission.blockBreakPermission(
        player, VolatileBlockAccess.fakeBlockAccess(user, blockBreakLocation));
    if (access) {
      int blockX = blockBreakLocation.getBlockX();
      int blockY = blockBreakLocation.getBlockY();
      int blockZ = blockBreakLocation.getBlockZ();
      // add to future bounding boxes
      BlockCache blockStateAccess = userOf(player).blockCache();

      Position verifiedPosition = user.meta().movement().verifiedPosition();
      if (verifiedPosition.distance(blockPosition) < 2
        && blockPosition.getY() < verifiedPosition.getBlockY()) {
        user.meta().movement().activeTick(NEARBY_COLLISION_INACCURACY);
      }

      Material material = blockStateAccess.typeAt(blockX, blockY, blockZ);
      if (material == BlockTypeAccess.WEB) {
        boolean playerInsideWeb =
          Collision.playerInImaginaryBlock(
            user, user.meta().movement(), world, blockX, blockY, blockZ, Material.STONE, 0);
        if (playerInsideWeb) {
          user.meta().movement().checkWebStateAgainNextTick = true;
        }
      }
      int sequence = interaction.sequenceNumber();
      boolean predicted = user.meta().protocol().clientSpeculativeBlocks() && sequence >= 0
        && (interaction.digType() == PlayerDigAction.STOP_DESTROY_BLOCK
          || interaction.digType() == PlayerDigAction.START_DESTROY_BLOCK);
      if (predicted) {
        int variant = blockStateAccess.variantIndexAt(blockX, blockY, blockZ);
        blockStateAccess.setClientSpeculationValue(world, blockX, blockY, blockZ, material, variant, sequence);
      }
      blockStateAccess.override(world, blockX, blockY, blockZ, Material.AIR, 0, "BREAK");
      if (predicted) {
        blockStateAccess.lockOverride(blockX, blockY, blockZ);
      }
      blockStateAccess.invalidateCacheAround(blockX, blockY, blockZ);
    }
    return access ? EmulationResult.SUCCEEDED : EmulationResult.FAILED_CRITICAL;
  }

  private static final String STEP_PROPERTY_NAME = MinecraftVersions.VER1_13_0.atOrAbove() ? "type" : "half";
  private static final Set<Material> IGNORE_SET_IN_SELF = MaterialSearch.materialsThatContain("BUTTON", "PLATE");

  private EmulationResult emulatePlacement(Player player, BlockInteraction interaction) {
    User user = userOf(player);
    BlockCache blockStates = user.blockCache();
    World world = interaction.world();
    BlockPosition target = interaction.targetBlock();

    if (System.currentTimeMillis() - user.meta().violationLevel().lastBlockPlaceDenyRequest < 1250) {
      return EmulationResult.FAILED_CRITICAL;
    }

    Material itemTypeInHand = interaction.itemTypeInHand();

    boolean replace = BlockInteractionAccess.replacedOnPlacement(user, world, target, itemTypeInHand);
    BlockPosition placement = placementPosition(blockStates, itemTypeInHand, interaction.targetDirection(), target, replace);
    int blockX = placement.getX();
    int blockY = placement.getY();
    int blockZ = placement.getZ();

    Material placedBlockType = itemTypeInHand;
    int variant = 0;
    EstimationResult estimationResult = emulateBlockBehavior(
      user.protocolVersion(), user.meta().movement().rotationYaw(), itemTypeInHand, interaction.targetDirection(),
      blockStates.typeAt(blockX, blockY, blockZ),
      blockStates.variantIndexAt(blockX, blockY, blockZ),
      interaction.facingY()
    );
    if (estimationResult != null) {
      placedBlockType = estimationResult.type();
      variant = estimationResult.variantIndex();
      if (variant < 0) {
        return EmulationResult.FAILED_NON_CRITICAL;
      }
    }
    boolean raytraceCollidesWithPosition = Collision.playerInImaginaryBlock(
      user, user.meta().movement(), world,
      blockX, blockY, blockZ,
      placedBlockType, variant
    ) && !IGNORE_SET_IN_SELF.contains(placedBlockType);
    if (raytraceCollidesWithPosition) {
      if (IntaveControl.DEBUG_VARIANT_COMPILATION) {
        System.out.println("[variant/debug] Failed to place block due to raytrace collision (replacing: " + replace + ")");
      }
      // only failed, not critical failed, this should not be possible to abuse
      return EmulationResult.FAILED_NON_CRITICAL;
    }
    PlayerHand hand = interaction.hand();
    boolean access = WorldPermission.blockPlacePermission(
      player, world,
      hand == null || hand == PlayerHand.MAIN_HAND,
      blockX, blockY, blockZ,
      interaction.targetDirectionIndex(),
      placedBlockType, variant
    );
    if (access) {
      /*
       This hardcode is required
      */
      MovementMetadata movement = user.meta().movement();
      if (placedBlockType == BlockTypeAccess.WEB) {
//        boolean playerInsideWeb = Collision.playerInImaginaryBlock(user, world, blockX, blockY, blockZ, Material.STONE, 0);
//        if (playerInsideWeb) {
          movement.checkWebStateAgainNextTick = true;
//        }
      }

      if (!movement.placementTrustChain.tryAction(placement, target)) {
        return EmulationResult.FAILED_CRITICAL;
      }

      Material presentType = VolatileBlockAccess.typeAccess(user, blockX, blockY, blockZ);
      int presentVariant = VolatileBlockAccess.variantIndexAccess(user, world, blockX, blockY, blockZ);
      movement.activeTick(BLOCK_PLACEMENT);
      blockStates.override(world, blockX, blockY, blockZ, placedBlockType, variant, "PLACE");
      blockStates.invalidateCacheAround(blockX, blockY, blockZ);
      blockStates.lockOverride(blockX, blockY, blockZ);
      ProtocolMetadata protocol = user.meta().protocol();
      int sequenceNumber = interaction.sequenceNumber();
      if (protocol.clientSpeculativeBlocks()) {
        blockStates.setClientSpeculationValue(
          world, blockX, blockY, blockZ, presentType, presentVariant, sequenceNumber
        );
      }

      if (presentType != placedBlockType) {
        interaction.markPlacementEmulated();
        interaction.setEmulationPosition(placement);
      }
      // enforce block reset later
      //      Synchronizer.synchronize(() -> {
      //        Synchronizer.synchronize(() -> blockStates.invalidateOverride(blockX, blockY,
      // blockZ));
      //      });

      Nayoro nayoro = Modules.nayoro();
      Position eyePosition = Position.of(
        movement.positionX,
        movement.positionY + movement.eyeHeight(),
        movement.positionZ
      );
      Position endOfRaytrace = Position.mutableEmpty();
      if (interaction.hasRaytraceResult()) {
        MovingObjectPosition movingObjectPosition = interaction.raytraceResult();
        endOfRaytrace = movingObjectPosition.hitVec.toPosition();
      }
      ac.intave.samples.event.BlockPlaceEvent placeEvent = ac.intave.samples.event.BlockPlaceEvent.create(
        SampleTypes.position(placement.toPosition()),
        replace ? null : SampleTypes.position(target.toPosition()),
        SampleTypes.direction(interaction.targetDirection()),
        SampleTypes.rotation(movement.rotation()),
        SampleTypes.position(eyePosition), SampleTypes.position(endOfRaytrace),
        SampleTypes.hand(interaction.hand()),
        interaction.itemTypeInHand().name(),
        interaction.itemAmount(),
        SampleTypes.vector(new RawVector3d(interaction.facingX(), interaction.facingY(), interaction.facingZ()))
      );
      nayoro.emit(user, placeEvent);
      return EmulationResult.SUCCEEDED;
    } else {
      return EmulationResult.FAILED_CRITICAL;
    }
  }

  public void undoPlacement(Player player, BlockInteraction interaction) {
    User user = userOf(player);
    World world = player.getWorld();
    BlockCache blockStates = user.blockCache();
    if (interaction.wasPlacementEmulated()) {
      BlockPosition blockPosition = interaction.emulationBlockPosition();
      int blockX = blockPosition.getX();
      int blockY = blockPosition.getY();
      int blockZ = blockPosition.getZ();
      if (user.meta().protocol().clientSpeculativeBlocks()) {
        blockStates.undoClientSpeculation(world, blockX, blockY, blockZ);
      }
//      blockStates.unlockOverride(blockX, blockY, blockZ);
      blockStates.invalidateCacheAround(blockX, blockY, blockZ);
      blockStates.override(world, blockX, blockY, blockZ, Material.AIR, 0, "UNDO_PLACE");
//      player.sendMessage("Undo placement at " + blockX + ", " + blockY + ", " + blockZ);
    }
//    player.sendMessage(blockStates.typeAt(blockX, blockY, blockZ) + "");
  }

  BlockPosition placementPosition(
    BlockCache blockStates, Material itemTypeInHand, Direction direction, BlockPosition target, boolean replace
  ) {
    Material targetType = blockStates.typeAt(target);
    BlockPosition adjacent = target.offset(direction);
    Material adjacentType = blockStates.typeAt(adjacent);
    if (STEP_BLOCKS.contains(targetType) && itemTypeInHand == targetType) {
      BlockVariant variant = BlockVariantRegister.variantOf(targetType, blockStates.variantIndexAt(target));
      SlabType slabType = variant.enumProperty(SlabType.class, STEP_PROPERTY_NAME);
      if (direction == Direction.UP && slabType == SlabType.BOTTOM) {
        replace = true;
      } else if (direction == Direction.DOWN && slabType == SlabType.TOP) {
        replace = true;
      }
    }
    if (STEP_BLOCKS.contains(adjacentType) && itemTypeInHand == adjacentType) {
      replace = true;
    }

    return replace ? target : adjacent;
  }

  private static final Set<Material> STEP_BLOCKS = MaterialSearch.materialsThatContain("STEP", "SLAB");
  private static final Set<Material> RAIL_BLOCKS = MaterialSearch.filterBy(
    type -> type.name().equals("RAIL") || type.name().endsWith("_RAIL")
  );
  private static final boolean DOUBLE_IN_STEP_TYPE = MinecraftVersions.VER1_13_0.atOrAbove();

  static EstimationResult emulateBlockBehavior(
    int protocolVersion, float playerYaw, Material placementType, Direction targetDirection,
    Material presentType, int presentVariantIndex, float facingY
  ) {
    if (RAIL_BLOCKS.contains(placementType) && MinecraftVersions.VER1_17_0.atOrAbove()) {
      // BaseRailBlock.getStateForPlacement uses the fluid at the position being replaced.
      Fluid fluid = Fluids.fluidStateOf(presentType, presentVariantIndex);
      boolean waterlogged = protocolVersion >= ProtocolVersions.VER_1_17 && fluid.isOfWater() && fluid.isSource();
      boolean eastWest = Direction.fromAngle(playerYaw).axis() == Direction.Axis.X_AXIS;
      Map<String, Comparable<?>> properties = new HashMap<>();
      properties.put("shape", eastWest ? RailShape.EAST_WEST : RailShape.NORTH_SOUTH);
      properties.put("waterlogged", waterlogged);
      if (!placementType.name().equals("RAIL")) {
        properties.put("powered", false);
      }
      return new EstimationResult(placementType, BlockVariantRegister.variantIdOfProperties(placementType, properties));
    }
    if (placementType == Material.LADDER) {
      Direction playerDirection = Direction.getHorizontal(floor((double)(playerYaw * 4.0F / 360.0F) + 0.5) & 3).getOpposite();
      int uniqueId = playerDirection.hashCode();
      Set<Integer> possibleIds = BlockVariantReverseLookup.variantsOfConfiguration(
        placementType, uniqueId, propertyName -> Objects.equals(propertyName, "facing") ? playerDirection : null
      );
      return new EstimationResult(placementType, !possibleIds.isEmpty() ? possibleIds.iterator().next() : 0);
    }
    if (STEP_BLOCKS.contains(placementType)) {
      boolean isSlab = presentType == placementType;
      if (isSlab) {
        BlockVariant presentVariant = BlockVariantRegister.variantOf(presentType, presentVariantIndex);
        Comparable<?> variant = presentVariant.propertyOf("variant");
        if (DOUBLE_IN_STEP_TYPE) {
          int uniqueId = 64;
          Set<Integer> possibleIds = BlockVariantReverseLookup.variantsOfConfiguration(
            placementType, uniqueId, propertyName -> Objects.equals(propertyName, STEP_PROPERTY_NAME) ? SlabType.DOUBLE : Objects.equals(propertyName, "variant") ? variant : null
          );
          return new EstimationResult(placementType, !possibleIds.isEmpty() ? possibleIds.iterator().next() : 0);
        } else {
          String enumName = placementType.name();
          boolean isSlab2 = enumName.contains("SLAB2");
          Material doubleSlabType;
          if (isSlab2) {
            doubleSlabType = MaterialSearch.materialThatIsNamed(enumName.substring(0, enumName.length() - 5) + "DOUBLE_SLAB2");
          } else {
            doubleSlabType = MaterialSearch.materialThatIsNamed(enumName.substring(0, enumName.length() - 4) + "DOUBLE_STEP");
          }
          // doesn't make a real difference, but hey - why not
          int uniqueId = variant.hashCode() ;
          Set<Integer> possibleIds = BlockVariantReverseLookup.variantsOfConfiguration(
            doubleSlabType, uniqueId, propertyName -> Objects.equals(propertyName, "variant") ? variant : null
          );
          return new EstimationResult(doubleSlabType, !possibleIds.isEmpty() ? possibleIds.iterator().next() : 0);
        }
      } else {
        boolean keep = targetDirection != Direction.DOWN && (targetDirection == Direction.UP || facingY <= 0.5);
        SlabType slabType = keep ? SlabType.BOTTOM : SlabType.TOP;
        int uniqueId = Boolean.hashCode(keep);
        Set<Integer> possibleIds = BlockVariantReverseLookup.variantsOfConfiguration(
          placementType, uniqueId, propertyName -> Objects.equals(propertyName, STEP_PROPERTY_NAME) ? slabType : null
        );
        return new EstimationResult(placementType, !possibleIds.isEmpty() ? possibleIds.iterator().next() : 0);
      }
    }
    return null;
  }

  public static class EstimationResult {
    private final Material type;
    private final int variantIndex;

    public EstimationResult(Material type, int variantIndex) {
      this.type = type;
      this.variantIndex = variantIndex;
    }

    public Material type() {
      return type;
    }

    public int variantIndex() {
      return variantIndex;
    }
  }

  public static int floor(double var0) {
    int var2 = (int)var0;
    return var0 < (double)var2 ? var2 - 1 : var2;
  }

  private EmulationResult emulateInteraction(Player player, BlockInteraction interaction) {
    World world = interaction.world();
    BlockPosition blockPosition = interaction.targetBlock();
    Block clickedBlock = blockPosition == null ? null : VolatileBlockAccess.blockAccess(world, blockPosition);
    if (clickedBlock != null) {
      BlockPosition placement = blockPosition.offset(interaction.targetDirection());
      emulateInteractWithHandItem(player, clickedBlock, interaction.type(), placement.toLocation(world), interaction.itemTypeInHand());
      emulatePhysicalInteract(player, clickedBlock);
    }
    return EmulationResult.SUCCEEDED;
  }

  private final int fullWaterVariantIndex = BlockVariantReverseLookup.variantsOfConfiguration(
    Material.WATER, 512,
    propertyName -> Objects.equals(propertyName, "level") ? 7 : null
  ).iterator().next();

  private final int fullLavaVariantIndex = BlockVariantReverseLookup.variantsOfConfiguration(
    Material.LAVA, 732,
    propertyName -> Objects.equals(propertyName, "level") ? 7 : null
  ).iterator().next();

  private void emulateInteractWithHandItem(
    Player player, Block clickedBlock,
    InteractionType type,
    Location placementLocation, Material itemTypeInHand
  ) {
    User user = userOf(player);
    BlockCache blockStateAccess = user.blockCache();
    World world = player.getWorld();
    switch (itemTypeInHand) {
      case BUCKET: {
        Material placementType = VolatileBlockAccess.typeAccess(user, placementLocation); // placementLocation.getBlock().getType();

        // remove liquid on location if exists
        if (MaterialMagic.isLavaOrWater(placementType) && type == InteractionType.INTERACT) {
          // emulate
//          Synchronizer.synchronize(() -> {
//            player.sendMessage(ChatColor.DARK_PURPLE + "Emulating bucket empty");
//          });
          if (WorldPermission.bucketActionPermission(
            player,
            BucketAction.FILL_BUCKET,
            clickedBlock,
            BlockFace.SELF,
            itemTypeInHand,
            null)
          ) {
            blockStateAccess.override(
              world,
              placementLocation.getBlockX(),
              placementLocation.getBlockY(),
              placementLocation.getBlockZ(),
              Material.AIR,
              0,
              "BUCKET"
            );
          }
        }
        break;
      }
      case WATER_BUCKET:
      case LAVA_BUCKET: {
        Material placementType = VolatileBlockAccess.typeAccess(user, placementLocation);
        boolean adventureMode = user.meta().abilities().inGameMode(GameMode.ADVENTURE);
//        Synchronizer.synchronize(() -> {
//          player.sendMessage(ChatColor.DARK_PURPLE + "Emulating bucket place");
//        });
        // emulate
        if (
          !MaterialMagic.blockSolid(placementType)
          && !adventureMode
          && type == InteractionType.INTERACT
          && WorldPermission.bucketActionPermission(
          player,
          BucketAction.EMPTY_BUCKET,
          clickedBlock,
          BlockFace.SELF,
          itemTypeInHand,
          null)) {
          blockStateAccess.override(
            world,
            placementLocation.getBlockX(),
            placementLocation.getBlockY(),
            placementLocation.getBlockZ(),
            itemTypeInHand == Material.WATER_BUCKET ? Material.WATER : Material.LAVA,
            itemTypeInHand == Material.WATER_BUCKET ? fullWaterVariantIndex : fullLavaVariantIndex,
            "BUCKET"
          );
//          Synchronizer.synchronize(() -> {
//            player.sendMessage(ChatColor.DARK_PURPLE + "OVERRIDE " + fullWaterVariantIndex);
//          });
        }
        break;
      }
      case FLINT_AND_STEEL:
        Material underlyingType = VolatileBlockAccess.typeAccess(user, clickedBlock.getLocation());
        if (underlyingType == Material.TNT) {
          blockStateAccess.override(
            world,
            clickedBlock.getX(),
            clickedBlock.getY(),
            clickedBlock.getZ(),
            Material.AIR,
            0,
            "TNT_REPLACE"
          );
        }
        break;
    }
  }

  private void emulatePhysicalInteract(Player player, Block block) {
    User user = userOf(player);
    BlockCache blockStateAccess = user.blockCache();
    Material clickedType = BlockTypeAccess.typeAccess(block, user);

    if (DUMP_BLOCK_HITBOX_ON_RIGHT_CLICK) {
      Material type = blockStateAccess.typeAt(block.getX(), block.getY(), block.getZ());
      int variant = blockStateAccess.variantIndexAt(block.getX(), block.getY(), block.getZ());
      BlockVariant properties = BlockVariantRegister.variantOf(type, variant);
      String propertyString = "{"+properties.propertyNames().stream().map(s -> s + ": " + properties.propertyOf(s)).collect(Collectors.joining(", ")) +"}";
      Fluid fluid = VolatileBlockAccess.fluidAccess(userOf(player), block.getX(), block.getY(), block.getZ());
      user.sendMessage(type + "/" + variant + "."+propertyString+" f"+ fluid +" -> " + blockStateAccess.collisionShapeAt(block.getX(), block.getY(), block.getZ()) +"/"+blockStateAccess.outlineShapeAt(block.getX(), block.getY(), block.getZ()));
    }

	  BlockInteractionPatches.interact(
		  user, player.getWorld(), blockStateAccess,
		  block.getX(), block.getY(), block.getZ(),
		  "INTERACT_" + clickedType.name()
	  );
  }

  private User userOf(Player player) {
    return UserRepository.userOf(player);
  }

  public enum EmulationResult {
    SUCCEEDED,
    FAILED_NON_CRITICAL,
    FAILED_CRITICAL

    ;

    public boolean isSuccessful() {
      return this == SUCCEEDED;
    }

    public boolean denyForward() {
      return this == FAILED_CRITICAL;
    }
  }
}
