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

package de.jpx3.intave.check.other.inventoryclickanalysis;

import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.other.InventoryClickAnalysis;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.contract.immutable.PlayerMovePacket;
import de.jpx3.intave.packet.contract.immutable.WindowClickHeaderPacket;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public final class PacketDelayAnalyzer extends MetaCheckPart<InventoryClickAnalysis, PacketDelayAnalyzer.TimingData> {
  public PacketDelayAnalyzer(InventoryClickAnalysis parentCheck) {
    super(parentCheck, TimingData.class);
  }

  @OnReceive
  public void receiveInventoryClick(User user, WindowClickHeaderPacket packet) {
    Player player = user.player();
    TimingData meta = metaOf(user);
    long difference = System.currentTimeMillis() - meta.lastMovementTimestamps;
    double averageMovementPacketTimestamp = user.meta().connection().averageMovementPacketTimestamp();

    if (difference < 15 && Math.abs(averageMovementPacketTimestamp - 50) < 10) {
      String message = ChatColor.RED + "[InvAnalysis] " + player.getName() + " is clicking suspiciously on items: "
        + difference + " pd, " + averageMovementPacketTimestamp + " md";
//      Synchronizer.synchronize(() -> processSibylDebug(message));
//      SibylBroadcast.broadcast(message);
    }
  }

//  private void processSibylDebug(String message) {
//    IntavePlugin plugin = IntavePlugin.singletonInstance();
//    for (Player onlinePlayer : MessageChannelSubscriptions.sibylReceiver()/*Bukkit.getOnlinePlayers()*/) {
//      if (plugin.sibylIntegrationService().isAuthenticated(onlinePlayer)) {
//        onlinePlayer.sendMessage(message);
//      }
//    }
//  }

  @OnReceive(stage = AFTER, priority = EARLY)
  public void receiveMovement(User user, PlayerMovePacket packet) {
    if (!user.meta().movement().ignoresMovement(packet) && !packet.isVehicleMove()) {
      metaOf(user).lastMovementTimestamps = user.meta().movement().movementReceivedAt();
    }
  }

  public static final class TimingData extends CheckCustomMetadata {
    public int threshold;
    public long lastMovementTimestamps;
  }
}
