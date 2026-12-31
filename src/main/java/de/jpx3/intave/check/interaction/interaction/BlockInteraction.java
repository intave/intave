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

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionContext;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockAddressed;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableItemUseRequest;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.jetbrains.annotations.Nullable;

import java.util.OptionalInt;
import java.util.function.BiConsumer;

import static de.jpx3.intave.packet.ConnectionState.PLAY;

public final class BlockInteraction {
  private final long interactionId;
  private HeldPacket replay;

  private final User user;
  private final long worldEpoch;
  private final BlockPosition targetBlock;
  private final int targetDirection;
  private InteractionType type;
  private final Material itemTypeInHand;
  private final int itemAmount;
  private boolean immediateItemUse;
  private final PlayerHand hand;
  private final PlayerDigAction digType;
  private final float facingX, facingY, facingZ;
  private final boolean inside;
  private boolean entered = false;

  private boolean sendPacket = true;
  private boolean hasBeenEmulated = false;
  private BlockPosition emulationPosition;

  private final int sequenceNumber;
  private boolean blockPlacementEmulation = false;

  private MovingObjectPosition raytraceResult;
  private double positionUncertainty;

  @FunctionalInterface
  public interface HeldPacket {
    boolean replay(BlockPosition position, Direction direction);
  }

  public BlockInteraction(
    long interactionId, HeldPacket replay,
    User user,
    BlockPosition targetBlock, int targetDirection,
    InteractionType type,
    Material itemTypeInHand, @Nullable ItemStack itemInHand,
    PlayerHand hand, PlayerDigAction digType,
    float facingX, float facingY, float facingZ,
    int sequenceNumber
  ) {
    this(interactionId, replay, user, targetBlock, targetDirection, type, itemTypeInHand, itemInHand,
      hand, digType, facingX, facingY, facingZ, sequenceNumber, false);
  }

  BlockInteraction(
    long interactionId, HeldPacket replay, User user, BlockPosition targetBlock, int targetDirection,
    InteractionType type, Material itemTypeInHand, @Nullable ItemStack itemInHand, PlayerHand hand, PlayerDigAction digType,
    float facingX, float facingY, float facingZ, int sequenceNumber, boolean inside
  ) {
    this.interactionId = interactionId;
    this.replay = replay;
    this.user = user;
    this.worldEpoch = user.world().epoch();
    this.targetBlock = targetBlock;
    this.targetDirection = targetDirection;
    this.type = type;
    this.itemTypeInHand = itemTypeInHand;
    this.itemAmount = itemInHand == null ? 0 : itemInHand.amount();
    this.hand = hand;
    this.digType = digType;
    this.facingX = facingX;
    this.facingY = facingY;
    this.facingZ = facingZ;
    this.inside = inside;
    this.sequenceNumber = sequenceNumber;
  }

  public long interactionId() {
    return interactionId;
  }

  public void holdPlacement(Binding binding, Packet packet) {
    hold(binding, packet, MutableItemUseRequest.class, MutableItemUseRequest::setDirection);
  }

  public void holdBreak(Binding binding, BlockDigPacket packet) {
    hold(binding, packet, MutableBlockDigPacket.class, MutableBlockDigPacket::setDirection);
  }

  private <T extends MutableBlockAddressed> void hold(
    Binding binding, Packet packet, Class<T> targetType, BiConsumer<T, Direction> setDirection
  ) {
    // Capture every field for the negotiated protocol before later subscribers can change the packet.
    ByteBuf buffer = Unpooled.buffer();
    Packet held;
    try {
      WirePackets.encodePacket(PLAY, packet, binding.protocolVersion(), buffer);
      held = WirePackets.decodeServerboundPacket(PLAY, binding.protocolVersion(), buffer);
    } finally {
      buffer.release();
    }
    T target = targetType.cast(held);
    replay = (position, direction) -> {
      if (!binding.isActivePlayConnection()) {
        return false;
      }
      if (position != null) {
        target.setBlockPosition(position);
        setDirection.accept(target, direction);
      }
      if (IntaveControl.DEBUG_INTERACTION_PACKET_ROUTING) {
        System.out.println("[Intave/DIPR] ROUTED PACKET " + held.type() + " " + held.getClass().getSimpleName());
      }
      binding.sendServerboundPacketSilently(held);
      return true;
    };
  }

  public void replay() {
    replay(null, null);
  }

  public boolean hasHeldPacket() {
    return replay != null;
  }

  public boolean redirect(User user, MovingObjectPosition hit) {
    if (!hasHeldPacket()) {
      return false;
    }
    BlockPosition target = hit.getBlockPos();
    if (targetBlock.equals(target) && targetDirection() == hit.sideHit) {
      return replay(target, hit.sideHit);
    }
    Correction correction = Correction.builderFor(Interaction.class)
      .withType(type == InteractionType.PLACE ? CorrectionType.BLOCK_PLACEMENT_REDIRECTION : CorrectionType.PACKET_MODIFICATION)
      .withReason("raytrace_mismatch")
      .build();
    CorrectionContext context = Modules.correctionProcessor().processCorrection(user, correction);
    if (context.isCancelled()) {
      replay();
      return false;
    }
    if (!replay(target, hit.sideHit)) {
      return false;
    }
    context.applied();
    return true;
  }

  public boolean replay(BlockPosition position, Direction direction) {
    HeldPacket held = replay;
    replay = null;
    return held != null && held.replay(position, direction);
  }

  /** Returns the client sequence only when a held packet was never replayed. */
  public OptionalInt discardHeldPacket() {
    if (replay == null) {
      return OptionalInt.empty();
    }
    replay = null;
    return sequenceNumber < 0 ? OptionalInt.empty() : OptionalInt.of(sequenceNumber);
  }

  public InteractionType type() {
    return type;
  }

  public void overrideType(InteractionType interactionType) {
    type = interactionType;
  }

  public User user() {
    return user;
  }

  public boolean belongsToCurrentWorld() {
    return worldEpoch == user.world().epoch();
  }

  public Material itemTypeInHand() {
    return itemTypeInHand;
  }

  public int itemAmount() {
    return itemAmount;
  }

  void allowImmediateItemUse() {
    immediateItemUse = true;
  }

  public boolean immediateItemUse() {
    return immediateItemUse;
  }

  public PlayerHand hand() {
    return hand;
  }

  public BlockPosition targetBlock() {
    return targetBlock;
  }

  public boolean hasTargetBlock() {
    if (targetBlock == null) {
      return false;
    }
	  return targetBlock.getX() != -1 || targetBlock.getY() != -1 || targetBlock.getZ() != -1 || targetDirection != 255;
  }

  public Direction targetDirection() {
    return Direction.getFront(targetDirectionIndex());
  }

  public int targetDirectionIndex() {
    return targetDirection;
  }

  public PlayerDigAction digType() {
    return digType;
  }

  public boolean shouldSendPacket() {
    return sendPacket;
  }

  public void doNotSendPacket() {
    sendPacket = false;
  }

  public boolean hasBeenEmulated() {
    return hasBeenEmulated;
  }

  public void setEmulated() {
    hasBeenEmulated = true;
  }

  public boolean hasFacing() {
    return !(Float.isNaN(facingX) || Float.isNaN(facingY) || Float.isNaN(facingZ))
      && !(facingX == -1 && facingY == -1 && facingZ == -1);
  }

  public float facingX() {
    return facingX;
  }

  public float facingY() {
    return facingY;
  }

  public float facingZ() {
    return facingZ;
  }

  public boolean inside() {
    return inside;
  }

  // The next movement can resolve a held click, but its position flag belongs to a later tick.
  public void capturePositionUncertainty(User user) {
    boolean omittedPosition = user.meta().movement().lastPositionUpdate > 0;
    positionUncertainty = omittedPosition && user.meta().protocol().flyingPacketsCausePositionUncertainty()
      ? user.meta().protocol().flyingPacketUncertaintyRadius() : 0;
  }

  double positionUncertainty() {
    return positionUncertainty;
  }

  public MovingObjectPosition raytraceResult() {
    return raytraceResult;
  }

  public void setRaytraceResult(MovingObjectPosition rayTraceResult) {
    this.raytraceResult = rayTraceResult;
  }

  public boolean hasRaytraceResult() {
    return raytraceResult != null;
  }

  public int sequenceNumber() {
    return sequenceNumber;
  }

  public void enter() {
    entered = true;
  }

  public boolean entered() {
    return entered;
  }

  public boolean wasPlacementEmulated() {
    return blockPlacementEmulation;
  }

  public void markPlacementEmulated() {
    blockPlacementEmulation = true;
  }

  public void setEmulationPosition(BlockPosition blockPosition) {
    emulationPosition = blockPosition;
  }

  public BlockPosition emulationBlockPosition() {
    return emulationPosition;
  }
}
