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

package de.jpx3.intave.check.combat.autoclicker;

import de.jpx3.intave.check.combat.Autoclicker;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.immutable.HeldItemSlotInPacket;
import de.jpx3.intave.packet.contract.immutable.ItemUseRequest;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.item.EquipmentSlot.MAIN_HAND;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.PlayerDigAction.ABORT_DESTROY_BLOCK;
import static de.jpx3.intave.share.PlayerDigAction.CHANGE_DESTROY_DIRECTION;
import static de.jpx3.intave.share.PlayerDigAction.START_DESTROY_BLOCK;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_3;

public final class Bursts extends TickAlignedHistoryBlueprint<Bursts.BurstMeta> {
  public Bursts(Autoclicker parentCheck) {
    super(parentCheck, BurstMeta.class);
  }

  @OnReceive(stage = BEFORE)
  public void receiveDig(User user, BlockDigPacket packet) {
    // 1.8 keeps the last block and tool after ABORT and can resume without sending START.
    if (user.protocolVersion() != VER_1_8 && user.protocolVersion() < VER_26_3) {
      return;
    }
    BurstMeta meta = metaOf(user);
    // continueDestroyBlock can change the face of a resumed dig without another START.
    meta.changedFace = packet.action() == CHANGE_DESTROY_DIRECTION && meta.abortedType != null
      && meta.target != null && meta.target.equals(packet.blockPosition());
    if (meta.changedFace) {
      return;
    }
    meta.abortedType = null;
    if (packet.action() == START_DESTROY_BLOCK) {
      meta.target = packet.blockPosition();
      ItemStack item = user.meta().inventory().playerInventory().equipped(MAIN_HAND);
      meta.digItem = item == null ? null : item.type();
      return;
    }
    if (packet.action() == ABORT_DESTROY_BLOCK && meta.breakingBlock && user.meta().attack().inBreakProcess
      && meta.target != null && meta.target.equals(packet.blockPosition())) {
      BlockCacheEntry block = cachedBlock(user, meta.target);
      if (block != null && !block.outlineShape().isEmpty()) {
        meta.abortedType = block.type();
        meta.lastMiningTick = meta.tickCount;
        return;
      }
    }
    meta.target = null;
  }

  @OnReceive(stage = BEFORE)
  public void receiveItemUse(User user, ItemUseRequest packet) {
    // A legacy placement can produce the same animation as mining.
    if (user.protocolVersion() == VER_1_8) {
      metaOf(user).target = null;
    }
  }

  @OnReceive(stage = BEFORE)
  public void receiveInteraction(User user, EntityInteraction packet) {
    metaOf(user).target = null;
  }

  @OnReceive(stage = BEFORE)
  public void receiveSlot(User user, HeldItemSlotInPacket packet) {
    metaOf(user).target = null;
  }

  @Override
  protected boolean inBlockBreak(User user, BurstMeta meta, TickAction action, int intensity) {
    if (meta.target == null || meta.abortedType == null) return meta.breakingBlock;
    if (meta.tickCount - meta.lastMiningTick >= meta.historyLength) {
      meta.target = null;
      return meta.breakingBlock;
    }
    if (action == TickAction.NOTHING) return false;

    // Holding attack while looking away sends ABORT. Returning to the same block can
    // resume punches without another START. Rotation arrives after the dig in this tick.
    BlockCacheEntry block = cachedBlock(user, meta.target);
    if (block != null && block.type() == meta.abortedType && sameDigItem(user, meta)) {
      boolean aiming = aimingAt(user, meta.target, block);
      if (action == TickAction.PLACE && !meta.changedFace && !aiming) {
        return false;
      }
      // The direction packet takes precedence over its accompanying punch in the tick history.
      boolean faceChange = action == TickAction.PLACE && meta.changedFace && meta.clicks == 1;
      if ((action == TickAction.CLICK || faceChange) && intensity == 1 && aiming) {
        meta.lastMiningTick = meta.tickCount;
        return true;
      }
    }
    meta.target = null;
    return meta.breakingBlock;
  }

  private BlockCacheEntry cachedBlock(User user, BlockPosition target) {
    return user.blockCache().peekStateAt(target.getX(), target.getY(), target.getZ());
  }

  private boolean sameDigItem(User user, BurstMeta meta) {
    return meta.digItem == null ? user.meta().inventory().isKnownEmpty(MAIN_HAND)
      : user.meta().inventory().hasEquipped(MAIN_HAND, meta.digItem);
  }

  private boolean aimingAt(User user, BlockPosition target, BlockCacheEntry block) {
    MovementMetadata movement = user.meta().movement();
    Position eyes = movement.interactionPosition().add(0, movement.eyeHeight(), 0);
    RawVector3d look = movement.lookVector();
    Position end = eyes.add(look.scale(user.meta().abilities().blockInteractionRange()));
    return block.outlineShape().clip(eyes, end, target, false) != null;
  }

  @Override
  public void analyzeClicks(User user, BurstMeta meta) {
    int consecutiveClicks = 0;
    boolean cancel = meta.breakingBlock;

    List<Integer> streaks = new ArrayList<>();
    List<Boolean> doubleClick = new ArrayList<>();
    boolean doubleClickOccurred = false;

    List<TickAction> tickActions = meta.tickActions;

    for (int i = 0; i < tickActions.size(); i++) {
      TickAction tickAction = tickActions.get(i);
      // An idle tick can clear breakingBlock before the client sends its abort.
      // Use the state at the time of each swing and keep explicit attacks.
      if (tickAction == TickAction.ATTACK || (tickAction == TickAction.CLICK && !meta.inBlockBreak.get(i))) {
        consecutiveClicks++;
        if (meta.tickIntensity.get(i) > 1) {
          doubleClickOccurred = true;
        }
      } else {
        if (consecutiveClicks > 5) {
          streaks.add(consecutiveClicks);
          doubleClick.add(doubleClickOccurred);
          doubleClickOccurred = false;
        }
        consecutiveClicks = 0;
      }

      if (tickAction == TickAction.PLACE) {
        cancel = true;
      }
    }

    int vl = 0;
    boolean anyDoubleClick = false;

    for (int i = 0; i < streaks.size(); i++) {
      Integer streak = streaks.get(i);
      Boolean doubleClicked = doubleClick.get(i);
      vl += streak + (doubleClicked ? -1 : 2);
      if (doubleClicked) {
        anyDoubleClick = true;
      }
    }

    // We will flag the player if the tick action is not place and reached the violation limit
    if (!cancel && vl >= 20) {
      flag(user, anyDoubleClick ? "violation.bursts" : "violation.bursts.single", 5);
    }
  }

  public static class BurstMeta extends TickAlignedMeta {
    private BlockPosition target;
    private MinecraftKey digItem;
    private Material abortedType;
    private boolean changedFace;
    private int lastMiningTick;
  }
}
