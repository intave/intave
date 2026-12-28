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

package de.jpx3.intave.check;

import ac.intave.access.IntaveInternalException;
import ac.intave.access.check.CheckPerformance;
import ac.intave.access.check.MitigationStrategy;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.diagnostic.timings.TimingData;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;

/**
 * A {@link Check} provides a skeletal architecture for both detection algorithms and detection clusters.<br>
 * It is stored, linked, unlinked and deleted by a {@link CheckService}, where it is
 * made accessible to external modules. <br> All instances of implementation classes must be singleton,
 * only to be addressed and distinguished by their {@code class}.
 * They hold a unique name in {@link String} that must equal their original classname, a unique configuration key, an enabled state,
 * a {@link CheckConfiguration} and {@link CheckStatistics}.
 * <br>
 * <br>
 * Instances of the class hold subordinate {@link CheckPart}s, as well as an {@link Check#appendCheckPart(CheckPart)}
 * method to append {@link CheckPart}s to themself.
 * A {@link Check} is either a <i>detection algorithm</i> itself or serves as a <i>detection cluster</i>.
 * Once a single {@link CheckPart} is added, the {@link Check} must become a <i>detection cluster</i> and must not contain code for detection though it still can (and probably should)
 * have code to interpret, delay, contextualize or analyse the gathered data, as long as it comes from the held {@link CheckPart}s.
 * <br>
 * <br>
 *
 * @see de.jpx3.intave.check.CheckPart
 * @see de.jpx3.intave.check.CheckService
 * @see de.jpx3.intave.check.CheckStatistics
 * @see de.jpx3.intave.check.CheckConfiguration
 * @see de.jpx3.intave.check.MetaCheck
 * @see de.jpx3.intave.check.MetaCheckPart
 */
public abstract class Check implements EventProcessor {
  private final String checkName;
  private final String configurationKey;
  private final CheckStatistics statistics = new CheckStatistics();
  private final long timingStart = System.nanoTime();
  private final TimingData executionTimes = IntaveControl.USE_TIMINGS ? new TimingData() : null;
  private final Map<TrustFactor, CheckStatistics> perTrustFactorStatistics = new EnumMap<>(TrustFactor.class);
  private final List<CheckPart<?>> checkParts = new ArrayList<>();
  private final CheckConfiguration checkConfiguration = new CheckConfiguration(this);
  private volatile boolean enabled;
  private volatile MitigationStrategy mitigationStrategy;
  private MitigationStrategy defaultMitigationStrategy = MitigationStrategy.NOT_SUPPORTED;

  protected Check(String checkName, String configurationKey) {
    this.checkName = checkName;
    this.configurationKey = configurationKey;
    this.enterConfiguration();
    this.enabled = checkConfiguration.settings().checkEnabled();
    this.mitigationStrategy = checkConfiguration.settings().mitigationStrategy();
  }

  private void enterConfiguration() {
    YamlConfiguration configuration = IntavePlugin.singletonInstance().settings();
    String checkSectionPath = "check." + configurationKey();
    ConfigurationSection checkSection = configuration.getConfigurationSection(checkSectionPath);
    if (checkSection == null) {
      checkConfiguration.setSettings(new HashMap<>());
      return;
    }
    Map<String, Object> mappings = new HashMap<>();
    Set<String> keys = checkSection.getKeys(true);
    for (String key : keys) {
      mappings.putIfAbsent(key, checkSection.get(key));
    }
    checkConfiguration.setSettings(mappings);
  }

  /**
   * Performs a {@link User} lookup of a corresponding {@link Player}.
   *
   * @param player the player search
   * @return a blank or corresponding user
   */
  protected final User userOf(Player player) {
    return UserRepository.userOf(player);
  }

  /**
   * Append a {@link CheckPart} to the pool, making them affected by the {@link CheckService}
   * loading and unloading sequence. When appending check parts, the implementation class must not
   * hold <b>any</b> code for detection, so the use of this method consequently constraints the class
   * to follow the standard of clear differentiation between <i>detection algorithm</i> and <i>detection cluster</i>.
   *
   * @param checkPart the checkpart to append
   */
  protected final void appendCheckPart(CheckPart<?> checkPart) {
    if (checkPart.parentCheck() != this) {
      throw new IntaveInternalException("Partial check lacks valid reference to parent check");
    }
    if (checkPart instanceof PlayerCheckPart) {
      throw new IntaveInternalException("Use appendPlayerCheckPart for PlayerCheckPart instances");
    }
    checkParts.add(checkPart);
  }

  protected final <T extends PlayerCheckPart<?>> void appendPlayerCheckPart(Class<T> delegateClass) {
    appendCheckPart(new PlayerCheckPartDelegate(this, delegateClass));
  }

  protected final void appendCheckParts(CheckPart<?>... checkParts) {
    for (CheckPart<?> checkPart : checkParts) {
      appendCheckPart(checkPart);
    }
  }

  protected final void appendCheckParts(Iterable<? extends CheckPart<?>> checkParts) {
    for (CheckPart<?> checkPart : checkParts) {
      appendCheckParts(checkPart);
    }
  }

  /**
   * Retrieves a {@link TrustFactor} setting for a given key using the trustfactor of the given {@link Player}.
   *
   * @param key    the trustfactor setting key
   * @param player the affected player
   * @return trustfactor setting
   */
  protected final int trustFactorSetting(String key, Player player) {
    String checkKey = configurationKey + "." + key;
    return Modules.trustFactors().setting(checkKey, UserRepository.userOf(player).trustFactor());
  }

  /** Called for every accepted violation, including those below the prevention threshold. */
  public void onViolation(User user) {
  }

  /**
   * Apply a change to the base statistics and all other statistics of abstract categories.
   *
   * @param user    the affected user
   * @param applier the player statistic applier
   */
  public final void statisticApply(User user, Consumer<? super CheckStatistics> applier) {
    applier.accept(baseStatistics());
    applier.accept(statisticsFor(user.trustFactor()));
  }

  @Deprecated
  public final CheckStatistics baseStatistics() {
    return statistics;
  }

  public static void recordExecution(Object subscriber, long nanos) {
    Check owner;
    if (subscriber instanceof CheckPart) {
      owner = ((CheckPart<?>) subscriber).parentCheck();
    } else if (subscriber instanceof Check) {
      owner = (Check) subscriber;
    } else {
      return;
    }
    if (owner != null && owner.executionTimes != null) {
      owner.executionTimes.addDuration(nanos);
      owner.executionTimes.increaseCallCount();
    }
  }

  public final Optional<CheckPerformance> performance() {
    if (executionTimes == null) {
      return Optional.empty();
    }
    long calls = executionTimes.calls();
    if (calls == 0) {
      return Optional.empty();
    }
    return Optional.of(new CheckPerformance(Duration.ofNanos(System.nanoTime() - timingStart), calls,
      Duration.ofNanos(executionTimes.totalDuration()), Duration.ofNanos(executionTimes.p99Duration())));
  }

  private CheckStatistics statisticsFor(TrustFactor trustFactor) {
    return perTrustFactorStatistics.computeIfAbsent(trustFactor, x -> new CheckStatistics());
  }

  /**
   * Retrieve the check's name.
   *
   * @return the check's name
   */
  public final String name() {
    return checkName;
  }

  /**
   * Retrieve the check's configuration key.
   *
   * @return the check's configuration key
   */
  protected final String configurationKey() {
    return configurationKey;
  }

  /**
   * Access the check's configuration.
   *
   * @return the check's configuraiton
   */
  public final CheckConfiguration configuration() {
    return checkConfiguration;
  }

  /**
   * Retrieve a check's mitigation strategy.
   * Will return {@link MitigationStrategy#NOT_SUPPORTED} when the child-class
   * does not support {@link MitigationStrategy}s.
   *
   * @return the check's mitigation strategy
   */
  public final MitigationStrategy mitigationStrategy() {
    if (mitigationStrategy == MitigationStrategy.NOT_SUPPORTED) {
      return mitigationStrategy = defaultMitigationStrategy;
    }
    return mitigationStrategy;
  }

  /**
   * Override the current mitigation strategy.
   *
   * @param mitigationStrategy the new mitigation strategy
   */
  public final void setMitigationStrategy(MitigationStrategy mitigationStrategy) {
    this.mitigationStrategy = mitigationStrategy;
  }

  @Deprecated
  public final void setDefaultMitigationStrategy(MitigationStrategy defaultMitigationStrategy) {
    this.defaultMitigationStrategy = defaultMitigationStrategy;
  }

  /**
   * Retrieve whether the check is enabled.
   * The {@link Movement} and {@link Timer} checks override this method to always return {@code true},
   * as they must be enabled and therefore can't be disabled.
   *
   * @return whether the check is enabled
   */
  public boolean enabled() {
    return enabled;
  }

  /**
   * Set the check's enabled state.
   *
   * @param enabled the new enabled state
   */
  void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  /**
   * Returns whether the {@link CheckLinker} in the {@link CheckService}
   * should link the underlying {@link EventProcessor} and therefore whether all methods annotated with
   * {@link OnReceive}, {@link OnSend}, and {@link BukkitEventSubscription} should subscribe their corresponding frameworks.
   * The {@link Interaction}, {@link Timer} and {@link Movement} check override this method to always return
   * {@code true}, as they are intrinsically required to be linked.
   *
   * @return whether internal subscriptions should be linked
   */
  public boolean performLinkage() {
    return enabled;
  }

  @Override
  public final boolean shouldProcessEvents() {
    return performLinkage();
  }

  List<CheckPart<?>> checkParts() {
    return checkParts;
  }
}
