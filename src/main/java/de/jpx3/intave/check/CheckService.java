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
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.annotate.HighOrderService;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.combat.Autoclicker;
import de.jpx3.intave.check.combat.Hitbox;
import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.combat.Macro;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.interaction.Inventory;
import de.jpx3.intave.check.interaction.Scaffold;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.network.Filter;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.check.other.Cloud;
import de.jpx3.intave.executor.ShutdownTasks;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

import static ac.intave.access.check.Check.canonicalKey;

/**
 * A {@link CheckService} initializes, holds and links implementation classes of class {@link Check}.
 * Every instance of the implementation class of class {@link Check} must be singleton throughout the entire
 * lifespan of our application - ensured with the use of class-keys.
 * <p>
 * It will instantiate all known implementations of class {@link Check} with {@link CheckService#setup()}, following
 * command linkage, to find and link any subscriptions within the instantiated {@link Check}.<br>
 * For the lifespan of the application, a {@link CheckService} will hold these checks, and
 * as the references are mostly immutable, pre-render different access caches allowing fast {@link Check} lookups
 * via {@link CheckService#searchCheck(String)} and {@link CheckService#searchCheck(Class)}.
 * Once {@link CheckService#reset()} is called (when the application terminates), it will terminate all subscriptions and
 * clear all check-references.
 *
 * @see CheckLinker
 * @see Check
 * @see CheckPart
 * @see MetaCheck
 * @see MetaCheckPart
 */
@HighOrderService
public final class CheckService {
  private final IntavePlugin plugin;
  private final CheckLinker checkLinker = new CheckLinker();
  private List<Check> checks = new ArrayList<>();
  private List<String> checkNames = new ArrayList<>();
  private Map<Class<?>, Check> classRequestCache = new HashMap<>();
  private Map<String, Check> nameRequestCache = new HashMap<>();

  public CheckService(IntavePlugin plugin) {
    this.plugin = plugin;
  }

  /**
   * Load known checks, bake quick access, and link packet- and bukkit-subscriptions
   */
  public void setup() {
    addCheck(Movement.class);
    addCheck(Interaction.class);
    addCheck(Killaura.class);
    addCheck(Cloud.class);
    addCheck(Hitbox.class);
    addCheck(Autoclicker.class);
    addCheck(Macro.class);
    addCheck(Timer.class);
    addCheck(Protocol.class);
    addCheck(Scaffold.class);
    addCheck(Inventory.class);
    addCheck(Filter.class);

    bakeQuickAccess();
    checkLinker.linkBukkitEventSubscriptions(checks);
    checkLinker.linkPacketEventSubscriptions(checks);
    checkLinker.linkNayoroEventSubscriptions(checks);

    ShutdownTasks.addBeforeAll(this::reset);
  }

  /**
   * Remove packet- and bukkit-subscriptions, reset quick access, remove checks
   */
  public void reset() {
    // A dispatcher can still hold a check from an earlier packet subscription snapshot.
    for (Check check : checks) {
      check.setEnabled(false);
    }
    checkLinker.removeBukkitEventSubscriptions(checks);
    checkLinker.removePacketEventSubscriptions(checks);
    checkLinker.removeNayoroEventSubscriptions(checks);
    resetQuickAccess();
    checks = new CopyOnWriteArrayList<>();
    classRequestCache = new HashMap<>();
    nameRequestCache = new HashMap<>();
  }

  private void addCheck(Class<? extends Check> checkClass) {
    try {
      Check check;
      try {
        checkClass.getConstructor(IntavePlugin.class);
        check = checkClass.getConstructor(IntavePlugin.class).newInstance(plugin);
      } catch (NoSuchMethodException exception) {
        check = checkClass.newInstance();
      }
      addCheck(check);
    } catch (Exception exception) {
      throw new IntaveInternalException("Unable to load check " + checkClass.getSimpleName(), exception);
    }
  }

  private void addCheck(Check check) {
    checks.add(check);
  }

  private void bakeQuickAccess() {
    classRequestCache = new HashMap<>();
    nameRequestCache = new HashMap<>();
    checkNames = new ArrayList<>();
    for (Check check : checks) {
      checkNames.add(check.name());
      classRequestCache.put(check.getClass(), check);
      nameRequestCache.put(check.name().toLowerCase(Locale.ROOT), check);
    }
    classRequestCache = ImmutableMap.copyOf(classRequestCache);
    nameRequestCache = ImmutableMap.copyOf(nameRequestCache);
    checkNames = ImmutableList.copyOf(checkNames);
    checks = ImmutableList.copyOf(checks);
  }

  private void resetQuickAccess() {
    classRequestCache = new HashMap<>();
    nameRequestCache = new HashMap<>();
    checkNames = new ArrayList<>();
  }

  /**
   * Lookup a {@link Check} by its intrinsically unique {@code class}.
   *
   * @param checkClass the corresponding check class
   * @param <T>        the corresponding check type
   * @return the check
   * @throws IllegalStateException when the check could not be found
   */
  public <T extends Check> T searchCheck(Class<T> checkClass) {
    Check check = classRequestCache.get(checkClass);
    if (check == null) {
      for (Check checkSearch : checks) {
        if (checkSearch.getClass() == checkClass) {
          check = checkSearch;
        }
      }
      if (check == null) {
        throw new IllegalStateException("Unable to find check " + checkClass);
      }
    }
    //noinspection unchecked
    return (T) check;
  }

  /**
   * Lookup a {@link Check} by its name.
   *
   * @param checkName the corresponding check name
   * @param <T>       the corresponding check type
   * @return the check
   * @throws IllegalStateException when the check could not be found
   */
  public <T extends Check> T searchCheck(String checkName) {
    Check check = findCheck(checkName);
    if (check == null) {
      throw new IllegalStateException("Unable to find check " + checkName);
    }
    //noinspection unchecked
    return (T) check;
  }

  public @Nullable Check findCheck(String name) {
    String key = canonicalKey(name);
    if (!nameRequestCache.isEmpty()) {
      return nameRequestCache.get(key);
    }
    // Checks can look up dependencies while the registry is still being built.
    for (Check check : checks) {
      if (check.name().equalsIgnoreCase(key)) {
        return check;
      }
    }
    return null;
  }

  /**
   * Changes a check's enabled state for the current runtime. Enabling also links
   * checks that were disabled when Intave started.
   *
   * @param check the check to update
   * @param enabled the new runtime state
   * @return {@code true} if the state changed
   */
  public boolean setEnabled(Check check, boolean enabled) {
    if (!checks.contains(check)) {
      throw new IllegalArgumentException("Check is not managed by this service");
    }
    if (check.required() || check.enabled() == enabled) {
      return false;
    }
    check.setEnabled(enabled);
    if (enabled) {
      Collection<Check> selectedCheck = Collections.singleton(check);
      checkLinker.linkBukkitEventSubscriptions(selectedCheck);
      checkLinker.linkPacketEventSubscriptions(selectedCheck);
      checkLinker.linkNayoroEventSubscriptions(selectedCheck);
    }
    return true;
  }

  /**
   * Retrieves a {@link Collection} of the instances of all implementations of the {@link Check} class.
   *
   * @return all checks
   */
  public Collection<Check> checks() {
    return checks;
  }
}
