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

package de.jpx3.intave.module.correction;

import ac.intave.access.event.IntaveCorrectionEvent;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.accessbackend.AccessEventDispatcher;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.Language;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.entity.Player;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class CorrectionProcessor extends Module {
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
  private final Consumer<String> log;

  public CorrectionProcessor() {
    this(message -> IntaveLogger.logger().correction(message));
  }

  public CorrectionProcessor(Consumer<String> log) {
    this.log = log;
  }

  public boolean apply(User user, Correction correction, Runnable action) {
    Player player = user.player();
    if (isCancelled(player, correction)) {
      return false;
    }
    action.run();
    record(player, correction);
    return true;
  }

  public CorrectionContext processCorrection(User user, Correction correction) {
    Player player = user.player();
    return new CorrectionContext(this, player, correction, isCancelled(player, correction));
  }

  private boolean isCancelled(Player player, Correction correction) {
    AccessEventDispatcher events = Modules.findIfLoaded(AccessEventDispatcher.class);
    if (events == null || !events.hasListeners(IntaveCorrectionEvent.class)) {
      return false;
    }
    IntaveCorrectionEvent event = new IntaveCorrectionEvent(player.getUniqueId(), correction.checkName(),
      ac.intave.access.event.CorrectionType.valueOf(correction.type().name()), correction.reason(), correction.details());
    events.fire(event);
    return event.isCancelled();
  }

  void record(Player player, Correction correction) {
    String details = correction.details().isEmpty() ? "" : " (" + correction.details() + ")";
    log.accept(player.getName() + " " + player.getUniqueId() + " " + correction.checkName() + " "
      + correction.type() + " " + correction.reason() + details);
    if (plugin != null && plugin.cloud() != null) {
      plugin.cloud().reportCorrection(player, correction);
    }
    broadcast(player, correction, details);
  }

  private void broadcast(Player player, Correction correction, String details) {
    MessageChannel channel = MessageChannel.CORRECTIONS;
    if (channel.receivers().isEmpty()) {
      return;
    }
    Map<Language, TextComponent> messages = new EnumMap<>(Language.class);
    String prefix = IntavePlugin.prefix() + ChatColor.GRAY + TIME.format(LocalTime.now()) + " ";
    String playerName = ChatColor.RED + player.getName() + ChatColor.GRAY;
    for (Player viewer : channel.receivers()) {
      User receiver = UserRepository.userOf(viewer);
      if (!receiver.receives(channel)) {
        continue;
      }
      Predicate<Player> filter = receiver.channelPlayerConstraint(channel);
      if (filter != null && !filter.test(player)) {
        continue;
      }
      TextComponent message = messages.computeIfAbsent(receiver.language(), language -> {
        String line = prefix + correction.type().messageFor(language, playerName);
        return correctionMessage(line, correction, details);
      });
      receiver.sendRichMessage(message);
    }
  }

  private TextComponent correctionMessage(String line, Correction correction, String details) {
    String hover = ChatColor.RED + correction.checkDisplayName() + "\n"
      + ChatColor.GRAY + correction.reason().replace('_', ' ') + details;
    TextComponent message = new TextComponent(TextComponent.fromLegacyText(line));
    message.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, TextComponent.fromLegacyText(hover)));
    return message;
  }
}
