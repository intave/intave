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

package de.jpx3.intave.command.stages;

import com.sun.management.OperatingSystemMXBean;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.diagnostic.timings.TimingData;
import de.jpx3.intave.diagnostic.timings.Timings;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.share.PalettedContainer;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.i18n.MessageRecipient;
import de.jpx3.intave.world.ChunkStorageSnapshot;
import de.jpx3.intave.world.World;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryUsage;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;

final class MemoryReport {
  private static final int MIB = 1024 * 1024;
  private final DecimalFormat numbers = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
  private final MessageRecipient sender;

  MemoryReport(MessageRecipient sender) {
    this.sender = sender;
  }

  void sendChunkMemory(List<User> users) {
    sampleChunks(users, false);
  }

  void sendOverview(List<User> users) {
    sampleChunks(users, true);
  }

  private void sampleChunks(List<User> users, boolean overview) {
    List<CompletableFuture<ChunkStorageSnapshot>> snapshots = new ArrayList<>();
    try {
      for (User user : users) {
        World.Client world = user.world();
        snapshots.add(CompletableFuture.supplyAsync(world::chunkStorageSnapshot, world::runOnEventLoop));
      }
    } catch (RejectedExecutionException closed) {
      sender.sendTranslatedMessage("unavailable");
      return;
    }

    // Deduplicate across players off the packet threads once all worlds have been sampled.
    CompletableFuture.allOf(snapshots.toArray(new CompletableFuture<?>[0]))
      .thenRunAsync(() -> reportChunkMemory(snapshots, users, overview))
      .exceptionally(failure -> {
        sender.sendTranslatedMessage("unavailable");
        return null;
      });
  }

  private void reportChunkMemory(List<CompletableFuture<ChunkStorageSnapshot>> snapshots, List<User> users, boolean overview) {
    Set<PalettedContainer> unique = new ReferenceOpenHashSet<>();
    long columns = 0;
    long sections = 0;
    long containerBytes = 0;
    long unsharedBytes = 0;
    long layerBytes = 0;
    for (CompletableFuture<ChunkStorageSnapshot> future : snapshots) {
      ChunkStorageSnapshot snapshot = future.join();
      columns += snapshot.columnCount;
      sections += snapshot.containers.size();
      layerBytes += snapshot.layerBytes;
      for (PalettedContainer container : snapshot.containers) {
        int bytes = container.byteSize();
        unsharedBytes += bytes;
        if (unique.add(container)) {
          containerBytes += bytes;
        }
      }
    }
    if (overview) {
      // HotSpot with compressed references: container + two array headers, column + array header, section + slot.
      reportOverview(users, containerBytes + 80L * unique.size(), 56L * columns + 44L * sections, layerBytes);
      return;
    }
    long saved = unsharedBytes - containerBytes;
    double percent = unsharedBytes == 0 ? 0 : 100.0 * saved / unsharedBytes;
    sender.sendTranslatedMessage("chunkMemory.summary", snapshots.size(), columns, sections);
    sender.sendTranslatedMessage("chunkMemory.containers", size(containerBytes), size(unsharedBytes));
    sender.sendTranslatedMessage("chunkMemory.savings", unique.size(), size(saved), numbers.format(percent));
    sender.sendTranslatedMessage("chunkMemory.total", size(layerBytes), size(containerBytes + layerBytes));
  }

  private void reportOverview(List<User> users, long containers, long sections, long layers) {
    Map<String, Long> sizes = new LinkedHashMap<>();
    sizes.put("memory.containers", containers);
    sizes.put("memory.sections", sections);
    sizes.put("memory.layers", layers);
    sizes.put("memory.timings", (long) Timings.timingPool().size() * TimingData.HISTOGRAM_BYTES);
    // Sampled on HotSpot with compressed references, including property maps and each entity's fixed storage.
    sizes.put("memory.blocks", 228L * Blocks.globalStateCount());
    long entityBytes = 0;
    for (User user : users) {
      for (Entity entity : user.meta().connection().clientEntities()) {
        entityBytes += 1160L + 120L * entity.positionHistory.size();
      }
    }
    sizes.put("memory.entities", entityBytes);

    sender.sendTranslatedMessage("memory.hotspots", users.size());
    long largest = Collections.max(sizes.values());
    sizes.entrySet().stream()
      .filter(entry -> entry.getValue() > 0 && entry.getValue() >= largest / 100)
      .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
      .limit(5)
      .forEach(entry -> {
        int width = Math.max(1, (int) Math.round(10.0 * entry.getValue() / largest));
        String bar = "§3" + "██████████".substring(0, width) + "§8" + "░░░░░░░░░░".substring(width);
        sender.sendMessage(bar + "  §f" + size(entry.getValue()) + "  §7" + sender.translation(entry.getKey()));
      });
  }

  private String size(long bytes) {
    if (bytes < 1024) {
      return bytes + " B";
    }
    return bytes < MIB ? numbers.format(bytes / 1024.0) + " KiB" : mib(bytes) + " MiB";
  }

  void send() {
    MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
    MemoryUsage heap = memory.getHeapMemoryUsage();
    MemoryUsage nonHeap = memory.getNonHeapMemoryUsage();

    sender.sendTranslatedMessage("memory.pools");
    for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
      MemoryUsage current = pool.getUsage();
      if (current != null) {
        sender.sendMessage("§f" + pool.getName() + "  " + usage(current) + " / " + used(pool.getPeakUsage())
          + " / " + used(pool.getCollectionUsage()));
      }
    }

    sender.sendTranslatedMessage("memory.buffers");
    for (BufferPoolMXBean pool : ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class)) {
      sender.sendMessage("§f" + pool.getName() + "  §7" + pool.getCount() + " / §a" + mib(pool.getMemoryUsed())
        + " §7/ " + mib(pool.getTotalCapacity()));
    }

    sendSystemMemory();

    sender.sendTranslatedMessage("memory.jvm");
    sender.sendMessage("§fNon-heap  " + usage(nonHeap));
    long max = heap.getMax();
    String percent = max > 0 ? "  §a(" + numbers.format(100.0 * heap.getUsed() / max) + "%)" : "";
    sender.sendMessage("§fHeap  " + usage(heap) + percent);
    sender.sendTranslatedMessage("memory.heapFree", mib(heap.getCommitted() - heap.getUsed()), mib(max - heap.getCommitted()));
    sender.sendTranslatedMessage("memory.heapAvailable", mib(max - heap.getUsed()));
  }

  private void sendSystemMemory() {
    try {
      java.lang.management.OperatingSystemMXBean system = ManagementFactory.getOperatingSystemMXBean();
      if (system instanceof OperatingSystemMXBean) {
        OperatingSystemMXBean os = (OperatingSystemMXBean) system;
        sendSystemUsage("RAM", os.getTotalPhysicalMemorySize(), os.getFreePhysicalMemorySize());
        sendSystemUsage("Swap", os.getTotalSwapSpaceSize(), os.getFreeSwapSpaceSize());
        sender.sendTranslatedMessage("memory.virtual", mib(os.getCommittedVirtualMemorySize()));
      }
    } catch (NoClassDefFoundError | UnsupportedOperationException unavailable) {
      // Some runtimes only provide the standard management beans.
    }
  }

  private void sendSystemUsage(String name, long total, long free) {
    sender.sendTranslatedMessage("memory.system", name, free < 0 ? "-" : mib(total - free), mib(free), mib(total));
  }

  private String usage(MemoryUsage usage) {
    return "§a" + mib(usage.getUsed()) + " §7/ " + mib(usage.getCommitted()) + " / " + mib(usage.getMax())
      + " / " + mib(usage.getInit());
  }

  private String used(MemoryUsage usage) {
    return usage == null ? "-" : mib(usage.getUsed());
  }

  private String mib(long bytes) {
    if (bytes < 0) {
      return "-";
    }
    double size = (double) bytes / MIB;
    return size > 0 && size < 0.01 ? "<0.01" : numbers.format(size);
  }
}
