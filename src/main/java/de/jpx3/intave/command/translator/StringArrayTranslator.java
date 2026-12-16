package de.jpx3.intave.command.translator;

import de.jpx3.intave.command.TypeTranslator;
import de.jpx3.intave.user.i18n.MessageRecipient;
import org.bukkit.command.CommandSender;

import java.util.List;

public final class StringArrayTranslator extends TypeTranslator<String[]> {
  public StringArrayTranslator() {
    super(String[].class);
  }

  @Override
  public String[] resolve(MessageRecipient sender, String element, String forward) {
    return forward.split(" ");
  }

  @Override
  public List<String> settingConstrains(CommandSender commandSender) {
    return null;
  }
}
