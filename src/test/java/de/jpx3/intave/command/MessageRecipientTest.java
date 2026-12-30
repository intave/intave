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

package de.jpx3.intave.command;

import ac.intave.cloud.protocol.packets.player.KickReasons;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.command.stages.BaseStage;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.i18n.MessageRecipient;
import de.jpx3.intave.module.tracker.player.SettingsTracker;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableClientSettingsPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.storage.PlaytimeStorage;
import de.jpx3.intave.user.i18n.DurationTranslator;
import org.bukkit.ChatColor;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static de.jpx3.intave.user.permission.IntavePermissions.*;
import static org.junit.jupiter.api.Assertions.*;

final class MessageRecipientTest {
  @Test
  void translationFilesUseLanguageAndRegionCodes() {
    Pattern path = Pattern.compile("/i18n/([a-z]{2,3}_[A-Z]{2})\\.properties");
    for (Language language : Language.values()) {
      var file = path.matcher(language.resourcePath());
      assertTrue(file.matches(), language.resourcePath());
      assertSame(language, Language.forLocale(file.group(1)), language.resourcePath());
    }
  }

  @Test
  void intaveComponentsUseTheSameLocaleAndPlaceholdersAsText() {
    for (Language language : Language.values()) {
      for (String key : List.of("ban.kick", "command.usage", "alerts.on", "list.or", "debug.sort")) {
        String expected = language.text(key, "Alice", "Bob");
        var message = KickReasons.intave(key, "Alice", "Bob");
        assertEquals(ChatColor.stripColor(expected), language.localize(message).toPlainText(), language + "/" + key);
      }
    }
  }

  @Test
  void translationsPreserveEveryMessageAndItsArguments() throws IOException {
    Properties english = load(Language.ENGLISH);
    var extraForms = EnumSet.of(Language.RUSSIAN, Language.UKRAINIAN, Language.ARABIC, Language.POLISH, Language.FRENCH);
    Pattern arguments = Pattern.compile("\\{(?:prefix|command|\\d+)}");
    for (Language language : Language.values()) {
      if (language == Language.ENGLISH) continue;
      Properties expected = new Properties();
      expected.putAll(english);
      if (extraForms.contains(language)) {
        for (String key : english.stringPropertyNames()) {
          if (!key.endsWith(".one")) continue;
          String base = key.substring(0, key.length() - 4);
          expected.setProperty(base + (language == Language.FRENCH ? ".zero" : ".few"), english.getProperty(base));
          if (language == Language.ARABIC) {
            expected.setProperty(base + ".two", english.getProperty(key));
          } else if (language == Language.RUSSIAN || language == Language.UKRAINIAN) {
            expected.setProperty(base + ".endingOne", english.getProperty(base));
          }
        }
      }
      Properties translated = load(language);
      assertEquals(expected.stringPropertyNames(), translated.stringPropertyNames(), language.name());
      for (String key : expected.stringPropertyNames()) {
        String value = translated.getProperty(key);
        assertFalse(value.isBlank(), language + "/" + key);
        assertEquals(arguments.matcher(expected.getProperty(key)).results().map(MatchResult::group).sorted().toList(),
          arguments.matcher(value).results().map(MatchResult::group).sorted().toList(), language + "/" + key);
      }
    }
  }

  @Test
  void matchesMinecraftGermanDialectsAndTheirAliases() {
    assertSame(Language.AUSTRIAN_GERMAN, Language.forLocale("DE-at"));
    assertSame(Language.AUSTRIAN_GERMAN, Language.forLocale("de_Latn_AT"));
    assertSame(Language.SWISS_GERMAN, Language.forLocale("de-CH"));
    assertSame(Language.SWISS_GERMAN, Language.forLocale("gsw_CH"));
    assertSame(Language.FRANCONIAN, Language.forLocale("FRA-DE"));
    assertSame(Language.FRANCONIAN, Language.forLocale("vmf_DE"));
    assertSame(Language.KOELSCH, Language.forLocale("ksh_DE"));
    assertSame(Language.LOW_GERMAN, Language.forLocale("nds"));
    assertSame(Language.LOW_GERMAN, Language.forLocale("nds_DE"));
    assertSame(Language.UPPER_SAXON, Language.forLocale("sxu-DE"));
  }

  @Test
  void dialectsWithoutTheirOwnTranslationUseTheParentLanguage() {
    for (String locale : List.of("de_DE", "de-Latn-BE", "swg", "pfl", "qhs_de")) {
      assertSame(Language.GERMAN, Language.forLocale(locale), locale);
    }
    assertSame(Language.RUSSIAN, Language.forLocale("ru_KZ"));
    assertSame(Language.UKRAINIAN, Language.forLocale("uk-Cyrl-CA"));
    assertSame(Language.ARABIC, Language.forLocale("arz_EG"));
    assertSame(Language.ARABIC, Language.forLocale("ary"));
    assertSame(Language.SIMPLIFIED_CHINESE, Language.forLocale("cmn_CN"));
    assertSame(Language.TRADITIONAL_CHINESE, Language.forLocale("cmn-TW"));
    assertSame(Language.TRADITIONAL_CHINESE, Language.forLocale("lzh"));
    assertSame(Language.TRADITIONAL_CHINESE, Language.forLocale("yue"));
    assertSame(Language.SIMPLIFIED_CHINESE, Language.forLocale("yue-Hans-HK"));
    for (String locale : List.of("fr", "fr_FR", "FR-ca", "fr_CH", "fra", "fra_FR", "fre_BE")) {
      assertSame(Language.FRENCH, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("got_de", "ba_ru", "en_IN", "zz_ZZ")) {
      assertSame(Language.ENGLISH, Language.forLocale(locale), locale);
    }
  }

  @Test
  void matchesRegionalVariantsAndLanguageAliases() {
    for (String locale : List.of("es", "es_es", "ES-MX", "spa")) {
      assertSame(Language.SPANISH, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("bn", "bn_IN", "ben")) {
      assertSame(Language.BENGALI, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("pt", "pt-PT", "por")) {
      assertSame(Language.PORTUGUESE, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("id", "in_ID", "ind")) {
      assertSame(Language.INDONESIAN, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("ur", "ur-IN", "urd")) {
      assertSame(Language.URDU, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("fa", "fa_ir", "FA-IR", "fa-Arab-IR", "fa_AF", "fas", "per", "pes_IR")) {
      assertSame(Language.PERSIAN, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("ja", "JA-jp", "jpn")) {
      assertSame(Language.JAPANESE, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("pcm", "PCM-ng", "pcm_Latn_NG")) {
      assertSame(Language.NIGERIAN_PIDGIN, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("mr", "mr-Deva-IN", "mar")) {
      assertSame(Language.MARATHI, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("vi", "vi-VN", "vie")) {
      assertSame(Language.VIETNAMESE, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("te", "te-IN", "tel")) {
      assertSame(Language.TELUGU, Language.forLocale(locale), locale);
    }
  }

  @Test
  void matchesLanguageTagsAndRespectsExplicitChineseScripts() {
    assertSame(Language.HINDI, Language.forLocale("HI-in"));
    assertSame(Language.TAMIL, Language.forLocale("ta_LK"));
    assertSame(Language.KANNADA, Language.forLocale("kn_IN"));
    assertSame(Language.POLISH, Language.forLocale("pl-PL"));
    for (String locale : List.of("bar", "bar_DE", "BAR-de")) {
      assertSame(Language.BAVARIAN, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("fi", "fi_FI", "FI-fi", "fin")) {
      assertSame(Language.FINNISH, Language.forLocale(locale), locale);
    }
    assertSame(Language.RUSSIAN, Language.forLocale("ru_RU"));
    assertSame(Language.UKRAINIAN, Language.forLocale("UK-ua"));
    assertSame(Language.ARABIC, Language.forLocale("ar_SA"));
    assertSame(Language.ARABIC, Language.forLocale("ar-eg"));
    for (String locale : List.of("zh", "zh_cn", "ZH-SG", "zh_Hans_TW")) {
      assertSame(Language.SIMPLIFIED_CHINESE, Language.forLocale(locale), locale);
    }
    for (String locale : List.of("zh_tw", "ZH-HK", "zh_MO", "zh-Hant-CN", "zh_hant")) {
      assertSame(Language.TRADITIONAL_CHINESE, Language.forLocale(locale), locale);
    }
  }

  @Test
  void remainingTimeRoundsUpAndOmitsEmptyUnits() {
    assertEquals("10 minutes and 25 seconds", DurationTranslator.remaining(624_001, Language.ENGLISH));
    assertEquals("one minute", DurationTranslator.remaining(60_000, Language.ENGLISH));
    assertEquals("one second", DurationTranslator.remaining(1, Language.ENGLISH));
    assertEquals("0 seconds", DurationTranslator.remaining(-1, Language.ENGLISH));
    assertEquals("one day, 2 hours and 3 seconds", DurationTranslator.remaining(93_603_000, Language.ENGLISH));
    assertEquals("eine Minute und eine Sekunde", DurationTranslator.remaining(61_000, Language.GERMAN));
    assertEquals("22 секунды", DurationTranslator.remaining(22_000, Language.RUSSIAN));
    assertEquals("10分25秒", DurationTranslator.remaining(625_000, Language.JAPANESE));
  }

  @Test
  void formatsFrenchAndPolishTimeQuantities() {
    assertEquals("0 minute", DurationTranslator.translateMinutes(0, Language.FRENCH));
    assertEquals("une heure et 2 minutes", DurationTranslator.translateMinutes(62 * 60_000, Language.FRENCH));
    assertEquals("il y a un jour", DurationTranslator.ago(86_400_000, Language.FRENCH, true));
    assertEquals("1 godzina i 2 minuty", DurationTranslator.translateMinutes(62 * 60_000, Language.POLISH));
    assertEquals("minutę temu", DurationTranslator.ago(60_000, Language.POLISH, true));
    assertEquals("12 minut temu", DurationTranslator.ago(12 * 60_000, Language.POLISH, true));
    assertEquals("21 minut temu", DurationTranslator.ago(21 * 60_000, Language.POLISH, true));
    assertEquals("22 minuty temu", DurationTranslator.ago(22 * 60_000, Language.POLISH, true));
  }

  @Test
  void formatsTimeInTheRecipientsLanguage() {
    assertEquals("1時間2分", DurationTranslator.translateMinutes(62 * 60_000, Language.JAPANESE));
    assertEquals("2 minit ago", DurationTranslator.ago(120_000, Language.NIGERIAN_PIDGIN, true));
    assertEquals("एक तास आणि 2 मिनिटे", DurationTranslator.translateMinutes(62 * 60_000, Language.MARATHI));
    assertEquals("1 giờ 2 phút", DurationTranslator.translateMinutes(62 * 60_000, Language.VIETNAMESE));
    assertEquals("2 గంటల క్రితం", DurationTranslator.ago(7_200_000, Language.TELUGU, true));
    assertEquals("una hora y 2 minutos", DurationTranslator.translateMinutes(62 * 60_000, Language.SPANISH));
    assertEquals("এক মিনিট আগে", DurationTranslator.ago(60_000, Language.BENGALI, true));
    assertEquals("há 2 dias", DurationTranslator.ago(2 * 86_400_000, Language.PORTUGUESE, true));
    assertEquals("satu jam dan 2 menit", DurationTranslator.translateMinutes(62 * 60_000, Language.INDONESIAN));
    assertEquals("2 گھنٹے پہلے", DurationTranslator.ago(7_200_000, Language.URDU, true));
    assertEquals("یک ساعت و 2 دقیقه", DurationTranslator.translateMinutes(62 * 60_000, Language.PERSIAN));
    assertEquals("2 ساعت پیش", DurationTranslator.ago(7_200_000, Language.PERSIAN, true));
    assertEquals("एक मिनट पहले", DurationTranslator.ago(60_000, Language.HINDI, true));
    assertEquals("2 நிமிடங்களுக்கு முன்பு", DurationTranslator.ago(120_000, Language.TAMIL, true));
    assertEquals("2 ಗಂಟೆಗಳ ಹಿಂದೆ", DurationTranslator.ago(7_200_000, Language.KANNADA, true));
    assertEquals("a Stund und 2 Minutn", DurationTranslator.translateMinutes(62 * 60_000, Language.BAVARIAN));
    assertEquals("vor am Dog", DurationTranslator.ago(86_400_000, Language.BAVARIAN, true));
    assertEquals("yksi tunti ja 2 minuuttia", DurationTranslator.translateMinutes(62 * 60_000, Language.FINNISH));
    assertEquals("päivä sitten", DurationTranslator.ago(86_400_000, Language.FINNISH, true));
    assertEquals("2 minuuttia sitten", DurationTranslator.ago(2 * 60_000, Language.FINNISH, true));
    assertEquals("2 минуты назад", DurationTranslator.ago(2 * 60_000, Language.RUSSIAN, true));
    assertEquals("12 минут назад", DurationTranslator.ago(12 * 60_000, Language.RUSSIAN, true));
    assertEquals("21 минуту назад", DurationTranslator.ago(21 * 60_000, Language.RUSSIAN, true));
    assertEquals("22 хвилини тому", DurationTranslator.ago(22 * 60_000, Language.UKRAINIAN, true));
    assertEquals("11 хвилин тому", DurationTranslator.ago(11 * 60_000, Language.UKRAINIAN, true));
    assertEquals("منذ ساعتين", DurationTranslator.ago(7_200_000, Language.ARABIC, true));
    assertEquals("منذ 3 ساعات", DurationTranslator.ago(10_800_000, Language.ARABIC, true));
    assertEquals("منذ 12 ساعة", DurationTranslator.ago(43_200_000, Language.ARABIC, true));
    assertEquals("1 小时 5 分钟", DurationTranslator.translateMinutes(65 * 60_000, Language.SIMPLIFIED_CHINESE));
    assertEquals("1 小時 5 分鐘", DurationTranslator.translateMinutes(65 * 60_000, Language.TRADITIONAL_CHINESE));
  }

  private Properties load(Language language) throws IOException {
    Properties messages = new Properties();
    try (var stream = Resources.resourceFromJar(language.resourcePath().substring(1)).read()) {
      assertNotNull(stream);
      messages.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }
    return messages;
  }

  @Test
  void formattingPreservesInsertedValuesAndUsesEnglishForUnsupportedLocales() {
    assertSame(Language.GERMAN, Language.forLocale("de"));
    for (String locale : new String[]{null, "", "default", "barley", "en_US", "zz_zz"}) {
      assertSame(Language.ENGLISH, Language.forLocale(locale));
    }
    String value = "C:\\logs\\$1{prefix}{1}.ptr";
    assertTrue(Language.GERMAN.text("record.saved", value).endsWith(value));
    assertEquals("eine Stunde und 2 Minuten", DurationTranslator.translateMinutes(62 * 60_000, Language.GERMAN));
    assertEquals("vor einem Tag", DurationTranslator.ago(86_400_000, Language.GERMAN, true));
  }

  @Test
  void commandFeedbackUsesLatestClientSettingsAndLeavesConsoleInEnglish() {
    var metadata = new MetadataBundle(null, null);
    var channels = EnumSet.noneOf(MessageChannel.class);
    List<String> chat = new ArrayList<>();
    UUID id = UUID.randomUUID();
    var permissions = Set.of(ALERT_RECEIVE, COMMAND_VIOLATIONS, COMMAND_CORRECTIONS, COMMAND_INFO);
    Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getUniqueId" -> id;
        case "getName" -> "Target";
        case "getEntityId" -> 43191;
        case "hasPermission" -> permissions.contains(args[0]);
        default -> throw new AssertionError(method);
      });
    User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "player" -> player;
        case "meta" -> metadata;
        case "protocolVersion" -> 768;
        case "latency", "latencyJitter" -> 0;
        case "trustFactor" -> TrustFactor.DARK_RED;
        case "storageOf" -> new PlaytimeStorage();
        case "sendTranslatedMessage", "translation", "language" -> InvocationHandler.invokeDefault(proxy, method, args);
        case "sendMessage" -> chat.add(ChatColor.stripColor((String) args[0]));
        case "receives" -> channels.contains(args[0]);
        case "toggleReceive" -> {
          if (!channels.remove(args[0])) channels.add((MessageChannel) args[0]);
          yield null;
        }
        case "removeChannelConstraint", "unregister" -> null;
        default -> throw new AssertionError(method);
      });
    UserRepository.manuallyRegisterUser(player, user);
    try {
      var commands = BaseStage.singletonInstance();
      var tracker = new SettingsTracker();
      MutableClientSettingsPacket packet = WirePackets.createPlayPacket(PacketType.Client.SETTINGS, 768);
      packet.setLocale("de_DE");
      tracker.receiveClientOptions(user, packet);
      commands.execute(player, "verbose");
      assertTrue(chat.remove(0).endsWith("Verbose ist für alle Spieler aktiv."));
      commands.execute(player, "corrects");
      assertTrue(chat.remove(0).endsWith("Korrekturen für alle Spieler werden angezeigt."));
      assertTrue(channels.contains(MessageChannel.CORRECTIONS));
      commands.execute(player, "corrects");
      assertTrue(chat.remove(0).endsWith("Korrekturmeldungen deaktiviert."));
      assertFalse(channels.contains(MessageChannel.CORRECTIONS));
      assertTrue(channels.contains(MessageChannel.VIOLATION_FINE));
      commands.execute(player, "alerts");
      assertTrue(chat.remove(0).endsWith("Alerts aktiviert."));
      commands.execute(player, "info");
      assertTrue(chat.remove(0).endsWith("Verwendung: /intave info <Spieler>"));
      assertTrue(TypeTranslators.tryTranslate(player, BaseStage.DebugType.class, "abc", "").toString()
        .startsWith("Unbekannter Wert „abc“"));
      commands.execute(player, "debug");
      assertTrue(chat.remove(0).contains("keine Berechtigung"));
      commands.execute(player, "");
      assertTrue(chat.stream().anyMatch(line -> line.contains("alerts: Alerts ein- oder ausschalten")));
      chat.clear();

      ConsoleCommandSender console = (ConsoleCommandSender) Proxy.newProxyInstance(
        ConsoleCommandSender.class.getClassLoader(), new Class<?>[]{ConsoleCommandSender.class},
        (proxy, method, args) -> {
          assertEquals("sendMessage", method.getName());
          return chat.add((String) args[0]);
        });
      commands.execute(console, "info");
      assertTrue(chat.remove(0).endsWith("Usage: /intave info <player>"));

      commands.showLiveInfo(user, player);
      assertTrue(chat.contains("Vertrauensstufe: dunkelrot"));
      chat.clear();
      commands.showLiveInfo(MessageRecipient.of(console), player);
      assertTrue(chat.contains("§7Trust: §4darkred"));
      chat.clear();

      var reports = new CommandStage(null, "/reports") {
        @SubCommand(selectors = "joins", permission = COMMAND_INFO)
        public void joins(MessageRecipient sender, Integer count) {
          sender.sendTranslatedMessage("info.joins", count);
        }
      };
      reports.execute(player, "joins 3");
      reports.execute(console, "joins 3");
      assertEquals("Joins insgesamt: 3", chat.remove(0));
      assertEquals("Joins: 3", ChatColor.stripColor(chat.remove(0)));
      reports.execute(player, "joins abc");
      assertTrue(chat.remove(0).contains("keine gültige ganze Zahl"));

      Map<String, String> expected = Map.ofEntries(
        Map.entry("bar", "So oft scho do: 3"),
        Map.entry("de_at", "So oft scho dabei: 3"),
        Map.entry("de_ch", "So oft debii gsi: 3"),
        Map.entry("ksh", "Su off ald he jewäse: 3"),
        Map.entry("fra_de", "Su ofd scho dou: 3"),
        Map.entry("nds_de", "So faken dorbi wesen: 3"),
        Map.entry("sxu", "So ofd schon da gewesn: 3"),
        Map.entry("fr_ca", "Connexions : 3"),
        Map.entry("es_mx", "Conexiones: 3"),
        Map.entry("bn_in", "মোট সংযোগ: 3"),
        Map.entry("pt_br", "Entradas: 3"),
        Map.entry("id_id", "Jumlah masuk: 3"),
        Map.entry("ur_pk", "کل شمولیتیں: 3"),
        Map.entry("fa_ir", "تعداد ورودها: 3"),
        Map.entry("ja_jp", "参加回数：3"),
        Map.entry("pcm_ng", "Times wey player don join: 3"),
        Map.entry("mr_in", "प्रवेशांची संख्या: 3"),
        Map.entry("vi_vn", "Số lần tham gia: 3"),
        Map.entry("te_in", "చేరిన సార్లు: 3"),
        Map.entry("pl_pl", "Liczba dołączeń: 3"),
        Map.entry("hi_in", "कुल कनेक्शन: 3"),
        Map.entry("ta_in", "இணைந்த முறைகள்: 3"),
        Map.entry("kn_in", "ಸೇರಿದ ಬಾರಿ: 3"),
        Map.entry("arz", "مرات الدخول: 3"),
        Map.entry("fi_fi", "Kirjautumiskerrat: 3"),
        Map.entry("ru_ru", "Входов на сервер: 3"),
        Map.entry("uk_ua", "Входів на сервер: 3"),
        Map.entry("ar_sa", "مرات الدخول: 3"),
        Map.entry("zh_cn", "登录次数：3"),
        Map.entry("zh_tw", "登入次數：3")
      );
      expected.forEach((locale, message) -> {
        packet.setLocale(locale);
        tracker.receiveClientOptions(user, packet);
        reports.execute(player, "joins 3");
        assertEquals(message, chat.remove(0), locale);
        reports.execute(console, "joins 3");
        assertEquals("Joins: 3", ChatColor.stripColor(chat.remove(0)));
      });

      packet.setLocale("en_gb");
      tracker.receiveClientOptions(user, packet);
      commands.execute(player, "verbose");
      assertTrue(chat.remove(0).endsWith("You are no longer receiving fine violation output"));
      assertFalse(channels.contains(MessageChannel.VIOLATION_FINE));
    } finally {
      UserRepository.unregisterUser(player);
    }
  }
}
