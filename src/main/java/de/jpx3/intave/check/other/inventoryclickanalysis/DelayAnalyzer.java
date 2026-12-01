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

import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.other.InventoryClickAnalysis;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.WindowClickPacket;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.WindowClickType;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.GameMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;

public final class DelayAnalyzer extends MetaCheckPart<InventoryClickAnalysis, DelayAnalyzer.ClickDelayMeta> {
  private final boolean highToleranceMode;

  public DelayAnalyzer(InventoryClickAnalysis parentCheck, boolean highToleranceMode) {
    super(parentCheck, ClickDelayMeta.class);
    this.highToleranceMode = highToleranceMode;
  }

  @OnReceive(stage = BEFORE, priority = LATER)
  public void windowClickPacket(User user, WindowClickPacket packet) {
    if (user.player().getGameMode() == GameMode.CREATIVE
      || MinecraftVersions.VER1_13_0.atOrAbove()) {
      return;
    }

    if (user.protocolVersion() >= ProtocolMetadata.VER_1_12) {
      // TODO: when a player shifts an item in 1.12+ he sends a "null" as itemStack which makes the check imcompatible
      return;
    }

    ClickDelayMeta meta = metaOf(user);
    int slot = packet.slot();
    ItemStack item = packet.clickedItem();
    MinecraftKey itemType = item == null ? null : item.type();

    if (slot != -999 && meta.lastClickedSlot != -999 && meta.lastClickedTimeStamp != 0
      && (!Objects.equals(itemType, meta.lastClickedItemType) || packet.clickType() == WindowClickType.THROW)) {
      checkWindowClick(user, meta, slot);
    }

    meta.lastClickedSlot = slot;
    meta.lastClickedTimeStamp = System.nanoTime();
    meta.lastClickedItemType = itemType;
  }

  private void checkWindowClick(User user, ClickDelayMeta meta, int slot) {
    double time = (System.nanoTime() - meta.lastClickedTimeStamp) / 1000000000d;
    if (time < 2) {
      meta.clickDelayList.add(time);
    }
    if (meta.clickDelayList.size() > 10) {
      if (isPartner()) {
        processStandardDeviationCheck(user, meta);
      }
      meta.clickDelayList.clear();
    }
    processClickDelayAnalyzerCheck(user, meta, slot, time);
  }

  private boolean isPartner() {
    return (ProtocolMetadata.VERSION_DETAILS & 0x100) != 0;
  }

  private void processClickDelayAnalyzerCheck(User user, ClickDelayMeta meta, int slot, double time) {
    double distance = distanceBetween(slot, meta.lastClickedSlot);
    double speedAttr = distance / time;

    boolean flag = speedAttr > (highToleranceMode ? 60 : 30);
    boolean flag2 = speedAttr > (highToleranceMode ? 150 : 100);

    if (distance > 2 && flag && (flag2 || System.currentTimeMillis() - meta.lastFlagTimeStamp < 5000)) {
      Violation violation = Violation.builderFor(InventoryClickAnalysis.class)
        .forUser(user).withDefaultThreshold()
        .withMessage("is switching too quickly between item slots")
        .withDetails("moved from slot " + meta.lastClickedSlot + " to slot " + slot + " in " + MathHelper.formatDouble(time, 3) + " seconds")
        .withVL(5).build();
    }

    if (flag) {
      meta.lastFlagTimeStamp = System.currentTimeMillis();
    }
  }

  private void processStandardDeviationCheck(User user, ClickDelayMeta meta) {
    double std = standardDeviation(meta.clickDelayList) * 100;

    double averageMovementPacketTimestamp = user.meta().connection().averageMovementPacketTimestamp();
    if (std < 2 && Math.abs(averageMovementPacketTimestamp - 50) < 40) {
      Violation violation = Violation.builderFor(InventoryClickAnalysis.class)
        .forUser(user).withDefaultThreshold()
        .withMessage("is clicking with regular deviation on items")
        .withDetails(MathHelper.formatDouble(std, 2) + " deviation")
        .withVL(5).build();
//
      Modules.violationProcessor().processViolation(violation);
    }
  }

  private double standardDeviation(List<? extends Number> sd) {
    double sum = 0, newSum = 0;
    for (Number v : sd) {
      sum = sum + v.doubleValue();
    }
    double mean = sum / sd.size();
    for (Number v : sd) {
      newSum = newSum + (v.doubleValue() - mean) * (v.doubleValue() - mean);
    }
    return Math.sqrt(newSum / sd.size());
  }

  private double distanceBetween(int slot1, int slot2) {
    int[] slot1XZ = translatePosition(slot1);
    int[] slot2XZ = translatePosition(slot2);
    return Math.sqrt((slot1XZ[0] - slot2XZ[0]) * (slot1XZ[0] - slot2XZ[0]) + (slot1XZ[1] - slot2XZ[1]) * (slot1XZ[1] - slot2XZ[1]));
  }

  private int[] translatePosition(int slot) {
    int row = (slot / 9) + 1;
    int rowPosition = slot - ((row - 1) * 9);
    return new int[]{row, rowPosition};
  }

  public static final class ClickDelayMeta extends CheckCustomMetadata {
    List<Double> clickDelayList = new ArrayList<>();
    private int lastClickedSlot;
    private long lastClickedTimeStamp;
    private MinecraftKey lastClickedItemType;
    private long lastFlagTimeStamp;
  }
}
