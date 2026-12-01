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

package de.jpx3.intave.check.combat.heuristics.other;

import de.jpx3.intave.check.combat.Heuristics;
import de.jpx3.intave.check.combat.heuristics.ClassicHeuristic;
import de.jpx3.intave.check.combat.heuristics.HeuristicsClassicType;
import de.jpx3.intave.entity.datawatcher.DataWatcherAccess;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.PlayerDigAction.RELEASE_USE_ITEM;

public final class BlockingHeuristic extends ClassicHeuristic<BlockingHeuristic.BlockingMeta> {

	public BlockingHeuristic(Heuristics parentCheck) {
    super(parentCheck, HeuristicsClassicType.BLOCKING, BlockingMeta.class);
	}

  @OnReceive
  public void receiveSwing(User user, ArmAnimationPacket packet) {
    updateBlockingWindow(user, false);
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public void receiveMovementAndSwingPacket(User user, OncePerTick packet) {
    if (!user.meta().movement().countsAsClientTick(packet)) return;
    updateBlockingWindow(user, true);
  }

  private void updateBlockingWindow(User user, boolean tick) {
    BlockingMeta meta = metaOf(user);
    MovementMetadata movementData = user.meta().movement();

    if (movementData.ticksPast(TELEPORT) == 0) {
      return;
    }

    if (tick) {
      meta.releasedItemAfterClientTick = false;
      meta.ticksBetweenBlockAndUnblock++;
    } else {
      meta.heldItemOperations = 0;
    }
    if (meta.ventosFreundlicherBoolean) {
      meta.clientTicksBetweenBlockingToggle++;
    }
  }

  @OnReceive
  public void receiveRelease(User user, BlockDigPacket packet) {
    if (packet.action() != RELEASE_USE_ITEM || !checksLegacyBlocking(user)) {
      return;
    }
    BlockingMeta meta = metaOf(user);
    meta.releasedItemAfterClientTick = true;
    meta.ventosFreundlicherBoolean = true;
    if (meta.ticksBetweenBlockAndUnblock == 0) {
      flag(user, "unblocked too quickly", meta.ticksBetweenBlockAndUnblock + " ticks");
      user.nerf(AttackNerfStrategy.BLOCKING, "block:speed");
      user.meta().punishment().timeLastBlockCancel = System.currentTimeMillis();
      Player player = user.player();
      Synchronizer.synchronize(user, () -> DataWatcherAccess.setDataWatcherFlag(player, DataWatcherAccess.WATCHER_BLOCKING_ID, false));
    }
  }

  @OnReceive
  public void receiveInteraction(User user, BlockInteractionPacket packet) {
    if (!(packet instanceof CarriedItem) || !checksLegacyBlocking(user)) return;

    BlockingMeta meta = metaOf(user);
    meta.ticksBetweenBlockAndUnblock = 0;
    boolean checkSwordToggle = meta.ventosFreundlicherBoolean && packet.isDirectItemUseRequest();
    if (!meta.releasedItemAfterClientTick && !checkSwordToggle) return;
    ItemStack item = ((CarriedItem) packet).carriedItem();
    if (meta.releasedItemAfterClientTick) {
      String name = item == null ? "null" : item.bukkitMaterial().map(Material::name).orElse(item.type().path());
      flag(user, "sent multiple blocking interactions per tick", "item: " + name);
      user.nerf(AttackNerfStrategy.BLOCKING, "block:multiple");
    }

    if (checkSwordToggle && item != null && item.type().path().endsWith("_sword")) {
      int ticks = meta.clientTicksBetweenBlockingToggle;
      meta.clientTicksBetweenBlockingToggle = 0;
      meta.ventosFreundlicherBoolean = false;
      if (ticks == 0 && meta.acaBlockingVL < 20) {
        meta.acaBlockingVL++;
        if (meta.acaBlockingVL > 2) {
          flag(user, "sent too few packets between block-toggle packets", "vl: " + meta.acaBlockingVL);
          user.nerf(AttackNerfStrategy.BLOCKING, "block:packets");
        }
      } else if (meta.acaBlockingVL > 1) {
        meta.acaBlockingVL -= 2;
      }
    }
  }

  private boolean checksLegacyBlocking(User user) {
    return user.meta().protocol().emptyFlyingPacketsAreExplicitlySent()
      && !user.meta().abilities().ignoringMovementPackets()
      && user.meta().movement().ticksPast(TELEPORT) >= 10;
  }

  //---------other-check-------------

  @OnReceive(stage = AFTER, priority = EARLY)
  public void receiveMovementPacket(User user, OncePerTick packet) {
    MovementMetadata movementData = user.meta().movement();
    if (!movementData.countsAsClientTick(packet)) return;
    BlockingMeta meta = metaOf(user);
    int operations = meta.heldItemOperations;
    meta.heldItemOperations = 0;
    // Vanilla can sync the slot at tick start and again before an action after hotbar input.
    if (operations <= 2 || movementData.ticksPast(TELEPORT) < 10) return;
    ProtocolMetadata clientData = user.meta().protocol();
    // Clients that omit idle movement can switch slots across several unobserved ticks.
    if (!clientData.sendsClientTickEnd() && !clientData.emptyFlyingPacketsAreExplicitlySentCLIENTSIDE()) return;
    flag(user, "sent too many item operations", "operations: " + operations + ", version: " + clientData.versionString());
  }

  @OnReceive(stage = BEFORE)
  public void receiveHeldItemSlot(User user, HeldItemSlotPacket packet) {
    if (user.meta().abilities().ignoringMovementPackets()) return;
    metaOf(user).heldItemOperations++;
  }

  public static final class BlockingMeta extends CheckCustomMetadata {
    public boolean releasedItemAfterClientTick;
    public int ticksBetweenBlockAndUnblock, clientTicksBetweenBlockingToggle;
    public boolean ventosFreundlicherBoolean;

    public int acaBlockingVL;
    public int heldItemOperations;
  }
}
