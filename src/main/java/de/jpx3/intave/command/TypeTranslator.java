package de.jpx3.intave.command;

import de.jpx3.intave.user.i18n.MessageRecipient;
import org.bukkit.command.CommandSender;

import java.util.List;

public abstract class TypeTranslator<T> {
  private final Class<T> type;

  public TypeTranslator(Class<T> type) {
    this.type = type;
  }

  public abstract T resolve(MessageRecipient sender, String element, String forward);

  public abstract List<String> settingConstrains(CommandSender commandSender);

  public Class<T> type() {
    return type;
  }
}
