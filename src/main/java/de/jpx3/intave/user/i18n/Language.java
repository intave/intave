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

package de.jpx3.intave.user.i18n;

import ac.intave.cloud.protocol.packets.player.KickReasons;
import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.resource.Resources;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.TranslatableComponent;
import net.md_5.bungee.chat.ComponentSerializer;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public enum Language {
  ENGLISH(null, "en_US", "en"),
  NIGERIAN_PIDGIN(ENGLISH, "pcm_NG", "pcm"),
  GERMAN(ENGLISH, "de_DE", "de", "deu", "ger", "pdc", "pfl", "swg", "wae", "wep", "qag_de", "qhs_de"),
  AUSTRIAN_GERMAN(GERMAN, "de_AT"),
  SWISS_GERMAN(GERMAN, "de_CH", "gsw"),
  BAVARIAN(GERMAN, "bar_DE", "bar"),
  FRANCONIAN(GERMAN, "fra_DE", "vmf"),
  KOELSCH(GERMAN, "ksh_DE", "ksh"),
  LOW_GERMAN(GERMAN, "nds_DE", "nds"),
  UPPER_SAXON(GERMAN, "sxu_DE", "sxu"),
  FINNISH(ENGLISH, "fi_FI", "fi", "fin"),
  FRENCH(ENGLISH, "fr_FR", "fr", "fra", "fre"),
  SPANISH(ENGLISH, "es_ES", "es", "spa"),
  PORTUGUESE(ENGLISH, "pt_BR", "pt", "por"),
  POLISH(ENGLISH, "pl_PL", "pl", "pol"),
  HINDI(ENGLISH, "hi_IN", "hi", "hin"),
  BENGALI(ENGLISH, "bn_BD", "bn", "ben"),
  URDU(ENGLISH, "ur_PK", "ur", "urd"),
  PERSIAN(ENGLISH, "fa_IR", "fa", "fas", "per", "pes"),
  MARATHI(ENGLISH, "mr_IN", "mr", "mar"),
  TELUGU(ENGLISH, "te_IN", "te", "tel"),
  TAMIL(ENGLISH, "ta_IN", "ta", "tam"),
  KANNADA(ENGLISH, "kn_IN", "kn", "kan"),
  INDONESIAN(ENGLISH, "id_ID", "id", "ind", "in"),
  VIETNAMESE(ENGLISH, "vi_VN", "vi", "vie"),
  JAPANESE(ENGLISH, "ja_JP", "ja", "jpn"),
  RUSSIAN(ENGLISH, "ru_RU", "ru", "rus"),
  UKRAINIAN(ENGLISH, "uk_UA", "uk", "ukr"),
  ARABIC(ENGLISH, "ar_SA", "ar", "ara", "aao", "abh", "abv", "acm", "acq", "acw", "acx", "acy", "adf", "aeb", "aec",
    "afb", "apc", "apd", "arb", "arq", "ars", "ary", "arz", "auz", "avl", "ayh", "ayl", "ayn", "ayp", "pga", "shu", "ssh"),
  SIMPLIFIED_CHINESE(ENGLISH, "zh_CN", "zh", "zho", "chi", "cdo", "cjy", "cmn", "cnp", "cpx", "csp", "czh", "czo",
    "gan", "hak", "hsn", "luh", "mnp", "nan", "sjc", "wuu"),
  TRADITIONAL_CHINESE(SIMPLIFIED_CHINESE, "zh_TW", "lzh", "yue");

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{(prefix|color|command|[0-9]+)}");
  private static final Map<String, Language> BY_CODE = new HashMap<>();
  private final String locale;
  private final String[] aliases;
  private final Supplier<Properties> templates;

  static {
    for (Language language : values()) {
      BY_CODE.put(language.locale.toLowerCase(Locale.ROOT), language);
      for (String alias : language.aliases) {
        BY_CODE.put(alias, language);
      }
    }
  }

  Language(Language fallback, String locale, String... aliases) {
    this.locale = locale;
    this.aliases = aliases;
    templates = Suppliers.memoize(() -> loadTemplates(fallback));
  }

  private Properties loadTemplates(Language fallback) {
    Properties translations = new Properties(fallback == null ? null : fallback.templates.get());
    String resource = resourcePath();
    try (InputStream stream = Resources.resourceFromJar(resource.substring(1)).read()) {
      if (stream == null) {
        throw new IllegalStateException("Missing " + resource);
      }
      translations.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
      return translations;
    } catch (IOException failure) {
      throw new IllegalStateException("Cannot load " + resource, failure);
    }
  }

  public String resourcePath() {
    return "/i18n/" + locale + ".properties";
  }

  public String locale() {
    return locale;
  }

  public static @Nullable Language byCode(String code) {
    return BY_CODE.get(code.replace('-', '_').toLowerCase(Locale.ROOT));
  }

  public static Language forLocale(String locale) {
    if (locale == null || locale.length() < 2) return ENGLISH;
    String tag = locale.replace('-', '_').toLowerCase(Locale.ROOT);
    Language exact = BY_CODE.get(tag);
    if (exact != null) return exact;
    int separator = tag.indexOf('_');
    if (separator < 0) return ENGLISH;
    Language language = BY_CODE.getOrDefault(tag.substring(0, separator), ENGLISH);
    if (language == GERMAN) {
      String country = Locale.forLanguageTag(tag.replace('_', '-')).getCountry();
      if ("AT".equals(country)) return AUSTRIAN_GERMAN;
      if ("CH".equals(country)) return SWISS_GERMAN;
      return GERMAN;
    }
    if (language != SIMPLIFIED_CHINESE && language != TRADITIONAL_CHINESE) return language;

    Locale chinese = Locale.forLanguageTag(tag.replace('_', '-'));
    if ("Hant".equals(chinese.getScript())) return TRADITIONAL_CHINESE;
    if ("Hans".equals(chinese.getScript())) return SIMPLIFIED_CHINESE;
    switch (chinese.getCountry()) {
      case "TW":
      case "HK":
      case "MO": return TRADITIONAL_CHINESE;
      case "CN":
      case "SG": return SIMPLIFIED_CHINESE;
      default: return BY_CODE.get(chinese.getLanguage()) == TRADITIONAL_CHINESE ? TRADITIONAL_CHINESE : language;
    }
  }

  public String quantity(String key, long count) {
    if (count == 1) return text(key + ".one");
    if (this == FRENCH && count == 0) return text(key + ".zero", count);
    long lastTwo = count % 100;
    if (this == RUSSIAN || this == UKRAINIAN || this == POLISH) {
      long last = count % 10;
      if (this != POLISH && last == 1 && lastTwo != 11) return text(key + ".endingOne", count);
      if (last >= 2 && last <= 4 && (lastTwo < 12 || lastTwo > 14)) return text(key + ".few", count);
    } else if (this == ARABIC) {
      if (count == 2) return text(key + ".two");
      if (lastTwo >= 3 && lastTwo <= 10) return text(key + ".few", count);
    }
    return text(key, count);
  }

  /** Resolve Intave keys per recipient, leaving Minecraft and resource pack translations for the client. */
  public BaseComponent localize(BaseComponent message) {
    return translate(copy(message));
  }

  private static BaseComponent copy(BaseComponent message) {
    // Spigot 1.8 cannot duplicate a TranslatableComponent, even inside another component.
    if (message instanceof TextComponent && message.getExtra() == null) {
      return message.duplicate();
    }
    return ComponentSerializer.parse(ComponentSerializer.toString(message))[0];
  }

  private BaseComponent translate(BaseComponent message) {
    List<BaseComponent> extras = message.getExtra();
    if (extras != null) {
      extras.replaceAll(this::translate);
      message.setExtra(extras);
    }
    if (!(message instanceof TranslatableComponent)) {
      return message;
    }
    TranslatableComponent translation = (TranslatableComponent) message;
    List<BaseComponent> arguments = translation.getWith();
    if (arguments != null) {
      arguments.replaceAll(this::translate);
      translation.setWith(arguments);
    }
    String key = translation.getTranslate();
    if (!key.startsWith(KickReasons.INTAVE_PREFIX)) {
      return translation;
    }

    TextComponent result = new TextComponent("");
    // Older Spigot versions have no BaseComponent.copyFormatting.
    result.setColor(translation.getColorRaw());
    result.setBold(translation.isBoldRaw());
    result.setItalic(translation.isItalicRaw());
    result.setUnderlined(translation.isUnderlinedRaw());
    result.setStrikethrough(translation.isStrikethroughRaw());
    result.setObfuscated(translation.isObfuscatedRaw());
    result.setClickEvent(translation.getClickEvent());
    result.setHoverEvent(translation.getHoverEvent());
    String name = key.substring(KickReasons.INTAVE_PREFIX.length());
    String template = templates.get().getProperty(name, name)
      .replace("{command}", IntavePlugin.command().path())
      .replace("{prefix}", IntavePlugin.prefix()).replace("{color}", IntavePlugin.defaultColor());
    for (BaseComponent part : TextComponent.fromLegacyText(template)) {
      TextComponent text = (TextComponent) part;
      if (arguments != null) {
        insertArguments(text, arguments);
      }
      result.addExtra(text);
    }
    if (extras != null) {
      extras.forEach(result::addExtra);
    }
    return result;
  }

  // Keep each argument as a child of its styled text span so it inherits the surrounding formatting.
  private void insertArguments(TextComponent part, List<BaseComponent> arguments) {
    String value = part.getText();
    Matcher matcher = PLACEHOLDER.matcher(value);
    int start = 0;
    while (matcher.find()) {
      if (!Character.isDigit(matcher.group(1).charAt(0))) {
        continue;
      }
      int index = Integer.parseInt(matcher.group(1));
      if (index >= arguments.size()) {
        continue;
      }
      String preceding = value.substring(start, matcher.start());
      if (start == 0) {
        part.setText(preceding);
      } else if (!preceding.isEmpty()) {
        part.addExtra(preceding);
      }
      part.addExtra(copy(arguments.get(index)));
      start = matcher.end();
    }
    if (start > 0 && start < value.length()) {
      part.addExtra(value.substring(start));
    }
  }

  public String text(String key, Object... args) {
    String template = templates.get().getProperty(key, key);
    if (template.indexOf('{') < 0) return template;
    Matcher matcher = PLACEHOLDER.matcher(template);
    StringBuffer result = new StringBuffer();
    while (matcher.find()) {
      String token = matcher.group(1);
      String value;
      switch (token) {
        case "prefix": value = IntavePlugin.prefix(); break;
        case "command": value = IntavePlugin.command().path(); break;
        case "color": value = IntavePlugin.defaultColor(); break;
        default: value = String.valueOf(args[Integer.parseInt(token)]);
      }
      matcher.appendReplacement(result, Matcher.quoteReplacement(value));
    }
    return matcher.appendTail(result).toString();
  }
}
