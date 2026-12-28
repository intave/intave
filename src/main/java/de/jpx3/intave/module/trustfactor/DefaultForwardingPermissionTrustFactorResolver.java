package de.jpx3.intave.module.trustfactor;

import ac.intave.access.player.trust.TrustFactor;
import ac.intave.access.player.trust.TrustFactorResolver;

import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.permission.BukkitPermissionCheck;
import de.jpx3.intave.user.permission.IntavePermissions;

import java.util.UUID;
import java.util.function.Consumer;

public final class DefaultForwardingPermissionTrustFactorResolver implements TrustFactorResolver {
  private final TrustFactorResolver forward;

  public DefaultForwardingPermissionTrustFactorResolver() {
    this(null);
  }

  public DefaultForwardingPermissionTrustFactorResolver(TrustFactorResolver forward) {
    this.forward = forward;
  }

  @Override
  public void resolve(UUID playerId, Consumer<TrustFactor> callback) {
    User user = UserRepository.userOf(playerId);
    if (!user.hasPlayer()) {
      return;
    }
    for (TrustFactor factor : TrustFactor.values()) {
      if (BukkitPermissionCheck.permissionCheck(user.player(), permission(factor))) {
        callback.accept(factor);
        return;
      }
    }
    if (forward != null) {
      forward.resolve(playerId, callback);
    }
  }

  private String permission(TrustFactor factor) {
    switch (factor) {
      case BYPASS: return IntavePermissions.BYPASS;
      case GREEN: return IntavePermissions.TRUST_GREEN;
      case YELLOW: return IntavePermissions.TRUST_YELLOW;
      case ORANGE: return IntavePermissions.TRUST_ORANGE;
      case RED: return IntavePermissions.TRUST_RED;
      case DARK_RED: return IntavePermissions.TRUST_DARKRED;
      default: throw new IllegalArgumentException("Unknown trust factor " + factor);
    }
  }

  @Override
  public String toString() {
    return forward == null ? "PermissionCheck" : "PermissionCheck, defaulting to " + forward;
  }
}
