package de.jpx3.intave.accessbackend;

import ac.intave.access.IntaveAccess;
import ac.intave.access.check.CheckAccess;
import ac.intave.access.check.UnknownCheckException;
import ac.intave.access.cloud.CloudAccess;
import ac.intave.access.event.EventAccess;
import ac.intave.access.player.PlayerAccess;
import ac.intave.access.player.trust.TrustFactor;
import ac.intave.access.player.trust.TrustFactorResolver;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.accessbackend.player.PlayerAccessor;
import de.jpx3.intave.annotate.HighOrderService;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckService;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.user.UserRepository;

import java.io.PrintStream;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@HighOrderService
public final class IntaveAccessService implements IntaveAccess {
  private final CheckService checks;
  private final CloudAccess cloud;

  public IntaveAccessService(IntavePlugin plugin) {
    this.checks = plugin.checks();
    this.cloud = CloudAccessor.create(plugin.cloud());
  }

  @Override
  public String version() {
    return IntavePlugin.fullVersion();
  }

  @Override
  public TrustFactor defaultTrustFactor() {
    return Modules.trustFactors().defaultTrustFactor();
  }

  @Override
  public void setTrustFactorResolver(TrustFactorResolver resolver) {
    IntaveLogger.logger().info("Set trust factor resolver to " + resolver);
    Modules.trustFactors().setResolver(resolver);
  }

  @Override
  public void setDefaultTrustFactor(TrustFactor factor) {
    Objects.requireNonNull(factor, "defaultTrustFactor");
    IntaveLogger.logger().info("Setting default trust factor to " + factor.coloredBaseName());
    Modules.trustFactors().setDefaultTrustFactor(factor);
  }

  @Override
  public void subscribeOutputStream(PrintStream stream) {
    IntaveLogger.logger().addOutputStream(stream);
  }

  @Override
  public void unsubscribeOutputStream(PrintStream stream) {
    IntaveLogger.logger().removeOutputStream(stream);
  }

  @Override
  public Set<UUID> trackedPlayerIds() {
    Set<UUID> ids = new HashSet<>();
    UserRepository.applyOnAll(user -> ids.add(user.id()));
    return Collections.unmodifiableSet(ids);
  }

  @Override
  public PlayerAccess player(UUID playerId) {
    return PlayerAccessor.of(playerId);
  }

  @Override
  public CheckAccess check(String name) {
    Check check = checks.findCheck(name);
    if (check == null) {
      throw new UnknownCheckException("Could not find check " + name);
    }
    return new CheckAccessor(checks, check, name);
  }

  @Override
  public EventAccess events() {
    return Modules.eventInvoker().events();
  }

  @Override
  public CloudAccess cloud() {
    return cloud;
  }

  @Override
  public void fallback(Object subscription) {
    // Reserved by the published API. OpenIntave has no extra subscription types.
  }
}
