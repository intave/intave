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
import de.jpx3.intave.user.i18n.MessageRecipient;

import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryUsage;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

final class MemoryReport {
  private static final int MIB = 1024 * 1024;
  private final DecimalFormat numbers = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
  private final MessageRecipient sender;

  MemoryReport(MessageRecipient sender) {
    this.sender = sender;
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
