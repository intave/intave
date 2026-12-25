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

package de.jpx3.intave.player;

import ac.intave.cloud.protocol.packets.player.KickReasons;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.version.DurationTranslator;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.TranslatableComponent;
import net.md_5.bungee.chat.ComponentSerializer;
import org.bukkit.entity.Player;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class PlayerKick {
  // KickReasons.ban carries the deadline as the vanilla expiration component's UTC argument.
  private static final DateTimeFormatter BAN_EXPIRY = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss 'UTC'", Locale.ROOT)
    .withZone(ZoneOffset.UTC);

  // Spigot only exposes kickPlayer(String). Resolve Paper's optional overload once per player class.
  private static final ClassValue<Method> COMPONENT_KICK = new ClassValue<Method>() {
    @Override
    protected Method computeValue(Class<?> playerType) {
      try {
        return playerType.getMethod("kick", Component.class);
      } catch (NoSuchMethodException | LinkageError unavailable) {
        return null;
      }
    }
  };

  private PlayerKick() {
  }

  /** Called on the player's thread after checking the current session. */
  public static void kick(User user, BaseComponent reason) {
    Player player = user.player();
    BaseComponent localized = localize(user, reason);
    Method kick = COMPONENT_KICK.get(player.getClass());
    if (kick != null && user.meta().protocol().minecraftVersion().isAtLeast(MinecraftVersions.VER1_13_0)) {
      try {
        String json = ComponentSerializer.toString(localized);
        kick.invoke(player, GsonComponentSerializer.gson().deserialize(json));
        return;
      } catch (InvocationTargetException failure) {
        // The server already handled the request. Never dispatch a second kick event.
        throw new IllegalStateException("Could not kick player", failure.getCause());
      } catch (IllegalAccessException | LinkageError | RuntimeException unavailable) {
        // Servers with a partial Adventure API can still deliver a localized string.
      }
    }
    player.kickPlayer(styled(localized) ? localized.toLegacyText() : localized.toPlainText());
  }

  public static long banExpiry(BaseComponent reason) {
    List<BaseComponent> extras = reason.getExtra();
    if (!translates(reason, KickReasons.BANNED) || extras == null || extras.size() != 1
      || !translates(extras.get(0), KickReasons.BAN_EXPIRATION)) {
      return 0;
    }
    List<BaseComponent> arguments = ((TranslatableComponent) extras.get(0)).getWith();
    if (arguments == null || arguments.size() != 1) {
      return 0;
    }
    try {
      return BAN_EXPIRY.parse(arguments.get(0).toPlainText(), Instant::from).toEpochMilli();
    } catch (DateTimeParseException ignored) {
      // Keep unrelated kick reasons with a different expiration format intact.
      return 0;
    }
  }

  private static BaseComponent localize(User user, BaseComponent reason) {
    Language language = user.language();
    long expires = banExpiry(reason);
    if (expires > 0) {
      return banMessage(language, user.player().getName(), user.id(), expires);
    }
    return language.localize(reason);
  }

  public static TextComponent banMessage(Language language, String name, UUID id, long expires) {
    String remaining = DurationTranslator.remaining(expires - System.currentTimeMillis(), language);
    TextComponent message = new TextComponent(language.text("ban.kick", remaining) + "\n\n");
    message.setColor(ChatColor.RED);
    TextComponent account = new TextComponent(name + " / " + id);
    account.setColor(ChatColor.GRAY);
    message.addExtra(account);
    return message;
  }

  // Bungee's legacy renderer inserts a white color code for every unstyled child.
  private static boolean styled(BaseComponent message) {
    if (message.hasFormatting()) {
      return true;
    }
    if (message.getExtra() != null && message.getExtra().stream().anyMatch(PlayerKick::styled)) {
      return true;
    }
    if (!(message instanceof TranslatableComponent)) {
      return false;
    }
    List<BaseComponent> arguments = ((TranslatableComponent) message).getWith();
    return arguments != null && arguments.stream().anyMatch(PlayerKick::styled);
  }

  private static boolean translates(BaseComponent message, String key) {
    return message instanceof TranslatableComponent && key.equals(((TranslatableComponent) message).getTranslate());
  }
}
