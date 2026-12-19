package de.jpx3.intave.version;

import de.jpx3.intave.user.i18n.Language;

import java.util.concurrent.TimeUnit;

public final class DurationTranslator {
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
    if (language == Language.JAPANESE) return first + second;
    if (language == Language.SIMPLIFIED_CHINESE || language == Language.TRADITIONAL_CHINESE || language == Language.VIETNAMESE) {
      return first + " " + second;
    }
    return language.text("list.and", first, second);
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
