/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.violation;

import com.google.common.base.Preconditions;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.module.violation.placeholder.PlaceholderContext;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.i18n.Language;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.*;

/**
 * A {@link Violation} serves as threat-assessment submitted by a {@link Check}.<br>
 * It contains a base message, details, the threshold-channel,
 * the amount of vl points to add and option flags.
 * It is submitted to a {@link ViolationProcessor}.
 *
 * @see Check
 * @see ViolationContext
 * @see ViolationProcessor
 */
public final class Violation {
  public static final int MAX_LEVEL = 1000;

  private final Class<? extends Check> checkClass;
  private final Check source;
  private final UUID id;
  private final String baseMessage;
  private final String messageKey;
  private final Object[] messageArguments;
  private final String details;
  private final String threshold;
  private final double addedViolationPoints;
  private final Map<String, String> placeholders;
  private final Map<String, String> granular;
  private final int optionFlags;

  private Violation(Builder builder) {
    this.checkClass = builder.checkClass;
    this.source = builder.source;
    this.id = builder.playerid;
    this.baseMessage = builder.baseMessage;
    this.messageKey = builder.messageKey;
    this.messageArguments = builder.messageArguments;
    this.details = builder.details;
    this.threshold = builder.threshold;
    this.addedViolationPoints = builder.addedViolationPoints;
    this.placeholders = builder.placeholders;
    this.granular = builder.granularKeyValuePairs;
    this.optionFlags = builder.optionFlags;
  }

  public Check check() {
    if (source != null) {
      return source;
    }
    return IntavePlugin.singletonInstance().checks().searchCheck(checkClass);
  }

  public Class<? extends Check> checkClass() {
    return checkClass;
  }

  public Player forciblyFindPlayer() {
    Player player = Bukkit.getPlayer(id);
    if (isOnline(player)) {
      return player;
    }
    throw new IllegalStateException("Player offline");
  }

  public Optional<Player> findPlayer() {
    Player player = Bukkit.getPlayer(id);
    return isOnline(player) ? Optional.of(player) : Optional.empty();
  }

  private boolean isOnline(OfflinePlayer player) {
    return player != null && (player.isOnline() || Bukkit.getPlayer(player.getUniqueId()) != null);
  }

  public UUID playerId() {
    return id;
  }

  public String message() {
    return baseMessage;
  }

  public String messageFor(Language language) {
    if (messageKey == null || language == Language.ENGLISH) return baseMessage;
    return language.text(messageKey, messageArguments);
  }

  public String details() {
    return details;
  }

  public String threshold() {
    return threshold;
  }

  public double addedViolationPoints() {
    return addedViolationPoints;
  }

  private static final PlaceholderContext NO_CONTEXT = Collections::emptyMap;

  public PlaceholderContext placeholder() {
    return placeholders == null ? NO_CONTEXT : () -> placeholders;
  }

  public boolean flagSet(int flag) {
    return ViolationFlags.matches(optionFlags, flag);
  }

  public Map<String, String> granular() {
    return granular;
  }

  public static Builder builderFor(Class<? extends Check> checkClass) {
    return new Builder(checkClass);
  }

  public static Builder builderFor(Check source) {
    return new Builder(source.getClass(), source);
  }

  public static class Builder {
    private final Class<? extends Check> checkClass;
    private final Check source;
    private UUID playerid;
    private String baseMessage;
    private String messageKey;
    private Object[] messageArguments;
    private String details;
    private String threshold;
    private double addedViolationPoints;
    private Map<String, String> placeholders;
    private final Map<String, String> granularKeyValuePairs = new LinkedHashMap<>();
    private int optionFlags = 0;

    private boolean constructed;

    public Builder(Class<? extends Check> checkClass) {
      this(checkClass, null);
    }

    private Builder(Class<? extends Check> checkClass, Check source) {
      this.checkClass = checkClass;
      this.source = source;
    }

    public Builder forUser(User user) {
      this.playerid = user.id();
      return this;
    }

    public Builder forPlayer(Player player) {
      this.playerid = player.getUniqueId();
      return this;
    }

    public Builder withMessage(String baseMessage) {
      this.baseMessage = baseMessage;
      this.messageKey = null;
      this.messageArguments = null;
      return this;
    }

    public Builder withTranslatedMessage(String key, Object... args) {
      this.messageKey = key;
      this.messageArguments = args.length == 0 ? args : args.clone();
      this.baseMessage = Language.ENGLISH.text(key, messageArguments);
      return this;
    }

    public Builder withDetails(String details) {
      this.details = details;
      return this;
    }

    public Builder setFlags(int flags) {
      this.optionFlags = flags;
      return this;
    }

    public Builder appendFlags(int flags) {
      this.optionFlags |= flags;
      return this;
    }

    public Builder experimental() {
      return appendFlags(ViolationFlags.EXPERIMENTAL);
    }

    public Builder experiemental() {
      return experimental();
    }

    public Builder withPlaceholder(String name, String replacement) {
      if (this.placeholders == null) {
        this.placeholders = new HashMap<>();
      }
      placeholders.put(name, replacement);
      return this;
    }

    public Builder addGranular(String key, String value) {
      granularKeyValuePairs.put(key, value);
      return this;
    }

    public Builder withGranulars(Map<String, String> keyValuePairs) {
      granularKeyValuePairs.putAll(keyValuePairs);
      return this;
    }

    public Builder clearFlags() {
      this.optionFlags = 0;
      return this;
    }

    public Builder withDefaultThreshold() {
      this.threshold = "thresholds";
      return this;
    }

    public Builder withCustomThreshold(String threshold) {
      this.threshold = threshold;
      return this;
    }

    public Builder withVL(double addedViolationPoints) {
      this.addedViolationPoints = addedViolationPoints;
      return this;
    }

    public synchronized Violation build() {
      if (constructed) {
        throw new IllegalStateException();
      }
      constructed = true;
      Preconditions.checkNotNull(checkClass);
      Preconditions.checkNotNull(playerid);
      Preconditions.checkNotNull(baseMessage);
      if (details == null) {
        details = "";
      }
      baseMessage = baseMessage.trim();
      details = details.trim();
      if (addedViolationPoints < 0) {
        throw new IllegalStateException("Can not have negative VL");
      }
      if (threshold == null) {
        withDefaultThreshold();
      }
      return new Violation(this);
    }
  }

  public static class ViolationFlags {
    public static int DONT_PROCESS_VIOSTAT = 1;
    public static int DISPLAY_IN_ALL_VERBOSE_MODES = 1 << 1;
    public static final int EXPERIMENTAL = 1 << 2;

    public static boolean matches(int optionFlags, int optionFlag) {
      return (optionFlags & optionFlag) != 0;
    }
  }
}
