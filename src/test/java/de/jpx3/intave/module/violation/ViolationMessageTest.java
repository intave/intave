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

package de.jpx3.intave.module.violation;

import de.jpx3.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.module.violation.placeholder.Placeholders;
import de.jpx3.intave.module.violation.placeholder.UserContext;
import de.jpx3.intave.module.violation.placeholder.ViolationPlaceholderContext;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.i18n.Language;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

final class ViolationMessageTest {
  @Test
  void trustLabelsUseTheViewersLanguageAndKeepTheTargetsColor() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    var world = FakeWorldFactory.createWorld((method, args) -> method.equals("getName") ? "world" : null);
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    var target = UserFactory.createTestUserFor(player, (user, method) -> switch (method) {
      case "protocolVersion" -> 47;
      case "trustFactor" -> TrustFactor.DARK_RED;
      case "latency", "latencyJitter" -> 0;
      default -> null;
    });
    String layout = "{trust} %trust-colored% {trust-color} %trust-color-code%";
    assertEquals("dunkelrot §4dunkelrot §4dunkelrot §4",
      Placeholders.replacePlaceholders(layout, new UserContext(target, Language.GERMAN)));
    assertEquals("深红色 §4深红色 §4深红色 §4",
      Placeholders.replacePlaceholders(layout, new UserContext(target, Language.SIMPLIFIED_CHINESE)));
    assertEquals("darkred §4darkred §4darkred §4", Placeholders.replacePlaceholders(layout, UserContext.createFor(target)));
  }

  @Test
  void allTrustFactorsHaveLabelsInEveryLanguage() {
    for (TrustFactor factor : TrustFactor.values()) {
      String key = "trust." + factor.baseName();
      assertEquals(factor.baseName(), Language.ENGLISH.text(key));
      for (Language language : Language.values()) {
        assertNotEquals(key, language.text(key), language.name());
      }
    }
  }

  @Test
  void onlyTheMessageChangesForEachRecipientAndCommandsUseEnglish() {
    var violation = Violation.builderFor(Protocol.class).forPlayer(FakePlayerFactory.createPlayer())
      .withTranslatedMessage("violation.delayed", 3).withDetails("delays 3 movement packets")
      .withPlaceholder("extra", "delays 3 movement packets").withVL(2).build();
    String layout = "{check} {message} %message% {details} {extra} +{vladded}";
    String unchanged = " (delays 3 movement packets) delays 3 movement packets +2.00";
    var german = new ViolationPlaceholderContext("Protocol", violation.messageFor(Language.GERMAN), violation.details(), 1, 3);
    assertEquals("Protocol verzögert 3-Move-Pakete verzögert 3-Move-Pakete" + unchanged,
      Placeholders.replacePlaceholders(layout, violation.placeholder().merge(german)));
    var context = new ViolationPlaceholderContext("Protocol", violation.message(), violation.details(), 1, 3);
    assertEquals("Protocol delays 3 movement packets delays 3 movement packets" + unchanged,
      Placeholders.replacePlaceholders(layout, violation.placeholder().merge(context)));
    assertEquals("warn delays 3 movement packets", Placeholders.replacePlaceholders("warn %message%", context));
    assertEquals("delays 3 movement packets", violation.message());
  }

  @Test
  void germanMovementMessagesUseShortPastTense() {
    assertEquals("bewegte sich falsch", Language.GERMAN.text("violation.movement"));
    assertEquals("lief in stone", Language.GERMAN.text("violation.block", "stone"));
  }

  @Test
  void ongoingPlacementUsesPresentTenseEverywhere() {
    var pattern = Violation.builderFor(Protocol.class).forPlayer(FakePlayerFactory.createPlayer())
      .withTranslatedMessage("violation.scaffold").build();
    assertEquals("places blocks suspiciously", pattern.messageFor(Language.ENGLISH));
    assertEquals("setzt Blöcke seltsam", pattern.messageFor(Language.GERMAN));
    assertEquals("странно ставит блоки", pattern.messageFor(Language.RUSSIAN));
    assertEquals("дивно ставить блоки", pattern.messageFor(Language.UKRAINIAN));
    assertEquals("يضع الكتل بطريقة مريبة", pattern.messageFor(Language.ARABIC));
    assertEquals("方块放置模式可疑", pattern.messageFor(Language.SIMPLIFIED_CHINESE));
    assertEquals("方塊放置模式可疑", pattern.messageFor(Language.TRADITIONAL_CHINESE));
    assertEquals("places blocks suspiciously", pattern.message());
    assertEquals("placed a block incorrectly", Language.ENGLISH.text("violation.placementError"));
    assertEquals("setzte Block falsch", Language.GERMAN.text("violation.placementError"));
  }

  @Test
  void keepsDynamicValuesAndLeavesLiteralMessagesAlone() {
    var player = FakePlayerFactory.createPlayer();
    var block = Violation.builderFor(Protocol.class).forPlayer(player)
      .withTranslatedMessage("violation.block.emulatedAltered", "stone").build();
    assertEquals("moved into emulated altered stone block", block.message());
    assertEquals("lief in stone (simuliert, geändert)",
      block.messageFor(Language.GERMAN));
    var reach = Violation.builderFor(Protocol.class).forPlayer(player)
      .withTranslatedMessage("violation.reachAnEstimated", "enderman").build();
    assertEquals("attacked an enderman from too far away  (estimated)", reach.message());
    assertEquals("griff enderman außer Reichweite an (geschätzt)",
      reach.messageFor(Language.GERMAN));
    String custom = "violation.movement {0}";
    var literal = Violation.builderFor(Protocol.class).forPlayer(player).withMessage(custom).build();
    for (Language language : Language.values()) {
      assertEquals(custom, literal.messageFor(language));
    }
  }

  @Test
  void everyEnglishMessageResolvesInEveryLanguage() throws IOException {
    Properties english = new Properties();
    try (var stream = getClass().getResourceAsStream(Language.ENGLISH.resourcePath())) {
      assertNotNull(stream);
      english.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }
    var player = FakePlayerFactory.createPlayer();
    for (String key : english.stringPropertyNames()) {
      if (!key.startsWith("violation.")) continue;
      var violation = Violation.builderFor(Protocol.class).forPlayer(player).withTranslatedMessage(key, "sample_type").build();
      String message = english.getProperty(key).replace("{0}", "sample_type");
      assertEquals(message, violation.message(), key);
      for (Language language : Language.values()) {
        String translated = violation.messageFor(language);
        String label = language + "/" + key;
        assertEquals(language.text(key, "sample_type"), translated, label);
        assertFalse(translated.isBlank(), label);
        assertEquals(message.contains("sample_type"), translated.contains("sample_type"), label);
        if (language != Language.ENGLISH) assertNotEquals(message, translated, label);
      }
    }
  }
}
