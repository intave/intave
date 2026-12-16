package de.jpx3.intave.command.translator;

import de.jpx3.intave.command.TypeTranslator;
import de.jpx3.intave.user.i18n.MessageRecipient;
import org.bukkit.command.CommandSender;

import java.util.List;

public final class DoubleTranslator extends TypeTranslator<Double> {
  public DoubleTranslator() {
    super(Double.class);
  }

  @Override
  public Double resolve(MessageRecipient sender, String element, String forward) {
    try {
      double value = Double.parseDouble(element);
      if (value == Double.POSITIVE_INFINITY || value == Double.NEGATIVE_INFINITY || Double.isNaN(value)) {
        sender.sendTranslatedMessage("argument.double", element);
        return null;
      }
      return value;
    } catch (Exception exception) {
      sender.sendTranslatedMessage("argument.number", element);
      return null;
    }
  }

  @Override
  public List<String> settingConstrains(CommandSender commandSender) {
    return null;
  }
}
