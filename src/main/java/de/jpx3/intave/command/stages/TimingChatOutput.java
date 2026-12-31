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

import com.google.common.collect.ImmutableMap;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.diagnostic.timings.Timing;
import de.jpx3.intave.diagnostic.timings.TimingData;
import de.jpx3.intave.diagnostic.timings.Timings;
import de.jpx3.intave.user.User;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.ChatColor;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.math.MathHelper.formatDouble;

final class TimingChatOutput {
  private static final int HISTOGRAM_BUCKET_COUNT = 10;
  private static final int HISTOGRAM_BAR_WIDTH = 12;
  private static final Map<String, ChatColor> NAMESPACE_COLORS = ImmutableMap.of(
    "Check", ChatColor.RED,
    "Service", ChatColor.YELLOW,
    "Exe", ChatColor.GRAY,
    "Event", ChatColor.GOLD,
    "Packet", ChatColor.DARK_PURPLE
  );

  private TimingChatOutput() {
  }

  static void sendTimings(User user, String commandPath, String[] specifier, Timing.Type type, TimeUnit unit) {
    List<Timing.Snapshot> timings = Timings.recorded(type);
    if (timings.isEmpty()) {
      user.sendTranslatedMessage(type == Timing.Type.PACKET ? "timing.noPackets" : "timing.noSamples");
      return;
    }
    if (type != Timing.Type.PACKET) {
      user.sendTranslatedMessage("timing.loading");
    }
    String filter = specifier == null ? "" : String.join(" ", specifier).trim().toLowerCase(Locale.ROOT);
    if (unit == TimeUnit.NANOSECONDS && filter.equals("ns")) {
      filter = "";
    }
    TextComponent hint = new TextComponent(user.translation("timing.hint"));
    hint.setColor(net.md_5.bungee.api.ChatColor.YELLOW);
    HoverEvent hover = new HoverEvent(HoverEvent.Action.SHOW_TEXT, new TextComponent[]{hint});
    for (Timing.Snapshot timing : timings) {
      String message = formatTiming(timing, unit);
      if (!filter.isEmpty() && !timing.name().toLowerCase(Locale.ROOT).contains(filter)) {
        message = IntavePlugin.defaultColor() + ChatColor.stripColor(message);
      }
      TextComponent component = new TextComponent(TextComponent.fromLegacyText(message));
      component.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, commandPath + "histogram " + timing.name()));
      component.setHoverEvent(hover);
      user.sendRichMessage(component);
    }
  }

  private static String formatTiming(Timing.Snapshot timing, TimeUnit unit) {
    double average = timing.averageCallDurationInMillis();
    ChatColor color = average > 1.5d ? ChatColor.RED : average > 0.5d ? ChatColor.YELLOW : ChatColor.GREEN;
    if (unit == TimeUnit.NANOSECONDS) {
      ChatColor p99Color = timing.p99CallDurationInMillis() > 1.5d ? ChatColor.RED : ChatColor.GREEN;
      return String.format("%s  %dx  %ss  (%s%,d%s ns/c, %s%,d%s ns p99)",
        coloredName(timing.name()), timing.recordedCalls(), formatDouble(timing.totalDurationMillis() / 1000d, 2),
        color, (long) timing.averageCallDurationInNanos(), ChatColor.WHITE,
        p99Color, timing.p99CallDurationInNanos(), ChatColor.WHITE);
    }
    return String.format("%s  %dx  %sms  (%s%s%s ms/c, p99 %sms)",
      coloredName(timing.name()), timing.recordedCalls(), formatDouble(timing.totalDurationMillis(), 4),
      color, formatDouble(average, 8), ChatColor.WHITE, formatDouble(timing.p99CallDurationInMillis(), 8));
  }

  private static String coloredName(String name) {
    int separator = name.indexOf('/');
    if (separator < 0) {
      return name;
    }
    String namespace = name.substring(0, separator);
    ChatColor color = NAMESPACE_COLORS.get(namespace);
    return color == null ? name : color + namespace + ChatColor.WHITE + name.substring(separator);
  }

  static void sendHistogram(User user, String[] timingNameParts) {
    String timingName = String.join(" ", timingNameParts);
    Timing timing = Timings.lookupTimingByName(timingName);
    if (timing == null) {
      user.sendTranslatedMessage("timing.unknown", timingName);
      return;
    }

    List<TimingData.DurationBucket> buckets = timing.callDurationHistogram(HISTOGRAM_BUCKET_COUNT);
    user.sendTranslatedMessage("timing.title", coloredName(timing.name()));
    if (buckets.isEmpty()) {
      user.sendTranslatedMessage("timing.noSamples");
      return;
    }

    long sampleCount = 0L;
    long largestBucket = 0L;
    for (TimingData.DurationBucket bucket : buckets) {
      sampleCount += bucket.samples();
      largestBucket = Math.max(largestBucket, bucket.samples());
    }

    String[] rangeLabels = new String[buckets.size()];
    int rangeColumnWidth = 0;
    for (int i = 0; i < buckets.size(); i++) {
      rangeLabels[i] = formatRange(buckets.get(i));
      rangeColumnWidth = Math.max(rangeColumnWidth, rangeLabels[i].length());
    }

    for (int i = 0; i < buckets.size(); i++) {
      TimingData.DurationBucket bucket = buckets.get(i);
      int barLength = bucket.samples() == 0L
        ? 0
        : Math.max(1, (int) Math.round(bucket.samples() * HISTOGRAM_BAR_WIDTH / (double) largestBucket));
      double share = bucket.samples() * 100d / sampleCount;
      String bar = barLength == 0 ? ChatColor.DARK_GRAY + "-" : ChatColor.AQUA + repeat('\u2588', barLength);
      user.sendMessage(
        ChatColor.GRAY + padRight(rangeLabels[i], rangeColumnWidth) + ChatColor.DARK_GRAY + " | " + bar + " " +
          ChatColor.GRAY + bucket.samples() + " (" + formatDouble(share, 1) + "%)"
      );
    }

    Timing.Snapshot snapshot = timing.snapshot();
    user.sendTranslatedMessage("timing.summary", sampleCount, formatDuration((long) snapshot.averageCallDurationInNanos()),
      formatDuration(snapshot.p99CallDurationInNanos()));
  }

  private static String formatRange(TimingData.DurationBucket bucket) {
    if (bucket.lowerBoundNanos() == bucket.upperBoundNanos()) {
      return formatDuration(bucket.upperBoundNanos());
    }
    return formatDuration(bucket.lowerBoundNanos()) + "-" + formatDuration(bucket.upperBoundNanos());
  }

  private static String formatDuration(long nanos) {
    if (nanos < 1_000L) {
      return nanos + "ns";
    }
    if (nanos < 1_000_000L) {
      return formatDouble(nanos / 1_000d, 2) + "us";
    }
    if (nanos < 1_000_000_000L) {
      return formatDouble(nanos / 1_000_000d, 2) + "ms";
    }
    return formatDouble(nanos / 1_000_000_000d, 2) + "s";
  }

  private static String repeat(char character, int count) {
    StringBuilder output = new StringBuilder(count);
    for (int i = 0; i < count; i++) {
      output.append(character);
    }
    return output.toString();
  }

  private static String padRight(String value, int width) {
    StringBuilder output = new StringBuilder(width);
    output.append(value);
    while (output.length() < width) {
      output.append(' ');
    }
    return output.toString();
  }
}
