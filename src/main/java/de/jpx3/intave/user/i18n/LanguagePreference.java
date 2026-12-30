package de.jpx3.intave.user.i18n;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.jpx3.intave.annotate.Nullable;

public final class LanguagePreference {
  public static final String STORE_KEY = "intave:preferred_language";
  private final @Nullable Language language;

  public LanguagePreference(@Nullable Language language) {
    this.language = language;
  }

  public boolean automatic() {
    return language == null;
  }

  public Language resolve(String clientLocale) {
    return automatic() ? Language.forLocale(clientLocale) : language;
  }

  public String display(String clientLocale) {
    return resolve(clientLocale).text(automatic() ? "language.automatic" : "language.current");
  }

  public JsonObject toJson() {
    JsonObject value = new JsonObject();
    if (!automatic()) {
      value.addProperty("locale", language.locale());
    }
    return value;
  }

  public static LanguagePreference fromJson(@Nullable JsonObject value) {
    JsonElement locale = value == null ? null : value.get("locale");
    if (locale != null && locale.isJsonPrimitive() && locale.getAsJsonPrimitive().isString()) {
      return new LanguagePreference(Language.byCode(locale.getAsString()));
    }
    return new LanguagePreference(null);
  }
}
