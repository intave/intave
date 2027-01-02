/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.mitigate.combat;

import ac.intave.access.event.CorrectionType;
import ac.intave.access.player.trust.TrustFactor;
import com.google.common.base.Function;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.module.correction.CorrectionListener;
import de.jpx3.intave.module.correction.CorrectionProcessor;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.mitigate.MitigationConfig;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageModifier;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static de.jpx3.intave.codec.JsonStreamCodecs.decodeFromString;
import static de.jpx3.intave.codec.JsonStreamCodecs.encodeToString;
import static de.jpx3.intave.module.mitigate.MitigationRequirement.BUKKIT_REQUIRED;
import static de.jpx3.intave.module.mitigate.combat.DamageReductionSettings.JSON_CODEC;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.ARM_ANIMATION;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_VELOCITY;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK;
import static org.bukkit.event.entity.EntityDamageEvent.DamageCause.PROJECTILE;
import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.ARMOR;
import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BASE;
import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BLOCKING;
import static org.junit.jupiter.api.Assertions.*;

final class CombatMitigationTest {
  private NativeFeedbackTestSupport feedback;
  private World world;
  private User owner;
  private User opponent;
  private TrustFactor trust = TrustFactor.YELLOW;
  private int cooldown = 20;
  private final List<String> corrections = new ArrayList<>();

  @BeforeEach
  void setUp() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    feedback.register(new CorrectionProcessor(corrections::add));
    world = FakeWorldFactory.createWorld((name, args) -> null);
    owner = user(11, 47);
    opponent = user(12, 773);
    UserRepository.manuallyRegisterUser(opponent.player(), opponent);
  }

  @AfterEach
  void tearDown() throws Exception {
    UserRepository.unregisterUser(opponent.player());
    feedback.close();
  }

  @Test
  void everyLegacyStrategyHasAJsonExampleWithItsOriginalDuration() {
    var examples = JsonParser.parseString(Resources.resourceFromJarOrTestBuild("mitigations/legacy-settings.json")
      .readAsString()).getAsJsonObject();
    var nerfers = owner.meta().punishment().allNerfers();
    assertEquals(nerfers.size(), examples.size());
    for (var nerfer : nerfers) {
      var json = examples.get(nerfer.name());
      assertNotNull(json, nerfer.name());
      StreamCodec<JsonReader, JsonWriter, ? extends CombatSettings> codec = switch (nerfer.strategy()) {
        case CANCEL, SHORT_CANCEL, HT_SPOOF, GARBAGE_HITS -> AttackCancellationSettings.JSON_CODEC;
        case CANCEL_FIRST_HIT -> FirstHitSettings.JSON_CODEC;
        case CRITICALS, DMG_HIGH, DMG_MEDIUM, DMG_LIGHT -> DamageReductionSettings.JSON_CODEC;
        case DMG_ARMOR, DMG_ARMOR_INEFFECTIVE, BLOCKING -> ProtectionSettings.JSON_CODEC;
        case HT_LIGHT -> HurtTimeSettings.JSON_CODEC;
        case APPLY_LESS_KNOCKBACK, RECEIVE_MORE_KNOCKBACK -> KnockbackSettings.JSON_CODEC;
        case BURN_LONGER -> BurnLongerSettings.JSON_CODEC;
        default -> throw new AssertionError(nerfer.strategy());
      };
      settings(codec, json.toString(), nerfer.defaultDuration());
    }
  }

  @Test
  void settingsPreserveDurationsAndDoNotActivateLegacyNerfers() {
    var cancel = new CancelAttackMitigation(owner);
    var first = new CancelFirstHitMitigation(owner);
    var hurt = new HurtTimeMitigation(owner);
    var fire = new BurnLongerMitigation(owner);
    var protection = new ProtectionMitigation(owner);
    var knockback = new KnockbackMitigation(owner);
    cancel.enable(settings(AttackCancellationSettings.JSON_CODEC, "{}", 5_000));
    first.enable(settings(FirstHitSettings.JSON_CODEC, "{}", 60_000));
    hurt.enable(settings(HurtTimeSettings.JSON_CODEC, "{}", 80_000));
    fire.enable(settings(BurnLongerSettings.JSON_CODEC, "{}", 120_000));
    protection.enable(settings(ProtectionSettings.JSON_CODEC, "{}", 80_000));
    knockback.enable(settings(KnockbackSettings.JSON_CODEC, "{\"received\":{}}", 80_000));
    for (var mitigation : List.<CombatMitigation<?>>of(cancel, first, hurt, fire, protection, knockback)) {
      assertEquals(mitigation == first ? Set.of() : Set.of(BUKKIT_REQUIRED), mitigation.requirementSet());
      assertTrue(mitigation.isEnabled());
      mitigation.disable();
      assertFalse(mitigation.isEnabled());
    }
    assertTrue(owner.meta().punishment().activeNerfers().isEmpty());
  }

  private static <T extends CombatSettings> T settings(StreamCodec<JsonReader, JsonWriter, T> codec, String json, long duration) {
    var settings = decodeFromString(codec, json);
    var encoded = encodeToString(codec, settings);
    var decoded = decodeFromString(codec, encoded);
    assertEquals(encoded, encodeToString(codec, decoded));
    assertEquals(duration, decoded.durationMillis());
    return decoded;
  }

  @Test
  void onlyTheOwnersEligibleAttacksAreCorrectedAndVetoesPreserveDamage() throws Exception {
    var reduction = new DamageReductionMitigation(owner);
    var hit = attack(owner, opponent);
    reduction.onAttack(hit);
    assertTrue(corrections.isEmpty());
    reduction.enable(DamageReductionSettings.builder().source(Timer.class).maximumDamage(3.25).build());
    reduction.onAttack(attack(opponent, owner));
    reduction.onAttack(new EntityDamageByEntityEvent(owner.player(), opponent.player(), PROJECTILE, null, 8));
    trust = TrustFactor.RED;
    reduction.onAttack(hit);
    assertTrue(corrections.isEmpty());
    trust = TrustFactor.YELLOW;
    var requests = new ArrayList<CorrectionType>();
    try (var listener = new CorrectionListener(feedback, event -> {
      assertEquals("timer", event.checkName());
      requests.add(event.type());
      event.setCancelled(true);
    })) {
      reduction.onAttack(hit);
    }
    assertEquals(List.of(CorrectionType.DAMAGE_REDUCTION), requests);
    assertEquals(8, hit.getDamage());
    reduction.onAttack(hit);
    assertEquals(3.25, hit.getDamage());
    assertTrue(corrections.getFirst().endsWith("timer DAMAGE_REDUCTION dmg/reduction"));

    var cancel = new CancelAttackMitigation(owner);
    cancel.enable(settings(AttackCancellationSettings.JSON_CODEC, "{\"durationMillis\":500}", 500));
    cancel.onAttack(hit);
    assertTrue(hit.isCancelled());
    reduction.enable(new DamageReductionSettings(1));
    reduction.onAttack(hit);
    assertEquals(3.25, hit.getDamage());
    assertTrue(corrections.getLast().endsWith("mitigation ATTACK_PREVENTION cancel"));
    cancel.disable();
    var next = attack(owner, opponent);
    cancel.onAttack(next);
    assertFalse(next.isCancelled());
  }

  @Test
  void damageSettingsCanBeReplacedWithoutIncreasingWeakerHits() {
    var reduction = new DamageReductionMitigation(owner);
    assertEquals(Set.of(BUKKIT_REQUIRED), reduction.requirementSet());
    reduction.enable(new DamageReductionSettings(3.75));
    var hit = attack(owner, opponent);
    reduction.onAttack(hit);
    assertEquals(3.75, hit.getDamage());
    var weak = new EntityDamageByEntityEvent(owner.player(), opponent.player(), ENTITY_ATTACK, null, 2);
    reduction.onAttack(weak);
    assertEquals(2, weak.getDamage());
    assertEquals(1, corrections.size());
    reduction.enable(DamageReductionSettings.builder().multiplier(0.75).subtract(1).build());
    var scaled = attack(owner, opponent);
    reduction.onAttack(scaled);
    assertEquals(5, scaled.getDamage());
    reduction.enable(DamageReductionSettings.builder().subtract(10).build());
    reduction.onAttack(scaled);
    assertEquals(0, scaled.getDamage());
    reduction.disable();
    reduction.onAttack(hit);
    assertEquals(3.75, hit.getDamage());
    assertTrue(owner.meta().punishment().activeNerfers().isEmpty());
  }

  @Test
  void jsonPreservesSourceAndDefaultsForFixedAndConfigurableMitigations() {
    var config = new MitigationConfig(Timer.class);
    String sourceJson = encodeToString(MitigationConfig.JSON_CODEC, config);
    assertEquals("{\"source\":\"timer\"}", sourceJson);
    assertEquals(Timer.class, decodeFromString(MitigationConfig.JSON_CODEC, sourceJson).source());
    assertNull(decodeFromString(MitigationConfig.JSON_CODEC, "{}").source());

    var reduction = new DamageReductionMitigation(owner);
    var cap = decodeFromString(JSON_CODEC, "{\"maximumDamage\":3.75,\"source\":\"timer\"}");
    reduction.enable(decodeFromString(JSON_CODEC, encodeToString(JSON_CODEC, cap)));
    var hit = attack(owner, opponent);
    reduction.onAttack(hit);
    assertEquals(3.75, hit.getDamage());
    assertTrue(corrections.getFirst().endsWith("timer DAMAGE_REDUCTION dmg/reduction"));
    reduction.enable(decodeFromString(JSON_CODEC, "{}"));
    var unchanged = attack(owner, opponent);
    reduction.onAttack(unchanged);
    assertEquals(8, unchanged.getDamage());
    assertEquals(1, corrections.size());
  }

  @Test
  void invalidJsonAndUnknownRulesCannotReplaceAnActiveSetting() {
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(JSON_CODEC, "{\"formula\":null}"));
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(JSON_CODEC, "{\"source\":\"unknown\"}"));
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(JSON_CODEC, "{\"multiplier\":-1}"));
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(JSON_CODEC, "{\"subtract\":\"NaN\"}"));
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(JSON_CODEC, "{\"minimumDamage\":4,\"maximumDamage\":2}"));
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(JSON_CODEC, "{\"conditions\":[null]}"));
    var reduction = new DamageReductionMitigation(owner);
    reduction.enable(new DamageReductionSettings(3));
    assertThrows(IllegalArgumentException.class, () -> reduction.enable(decodeFromString(JSON_CODEC, "{\"conditions\":[\"unknown\"]}")));
    assertThrows(IllegalArgumentException.class, () -> reduction.enable(decodeFromString(JSON_CODEC, "{\"formula\":\"unknown\"}")));
    var hit = attack(owner, opponent);
    reduction.onAttack(hit);
    assertEquals(3, hit.getDamage());
  }

  @Test
  void customFormulasUseHitContextAndRespectBothDamageBounds() {
    var settings = DamageReductionSettings.builder()
      .when("owner_attack")
      .when("strong_hit")
      .formula("minus_one")
      .multiplier(0.5)
      .subtract(0.25)
      .minimumDamage(1.5)
      .maximumDamage(4)
      .build();
    String json = encodeToString(JSON_CODEC, settings);
    var decoded = decodeFromString(JSON_CODEC, json);
    assertEquals(List.of("owner_attack", "strong_hit"), decoded.conditions());
    assertEquals("minus_one", decoded.formula());
    assertEquals(json, encodeToString(JSON_CODEC, decoded));
    var reduction = new DamageReductionMitigation(owner, Map.of(
      "owner_attack", hit -> hit.attacker() == owner,
      "strong_hit", hit -> hit.target() == opponent.player() && hit.baseDamage() >= 2
    ), Map.of("minus_one", hit -> hit.baseDamage() - 1));
    reduction.enable(decoded);
    var skipped = new EntityDamageByEntityEvent(owner.player(), opponent.player(), ENTITY_ATTACK, null, 1.75);
    reduction.onAttack(skipped);
    assertEquals(1.75, skipped.getDamage());
    assertTrue(corrections.isEmpty());
    var small = new EntityDamageByEntityEvent(owner.player(), opponent.player(), ENTITY_ATTACK, null, 2);
    reduction.onAttack(small);
    assertEquals(1.5, small.getDamage());
    var regular = attack(owner, opponent);
    reduction.onAttack(regular);
    assertEquals(3.25, regular.getDamage());
    var large = new EntityDamageByEntityEvent(owner.player(), opponent.player(), ENTITY_ATTACK, null, 20);
    reduction.onAttack(large);
    assertEquals(4, large.getDamage());
  }

  @Test
  void armorConditionsAreEvaluatedPerHitAndModifiersFollowTheConfiguredDamage() {
    var reduction = new DamageReductionMitigation(owner);
    var settings = decodeFromString(JSON_CODEC, "{\"conditions\":[\"different_armor\"],\"multiplier\":0.75}");
    reduction.enable(decodeFromString(JSON_CODEC, encodeToString(JSON_CODEC, settings)));
    var matching = modifiedHit(owner, opponent, ARMOR);
    reduction.onAttack(matching);
    assertEquals(8, matching.getDamage());
    assertTrue(corrections.isEmpty());

    opponent.player().getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));
    var different = modifiedHit(owner, opponent, ARMOR);
    reduction.onAttack(different);
    assertEquals(6, different.getDamage());
    assertEquals(-3, different.getDamage(ARMOR));
    assertEquals(3, different.getFinalDamage());
  }

  @Test
  void invalidSettingsAreRejectedAndNonFiniteFormulaResultsLeaveHitsAlone() {
    assertThrows(IllegalArgumentException.class, () -> new DamageReductionSettings(-1));
    assertThrows(IllegalArgumentException.class, () -> DamageReductionSettings.builder().subtract(Double.NaN));
    assertThrows(IllegalArgumentException.class, () -> DamageReductionSettings.builder().multiplier(Double.POSITIVE_INFINITY));
    assertThrows(IllegalArgumentException.class, () -> DamageReductionSettings.builder().minimumDamage(3).maximumDamage(2).build());
    var reduction = new DamageReductionMitigation(owner, Map.of(), Map.of("non_finite", hit -> Double.NaN));
    reduction.enable(DamageReductionSettings.builder().formula("non_finite").build());
    var hit = attack(owner, opponent);
    reduction.onAttack(hit);
    assertEquals(8, hit.getDamage());
    assertTrue(corrections.isEmpty());
  }

  @Test
  void armorAndBlockingRespectTheDirectionOfTheHit() {
    var strengthen = new ProtectionMitigation(owner);
    var weaken = new ProtectionMitigation(owner);
    var blocking = new ProtectionMitigation(owner);
    strengthen.enable(settings(ProtectionSettings.JSON_CODEC, "{}", 80_000));
    weaken.enable(settings(ProtectionSettings.JSON_CODEC, "{\"mode\":\"WEAKEN_ARMOR\"}", 40_000));
    blocking.enable(settings(ProtectionSettings.JSON_CODEC, "{\"mode\":\"WEAKEN_BLOCKING\"}", 15_000));
    var outgoing = modifiedHit(owner, opponent, ARMOR);
    weaken.onAttack(outgoing);
    assertEquals(-4, outgoing.getDamage(ARMOR));
    strengthen.onAttack(outgoing);
    assertEquals(-5, outgoing.getDamage(ARMOR));
    var incoming = modifiedHit(opponent, owner, ARMOR);
    strengthen.onAttack(incoming);
    assertEquals(-4, incoming.getDamage(ARMOR));
    weaken.onAttack(incoming);
    assertEquals(-2.68, incoming.getDamage(ARMOR), 1e-6);
    var blocked = modifiedHit(opponent, owner, BLOCKING);
    trust = TrustFactor.RED;
    blocking.onAttack(blocked);
    assertEquals(-4, blocked.getDamage(BLOCKING));
    trust = TrustFactor.YELLOW;
    blocking.onAttack(blocked);
    assertEquals(0, blocked.getDamage(BLOCKING), 0);
  }

  @Test
  void firstHitUsesTheStrictReachThresholdAndJitterOnlyAffectsLegacyHits() {
    var first = new CancelFirstHitMitigation(owner);
    assertFalse(first.shouldRejectValidHit(3));
    first.enable(FirstHitSettings.builder().build());
    assertFalse(first.shouldRejectValidHit(2.8));
    assertTrue(first.shouldRejectValidHit(Math.nextUp(2.8)));
    var intervals = settings(AttackCancellationSettings.JSON_CODEC, """
      {"intervalsMillis":[550,550,600,650],"durationMillis":120000,"legacyOnly":true}
      """, 120_000);
    var jitter = new CancelAttackMitigation(owner);
    jitter.enable(intervals);
    var hit = attack(owner, opponent);
    jitter.onAttack(hit);
    assertFalse(hit.isCancelled());
    jitter.onAttack(hit);
    assertTrue(hit.isCancelled());
    var modern = new CancelAttackMitigation(opponent);
    modern.enable(intervals);
    var other = attack(opponent, owner);
    modern.onAttack(other);
    modern.onAttack(other);
    assertFalse(other.isCancelled());
  }

  @Test
  void burningOnlyExtendsTheOwnersUncancelledCombustion() throws Exception {
    var burn = new BurnLongerMitigation(owner);
    burn.enable(BurnLongerSettings.builder().build());
    var fire = new EntityCombustEvent(owner.player(), 10f);
    var other = new EntityCombustEvent(opponent.player(), 10f);
    fire.setCancelled(true);
    burn.onCombust(fire);
    burn.onCombust(other);
    assertTrue(corrections.isEmpty());
    fire.setCancelled(false);
    burn.onCombust(fire);
    assertEquals(13f, fire.getDuration());
    assertTrue(corrections.getFirst().endsWith("BURN_EXTENSION burn-longer"));
  }

  @Test
  void reducedKnockbackTakesPrecedenceOnceEvenWhenVetoed() throws Exception {
    var less = new KnockbackMitigation(owner);
    var more = new KnockbackMitigation(opponent);
    feedback.linker.linkSubscriptionsIn(more);
    feedback.linker.linkSubscriptionsIn(less);
    more.enable(settings(KnockbackSettings.JSON_CODEC, "{\"received\":{}}", 80_000));
    less.enable(settings(KnockbackSettings.JSON_CODEC, "{\"applied\":{},\"source\":\"timer\"}", 80_000));
    var movement = opponent.meta().movement();
    movement.setRotation(movement.position().rotationTo(owner.meta().movement().position()));
    less.onAttack(attack(owner, opponent));
    PacketEventBus.dispatch(new PacketReceiveEvent(opponent, WirePackets.createPlayPacket(ARM_ANIMATION, 773)));
    var packet = velocity(opponent);
    var before = packet.copyMotion();
    var requests = new ArrayList<CorrectionType>();
    try (var listener = new CorrectionListener(feedback, event -> {
      assertEquals("timer", event.checkName());
      requests.add(event.type());
      event.setCancelled(true);
    })) {
      PacketEventBus.dispatch(new PacketSendEvent(opponent, packet));
    }
    assertEquals(List.of(CorrectionType.KNOCKBACK_MODIFICATION), requests);
    assertEquals(before, packet.copyMotion());
    more.disable();
    less.onAttack(attack(owner, opponent));
    PacketEventBus.dispatch(new PacketSendEvent(opponent, packet));
    var reduced = packet.motion().copy();
    assertTrue(reduced.horizontalLength() < before.horizontalLength());
    assertEquals(before.motionY(), reduced.motionY());
    assertTrue(corrections.getFirst().endsWith("timer KNOCKBACK_MODIFICATION kb/apply-less"));
    PacketEventBus.dispatch(new PacketSendEvent(opponent, packet));
    assertEquals(reduced, packet.motion());
    less.onAttack(attack(owner, opponent));
    PacketEventBus.dispatch(new PacketSendEvent(opponent, packet));
    assertTrue(packet.motion().horizontalLength() < reduced.horizontalLength());
  }

  @Test
  void onlyDeliveredSelfVelocitySpendsTokensAndALethalHitRefillsThem() {
    var more = new KnockbackMitigation(opponent);
    feedback.linker.linkSubscriptionsIn(more);
    more.enable(settings(KnockbackSettings.JSON_CODEC, "{\"received\":{}}", 80_000));
    var cancelled = velocity(opponent);
    PacketEventBus.dispatch(new PacketSendEvent(opponent, cancelled, true));
    assertFalse(cancelled.couldHaveBeenMutated());
    var other = velocity(opponent);
    PacketEventBus.dispatch(new PacketSendEvent(owner, other));
    assertFalse(other.couldHaveBeenMutated());
    for (int i = 0; i < 6; i++) {
      var packet = velocity(opponent);
      var before = packet.copyMotion();
      PacketEventBus.dispatch(new PacketSendEvent(opponent, packet));
      assertTrue(packet.couldHaveBeenMutated());
      assertTrue(packet.motion().horizontalLength() >= before.horizontalLength());
      assertEquals(before.motionY(), packet.motion().motionY());
    }
    // A fractional refill can pay for one more sample before the balance goes negative.
    var seventh = velocity(opponent);
    PacketEventBus.dispatch(new PacketSendEvent(opponent, seventh));
    if (seventh.couldHaveBeenMutated()) {
      var eighth = velocity(opponent);
      PacketEventBus.dispatch(new PacketSendEvent(opponent, eighth));
      assertFalse(eighth.couldHaveBeenMutated());
    }
    more.onAttack(new EntityDamageByEntityEvent(opponent.player(), owner.player(), ENTITY_ATTACK, null, 21));
    var next = velocity(opponent);
    PacketEventBus.dispatch(new PacketSendEvent(opponent, next));
    assertTrue(next.couldHaveBeenMutated());
  }

  @Test
  void cancellationSupportsProbabilityCooldownReconfigurationAndExpiry() throws Exception {
    var cancel = new CancelAttackMitigation(owner);
    var hit = attack(owner, opponent);
    cancel.enable(AttackCancellationSettings.builder().chance(0).build());
    cancel.onAttack(hit);
    assertFalse(hit.isCancelled());
    var delay = settings(AttackCancellationSettings.JSON_CODEC, """
      {"intervalsMillis":[3000],"perTarget":false,"playersOnly":true,"durationMillis":0,"source":"timer"}
      """, 0);
    cancel.enable(delay);
    cancel.onAttack(hit);
    assertFalse(hit.isCancelled());
    cancel.onAttack(hit);
    assertTrue(hit.isCancelled());
    assertTrue(corrections.getLast().endsWith("timer ATTACK_PREVENTION ht/jitter"));
    cancel.enable(delay);
    var next = attack(owner, opponent);
    cancel.onAttack(next);
    assertFalse(next.isCancelled());
    cancel.enable(AttackCancellationSettings.builder().durationMillis(1).build());
    Thread.sleep(15);
    cancel.onAttack(next);
    assertFalse(cancel.isEnabled());
    assertFalse(next.isCancelled());
  }

  @Test
  void configurableReachAndHurtTimeRespectEligibility() {
    var first = new CancelFirstHitMitigation(owner);
    first.enable(settings(FirstHitSettings.JSON_CODEC, "{\"minimumReach\":2.25,\"chance\":1}", 60_000));
    assertFalse(first.shouldRejectValidHit(2.25));
    assertTrue(first.shouldRejectValidHit(2.3));
    first.enable(FirstHitSettings.builder().chance(0).build());
    assertFalse(first.shouldRejectValidHit(5));

    var hurt = new HurtTimeMitigation(opponent, (action, ticks) -> fail("Legacy-only setting ran on modern combat"));
    var config = settings(HurtTimeSettings.JSON_CODEC, """
      {"additionalTicks":-3,"changeDurationTicks":80,"legacyOnly":true,"durationMillis":4000}
      """, 4_000);
    assertEquals(-3, config.additionalTicks);
    assertEquals(80, config.changeDurationTicks);
    hurt.enable(config);
    hurt.onAttack(attack(opponent, owner));
    assertEquals(20, cooldown);
  }

  @Test
  void hurtTimeIsTemporaryAndDoesNotStackOrOverwriteOtherChanges() {
    var tasks = new ArrayList<Runnable>();
    var delays = new ArrayList<Integer>();
    var hurt = new HurtTimeMitigation(owner, (action, ticks) -> {
      tasks.add(action);
      delays.add(ticks);
    });
    hurt.enable(HurtTimeSettings.builder().additionalTicks(-3).changeDurationTicks(80).build());
    hurt.onAttack(attack(owner, opponent));
    hurt.onAttack(attack(owner, opponent));
    assertEquals(17, cooldown);
    assertEquals(List.of(80), delays);
    tasks.getFirst().run();
    assertEquals(20, cooldown);

    hurt.onAttack(attack(owner, opponent));
    hurt.disable();
    assertEquals(List.of(80, 80, 0), delays);
    tasks.getLast().run();
    assertEquals(20, cooldown);
    hurt.enable(HurtTimeSettings.builder().additionalTicks(2).build());
    hurt.onAttack(attack(owner, opponent));
    tasks.get(1).run();
    assertEquals(22, cooldown);
    cooldown = 14;
    tasks.getLast().run();
    assertEquals(14, cooldown);
  }

  @Test
  void criticalDamageAndPartialReductionsShareTheDamageHandler() {
    var damage = new DamageReductionMitigation(opponent);
    damage.enable(settings(JSON_CODEC, """
      {"conditions":["legacy_combat"],"formula":"regular_damage","chance":0.5,"durationMillis":120000}
      """, 120_000));
    var hit = attack(opponent, owner);
    damage.onAttack(hit);
    assertEquals(8, hit.getDamage());
    damage.enable(settings(JSON_CODEC, """
      {"conditions":["modern_combat"],"maximumDamage":2,"reductionFraction":0.25}
      """, 0));
    damage.onAttack(hit);
    assertEquals(6.5, hit.getDamage());
    assertEquals(1, corrections.size());
  }

  @Test
  void protectionAppliesOverridesAfterModeDefaultsRegardlessOfJsonOrder() {
    var codec = ProtectionSettings.JSON_CODEC;
    var expected = ProtectionSettings.builder(ProtectionSettings.Mode.WEAKEN_BLOCKING)
      .chance(0.25).durationMillis(0).threshold(1).protectionFraction(0.75).build();
    var decoded = decodeFromString(codec, """
      {"threshold":1,"protectionFraction":0.75,"durationMillis":0,"chance":0.25,"mode":"WEAKEN_BLOCKING"}
      """);
    assertEquals(encodeToString(codec, expected), encodeToString(codec, decoded));
    var defaults = decodeFromString(codec, """
      {"mode":"WEAKEN_ARMOR","durationMillis":null,"minimumAdjustment":null}
      """);
    assertEquals(40_000, defaults.durationMillis());
    assertEquals(1, defaults.minimumAdjustment);
    assertNull(defaults.maximumAdjustment);
  }

  @Test
  void protectionSupportsPartialBlockingAndBoundedArmorChanges() {
    var protection = new ProtectionMitigation(owner);
    protection.enable(settings(ProtectionSettings.JSON_CODEC, """
      {"mode":"WEAKEN_BLOCKING","strength":0.25,"durationMillis":2500}
      """, 2_500));
    var blocked = modifiedHit(opponent, owner, BLOCKING);
    protection.onAttack(blocked);
    assertEquals(-3, blocked.getDamage(BLOCKING));
    protection.enable(settings(ProtectionSettings.JSON_CODEC, """
      {"mode":"WEAKEN_ARMOR","flatAdjustment":3,"damageFraction":0,"retainedProtection":2.5}
      """, 40_000));
    var incoming = modifiedHit(opponent, owner, ARMOR);
    protection.onAttack(incoming);
    assertEquals(-2.5, incoming.getDamage(ARMOR));
    protection.enable(settings(ProtectionSettings.JSON_CODEC, """
      {"mode":"STRENGTHEN_ARMOR","damageFraction":0.75,"maximumAdjustment":2,"threshold":1}
      """, 80_000));
    var outgoing = modifiedHit(owner, opponent, ARMOR);
    protection.onAttack(outgoing);
    assertEquals(-6, outgoing.getDamage(ARMOR));
  }

  @Test
  void burnLimitsNeverShortenAnExistingFire() throws Exception {
    var burn = new BurnLongerMitigation(owner);
    burn.enable(settings(BurnLongerSettings.JSON_CODEC, """
      {"multiplier":1.5,"extraSeconds":2,"minimumSeconds":6,"maximumSeconds":14,"source":"timer"}
      """, 120_000));
    for (var pair : new int[][]{{1, 6}, {6, 11}, {10, 14}, {20, 20}}) {
      var fire = new EntityCombustEvent(owner.player(), (float) pair[0]);
      burn.onCombust(fire);
      assertEquals((float) pair[1], fire.getDuration());
    }
    assertEquals(3, corrections.size());
    assertTrue(corrections.getFirst().endsWith("timer BURN_EXTENSION burn-longer"));
  }

  @Test
  void bothKnockbackDirectionsAreConfigurableOnOnePlayer() {
    var mitigation = new KnockbackMitigation(opponent);
    feedback.linker.linkSubscriptionsIn(mitigation);
    var config = settings(KnockbackSettings.JSON_CODEC, """
      {
        "applied":{"horizontalMultipliers":[0.25],"verticalMultiplier":0.5,"swingWindowMillis":0,"maxYawDegrees":180},
        "received":{"horizontalMultiplier":1.25,"verticalMultiplier":1.5,"tokenCapacity":1,"refillMillis":0,"refillOnKill":false}
      }
      """, 80_000);
    mitigation.enable(config);
    mitigation.onAttack(attack(opponent, owner));
    var outgoing = velocity(owner);
    var before = outgoing.copyMotion();
    PacketEventBus.dispatch(new PacketSendEvent(owner, outgoing));
    assertEquals(before.motionX() * 0.25, outgoing.motion().motionX());
    assertEquals(before.motionY() * 0.5, outgoing.motion().motionY());
    assertEquals(before.motionZ() * 0.25, outgoing.motion().motionZ());

    var incoming = velocity(opponent);
    before = incoming.copyMotion();
    PacketEventBus.dispatch(new PacketSendEvent(opponent, incoming));
    assertEquals(before.motionX() * 1.25, incoming.motion().motionX());
    assertEquals(before.motionY() * 1.5, incoming.motion().motionY());
    mitigation.onAttack(new EntityDamageByEntityEvent(opponent.player(), owner.player(), ENTITY_ATTACK, null, 21));
    var exhausted = velocity(opponent);
    PacketEventBus.dispatch(new PacketSendEvent(opponent, exhausted));
    assertFalse(exhausted.couldHaveBeenMutated());
    mitigation.enable(config);
    var stale = velocity(owner);
    PacketEventBus.dispatch(new PacketSendEvent(owner, stale));
    assertFalse(stale.couldHaveBeenMutated());
    var reset = velocity(opponent);
    PacketEventBus.dispatch(new PacketSendEvent(opponent, reset));
    assertTrue(reset.couldHaveBeenMutated());
  }

  @Test
  void invalidStrengthsAndTimingAreRejectedAtDecode() {
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(FirstHitSettings.JSON_CODEC, "{\"chance\":1.1}"));
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(HurtTimeSettings.JSON_CODEC, "{\"changeDurationTicks\":0}"));
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(AttackCancellationSettings.JSON_CODEC, "{\"intervalsMillis\":[-1]}"));
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(ProtectionSettings.JSON_CODEC, "{\"mode\":null}"));
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(ProtectionSettings.JSON_CODEC, "{\"strength\":\"NaN\"}"));
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(BurnLongerSettings.JSON_CODEC, "{\"durationMillis\":-1}"));
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(KnockbackSettings.JSON_CODEC, """
      {"applied":{"horizontalMultipliers":[]}}
      """));
    assertThrows(IllegalArgumentException.class, () -> decodeFromString(KnockbackSettings.JSON_CODEC, """
      {"received":{"tokenCapacity":0}}
      """));
  }

  private User user(int id, int protocol) {
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getEntityId" -> id;
      case "getMaximumNoDamageTicks" -> cooldown;
      case "setMaximumNoDamageTicks" -> {
        cooldown = (int) args[0];
        yield true;
      }
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, id, 64, 0);
      default -> null;
    });
    return UserFactory.createTestUserFor(player, (user, key) -> switch (key) {
      case "protocolVersion" -> protocol;
      case "trustFactor" -> trust;
      default -> null;
    });
  }

  private static EntityDamageByEntityEvent attack(User attacker, User target) {
    return new EntityDamageByEntityEvent(attacker.player(), target.player(), ENTITY_ATTACK, null, 8);
  }

  private static EntityDamageByEntityEvent modifiedHit(User attacker, User target, DamageModifier modifier) {
    var damage = new EnumMap<DamageModifier, Double>(DamageModifier.class);
    damage.put(BASE, 8d);
    damage.put(modifier, -4d);
    var functions = new EnumMap<DamageModifier, Function<Double, Double>>(DamageModifier.class);
    functions.put(BASE, value -> 0d);
    functions.put(modifier, value -> -value / 2);
    return new EntityDamageByEntityEvent(attacker.player(), target.player(), ENTITY_ATTACK, null, damage, functions);
  }

  private static MutableEntityVelocityPacket velocity(User target) {
    return roundTrip(CLIENTBOUND, ENTITY_VELOCITY, target.protocolVersion(), out -> {
      out.writeByte(target.entityId());
      if (target.protocolVersion() >= 773) {
        Motion.LOW_PRECISION_STREAM_CODEC.encode(out, new Motion(0.5, 0.25, 0.75));
      } else {
        out.writeShort(4_000).writeShort(2_000).writeShort(6_000);
      }
    });
  }
}
