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

import de.jpx3.intave.block.mining.MiningSpeed;
import de.jpx3.intave.block.tick.piston.PistonTick;
import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.check.network.protocol.constraints.ChunkBatchOrder;
import de.jpx3.intave.check.network.protocol.constraints.ClientTickAction;
import de.jpx3.intave.check.network.protocol.constraints.ClientTickOrder;
import de.jpx3.intave.check.network.protocol.constraints.LegacyPlayerActions;
import de.jpx3.intave.check.network.protocol.constraints.ResourcePackOffers;
import de.jpx3.intave.check.network.protocol.constraints.ScreenHistory;
import de.jpx3.intave.check.network.protocol.constraints.ScreenMenu;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.feedback.FeedbackRequest;
import de.jpx3.intave.module.feedback.key.KeyGenerator;
import de.jpx3.intave.module.feedback.key.KeyGenerators;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.IgnoredMovement;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.version.ProtocolVersionConverter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.ListenerPriority.FIRST;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.version.ProtocolVersions.*;

public final class Constraints extends PlayerCheckPart<Protocol> {
  private static final BlockPosition AIR_USE = new BlockPosition(-1, -1, -1);
  private static final BlockPosition BYTE_Y_AIR_USE = new BlockPosition(-1, 255, -1);
  private static final int WAIT_FOR_PLAYER_LOADED = -1;
  private static final int CLIENT_LOAD_TIMEOUT_TICKS = 60;
  private static final MinecraftKey END_CRYSTAL = MinecraftKey.withDefaultNamespace("end_crystal");
  // Marlow's 2.0.0 stops ignoring an attacked crystal after 30 client ticks.
  private static final int CRYSTAL_PREDICTION_TICKS = 30;
  private static final double UNREPORTED_MOVEMENT = 2.0E-4;

  private User session;
  private int protocol;
  private long tick;
  private Entity attackedCrystal;
  private long crystalAttackTick;
  private int remainingLoadTicks;
  private int loadReplies;
  private long lastLoad;
  private boolean awaitingRespawn;
  private boolean listedSpectator;
  private boolean cachedSpectator;
  private long leftSpectatorListAt;
  private final ChunkBatchOrder batches = new ChunkBatchOrder();
  private final ResourcePackOffers packOffers = new ResourcePackOffers();
  private final ScreenHistory screens = new ScreenHistory();
  private final ClientTickOrder order = new ClientTickOrder();
  private final LegacyPlayerActions legacyActions = new LegacyPlayerActions();
  private Input lastInput;
  private PlayerAction lastSprint;
  private boolean hasPrediction;
  private int prediction;
  private Integer sentVehicle;
  private Integer removedVehicle;
  private long vehicleReplies;
  private long formerVehicleReplies;
  private long lastVehicleCorrection;

  public Constraints(User user, Protocol parentCheck) {
    super(user, parentCheck);
    reset(user, false);
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendLogin(User user, JoinGamePacket packet) {
    reset(user, true);
    beginLoad();
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendRespawn(User user, RespawnPacket packet) {
    if (session != user || protocol != user.protocolVersion()) {
      reset(user, false);
    }
    // A previous load may still reply before the client processes this respawn.
    loadReplies = remainingLoadTicks != 0 || awaitingRespawn ? loadReplies + 1 : 1;
    resetPlayer();
    awaitingRespawn = true;
    screens.sentRespawn();
    beginLoad();
  }

  private void beginLoad() {
    lastLoad = System.nanoTime();
    // 1.21.2–3 have no PlayerLoaded. 1.21.4–10 can resume without sending it.
    if (protocol >= VER_1_21_11) {
      remainingLoadTicks = WAIT_FOR_PLAYER_LOADED;
    } else if (protocol >= VER_1_21_4) {
      remainingLoadTicks = CLIENT_LOAD_TIMEOUT_TICKS;
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveConfigurationAck(ConfigurationAckPacket packet) {
    reset(null, false);
  }

  private void reset(User user, boolean joined) {
    session = user;
    protocol = user == null ? 0 : user.protocolVersion();
    loadReplies = 1;
    awaitingRespawn = false;
    listedSpectator = false;
    batches.reset(joined);
    packOffers.reset();
    screens.reset(joined);
    resetPlayer();
  }

  private void resetPlayer() {
    tick = 0;
    attackedCrystal = null;
    remainingLoadTicks = 0;
    order.reset(0);
    legacyActions.reset();
    clearPlayerHistory();
    cachedSpectator = false;
    leftSpectatorListAt = 0;
    sentVehicle = null;
    removedVehicle = null;
    vehicleReplies = 0;
    formerVehicleReplies = 0;
  }

  private void clearPlayerHistory() {
    lastInput = null;
    lastSprint = null;
    hasPrediction = false;
    order.clearMining();
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveLoaded(PlayerLoadedPacket packet) {
    if (loadReplies == 0) {
      order.rejectResponse(ClientTickAction.PLAYER_LOADED, "duplicate player loaded without a new load");
      return;
    }
    loadReplies--;
    remainingLoadTicks = 0;
    if (awaitingRespawn && loadReplies == 0) {
      awaitingRespawn = false;
      clearPlayerHistory();
    }
    order.observe(ClientTickAction.PLAYER_LOADED);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveTickEnd(User user, ClientTickEndPacket packet) {
    if (session != user || protocol != user.protocolVersion()) {
      reset(user, false);
    }
    if (!supported()) {
      return;
    }
    if (remainingLoadTicks > 0) {
      remainingLoadTicks--;
    }
    if (remainingLoadTicks != 0) {
      if (order.conflict() != null) {
        report(user);
        order.reset(0);
      }
      return;
    }
    // The first marker after a transition only establishes a boundary.
    order.finish();
    if (order.conflict() != null) {
	    report(user);
    }
    tick++;
    if (attackedCrystal != null) {
      // The entity tracker stops ticking a crystal as soon as removal is sent. Moving
      // blocks can still push it on the client until the removal reaches the client.
      MovementMetadata movement = user.meta().movement();
      if (tick - crystalAttackTick >= CRYSTAL_PREDICTION_TICKS || movement.pistonTick() != PistonTick.EMPTY
        || !movement.shulkerBoxes().isEmpty()) {
        attackedCrystal = null;
      }
    }
    order.reset(protocol);
    // A client tick received after sending a respawn can still belong to the old
    // LocalPlayer. Only compare across ticks once the new player is confirmed.
    if (awaitingRespawn) {
      clearPlayerHistory();
    }
  }

  private boolean supported() {
    return protocol >= VER_1_21_2 && protocol <= VER_26_4_1;
  }

  private void report(User user) {
    Modules.tracker().packetLogging().logSystemMessage(user, () ->
      "Protocol Constraints protocol=" + protocol + " tick=" + tick + " after=" + order.previous()
        + " unexpected=" + order.conflict() + " phases=" + order.phaseMask() + " reason=" + order.reason());
    Modules.violationProcessor().processViolation(buildViolation(user));
  }

  Violation buildViolation(User user) {
    Map<String, String> granulars = new HashMap<>();
    granulars.put("previous", order.previous());
    granulars.put("unexpected", order.conflict().name());
    granulars.put("phases", order.phaseMask());
    granulars.put("tick", Long.toString(tick));
    granulars.put("reason", order.reason());

    return Violation.builderFor(Protocol.class)
      .forUser(user)
      .withTranslatedMessage("violation.unexpectedPacket")
      .withDetails(order.conflict() + " after " + order.previous() + " on " + ProtocolVersionConverter.versionByProtocolVersion(protocol) + "/" + protocol + ", " + order.reason())
      .withGranulars(granulars)
      .withVL(10)
      .build();
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveAccept(TeleportAcceptPacket packet) {
    // 1.21.2 and 1.21.3 send the position before the teleport ID.
    if (protocol == VER_1_21_2) {
      if (order.acceptPositionFirstTeleport()) {
	      formerVehicleReplies++;
      }
      return;
    }
    order.observe(ClientTickAction.TELEPORT_ACCEPT);
    if (protocol < VER_26_3) {
      order.expect(ClientTickAction.POSITION_LOOK_OR_REPLY);
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveSlot(HeldItemSlot packet) {
    order.slot(protocol == VER_1_21_2 && session.meta().abilities().mayHaveInfiniteMaterials());
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receivePick(PickItemPacket packet) {
    // In 1.21.2/3 only non-creative block picks send the inventory slot request.
    if (order.active()) {
	    order.targetBlock(ClientTickAction.PICK, null, null);
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveBlockPick(PickItemFromBlockPacket packet) {
    if (order.active()) {
	    order.targetBlock(ClientTickAction.PICK, packet.blockPosition(), null);
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveEntityPick(PickItemFromEntityPacket packet) {
    if (order.active()) {
	    order.targetEntity(ClientTickAction.PICK, packet.entityId());
    }
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendResourcePack(ResourcePackPushPacket packet) {
    if (packet.id() == null) {
      packOffers.sent(packet.hash());
    }
  }

  @OnReceive(state = PLAY)
  public void receiveResourcePack(User user, Cancellable cancellable, ResourcePackStatusPacket packet) {
    String hash = packet.hash();
    if (hash != null && !packOffers.receive(hash, packet.action())) {
      rejectPacket(user, cancellable, packet, "unexpected_pack_status", "resource pack status " + packet.action() + " does not match an outstanding offer");
    }
  }

  @OnReceive(state = PLAY)
  public void receiveSpectateTeleport(User user, Cancellable cancellable, SpectatePacket packet) {
    if (!user.meta().abilities().maySendSpectatorAction()) {
      rejectPacket(user, cancellable, packet, "unexpected_spectate", "spectator teleport outside spectator mode");
    }
  }

  private void rejectPacket(User user, Cancellable cancellable, Packet packet, String reason, String details) {
    CorrectionType type = packet instanceof EntityUsePacket ? CorrectionType.ATTACK_PREVENTION : CorrectionType.PACKET_CANCELLATION;
    Correction correction = Correction.builderFor(Protocol.class)
      .withType(type)
      .withReason(reason)
      .withDetails(packet.type().lookupName() + " " + details)
      .build();
    Modules.correctionProcessor().apply(user, correction, () -> cancellable.setCancelled(true));
    Modules.violationProcessor().processViolation(buildRejectedPacketViolation(user, packet, details));
  }

  Violation buildRejectedPacketViolation(User user, Packet packet, String reason) {
    String type = packet.type().lookupName();
    return Violation.builderFor(Protocol.class)
      .forUser(user)
      .withTranslatedMessage("violation.unexpectedPacket")
      .withDetails(type + " on protocol " + user.protocolVersion() + ", " + reason)
      .addGranular("unexpected", type)
      .addGranular("reason", reason)
      .withVL(0)
      .build();
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveSpectate(SpectateEntityPacket packet) {
    if (canSpectate()) {
      order.targetEntity(ClientTickAction.SPECTATE, packet.entityId());
    }
  }

  private boolean canSpectate() {
    if (!order.active()) {
      return false;
    }
    if (!session.meta().abilities().maySendSpectatorAction()) {
      order.reject(ClientTickAction.SPECTATE, "spectator action outside spectator mode");
      return false;
    }
    return true;
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveSpectatorAction(SpectatorActionPacket packet) {
    if (!canSpectate()) {
      return;
    }
    OptionalInt target = packet.spectateEntityId();
    if (target.isPresent()) {
      order.targetEntity(ClientTickAction.SPECTATE, target.getAsInt());
    } else {
      order.spectateWithoutEntity();
    }
  }

  // In 1.21.11 startAttack checks Player.isSpectator() for its final swing.
  // AbstractClientPlayer reads a cached PlayerInfo, independently of the game controller.
  @OnSend(state = PLAY, stage = AFTER)
  public void sendProfileMode(User user, PlayerInfoPacket packet) {
    if (protocol != VER_1_21_11) {
      return;
    }
    OptionalInt mode = packet.updatedGameModeId(user.id());
    if (mode.isPresent()) {
      if (mode.getAsInt() == GameMode.SPECTATOR.id()) {
        listedSpectator = true;
        leftSpectatorListAt = 0;
      } else if (listedSpectator) {
        listedSpectator = false;
        leftSpectatorListAt = System.nanoTime();
      }
    }
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void removeProfile(User user, PlayerInfoRemovePacket packet) {
    if (protocol == VER_1_21_11 && listedSpectator && packet.playerIds().contains(user.id())) {
      // Removing the map entry does not invalidate LocalPlayer's cached reference.
      cachedSpectator = true;
      listedSpectator = false;
    }
  }

  private boolean profileMayBeSpectator() {
    return listedSpectator || cachedSpectator || leftSpectatorListAt != 0;
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveInteraction(EntityInteraction packet) {
    if (!order.active()) {
      return;
    }
    // The standalone attack packet introduced in 26.1 has no shift field.
    Boolean secondary = packet instanceof EntityUsePacket ? ((EntityUsePacket) packet).secondary() : null;
    if (packet.action() == EntityUseAction.ATTACK) {
      boolean allowOptimizers = parentCheck().allowsCrystalOptimizers();
      boolean optimizedCrystalAttack = false;
      if (!awaitingRespawn && (allowOptimizers || protocol >= VER_26_1_1)) {
        Entity target = session.meta().connection().clientEntityById(packet.entityId());
        if (allowOptimizers) {
          optimizedCrystalAttack = target != null && target.hasTypeData() && target.typeData().isEndCrystal();
        } else if (target != null && target.isStationaryEndCrystal()) {
          attackedCrystal = target;
          crystalAttackTick = tick;
        }
      }
      order.attack(packet.entityId(), packet.hand(), secondary, optimizedCrystalAttack);
      // Only 1.21.11 uses ATTACK for spectators without sending a swing.
      if (protocol != VER_1_21_11 || !profileMayBeSpectator() && !session.meta().abilities().maySendSpectatorAction()) {
        order.expect(protocol >= VER_26_3 ? ClientTickAction.PUNCH : ClientTickAction.SWING);
      }
    } else {
      ClientTickAction action = packet.action() == EntityUseAction.INTERACT_AT ? ClientTickAction.INTERACT_AT : ClientTickAction.INTERACT;
      checkMiningTarget();
      order.targetEntity(action, packet.entityId(), packet.hand(), secondary);
      if (action == ClientTickAction.INTERACT_AT && protocol < VER_26_1_1) {
        // Only ArmorStand overrides Entity.interactAt and can consume the click.
        Entity entity = session.meta().connection().clientEntityById(packet.entityId());
        if (entity != null && entity.clientSynchronized && entity.hasTypeData()
          && !entity.typeData().isArmorStand()) {
          order.expect(ClientTickAction.INTERACT);
        }
      }
    }
  }

  @OnReceive(state = PLAY)
  public void filterLegacyInventoryAttack(User user, Cancellable cancellable, EntityUsePacket packet) {
    // Later clients do not explicitly announce the opening of their own inventory.
    if (packet.action() != EntityUseAction.ATTACK || !user.meta().protocol().supportsInventoryAchievementPacket()
      || user.meta().abilities().ignoringMovementPackets()) {
      return;
    }
    if (user.meta().inventory().inventoryOpen() && user.meta().inventory().forceInventoryOnClickOpen) {
      rejectPacket(user, cancellable, packet, "inventory_attack", "attack while inventory is open");
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveAnimation(ArmSwing packet) {
    if (order.active()) {
	    order.animation(packet instanceof PunchPacket, packet.hand());
    }
  }

  @OnReceive(state = PLAY, priority = FIRST)
  public void filterLegacyAirUse(User user, Cancellable cancellable, UseItemOnPacket packet) {
    if (!packet.isDirectItemUseRequest()) {
      return;
    }
    // The pre-1.9 placement packet encodes air use with face 255. In 1.7 Y is an unsigned byte.
    BlockPosition expected = user.protocolVersion() == VER_1_7_10 ? BYTE_Y_AIR_USE : AIR_USE;
    RawVector3d cursor = packet.hitPosition();
    if (!expected.equals(packet.blockPosition()) || cursor == null || cursor.lengthSqr() != 0.0) {
      rejectPacket(user, cancellable, packet, "invalid_air_use", "invalid target or cursor for use in air");
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveUse(ItemUseRequest packet) {
    if (!order.active()) {
      return;
    }
    checkMiningTarget();
    OptionalInt sequence = packet.sequenceNumber();
    ClientTickAction action = packet.isDirectItemUseRequest() ? ClientTickAction.USE_ITEM : ClientTickAction.USE_ITEM_ON;
    if (action == ClientTickAction.USE_ITEM) {
      order.useItem(packet.hand(), session.meta());
    } else {
      if (attackedCrystal != null && tick > crystalAttackTick && crystalObstructsBase(packet)) {
        order.reject(action, "end crystal obstructs block");
      }
      // FastCrystal sends an extra placement with sequence zero outside vanilla prediction.
      // Count zero normally when the vanilla counter rolls over to it.
      boolean extraPlacement = sequence.orElse(-1) == 0 && (!hasPrediction || prediction + 1 != 0)
        && parentCheck().allowsCrystalOptimizers();
      boolean canRepick = order.canRepickCrystal();
      boolean usingCrystal = (canRepick || extraPlacement) && isUsingCrystal(packet);
      order.useOnBlock(packet.blockPosition(), packet.direction(), packet.hand(), canRepick && usingCrystal);
      if (extraPlacement && usingCrystal) {
        return;
      }
    }
    predict(action, sequence);
  }

  private boolean crystalObstructsBase(ItemUseRequest packet) {
    BlockPosition base = packet.blockPosition();
    RawVector3d hit = packet.hitPosition();
    if (base == null || packet.direction() != Direction.UP || hit == null || hit.y() != 1.0
      || hit.x() < 0 || hit.x() > 1 || hit.z() < 0 || hit.z() > 1) {
      return false;
    }
    // A centered 2x2 crystal covers the whole top face. Side hits can pass underneath it.
    Entity crystal = attackedCrystal;
    if (!crystal.isStationaryEndCrystal() || crystal.position.posX != base.getX() + 0.5
      || crystal.position.posY != base.getY() + 1 || crystal.position.posZ != base.getZ() + 0.5) {
      return false;
    }
    MovementMetadata movement = session.meta().movement();
    if (movement.isInVehicle() || movement.inRecovery || !movement.pendingTeleports.get().isEmpty()
      || session.meta().abilities().maySendSpectatorAction() || !order.hasStandardPick(session.meta())) {
      return false;
    }
    // Vanilla can miss a box when the eye starts exactly on a maximum face. Require the
    // ray to enter from outside the footprint even after a move too small to report.
    BoundingBox box = crystal.boundingBox();
    boolean insideFootprint = movement.positionX() >= box.minX - UNREPORTED_MOVEMENT && movement.positionX() <= box.maxX + UNREPORTED_MOVEMENT
      && movement.positionZ() >= box.minZ - UNREPORTED_MOVEMENT && movement.positionZ() <= box.maxZ + UNREPORTED_MOVEMENT;
    if (insideFootprint || movement.positionY() + movement.eyeHeight() <= box.minY + UNREPORTED_MOVEMENT) {
      return false;
    }
    return isUsingCrystal(packet);
  }

  private boolean isUsingCrystal(ItemUseRequest packet) {
    if (packet.hand() == null) {
      return false;
    }
    ItemStack held = session.meta().inventory().playerInventory().interactionItem(packet.hand());
    return held != null && END_CRYSTAL.equals(held.type());
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveDig(BlockDigPacket packet) {
    if (!order.active()) {
	    return;
    }
    PlayerDigAction dig = packet.action();
    if (dig == null) {
      hasPrediction = false;
      return;
    }
    if (dig == PlayerDigAction.START_DESTROY_BLOCK || dig == PlayerDigAction.STOP_DESTROY_BLOCK) {
      ClientTickAction action = dig == PlayerDigAction.START_DESTROY_BLOCK ? ClientTickAction.START_DESTROY : ClientTickAction.STOP_DESTROY;
      BlockPosition position = packet.blockPosition();
      checkMiningTarget();
      order.destroy(action, position, packet.direction(), action == ClientTickAction.START_DESTROY && startsMining(position));
      if (action != ClientTickAction.START_DESTROY || !profileMayBeSpectator()) {
        order.expect(protocol >= VER_26_3 ? ClientTickAction.PUNCH : ClientTickAction.SWING);
      }
      predict(action, packet.sequenceNumber());
      return;
    }
    if (packet.sequenceNumber().orElse(0) != 0) {
      order.reject(ClientTickAction.BLOCK_DIG, "nonzero sequence on " + dig);
    }
    switch (dig) {
      case SWAP_HELD_ITEMS: order.observe(ClientTickAction.SWAP); break;
      case DROP_ITEM:
      case DROP_ALL_ITEMS: order.observe(ClientTickAction.DROP); break;
      case STAB:
        if (protocol < VER_1_21_11) {
          order.reject(ClientTickAction.STAB, "stab requires 1.21.11");
          break;
        }
        order.observe(ClientTickAction.STAB);
        if (protocol < VER_26_3) {
	        order.expect(ClientTickAction.SWING);
        }
        break;
      case RELEASE_USE_ITEM: order.observe(ClientTickAction.RELEASE); break;
      case CANCEL_USE_ITEM:
        // pauseGame runs outside handleKeybinds, before the next game tick.
        order.observe(ClientTickAction.CANCEL_USE);
        break;
      case ABORT_DESTROY_BLOCK:
        order.destroy(ClientTickAction.ABORT, packet.blockPosition(), packet.direction(), false);
        break;
      case CHANGE_DESTROY_DIRECTION:
        order.destroy(ClientTickAction.CHANGE_DIRECTION, packet.blockPosition(), packet.direction(), false);
        order.expect(ClientTickAction.PUNCH);
        break;
    }
  }

  private boolean instantBuildPossible() {
    AbilityMetadata abilities = session.meta().abilities();
    // Creative slot edits and instant breaking both switched from game mode to
    // the instabuild ability in 1.21.5. Include grants followed by a pending revoke.
    return abilities.ignoringMovementPackets() || abilities.inGameModeIncludePending(GameMode.CREATIVE)
      || abilities.maySendCreativeSlotEdit();
  }

  private boolean startsMining(BlockPosition position) {
    if (!order.canEstimateMiningTool() || position == null || instantBuildPossible() || missingBlock(position)) {
	    return false;
    }
    float progress = MiningSpeed.damageBeforeMovement(session, position);
    return progress >= 0.0F && progress < 1.0F;
  }

  private void checkMiningTarget() {
    BlockPosition position = order.miningBlock();
    if (position != null && (instantBuildPossible() || missingBlock(position))) {
	    order.clearMining();
    }
  }

  private boolean missingBlock(BlockPosition position) {
    return session.blocks().typeAt(position).isAir();
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendBlockUpdates(BlockUpdates packet) {
    BlockPosition target = order.miningBlock();
    if (target == null) {
	    return;
    }
    for (BlockUpdate update : packet.blockUpdates()) {
      if (target.equals(update.position())) {
        order.clearMining();
        return;
      }
    }
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendChunk(ChunkAddressed packet) {
    BlockPosition target = order.miningBlock();
    if (target == null || !(packet instanceof ChunkLoad || packet instanceof UnloadChunkPacket)) {
	    return;
    }
    for (int i = 0; i < packet.chunkCount(); i++) {
      if (packet.chunkX(i) == (target.getX() >> 4) && packet.chunkZ(i) == (target.getZ() >> 4)) {
        order.clearMining();
        return;
      }
    }
  }

  // This counter belongs to the client level. Seed from an observed value, including
  // after uncertain level transitions. Java int overflow matches the client.
  private void predict(ClientTickAction action, OptionalInt sequence) {
    if (!sequence.isPresent()) {
      hasPrediction = false;
      return;
    }
    int value = sequence.getAsInt();
    if (hasPrediction && value != prediction + 1) {
      order.reject(action, "expected sequence " + (prediction + 1) + " received " + value);
    }
    prediction = value;
    hasPrediction = true;
  }

  @OnReceive(state = PLAY)
  public void filterLegacyCommand(User user, Cancellable cancellable, PlayerActionPacket packet) {
    if (user.meta().protocol().sendsClientTickEnd()) {
      return;
    }
    if (!canTrackLegacyActions(user)) {
      legacyActions.reset();
      return;
    }
    String reason = legacyActions.receive(packet.playerAction(), user.meta());
    if (reason != null) {
      rejectPacket(user, cancellable, packet, "legacy_action_order", reason);
    }
  }

  private boolean canTrackLegacyActions(User user) {
    MovementMetadata movement = user.meta().movement();
    return !user.meta().abilities().ignoringMovementPackets() && !movement.isInVehicle()
      && !movement.inRespawnScreen && !movement.inRecovery && !user.isDead() && !user.isDeadOnServer();
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveCommand(PlayerActionPacket packet) {
    if (!order.active()) {
      return;
    }
    PlayerAction command = packet.playerAction();
    // Cover both sides of an unacknowledged mount or dismount.
    boolean mounted = sentVehicle != null || session.meta().movement().isInVehicle();
    // Through 1.21.5 the client sends shift changes just before its input packet.
    if (command.isSneakRelated()) {
      order.playerCommand(ClientTickAction.SNEAK, mounted);
      return;
    }
    switch (command) {
      case STOP_SLEEPING: order.playerCommand(ClientTickAction.LEAVE_BED, mounted); break;
      case OPEN_INVENTORY: order.playerCommand(ClientTickAction.OPEN_INVENTORY, mounted); break;
      case START_FALL_FLYING: order.playerCommand(ClientTickAction.FALL_FLYING, mounted); break;
      case START_RIDING_JUMP: order.playerCommand(ClientTickAction.RIDING_JUMP, mounted); break;
      case STOP_RIDING_JUMP:
        order.reject(ClientTickAction.STOP_RIDING_JUMP, "jump release uses START_RIDING_JUMP");
        break;
      case START_SPRINTING:
      case STOP_SPRINTING:
        if (command == lastSprint) {
	        order.reject(ClientTickAction.SPRINT, "repeated " + command);
        }
        lastSprint = command;
        order.playerCommand(ClientTickAction.SPRINT, mounted);
        break;
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveAbilities(AbilityInPacket packet) {
    boolean flying = packet.requestedFlying();
    if (flying && order.active() && !session.meta().abilities().mayRequestFlight()) {
      order.reject(ClientTickAction.FLIGHT_ON, "flight requested without permission");
      return;
    }
    order.observe(flying ? ClientTickAction.FLIGHT_ON : ClientTickAction.FLIGHT_OFF);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveInput(PlayerInputPacket packet) {
    if (!order.active()) {
	    return;
    }
    Input input = packet.input();
    if (input != null && input.equals(lastInput)) {
	    order.reject(ClientTickAction.INPUT, "repeated input");
    }
    lastInput = input;
    order.observe(ClientTickAction.INPUT);
  }

  @OnReceive(state = PLAY)
  public void filterVehicleInput(User user, Cancellable cancellable, PlayerInputPacket packet) {
    // The client can start steering before we receive the mount acknowledgement.
    if (!packet.hasDigitalInput() && user.meta().movement().pendingVehicleMounts.get() == 0 && canTrackLegacyActions(user)) {
      rejectPacket(user, cancellable, packet, "unexpected_vehicle_input", "vehicle input while on foot");
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveMenu(WindowAddressed packet) {
    if (packet instanceof WindowClickHeaderPacket) {
      order.click((WindowClickHeaderPacket) packet);
    } else if (packet instanceof ContainerSlotStatePacket) {
      if (!screens.possible(ScreenMenu.CRAFTER, packet.containerId())) {
        order.reject(ClientTickAction.CRAFTER_TOGGLE, "no crafter open in container " + packet.containerId());
      }
      order.toggleCrafter((ContainerSlotStatePacket) packet);
    } else if (packet instanceof WindowCloseInPacket) {
      order.closeWindow(packet.containerId(), screens);
    } else {
      order.observe(ClientTickAction.MENU);
    }
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendMenu(WindowOpen packet) {
    if (supported()) {
      screens.sentMenu(packet);
    }
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendClose(WindowCloseOutPacket packet) {
    if (supported()) {
      screens.sentClose();
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveBeacon(SetBeaconPacket packet) {
    if (!screens.possible(ScreenMenu.BEACON, null)) {
      order.reject(ClientTickAction.BEACON, "no beacon menu open");
    }
    order.observe(ClientTickAction.BEACON);
    order.expect(ClientTickAction.WINDOW_CLOSE);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveCreativeSlot(CreativeSlotPacket packet) {
    order.observe(ClientTickAction.CREATIVE_SLOT);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveText(Textual packet) {
    order.observe(ClientTickAction.TEXT);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveSign(SignUpdatePacket packet) {
    order.observe(ClientTickAction.SIGN);
    if (!screens.updateSign(packet)) {
      order.reject(ClientTickAction.SIGN, "no matching sign editor for " + packet.blockPosition()
        + (packet.frontText() ? " front" : " back"));
    }
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendSignEditor(OpenSignEditorPacket packet) {
    if (supported()) {
      screens.sentEditor(packet);
    }
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendBatch(ChunkBatchFinishedPacket packet) {
    if (supported()) {
      batches.sent(packet.batchSize());
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveBatch(ChunkBatchReceivedPacket packet) {
    batches.received(packet.desiredChunksPerTick(), order);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveSettings(ClientSettingsPacket packet) {
    order.observe(ClientTickAction.SETTINGS);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveClientCommand(ClientCommandPacket packet) {
    order.observe(ClientTickAction.CLIENT_COMMAND);
  }

  // Both replies are scheduled on the client thread. Keepalive, chunk batch
  // acknowledgements and resource pack status can arrive independently.
  @OnReceive(state = PLAY, stage = BEFORE)
  public void receivePong(PongPacket packet) {
    order.observe(ClientTickAction.PONG);
    receivedFeedback(KeyGenerators.PING, packet);
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveCookie(CookieResponsePacket packet) {
    order.observe(ClientTickAction.COOKIE);
    receivedFeedback(KeyGenerators.COOKIE, packet);
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendKeepAlive(KeepAliveOutPacket packet) {
    order.sentKeepAlive(packet.id());
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveKeepAlive(KeepAliveInPacket packet) {
    order.receivedKeepAlive(packet.id());
  }

  private void receivedFeedback(KeyGenerator generator, Packet packet) {
    if (!order.awaitingFeedback() && !awaitingRespawn && leftSpectatorListAt == 0 && vehicleReplies == 0 && formerVehicleReplies == 0
      && !screens.awaitingFeedback() && loadReplies <= 1) {
	    return;
    }
    Long key = generator.keyFromPacket(packet);
    if (key == null) {
	    return;
    }
    FeedbackRequest<?> request = session.meta().connection().feedbackQueue().peek(generator, key, null);
    if (request == null) {
	    return;
    }
    long sentAt = request.requestedAsNanos();
    if (leftSpectatorListAt != 0 && sentAt - leftSpectatorListAt > 0) {
      leftSpectatorListAt = 0;
    }
    if (sentAt - lastLoad > 0) {
      if (loadReplies > 1) {
        loadReplies = 1;
      }
      if (awaitingRespawn) {
        awaitingRespawn = false;
        clearPlayerHistory();
      }
    }
    screens.confirmedThrough(sentAt);
    batches.synchronize();
    order.receivedFeedback(sentAt, session.meta().abilities().hasViewEntity);
    // Both handlers run on the client thread. Receipt of a later request
    // retires any vehicle corrections the client processed without replying.
    if (sentAt - lastVehicleCorrection > 0) {
      vehicleReplies = 0;
      formerVehicleReplies = 0;
    }
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendRotation(ClientboundPlayerRotationPacket packet) {
    if (supported()) {
      order.sentRotation(packet);
    }
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendVehicleCorrection(ClientboundVehicleMovePacket packet) {
    if (protocol < VER_1_21_2 || protocol > VER_26_4_1) {
	    return;
    }
    vehicleReplies++;
    lastVehicleCorrection = System.nanoTime();
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendMount(User user, MountEntityPacket packet) {
    if (protocol < VER_1_21_2 || protocol > VER_26_4_1) {
	    return;
    }
    int playerId = user.entityId();
    for (int passenger : packet.copyPassengerIds()) {
      if (passenger == playerId) {
        sentVehicle = packet.entityId();
        removedVehicle = null;
        return;
      }
    }
    if (sentVehicle != null && sentVehicle == packet.entityId()) {
	    sentVehicle = null;
    }
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendSpawn(EntitySpawnPacket packet) {
    if (attackedCrystal != null && attackedCrystal.entityId() == packet.entityId()) {
      attackedCrystal = null;
    }
    if (removedVehicle != null && removedVehicle == packet.entityId()) {
	    removedVehicle = null;
    }
  }

  private boolean playerRides(User user, int entityId) {
    Entity vehicle = user.meta().movement().vehicle();
    if (vehicle != null && vehicle.entityId() == entityId) {
	    return true;
    }
    Integer id = sentVehicle;
    if (id == null && vehicle != null) {
	    id = vehicle.entityId();
    }
    if (id == null) {
	    return false;
    }
    if (id == entityId) {
	    return true;
    }
    id = user.meta().connection().vehicleOf(id);
    if (id == null) {
	    return false;
    }
    Set<Integer> visited = new HashSet<>();
    while (id != null && visited.add(id)) {
      if (id == entityId) {
	      return true;
      }
      id = user.meta().connection().vehicleOf(id);
    }
    return false;
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendRemoval(User user, EntityDestroyPacket packet, PacketSendEvent event) {
    if (protocol < VER_1_21_2 || protocol > VER_26_4_1) {
	    return;
    }
    for (int i = 0; i < packet.entityCount(); i++) {
      int id = packet.entityId(i);
      if (attackedCrystal != null && attackedCrystal.entityId() == id) {
        if (user.meta().connection().simulatedFeedbackLossUntilNanos != 0) {
          attackedCrystal = null;
        } else {
          // The client processes the bundled removal and feedback together, before its next pick.
          Entity removed = attackedCrystal;
          Modules.feedback().synchronize(user, event, () -> {
            if (attackedCrystal == removed) {
              attackedCrystal = null;
            }
          });
        }
      }
      if (playerRides(user, id)) {
        if (protocol < VER_26_3) {
	        removedVehicle = id;
        }
        sentVehicle = null;
      }
    }
  }

  @OnSend(state = PLAY, stage = AFTER)
  public void sendEntityTeleport(User user, EntityTeleportPacket packet) {
    // Through 26.2 handleTeleportEntity can move the player without an
    // acceptance ID when the entity was the player's removed vehicle.
    if (protocol < VER_1_21_2 || protocol > VER_26_4_1) {
	    return;
    }
    if (protocol < VER_26_3 && removedVehicle != null && packet.entityId() == removedVehicle) {
      formerVehicleReplies++;
      lastVehicleCorrection = System.nanoTime();
    } else if (playerRides(user, packet.entityId())) {
      vehicleReplies++;
      lastVehicleCorrection = System.nanoTime();
    }
  }

  @OnReceive(state = PLAY, stage = BEFORE)
  public void receiveMovement(User user, PlayerMovement packet) {
    if (!user.meta().protocol().sendsClientTickEnd()) {
      if (!canTrackLegacyActions(user)) {
        legacyActions.reset();
      } else if (user.meta().movement().countsAsClientTick(packet)) {
        legacyActions.nextTick();
      }
      return;
    }
    if (!order.active()) {
	    return;
    }
    IgnoredMovement ignored = user.meta().movement().ignoredMovement(packet);
    if (packet.isVehicleMove()) {
      // The echo carries the vehicle's current pose, which can differ from the requested pose.
      // Regular rider movement follows rotation and does not consume an outstanding reply.
      boolean reply = order.canReceiveCorrection() && (vehicleReplies > 0 || ignored != null);
      if (reply && vehicleReplies > 0) {
	      vehicleReplies--;
      }
      order.observe(reply ? ClientTickAction.VEHICLE_REPLY : ClientTickAction.VEHICLE);
      return;
    }
    // The flags alone are also common for normal airborne movement.
    boolean possibleReply = packet.hasRotation() && !Boolean.TRUE.equals(packet.onGround())
      && !Boolean.TRUE.equals(packet.horizontalCollision());
    if (packet.hasRotation() && !packet.hasPosition()) {
      order.look(packet.rotation(), possibleReply, ignored == IgnoredMovement.SERVER_ROTATION);
    } else if (possibleReply && protocol < VER_26_3) {
      boolean reply = order.canReceiveCorrection() && formerVehicleReplies > 0;
      if (order.positionLook(reply)) {
	      formerVehicleReplies--;
      }
    } else {
      order.observe(ClientTickAction.MOVE);
    }
  }
}
