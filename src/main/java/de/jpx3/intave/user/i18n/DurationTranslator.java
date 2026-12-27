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

package de.jpx3.intave.user.i18n;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class DurationTranslator {
  public static String remaining(long millis, Language language) {
    // Round up so an active ban never shows zero seconds.
    long seconds = millis <= 0 ? 0 : 1 + (millis - 1) / 1000;
    List<String> parts = new ArrayList<>(4);
    if (seconds >= 86400) {
      parts.add(language.quantity("duration.days", seconds / 86400));
    }
    if (seconds / 3600 % 24 != 0) {
      parts.add(language.quantity("duration.hours", seconds / 3600 % 24));
    }
    if (seconds / 60 % 60 != 0) {
      parts.add(language.quantity("duration.minutes", seconds / 60 % 60));
    }
    if (seconds % 60 != 0 || parts.isEmpty()) {
      parts.add(language.quantity("duration.seconds", seconds % 60));
    }
    return join(language, parts);
  }

  public static String translateMinutes(long duration) {
    return translateMinutes(duration, Language.ENGLISH);
  }

  public static String translateMinutes(long duration, Language language) {
    if (duration < 0) return language.text("duration.invalid");
    long minutes = TimeUnit.MILLISECONDS.toMinutes(duration);
    return describe(language, minutes / 60, "hours", minutes % 60, "minutes", 24);
  }

  public static String translateHours(long duration) {
    return translateHours(duration, Language.ENGLISH);
  }

  public static String translateHours(long duration, Language language) {
    if (duration <= 0) return language.text("duration.invalid");
    long hours = TimeUnit.MILLISECONDS.toHours(duration);
    return describe(language, hours / 24, "days", hours % 24, "hours", 7);
  }

  private static String describe(Language language, long major, String majorUnit, long minor, String minorUnit, int limit) {
    String first = language.quantity("duration." + majorUnit, major);
    if (major >= limit) return first;
    String second = language.quantity("duration." + minorUnit, minor);
    if (major == 0) return second;
    return join(language, Arrays.asList(first, second));
  }

  private static String join(Language language, List<String> parts) {
    if (parts.size() == 1) {
      return parts.get(0);
    }
    if (language == Language.JAPANESE) {
      return String.join("", parts);
    }
    if (language == Language.SIMPLIFIED_CHINESE || language == Language.TRADITIONAL_CHINESE || language == Language.VIETNAMESE) {
      return String.join(" ", parts);
    }
    int last = parts.size() - 1;
    return language.text("list.and", String.join(", ", parts.subList(0, last)), parts.get(last));
  }

  public static String ago(long duration, Language language, boolean player) {
    long seconds = TimeUnit.MILLISECONDS.toSeconds(duration);
    if (seconds <= 0) return language.text("ago.recent");
    long count;
    String unit;
    if (seconds >= 86400) {
      count = seconds / 86400;
      unit = "days";
    } else if (seconds >= 3600) {
      count = seconds / 3600;
      unit = "hours";
    } else if (seconds >= 60) {
      count = seconds / 60;
      unit = "minutes";
    } else {
      count = seconds;
      unit = "seconds";
    }
    // Console history has always used the plural unit, even for one.
    return player ? language.quantity("ago." + unit, count) : language.text("ago." + unit, count);
  }
}
