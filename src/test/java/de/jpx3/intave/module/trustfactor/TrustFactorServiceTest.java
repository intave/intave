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

package de.jpx3.intave.module.trustfactor;

import ac.intave.access.player.trust.SelectiveTrustfactorResolver;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.diagnostic.ConsoleOutput;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.permission.ExpiringPermissionCache;
import de.jpx3.intave.user.permission.IntavePermissions;
import de.jpx3.intave.user.storage.LongTermViolationStorage;
import de.jpx3.intave.user.storage.PlaytimeStorage;
import de.jpx3.intave.user.storage.Storage;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static ac.intave.access.player.trust.TrustFactor.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class TrustFactorServiceTest {
  private final TrustFactorService service = TrustFactorTestSupport.withBundledSettings();
  private final boolean debug = ConsoleOutput.TRUSTFACTOR_DEBUG;
  private final ExpiringPermissionCache permissions = ExpiringPermissionCache.withDefaultExpirationTime();
  private final PlaytimeStorage playtime = new PlaytimeStorage();
  private final LongTermViolationStorage history = new LongTermViolationStorage();
  private Player player;
  private TrustFactor factor;
  private Consumer<TrustFactor> pending;

  @BeforeEach
  void registerPlayer() {
    ConsoleOutput.TRUSTFACTOR_DEBUG = false;
    UUID id = UUID.randomUUID();
    player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getUniqueId" -> id;
        case "getEntityId" -> id.hashCode();
        case "hashCode" -> id.hashCode();
        case "equals" -> proxy == args[0];
        case "hasPermission" -> false;
        default -> throw new AssertionError(method);
      });
    User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "player" -> player;
        case "hasPlayer" -> true;
        case "permissionCache" -> permissions;
        case "onStorageReady" -> {
          @SuppressWarnings("unchecked")
          var ready = (Consumer<Storage>) args[0];
          ready.accept(null);
          yield null;
        }
        case "storageOf" -> args[0] == PlaytimeStorage.class ? playtime : history;
        case "trustFactor" -> factor;
        case "setTrustFactor" -> factor = (TrustFactor) args[0];
        case "unregister" -> null;
        default -> throw new AssertionError(method);
      });
    UserRepository.manuallyRegisterUser(player, user);
  }

  @AfterEach
  void unregisterPlayer() {
    ConsoleOutput.TRUSTFACTOR_DEBUG = debug;
    UserRepository.unregisterUser(player);
  }

  @Test
  void bundledSettingsFollowTrustFactorOrderAndDefaultMissingKeysToZero() {
    var module = new TrustFactorService();
    assertEquals(500, module.setting("timer.pg", BYPASS));
    assertEquals(400, module.setting("timer.pg", GREEN));
    assertEquals(300, module.setting("timer.pg", YELLOW));
    assertEquals(150, module.setting("timer.pg", ORANGE));
    assertEquals(75, module.setting("timer.pg", RED));
    assertEquals(50, module.setting("timer.pg", DARK_RED));
    assertEquals(0, module.setting("missing", GREEN));
  }

  @Test
  void noPermissionLeavesTheConfiguredDefaultInPlace() {
    service.resolve(player);
    assertEquals(ORANGE, factor);
    service.setDefaultTrustFactor(RED);
    service.resolve(player);
    assertEquals(RED, factor);
  }

  @Test
  void clearingTheCustomResolverRestoresHighestPermissionFirst() {
    permissions.save(IntavePermissions.TRUST_GREEN, true);
    permissions.save(IntavePermissions.TRUST_RED, true);
    service.setResolver((player, callback) -> callback.accept(YELLOW));
    service.resolve(player);
    assertEquals(YELLOW, factor);
    service.setResolver(null);
    service.resolve(player);
    assertEquals(GREEN, factor);
    permissions.save(IntavePermissions.BYPASS, true);
    service.resolve(player);
    assertEquals(BYPASS, factor);
  }

  @Test
  void delayedResultKeepsBypassGrantedWhileWaiting() {
    service.setResolver((player, callback) -> pending = callback);
    service.resolve(player);
    assertEquals(ORANGE, factor);
    UserRepository.userOf(player).setTrustFactor(BYPASS);
    service.setResolver(null);
    pending.accept(RED);
    assertEquals(BYPASS, factor);
  }

  @Test
  void combinedResolverSelectsTheHighestResultOnceAndIgnoresSupersededReplies() {
    var combined = new SelectiveTrustfactorResolver(
      (id, callback) -> {
        assertEquals(player.getUniqueId(), id);
        callback.accept(YELLOW);
      },
      (id, callback) -> pending = callback
    );
    service.setResolver(combined);
    service.resolve(player);
    var superseded = pending;
    service.resolve(player);
    superseded.accept(BYPASS);
    assertEquals(ORANGE, factor);
    pending.accept(RED);
    pending.accept(GREEN);
    assertEquals(YELLOW, factor);
    service.resolve(player);
    pending.accept(GREEN);
    assertEquals(GREEN, factor);
  }

  @Test
  void duplicateRepliesCannotFinishBeforeTheOtherResolverAnswers() {
    var combined = new SelectiveTrustfactorResolver(
      (player, callback) -> {
        callback.accept(RED);
        callback.accept(BYPASS);
      },
      (player, callback) -> pending = callback
    );
    var results = new ArrayList<TrustFactor>();
    combined.resolve(player.getUniqueId(), results::add);
    pending.accept(GREEN);
    assertEquals(List.of(GREEN), results);
  }

  @Test
  void storageFallbackRespectsPlaytimeAndStopsAtDarkRed() {
    service.setResolver(new DefaultForwardingPermissionTrustFactorResolver(new StorageTrustfactorResolver()));
    service.resolve(player);
    assertEquals(RED, factor);
    playtime.incrementMinutesPlayedBy(360);
    for (int i = 0; i < 11; i++) {
      playtime.incrementJoins();
    }
    service.resolve(player);
    assertEquals(ORANGE, factor);
    history.noteViolation("cloud", 1, 1);
    history.noteViolation("killaura", 1, 1);
    history.noteViolation("movement", 1, 1);
    service.resolve(player);
    assertEquals(DARK_RED, factor);
  }
}
