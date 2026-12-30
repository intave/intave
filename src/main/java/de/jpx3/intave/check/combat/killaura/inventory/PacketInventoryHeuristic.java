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

package de.jpx3.intave.check.combat.killaura.inventory;

import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.combat.killaura.ClassicHeuristic;
import de.jpx3.intave.check.combat.killaura.HeuristicsClassicType;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.packet.contract.immutable.ClientCommandPacket;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.packet.contract.immutable.PlayerRotation;
import de.jpx3.intave.packet.contract.immutable.WindowClose;
import de.jpx3.intave.share.ClientCommand;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.*;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.module.mitigate.AttackNerfStrategy.BURN_LONGER;
import static de.jpx3.intave.module.mitigate.AttackNerfStrategy.DMG_HIGH;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;

public final class PacketInventoryHeuristic extends ClassicHeuristic<PacketInventoryHeuristic.PacketInventoryMeta> {

	public PacketInventoryHeuristic(Killaura parentCheck) {
    super(parentCheck, HeuristicsClassicType.INVENTORY_ROTATIONS, PacketInventoryHeuristic.PacketInventoryMeta.class);
	}

  @OnReceive(priority = EARLY, stage = BEFORE)
  public void receiveInventoryOpen(User user, ClientCommandPacket packet) {
    if (packet.command() == ClientCommand.OPEN_INVENTORY) {
      PacketInventoryMeta meta = metaOf(user);
      meta.performedInventoryOpenOperation = true;
      meta.inventoryTicks = 0;
    }
  }

  @OnReceive(priority = EARLY, stage = BEFORE)
  public void receiveInventoryClose(User user, WindowClose packet) {
    PacketInventoryMeta meta = metaOf(user);
    ProtocolMetadata clientData = user.meta().protocol();
    AbilityMetadata abilityData = user.meta().abilities();

    if (abilityData.ignoringMovementPackets()) {
      return;
    }

    if (clientData.emptyFlyingPacketsAreExplicitlySent() && meta.inventoryTicks == 0 && meta.performedInventoryOpenOperation) {
      flag(user, "violation.closeInventory", meta.inventoryTicks + " ticks");
      user.nerf(BURN_LONGER, Killaura.class, nerfId);
      user.nerf(DMG_HIGH, Killaura.class, nerfId);
    }
  }

  @OnReceive(stage = AFTER, priority = EARLY)
  public void receiveMovement(User user, PlayerRotation packet) {
    if (user.meta().movement().ignoresMovement(packet) || user.meta().movement().isRiderLook(packet)) return;
    MovementMetadata movementData = user.meta().movement();
    if (!user.meta().protocol().emptyFlyingPacketsAreExplicitlySent() || movementData.isInVehicle()) return;
    PacketInventoryMeta meta = metaOf(user);
    if (user.meta().inventory().inventoryOpen() && movementData.ticksPast(TELEPORT) > 20) {
      if (meta.rotationsInInventory++ > 1) {
        flag(user, "violation.inventoryRotation", meta.rotationsInInventory + " rotations");
        user.nerf(AttackNerfStrategy.HT_LIGHT, Killaura.class, nerfId);
      }
    }
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public void completeInventoryTick(User user, OncePerTick packet) {
    if (!user.meta().movement().countsAsClientTick(packet)) return;
    PacketInventoryMeta meta = metaOf(user);

    InventoryMetadata inventoryData = user.meta().inventory();
    SimulationEnvironment movementData = user.meta().movement();
    ProtocolMetadata clientData = user.meta().protocol();

    if (!clientData.emptyFlyingPacketsAreExplicitlySent() || movementData.isInVehicle()) {
      return;
    }

    boolean inventoryOpen = inventoryData.inventoryOpen();

    if (!inventoryOpen) {
      meta.performedInventoryOpenOperation = false;
    }

    if (!inventoryOpen) {
      meta.rotationsInInventory = 0;
    }

    if (meta.performedInventoryOpenOperation) {
      meta.inventoryTicks++;
    } else {
      meta.inventoryTicks = 0;
    }
  }

  public static final class PacketInventoryMeta extends CheckCustomMetadata {
    private int rotationsInInventory;
    private int inventoryTicks;
    private boolean performedInventoryOpenOperation;
  }
}
