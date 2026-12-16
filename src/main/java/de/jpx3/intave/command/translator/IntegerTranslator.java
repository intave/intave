package de.jpx3.intave.command.translator;

import de.jpx3.intave.command.TypeTranslator;
import de.jpx3.intave.user.i18n.MessageRecipient;
import org.bukkit.command.CommandSender;

import java.util.List;

public final class IntegerTranslator extends TypeTranslator<Integer> {

  public IntegerTranslator() {
    super(Integer.class);
  }

  @Override
  public Integer resolve(MessageRecipient sender, String element, String forward) {
    try {
      return Integer.parseInt(element);
    } catch (Exception exception) {
      sender.sendTranslatedMessage("argument.integer", element);
      return null;
    }
  }

  @Override
  public List<String> settingConstrains(CommandSender commandSender) {
    return null;
  }
}
