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

package de.jpx3.intave.access.player.trust;

import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.permission.IntavePermissions;
import org.bukkit.ChatColor;

public enum TrustFactor implements Comparable<TrustFactor> {
  BYPASS(1000, ChatColor.WHITE, IntavePermissions.BYPASS),
  GREEN(2, ChatColor.GREEN, IntavePermissions.TRUST_GREEN),
  YELLOW(1, ChatColor.YELLOW, IntavePermissions.TRUST_YELLOW),
  ORANGE(0, ChatColor.GOLD, IntavePermissions.TRUST_ORANGE),
  RED(-1, ChatColor.RED, IntavePermissions.TRUST_RED),
  DARK_RED(-2, ChatColor.DARK_RED, IntavePermissions.TRUST_DARKRED);

  final int factor;
  final ChatColor chatColor;
  final String permission;

  TrustFactor(int factor, ChatColor chatColor, String permission) {
    this.factor = factor;
    this.chatColor = chatColor;
    this.permission = permission;
  }

  public TrustFactor safer() {
    if (this == GREEN) {
      return GREEN;
    }
    TrustFactor[] values = values();
    return values[MathHelper.minmax(0, ordinal() - 1, values.length)];
  }

  public TrustFactor unsafer() {
    if (this == BYPASS) {
      return BYPASS;
    }
    TrustFactor[] values = values();
    return values[MathHelper.minmax(0, ordinal() + 1, values.length)];
  }

  public boolean atLeast(TrustFactor trustFactor) {
    return factor() >= trustFactor.factor();
  }

  public boolean atOrBelow(TrustFactor trustFactor) {
    return factor() <= trustFactor.factor();
  }

  public int factor() {
    return factor;
  }

  public String baseName() {
    return name().toLowerCase().replace("_", "");
  }

  public String baseName(Language language) {
    return language.text("trust." + baseName());
  }

  public String coloredBaseName() {
    return chatColor() + baseName();
  }

  public String coloredBaseName(Language language) {
    return chatColor() + baseName(language);
  }

  public ChatColor chatColor() {
    return chatColor;
  }

  public String permission() {
    return permission;
  }
}
