package de.jpx3.intave.module.violation;

import de.jpx3.intave.user.i18n.Language;
import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;

import java.text.Bidi;

public enum ViolationOutputMode {
  SIMPLE("verbose"),
  FINE("verbose");

  private static final String DEFAULT_VERBOSE = "{prefix} &c{player}&7/{trust-color}&7 {message} {details} (+{vladded} -> {vl})";

  private final String layoutPath;

  ViolationOutputMode(String layoutPath) {
    this.layoutPath = layoutPath;
  }

  public String layoutPath() {
    return layoutPath;
  }

  String layout(ConfigurationSection settings, Language language, String prefix) {
    String path = "layout." + layoutPath;
    String layout = settings.getString(path);
    if (language != Language.ARABIC && language != Language.PERSIAN) return layout;

    String override = settings.getString(path + "-rtl", "");
    if (!override.trim().isEmpty()) return override;
    if (!DEFAULT_VERBOSE.equals(layout)) return layout;

    // Minecraft uses the first strong character on the line. Without a Latin prefix,
    // start with the translated trust label so the player name doesn't set the direction.
    boolean leftToRight = new Bidi(ChatColor.stripColor(prefix), Bidi.DIRECTION_DEFAULT_RIGHT_TO_LEFT).baseIsLeftToRight();
    String body = leftToRight ? "&7{message} &c{player}&7/{trust-color}&7" : "{trust-color}&7/&c{player}&7 {message}";
    // VL keeps the numbers and the arrow together even when details are empty.
    return "{prefix} " + body + " {details} (VL +{vladded} -> {vl})";
  }
}
