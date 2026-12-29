package de.jpx3.intave.command.translator;

import de.jpx3.intave.command.TypeTranslator;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.i18n.LanguagePreference;
import de.jpx3.intave.user.i18n.MessageRecipient;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class LanguagePreferenceTranslator extends TypeTranslator<LanguagePreference> {
  private final List<String> options;
  private final Map<String, Language> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

  public LanguagePreferenceTranslator() {
    super(LanguagePreference.class);
    List<String> codes = new ArrayList<>();
    codes.add("auto");
    for (Language language : Language.values()) {
      codes.add(language.locale());
      names.put(language.name(), language);
    }
    options = Collections.unmodifiableList(codes);
  }

  @Override
  public LanguagePreference resolve(MessageRecipient sender, String element, String forward) {
    String choice = forward.isEmpty() ? element : forward.trim();
    Language language = names.getOrDefault(choice.replace(' ', '_'), Language.byCode(choice));
    if (language != null || "auto".equalsIgnoreCase(choice)) {
      return new LanguagePreference(language);
    }
    sender.sendTranslatedMessage("usage.language");
    sender.sendMessage(String.join(", ", options));
    return null;
  }

  @Override
  public List<String> settingConstrains(CommandSender sender) {
    return options;
  }
}
