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

package de.jpx3.intave.check.network.protocol.constraints;

import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.ClientboundPlayerRotationPacket;
import de.jpx3.intave.packet.contract.immutable.ContainerSlotStatePacket;
import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.share.WindowClickType;
import de.jpx3.intave.user.meta.MetadataBundle;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_2;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_11;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_1_1;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_3;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_4;

public final class ClientTickOrder {
  private static final long KEEP_ALIVE_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(30);

  private int protocol;
  private int phases;
  private ClientTickAction previous;
  private ClientTickAction beforeMainHandSwing;
  private ClientTickAction expected;
  private ClientTickAction conflict;
  private String reason;
  private Direction replacementFace;
  private Target target;
  private int entityId;
  private boolean optimizedCrystalAttack;
  private Boolean secondary;
  private PlayerHand useHand;
  private boolean untargetedUse;
  private boolean slotSynchronized;
  private boolean awaitingFirstFeedback;
  private ClientTickAction firstTickAction;
  private ClientTickAction beforeFirstTickAction;
  private int phasesBeforeFirstTickAction;
  private boolean heldItemChanged;
  private boolean downAbort;
  private boolean formerVehiclePosition;
  private final ArrayDeque<ClientboundPlayerRotationPacket> rotations = new ArrayDeque<>(2);
  private ClientboundPlayerRotationPacket possibleRegularLook;
  private long lastRotation;
  private BlockPosition block;
  private Direction face;
  // Unlike the crosshair, the block being mined can survive a tick boundary.
  private BlockPosition mining;
  private Direction miningFace;
  private boolean unconfirmedMiningTool;
  private final List<PendingKeepAlive> keepAlives = new ArrayList<>(2);
  private int dragType;
  private int dragContainer;
  private boolean dragHasSlots;
  private int crafterContainer;
  private int crafterSlot;
  private boolean enablingSlot;

  public void reset(int protocol) {
    if (this.protocol != protocol || protocol == 0) {
      keepAlives.clear();
    }
    if (protocol == 0 || this.protocol != 0 && this.protocol != protocol) {
      rotations.clear();
    } else if (possibleRegularLook != null) {
      rotations.addFirst(possibleRegularLook);
    }
    possibleRegularLook = null;
    if (this.protocol != protocol || protocol == 0 || conflict != null) {
	    clearMining();
    }
    this.protocol = protocol;
    phases = protocol == 0 ? 0 : ClientTickPhase.REPLY.bit;
    previous = null;
    beforeMainHandSwing = null;
    expected = null;
    conflict = null;
    reason = null;
    replacementFace = null;
    target = null;
    optimizedCrystalAttack = false;
    secondary = null;
    useHand = null;
    untargetedUse = false;
    slotSynchronized = false;
    awaitingFirstFeedback = protocol != 0;
    firstTickAction = null;
    heldItemChanged = false;
    downAbort = false;
    formerVehiclePosition = false;
    block = null;
    face = null;
    dragType = -1;
    dragHasSlots = false;
  }

  public boolean active() {
    return phases != 0;
  }

  public void finish() {
    for (int i = keepAlives.size() - 1; i >= 0; i--) {
      PendingKeepAlive pending = keepAlives.get(i);
      if (pending.graceTicks >= 0 && pending.graceTicks-- == 0) {
        reject(ClientTickAction.KEEP_ALIVE, "missing reply to " + pending.id + " after acknowledged feedback and a complete tick");
        keepAlives.remove(i);
      }
    }
    if (expected != null) {
	    reject(ClientTickAction.TICK_END, "missing " + expected);
    }
    if (dragType != -1) {
	    reject(ClientTickAction.TICK_END, "unfinished quick craft");
    }
  }

  public void reject(ClientTickAction action, String reason) {
    if (active()) {
      rejectResponse(action, reason);
    }
  }

  // Server responses can be verified even before the first full gameplay tick.
  public void rejectResponse(ClientTickAction action, String reason) {
    if (conflict != null) {
      return;
    }
    conflict = action;
    this.reason = reason;
  }

  public void observe(ClientTickAction action) {
    observe(action, action.requiresTick());
  }

  public void playerCommand(ClientTickAction action, boolean mounted) {
    // Rider commands follow a different movement order. Leaving bed is a screen callback.
    observe(action, !mounted && action != ClientTickAction.LEAVE_BED);
  }

  public void slot(boolean mayHaveInstabuild) {
    if (!slotSynchronized) {
      observe(ClientTickAction.SLOT);
      return;
    }
    // On 768 pickBlock selects locally using instabuild. Sending the creative
    // slot edit separately requires creative mode and an enabled item.
    boolean entityPick = target == Target.ENTITY && phases == ClientTickPhase.ATTACK.bit
      && (mayHaveInstabuild || previous == ClientTickAction.CREATIVE_SLOT);
    boolean blockPick = target == Target.BLOCK && phases == ClientTickPhase.USE.bit;
    if (protocol != VER_1_21_2 || !entityPick && !blockPick) {
      reject(ClientTickAction.SLOT, "slot already synchronized");
      return;
    }
    observe(ClientTickAction.SLOT);
    if (conflict == null) {
      phases = entityPick ? ClientTickPhase.PICK.bit : ClientTickPhase.LATE_PICK.bit;
    }
  }

  private void observe(ClientTickAction action, boolean requiresTick) {
    if (!active() || conflict != null) {
	    return;
    }
    if (dragType != -1 && action != ClientTickAction.WINDOW_CLICK) {
      reject(action, "interrupted quick craft");
      return;
    }
    if (expected != null && action != expected) {
      reject(action, "missing " + expected);
      return;
    }
    if (mining != null && (action == ClientTickAction.USE_ITEM_ON || action == ClientTickAction.USE_ITEM || action == ClientTickAction.INTERACT_AT)) {
      reject(action, "item use while mining");
      return;
    }
    int current = phases;
    // On 768 a position-first teleport is only a reply if its ID follows immediately.
    if (protocol == VER_1_21_2 && previous == ClientTickAction.POSITION_LOOK_OR_REPLY
      && action != ClientTickAction.TELEPORT_ACCEPT && !formerVehiclePosition) {
      current &= ~ClientTickPhase.REPLY.bit;
    }
    if (downAbort) {
      // Before screen changes could cancel mining, DOWN was either a replacement
      // or the last action of continueAttack. Only the replacement can start again.
      if (action == ClientTickAction.ABORT) {
        reject(action, "repeated mining abort");
        return;
      }
      if (action != ClientTickAction.START_DESTROY) {
        current = ClientTickPhase.CONTINUATION.bit;
      }
      downAbort = false;
    }
    int next = action.advance(current);
    if (next == 0) {
      reject(action, "out of order or repeated");
      return;
    }
    if (possibleRegularLook != null && action != ClientTickAction.SETTINGS && action != ClientTickAction.VEHICLE
      && !(action == ClientTickAction.SPRINT && (current & ClientTickPhase.VEHICLE.bit) != 0)) {
      possibleRegularLook = null;
    }
    if (awaitingFirstFeedback && firstTickAction == null && requiresTick) {
      firstTickAction = action;
      beforeFirstTickAction = previous == null ? ClientTickAction.TICK_END : previous;
      phasesBeforeFirstTickAction = phases;
    }
    // startDestroyBlock does not sync the selected slot. A later sync can
    // invalidate the damage estimate made with the previously visible tool.
    if (action == ClientTickAction.SLOT && unconfirmedMiningTool) {
      clearMining();
    }
    // gameMode.tick() synchronizes before the number keys. The first call to
    // ensureHasSentCarriedItem after those keys locks the selection for gameplay.
    slotSynchronized |= action.synchronizesSlot(protocol) || action == ClientTickAction.SLOT && (phases & ClientTickPhase.REPLY.bit) == 0;
    heldItemChanged |= action == ClientTickAction.SLOT || action == ClientTickAction.SWAP || action == ClientTickAction.DROP;
    phases = next;
    previous = action;
    expected = null;
  }

  public void expect(ClientTickAction followUp) {
    if (active() && conflict == null) {
	    expected = followUp;
    }
  }

  public boolean positionLook(boolean formerVehicleReply) {
    boolean canBeFormerVehicle = formerVehicleReply && expected != ClientTickAction.POSITION_LOOK_OR_REPLY;
    if (expected == ClientTickAction.POSITION_LOOK_OR_REPLY || protocol == VER_1_21_2) {
      observe(ClientTickAction.POSITION_LOOK_OR_REPLY);
      formerVehiclePosition = canBeFormerVehicle;
    } else if (canBeFormerVehicle) {
      observe(ClientTickAction.FORMER_VEHICLE_REPLY);
    } else {
      observe(ClientTickAction.MOVE);
    }
    return canBeFormerVehicle && conflict == null;
  }

  public boolean acceptPositionFirstTeleport() {
    boolean mayHaveConsumedVehicleReply = formerVehiclePosition && previous == ClientTickAction.POSITION_LOOK_OR_REPLY;
    observeAfter(ClientTickAction.TELEPORT_ACCEPT, ClientTickAction.POSITION_LOOK_OR_REPLY);
    return mayHaveConsumedVehicleReply && conflict == null;
  }

  public boolean canReceiveCorrection() {
    return (phases & ClientTickPhase.REPLY.bit) != 0;
  }

  public void sentRotation(ClientboundPlayerRotationPacket packet) {
    // A turn sent during loading may arrive after the first complete boundary.
    rotations.addLast(packet);
    lastRotation = System.nanoTime();
  }

  public void look(Rotation rotation, boolean possibleReply, boolean classified) {
    if (!possibleReply || !canReceiveCorrection()) {
      observe(ClientTickAction.LOOK);
    } else if (classified) {
      rotations.pollFirst();
      observe(ClientTickAction.LOOK_REPLY);
    } else if (!rotations.isEmpty() && rotations.peekFirst().matchesReply(rotation)) {
      // The dispatcher may stop at cancellation or a teleport before matching
      // the turn. An ordinary airborne look can also arrive before that reply.
      observe(ClientTickAction.LOOK_OR_REPLY);
      possibleRegularLook = rotations.removeFirst();
    } else {
      observe(ClientTickAction.LOOK);
    }
  }

  public void observeAfter(ClientTickAction action, ClientTickAction required) {
    if (previous != required) {
      reject(action, "missing " + required);
      return;
    }
    observe(action);
  }

  public void animation(boolean punch, PlayerHand hand) {
    // The animation belongs to this action. It cannot satisfy a later attack.
    if (expected == (punch ? ClientTickAction.PUNCH : ClientTickAction.SWING)) {
      if (!punch && hand != PlayerHand.MAIN_HAND) {
        reject(ClientTickAction.SWING, "expected main hand");
      } else {
        expected = null;
      }
    } else if (punch) {
      // Misses and held mining can punch without a preceding action packet.
      observe(ClientTickAction.PUNCH);
    } else {
      beforeMainHandSwing = hand == PlayerHand.MAIN_HAND ? previous : null;
      observe(ClientTickAction.SWING);
    }
  }

  public BlockPosition miningBlock() {
    return mining;
  }

  public boolean canEstimateMiningTool() {
    return conflict == null && !heldItemChanged;
  }

  public void clearMining() {
    mining = null;
    miningFace = null;
    unconfirmedMiningTool = false;
  }

  public void sentKeepAlive(long id) {
    if (!active()) {
      return;
    }
    // Match ConnectionTracker's retention window if feedback stops entirely.
    long now = System.nanoTime();
    while (!keepAlives.isEmpty() && now - keepAlives.get(0).sentAt > KEEP_ALIVE_TIMEOUT_NANOS) {
      keepAlives.remove(0);
    }
    keepAlives.add(new PendingKeepAlive(id, now));
  }

  public void receivedKeepAlive(long id) {
    // Plugins can reuse IDs. Each reply answers only the oldest matching send.
    for (int i = 0; i < keepAlives.size(); i++) {
      if (keepAlives.get(i).id == id) {
        keepAlives.remove(i);
        return;
      }
    }
  }

  public boolean awaitingFeedback() {
    return awaitingFirstFeedback || awaitingKeepAliveFeedback() || !rotations.isEmpty() || possibleRegularLook != null;
  }

  private boolean awaitingKeepAliveFeedback() {
    return !keepAlives.isEmpty() && keepAlives.get(keepAlives.size() - 1).graceTicks < 0;
  }

  public void receivedFeedback(long requestSentAt, boolean hasViewEntity) {
    if (requestSentAt - lastRotation > 0) {
      rotations.clear();
      possibleRegularLook = null;
    }
    // The client drains queued ping and cookie requests before ticking, even on idle ticks.
    // Report the first action in its original context, including when a required pair followed it.
    if (awaitingFirstFeedback && firstTickAction != null && !hasViewEntity && conflict == null) {
      String description = firstTickAction == ClientTickAction.SLOT ? "slot change" : "gameplay action";
      reject(firstTickAction, description + " before first matched " + previous);
      previous = beforeFirstTickAction;
      phases = phasesBeforeFirstTickAction;
    }
    awaitingFirstFeedback = false;
    // sendDeferredPackets runs in gameMode.tick. Allow one complete tick from
    // the first acknowledgement of a request sent after each challenge.
    for (int i = 0; i < keepAlives.size(); i++) {
      PendingKeepAlive pending = keepAlives.get(i);
      if (requestSentAt - pending.sentAt <= 0) {
        break;
      }
      if (pending.graceTicks < 0) {
        pending.graceTicks = 1;
      }
    }
  }

  private static final class PendingKeepAlive {
    private final long id;
    private final long sentAt;
    private int graceTicks = -1;

    private PendingKeepAlive(long id, long sentAt) {
      this.id = id;
      this.sentAt = sentAt;
    }
  }

  public void destroy(ClientTickAction action, BlockPosition position, Direction direction, boolean slowStart) {
    if (mining != null) {
      if (action == ClientTickAction.START_DESTROY) {
        reject(action, "missing mining abort");
      } else if (position != null && !mining.equals(position)) {
        reject(action, "mining target changed");
      } else if (action == ClientTickAction.CHANGE_DIRECTION && direction != null && direction == miningFace) {
        reject(action, "mining direction unchanged");
      }
    }
    if (action == ClientTickAction.ABORT) {
      clearMining();
      abort(direction);
      return;
    }
    targetBlock(action, position, direction);
    if (action == ClientTickAction.STOP_DESTROY) {
      clearMining();
    } else if (slowStart) {
      mining = position;
      miningFace = direction;
      unconfirmedMiningTool = true;
    } else if (action == ClientTickAction.CHANGE_DIRECTION && mining != null) {
      // sameDestroyTarget can continue an old target after stopDestroyBlock.
      // A direction change alone does not establish isDestroying.
      miningFace = direction;
      unconfirmedMiningTool = false;
    }
  }

  private void abort(Direction direction) {
    // 26.3 can also abort from pauseGame or a teleport before gameplay.
    // 26.4 moved the screen-related abort to Gui.setScreen.
    boolean canAbortOutsideMining = protocol >= VER_26_4 || protocol == VER_26_3 && canReceiveCorrection();
    if (!canAbortOutsideMining && (phases & ClientTickPhase.CONTINUATION.allowed) == 0) {
      reject(ClientTickAction.ABORT, "abort after mining phase");
      return;
    }
    // Only stopDestroyBlock sends an out-of-tick abort. It always uses DOWN.
    boolean replacement = direction != null && direction != Direction.DOWN;
    observe(ClientTickAction.ABORT, replacement || !canAbortOutsideMining);
    if (replacement) {
      replacementFace = direction;
      expect(ClientTickAction.START_DESTROY);
    } else if (!canAbortOutsideMining) {
      downAbort = true;
    }
  }

  // Gameplay actions use the same crosshair hit. An abort refers to the previous block.
  public void targetBlock(ClientTickAction action, BlockPosition position, Direction direction) {
    if (action == ClientTickAction.START_DESTROY && (replacementFace != null || downAbort)) {
      if (direction != null && direction != (downAbort ? Direction.DOWN : replacementFace)) {
	      reject(action, "replacement face changed");
      }
      replacementFace = null;
    }
    if (target == Target.ENTITY || untargetedUse || block != null && position != null && !block.equals(position)
      || face != null && direction != null && face != direction) {
      reject(action, "block target changed");
      return;
    }
    target = Target.BLOCK;
    if (position != null) {
	    block = position;
    }
    if (direction != null) {
	    face = direction;
    }
    observe(action);
  }

  public void attack(int id, PlayerHand hand, Boolean sneaking, boolean optimizedCrystalAttack) {
    if (optimizedCrystalAttack && canRepickCrystal()) {
      target = null;
    }
    targetEntity(ClientTickAction.ATTACK, id, hand, sneaking);
    this.optimizedCrystalAttack = optimizedCrystalAttack;
  }

  // Optimizers can pick another crystal or its base after locally removing the first crystal.
  public boolean canRepickCrystal() {
    return optimizedCrystalAttack && previous == ClientTickAction.ATTACK;
  }

  public void targetEntity(ClientTickAction action, int id) {
    targetEntity(action, id, null, null);
  }

  public void spectateWithoutEntity() {
    // A spectator can still be pointing at a block.
    if (target == Target.ENTITY) {
      reject(ClientTickAction.SPECTATE, "entity target changed");
      return;
    }
    target = Target.BLOCK_OR_MISS;
    observe(ClientTickAction.SPECTATE);
  }

  public void targetEntity(ClientTickAction action, int id, PlayerHand hand, Boolean sneaking) {
    if (target != null && (target != Target.ENTITY || id != entityId)) {
      reject(action, "entity target changed");
      return;
    }
    if (sneaking != null) {
      if (secondary != null && !secondary.equals(sneaking)) {
        reject(action, "shift changed during interaction");
        return;
      }
      secondary = sneaking;
    }
    if (action == ClientTickAction.INTERACT_AT) {
      if (untargetedUse) {
        reject(action, "interaction after untargeted use");
        return;
      }
      beginHand(action, hand);
    } else if (action == ClientTickAction.INTERACT) {
      if (previous != ClientTickAction.INTERACT_AT || useHand != hand) {
        reject(action, "missing matching interact-at");
        return;
      }
    }
    target = Target.ENTITY;
    entityId = id;
    observe(action);
  }

  public void useOnBlock(BlockPosition position, Direction direction, PlayerHand hand, boolean crystalRepick) {
    if (crystalRepick) {
      target = null;
    }
    beginHand(ClientTickAction.USE_ITEM_ON, hand);
    targetBlock(ClientTickAction.USE_ITEM_ON, position, direction);
  }

  // Every queued startUseItem starts over at MAIN_HAND. A pass can try the item
  // in that hand and then the offhand. Either hand can be empty on a miss.
  private void beginHand(ClientTickAction action, PlayerHand hand) {
    if (hand == PlayerHand.OFF_HAND) {
      ClientTickAction prior = action == ClientTickAction.USE_ITEM_ON ? beforeItemPrediction() : previous;
      if (useHand != PlayerHand.MAIN_HAND || !allowsItemFallback(prior) && prior != ClientTickAction.USE_ITEM) {
        reject(action, "missing main hand interaction");
      }
    } else if (phases == ClientTickPhase.HELD_USE.bit) {
      reject(action, "repeated held use");
    }
    useHand = hand;
  }

  // Both useItem and useItemOn predict before sending. Dropping an overflow item
  // during prediction sends one main-hand swing, even when using the offhand.
  private ClientTickAction beforeItemPrediction() {
    return previous == ClientTickAction.SWING ? beforeMainHandSwing : previous;
  }

  private boolean allowsItemFallback(ClientTickAction prior) {
    return prior == ClientTickAction.USE_ITEM_ON || prior == ClientTickAction.INTERACT
      || prior == ClientTickAction.INTERACT_AT && protocol >= VER_26_1_1;
  }

  // The pick predates the hotbar keys and can use a different camera or weapon range.
  public boolean hasStandardPick(MetadataBundle meta) {
    return !heldItemChanged && !meta.abilities().hasViewEntity && meta.inventory().playerInventory().hasStandardAttackRange();
  }

  private boolean maySkipEntityInteraction(MetadataBundle meta) {
    if (protocol < VER_1_21_11 || useHand != null) {
      return false;
    }
    if (!hasStandardPick(meta)) {
      return true;
    }
    // ProjectileUtil inflates pick boxes by getPickRadius. startUseItem checks the
    // actual box instead, so even a standard attack can reach a distant projectile.
    Entity entity = meta.connection().clientEntityById(entityId);
    return entity == null || !entity.clientSynchronized
      || !entity.hasTypeData() || !entity.typeData().isLivingEntity();
  }

  public void useItem(PlayerHand hand, MetadataBundle meta) {
    if (allowsItemFallback(beforeItemPrediction())) {
      if (useHand != hand) {
        reject(ClientTickAction.USE_ITEM, "item hand changed");
      }
    } else if (target != null && (target != Target.ENTITY || !maySkipEntityInteraction(meta))) {
      reject(ClientTickAction.USE_ITEM, "missing matching interaction");
    } else {
      untargetedUse = true;
    }
    observe(ClientTickAction.USE_ITEM);
  }

  public void toggleCrafter(ContainerSlotStatePacket packet) {
    observe(ClientTickAction.CRAFTER_TOGGLE);
    crafterContainer = packet.containerId();
    crafterSlot = packet.slot();
    enablingSlot = packet.enabled();
    if (crafterSlot < 0 || crafterSlot >= 9) {
      reject(ClientTickAction.CRAFTER_TOGGLE, "invalid crafter slot " + crafterSlot);
    }
    expect(ClientTickAction.WINDOW_CLICK);
  }

  public void closeWindow(int id, ScreenHistory screens) {
    boolean beacon = expected == ClientTickAction.WINDOW_CLOSE;
    if (beacon && !screens.possible(ScreenMenu.BEACON, id)) {
      reject(ClientTickAction.WINDOW_CLOSE, "beacon closed with wrong container " + id);
    }
    observe(beacon ? ClientTickAction.WINDOW_CLOSE : ClientTickAction.MENU);
    screens.closed(id, beacon);
  }

  public void click(WindowClickHeaderPacket packet) {
    if (expected == ClientTickAction.WINDOW_CLICK) {
      // CrafterScreen enables a disabled slot on hotbar swaps. Only pickup can disable it.
      boolean swap = enablingSlot && packet.clickType() == WindowClickType.SWAP;
      if (packet.containerId() != crafterContainer || packet.slot() != crafterSlot
        || (!swap && packet.clickType() != WindowClickType.PICKUP)) {
        reject(ClientTickAction.WINDOW_CLICK, "expected crafter click in " + crafterContainer + " slot " + crafterSlot);
      }
    }
    observe(ClientTickAction.WINDOW_CLICK);
    if (!active() || conflict != null) {
	    return;
    }
    if (packet.clickType() != WindowClickType.QUICK_CRAFT) {
      if (dragType != -1) {
	      reject(ClientTickAction.QUICK_CRAFT, "interrupted quick craft");
      }
      return;
    }
    // Vanilla submits start, selected slots and end in one release callback.
    int header = packet.button() & 3;
    int type = packet.button() >>> 2;
    if (header == 0 && dragType == -1 && type <= 2 && packet.slot() == -999) {
      dragType = type;
      dragContainer = packet.containerId();
      dragHasSlots = false;
    } else if (type != dragType || packet.containerId() != dragContainer) {
      reject(ClientTickAction.QUICK_CRAFT, "missing matching quick craft start");
    } else if (header == 1 && packet.slot() >= 0) {
      dragHasSlots = true;
    } else if (header == 2 && dragHasSlots && packet.slot() == -999) {
      dragType = -1;
    } else {
      reject(ClientTickAction.QUICK_CRAFT, "invalid quick craft step");
    }
  }

  public ClientTickAction conflict() {
    return conflict;
  }

  public String reason() {
    return reason;
  }

  public String previous() {
    return previous == null ? "TICK_START" : previous.name();
  }

  public String phaseMask() {
    return "0x" + Integer.toHexString(phases);
  }

  private enum Target {
    BLOCK, ENTITY, BLOCK_OR_MISS
  }
}
