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

package de.jpx3.intave.check.interaction.inventory;

import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.interaction.Inventory;
import de.jpx3.intave.item.HashedItemStack;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.math.Matrix;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.WindowClickType;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;

public class RegrDelayAnalyzer extends MetaCheckPart<Inventory, RegrDelayAnalyzer.ClickDelayMeta> {
  private static final MinecraftKey AIR = MinecraftKey.withDefaultNamespace("air");
  private final LongSupplier millis;

  public RegrDelayAnalyzer(Inventory parentCheck) {
    this(parentCheck, System::currentTimeMillis);
  }

  RegrDelayAnalyzer(Inventory parentCheck, LongSupplier millis) {
    super(parentCheck, ClickDelayMeta.class);
    this.millis = millis;
  }

  @OnSend
  public void openWindowPacket(User user, WindowOpen packet, PacketSendEvent event) {
    ClickDelayMeta meta = metaOf(user);
    SlotLayout layout = SlotLayout.menu(packet.menuType(), user.protocolVersion());
    Modules.feedback().synchronize(user, event, () -> {
      resetCursor(meta);
      meta.layout = layout;
    });
  }

  private void resetCursor(ClickDelayMeta meta) {
    finishQuickMove(meta);
    // A window change gives no cursor position. Only compare clicks within the same menu.
    meta.lastClickedTimestamp = 0;
    meta.lastSlot = -1;
    meta.lastClickedItemType = AIR;
    meta.layout = SlotLayout.GRID;
  }

  @OnReceive(stage = BEFORE, priority = LATER)
  public void windowClickPacket(User user, WindowClickPacket packet) {
    ItemStack item = packet.hasClickedItem() ? packet.clickedItem() : packet.carriedItem();
    recordClick(user, packet, item == null ? AIR : item.type());
  }

  @OnReceive(stage = BEFORE, priority = LATER)
  public void hashedWindowClickPacket(User user, HashedWindowClickPacket packet) {
    HashedItemStack item = packet.hashedCarriedItem();
    recordClick(user, packet, item == null ? AIR : item.type());
  }

  private void recordClick(User user, WindowClickHeaderPacket packet, MinecraftKey itemType) {
    if (user.meta().abilities().inGameModeIncludePending(GameMode.CREATIVE)) {
      return;
    }
    ClickDelayMeta meta = metaOf(user);
    int slot = packet.slot();
    WindowClickType click = packet.clickType();
    boolean primaryQuickMove = click == WindowClickType.QUICK_MOVE && packet.button() == 0 && slot >= 0;
    long tick = user.meta().movement().currentTick();
    // Shift-double-click visits matching slots in one client tick without moving the cursor.
    if (primaryQuickMove && meta.quickMoveTick == tick && meta.lastContainerId == packet.containerId()
      && (itemType.equals(meta.lastClickedItemType) || AIR.equals(itemType) || AIR.equals(meta.lastClickedItemType))) {
      meta.pendingQuickMove = null;
      meta.lastClickedTimestamp = 0;
      if (!AIR.equals(itemType)) {
        meta.lastClickedItemType = itemType;
      }
      return;
    }
    finishQuickMove(meta);
    if (primaryQuickMove) {
      meta.quickMoveTick = tick;
    }
    long now = millis.getAsLong();
    long elapsed = now - meta.lastClickedTimestamp;
    // A repeat click or a pause beyond the two-second sampling window starts a new move.
    // Counting the pause as two seconds of cursor travel can invert the distance correlation.
    if (meta.lastClickedTimestamp != 0 && elapsed >= 0 && elapsed <= 2000
      && packet.containerId() == meta.lastContainerId
      && slot != meta.lastSlot && slot != -999 && meta.lastSlot != -999
      && !AIR.equals(itemType) && click != WindowClickType.SWAP && click != WindowClickType.QUICK_CRAFT
      && (!itemType.equals(meta.lastClickedItemType) || click == WindowClickType.THROW || click == WindowClickType.QUICK_MOVE)) {
      SlotLayout layout = packet.containerId() == 0 ? SlotLayout.player(user.protocolVersion()) : meta.layout;
      double[] sample = clickSample(layout.distance(meta.lastSlot, slot), elapsed);
      if (primaryQuickMove) {
        // Even the first slot in the batch can be selected by the client's loop.
        meta.pendingQuickMove = sample;
      } else {
        addSample(meta, slot, sample);
      }
    }
    meta.lastContainerId = packet.containerId();
    meta.lastSlot = slot;
    meta.lastClickedItemType = itemType;
    meta.lastClickedTimestamp = now;
  }

  @OnReceive
  public void closeWindowPacket(User user, WindowClose packet) {
    ClickDelayMeta meta = metaOf(user);

    resetCursor(meta);

    if (meta.distanceTime.isEmpty() || meta.slotTime.isEmpty()) {
      return;
    }

    if (meta.distanceTime.size() > 30) {
      List<double[]> clickHistory = meta.distanceTime;
      double firstDistance = clickHistory.get(0)[0];
      boolean distanceVaries = false;
      for (double[] sample : clickHistory) {
        if (sample[0] != firstDistance) {
          distanceVaries = true;
          break;
        }
      }
      // Equal distances make the regression singular and the correlation undefined.
      double[] slope = distanceVaries ? slopeOfClicks(user) : null;
      double pearson = distanceVaries ? pearsonCorrelation(user) : Double.NaN;
      double[] variances = clickTimeDistanceVariance(user);

      double meanDistance = variances[0];
      double meanTime = variances[1];
      // Use total distance over total time so a delayed pair arriving 1 ms apart
      // cannot dominate the window. Keep the 10 ms fallback for a wholly untimed batch.
      double averageSpeed = meanDistance / (meanTime == 0 ? 0.01 : meanTime);
      double varDistance = variances[2];
      double varTime = variances[3];
      double covar = variances[4];

      if (meanTime > 2 && varTime < 0.01) {
        Violation violation = Violation.builderFor(Inventory.class)
          .forUser(user)
          .withVL(1)
          .withTranslatedMessage("violation.constantSpeed")
          .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
          .withDetails("time: " + formatDouble(meanTime, 2) + " mean, " + formatDouble(varTime, 2) + " var")
          .build();
        ViolationProcessor violationProcessor = Modules.violationProcessor();
        ViolationContext context = violationProcessor.processViolation(violation);
        if (context.violationLevelAfter() > 100) {
          user.nerf(AttackNerfStrategy.DMG_MEDIUM, Inventory.class, "item speed");
        }
      }

      if (slope != null && slope[0] > 0.3 && averageSpeed > 15 && varDistance > 0.1) {
        Violation violation = Violation.builderFor(Inventory.class)
          .forUser(user)
          .withVL(10)
          .withTranslatedMessage("violation.itemSpeed")
          .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
          .withDetails("obeys " + formatDouble(slope[0], 2) + " d/t correlation at " + formatDouble(averageSpeed, 2) + " s/s")
          .build();
        ViolationProcessor violationProcessor = Modules.violationProcessor();
        ViolationContext context = violationProcessor.processViolation(violation);
        if (context.violationLevelAfter() > 100) {
          user.nerf(AttackNerfStrategy.DMG_MEDIUM, Inventory.class, "item speed");
        }
      }

      if ((varDistance > 2 && varTime < 0.02) || (varDistance < 0.02 && varTime > 2)) {
        Violation violation = Violation.builderFor(Inventory.class)
          .forUser(user)
          .withVL(10)
          .withTranslatedMessage("violation.distance")
          .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
          .withDetails("variance mismatch: " + formatDouble(varDistance, 2) + " d, " + formatDouble(varTime, 2) + " t")
          .build();
        ViolationProcessor violationProcessor = Modules.violationProcessor();
        ViolationContext context = violationProcessor.processViolation(violation);
        if (context.violationLevelAfter() > 100) {
          user.nerf(AttackNerfStrategy.DMG_MEDIUM, Inventory.class, "item speed");
        }
      }

      if (slope != null && (slope[0] < 0.1 || pearson < 0.1) && meanDistance > 1.2) {
        Violation violation = Violation.builderFor(Inventory.class)
          .forUser(user)
          .withVL(10)
          .withTranslatedMessage("violation.distance")
          .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
          .withDetails(formatDouble(slope[0], 2) + " d/t, " + formatDouble(pearson, 2) + " pear, " + formatDouble(meanDistance, 2) + " mean d, " + formatDouble(varDistance, 2) + " var d")
          .build();
        ViolationProcessor violationProcessor = Modules.violationProcessor();
        ViolationContext context = violationProcessor.processViolation(violation);
//        System.out.println("seems indifferent to distance taking items" + formatDouble(slope[0], 2) + " d/t, " + formatDouble(pearson, 2) + " pear");

        if (context.violationLevelAfter() > 100) {
          user.nerf(AttackNerfStrategy.DMG_MEDIUM, Inventory.class, "item speed");
        }
      }

//      if (slope[1] < 0.05) {
//        // taking items too quickly
//        Violation violation = Violation.builderFor(Inventory.class)
//          .forPlayer(player)
////          .withVL(MathHelper.minmax(15, averageSpeed * 0.75, 50))
//          .withVL(10)
//          .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
//          .withMessage("is taking items too quickly")
//          .withDetails("linear d/t baseline at " + formatDouble(slope[1], 2) + " slots/sec")
//          .build();
//        ViolationProcessor violationProcessor = Modules.violationProcessor();
//        ViolationContext context = violationProcessor.processViolation(violation);
//
////        if (context.violationLevelAfter() > 100) {
////          user.nerf(AttackNerfStrategy.DMG_MEDIUM, "item speed");
////        }
//
////        System.out.println("is taking items too quickly" + "linear d/t baseline at " + formatDouble(slope[1], 2) + " slots/sec");
//      }

//      if (pearson > 0.5) {
//        Violation violation = Violation.builderFor(Inventory.class)
//          .forPlayer(player)
////          .withVL(MathHelper.minmax(15, averageSpeed * 0.75, 50))
//          .withVL(5)
//          .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
//          .withMessage("seems to be taking items in a pattern")
//          .withDetails(formatDouble(pearson, 2) + " pear")
//          .build();
//        ViolationProcessor violationProcessor = Modules.violationProcessor();
//        violationProcessor.processViolation(violation);
////        System.out.println("seems to be taking items in a pattern" + formatDouble(pearson, 2) + " pear");
//      }

      if (averageSpeed > 20) {
        Violation violation = Violation.builderFor(Inventory.class)
          .forUser(user)
          .withVL(MathHelper.minmax(1, (averageSpeed/2) - 15, 50))
//          .withVL(1)
          .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
          .withTranslatedMessage("violation.itemSpeed")
          .withDetails("at " + formatDouble(averageSpeed, 2) + " slots/sec")
          .build();
        ViolationProcessor violationProcessor = Modules.violationProcessor();
        ViolationContext context = violationProcessor.processViolation(violation);

        if (context.violationLevelAfter() > 100) {
          user.nerf(AttackNerfStrategy.DMG_MEDIUM, Inventory.class, "item speed");
        }
      }
//      try (CSVExport csvExport = new CSVExport("click_history", "Distance", "Time")) {
//        for (double[] entry : clickHistory) {
//          csvExport.write(entry[0], entry[1]);
//        }
//      }
      // clear 50% of the history
      meta.distanceTime = meta.distanceTime.subList((int) (meta.distanceTime.size() * (2d / 3d)), meta.distanceTime.size());
      meta.slotTime = meta.slotTime.subList((int) (meta.slotTime.size() * (2d / 3d)), meta.slotTime.size());
    }
  }

  private double[] slopeOfClicks(User user) {
    ClickDelayMeta meta = metaOf(user);
    List<double[]> clickHistory = meta.distanceTime;
    if (clickHistory.isEmpty()) {
      return new double[]{0, 0};
    }
    Matrix A = new Matrix(clickHistory.size(), 2);
    Matrix b = new Matrix(clickHistory.size(), 1);
    for (int i = 0; i < clickHistory.size(); i++) {
      A.set(i, 0, clickHistory.get(i)[0] / 10);
      A.set(i, 1, 1);
      b.set(i, 0, clickHistory.get(i)[1]);
    }
    Matrix x = A.pinv().multiply(b);
    return new double[]{x.get(0, 0), x.get(1, 0)};
  }

  private double[] clickTimeDistanceVariance(User user) {
    ClickDelayMeta meta = metaOf(user);
    List<double[]> clickHistory = meta.distanceTime;

    if (clickHistory.isEmpty()) {
      return new double[]{0, 0};
    }

    // treat distance time as separate variables x and y
    // find mean of x and y, calculate variance matrix
    double sumX = 0;
    double sumY = 0;
    for (double[] entry : clickHistory) {
      sumX += entry[0];
      sumY += entry[1];
    }
    double meanX = sumX / clickHistory.size();
    double meanY = sumY / clickHistory.size();

    double varX = 0;
    double varY = 0;
    double covarXY = 0;
    for (double[] entry : clickHistory) {
      varX += Math.pow(entry[0] - meanX, 2);
      varY += Math.pow(entry[1] - meanY, 2);
      covarXY += (entry[0] - meanX) * (entry[1] - meanY);
    }
    varX /= clickHistory.size();
    varY /= clickHistory.size();
    covarXY /= clickHistory.size();
    return new double[]{meanX, meanY, varX, varY, covarXY};
  }

  private double pearsonCorrelation(User user) {
    ClickDelayMeta meta = metaOf(user);
    List<double[]> clickHistory = meta.distanceTime;
    if (clickHistory.isEmpty()) {
      return 0;
    }
    double sumX = 0;
    double sumY = 0;
    double sumXY = 0;
    double sumX2 = 0;
    double sumY2 = 0;
    for (double[] entry : clickHistory) {
      sumX += entry[0];
      sumY += entry[1];
      sumXY += entry[0] * entry[1];
      sumX2 += Math.pow(entry[0], 2);
      sumY2 += Math.pow(entry[1], 2);
    }
    double n = clickHistory.size();
    return (n * sumXY - sumX * sumY) / (Math.sqrt((n * sumX2 - Math.pow(sumX, 2)) * (n * sumY2 - Math.pow(sumY, 2))));
  }

  private double gaussMismatch(User user) {
    ClickDelayMeta meta = metaOf(user);
    List<double[]> clickHistory = meta.distanceTime;
    if (clickHistory.isEmpty()) {
      return 1;
    }
    long[] hist = new long[50];
    for (double[] entry : clickHistory) {
      int index = (int) (entry[0] * 10);
      if (index < 20) {
        hist[index]++;
      }
    }
    double mean = 0;
    double std = 0;
    for (int i = 0; i < hist.length; i++) {
      mean += hist[i] * i;
    }
    mean /= clickHistory.size();
    for (int i = 0; i < hist.length; i++) {
      std += Math.pow(i - mean, 2) * hist[i];
    }
    std = Math.sqrt(std / clickHistory.size());
    double chi2 = 0;
    for (int i = 0; i < hist.length; i++) {
      double dist = -Math.pow(i - mean, 2) / (2 * Math.pow(std, 2));
      double dist2 = Math.exp(dist) / (std * Math.sqrt(2 * Math.PI));
      chi2 += Math.pow(hist[i] - dist2, 2) / (dist2);
    }
    return chi2;
  }

  private void finishQuickMove(ClickDelayMeta meta) {
    if (meta.pendingQuickMove != null) {
      addSample(meta, meta.lastSlot, meta.pendingQuickMove);
      meta.pendingQuickMove = null;
    }
    meta.quickMoveTick = -1;
  }

  private void addSample(ClickDelayMeta meta, int slot, double[] sample) {
    meta.distanceTime.add(sample);
    meta.slotTime.add(new double[]{slot, sample[1]});
  }

  private double[] clickSample(double distance, long elapsed) {
    return new double[]{Math.min(distance, 11), elapsed / 1000d};
  }

  public static final class ClickDelayMeta extends CheckCustomMetadata {
    private SlotLayout layout = SlotLayout.GRID;
    private int lastContainerId;
    private int lastSlot = -1;
    private MinecraftKey lastClickedItemType = AIR;
    private long quickMoveTick = -1;
    private double[] pendingQuickMove;
    private long lastClickedTimestamp = 0;

    private List<double[]> distanceTime = new ArrayList<>();
    private List<double[]> slotTime = new ArrayList<>();
  }
}
