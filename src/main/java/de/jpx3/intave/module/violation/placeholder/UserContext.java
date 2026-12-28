package de.jpx3.intave.module.violation.placeholder;

import com.google.common.collect.ImmutableMap;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.i18n.Language;
import org.bukkit.entity.Player;

import java.util.Map;

public final class UserContext implements PlaceholderContext {
  private final User user;
  private final Language recipientLanguage;

  public UserContext(User user) {
    this(user, Language.ENGLISH);
  }

  public UserContext(User user, Language recipientLanguage) {
    this.user = user;
    this.recipientLanguage = recipientLanguage;
  }

  @Override
  public Map<String, String> replacements() {
    if (!user.hasPlayer()) {
      return ImmutableMap.of();
    }
    Player player = user.player();
    ImmutableMap.Builder<String, String> builder = ImmutableMap.builder();

    TrustFactor trustFactor = user.trustFactor();
    String trust = recipientLanguage.text("trust." + trustFactor.baseName());
    String coloredTrust = trustFactor.chatColor() + trust;
    builder.put("trust", trust);
    builder.put("trust-colored", coloredTrust);
    builder.put("trust-color-code", trustFactor.chatColor());
    builder.put("trust-color", coloredTrust); // kept for legacy
    builder.put("latency", String.valueOf(user.latency()));
    builder.put("jitter", String.valueOf(user.latencyJitter()));
    builder.put("version", user.meta().protocol().versionString());
    builder.put("client", user.meta().protocol().clientBrand());
    builder.put("world", player.getWorld().getName());

    return builder.build();
  }

  public static UserContext createFor(User user) {
    return new UserContext(user);
  }
}
