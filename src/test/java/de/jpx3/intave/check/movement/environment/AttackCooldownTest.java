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

package de.jpx3.intave.check.movement.environment;

import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.MinecraftKey;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class AttackCooldownTest {
	private final PlayerInventory inventory = new PlayerInventory();
	@Test
	void debugShowsMissingTicksInvalidSpeedAndRespawnLoading() {
		AttackCooldown cooldown = new AttackCooldown();
		for (int tick = 0; tick < 6; tick++) cooldown.tick();
		cooldown.possibleReset(AttackCooldown.ResetCause.DIG_ABORT, false);
		assertEquals("§d|§6|||||||||", cooldown.debugSummary(4.0, false));
		assertTrue(cooldown.debugDetails(4.0, false).contains("Idle ticks can go unreported."));
		cooldown.respawn(769);
		assertEquals("§7Charge unknown", cooldown.debugSummary(Double.NaN, true));
		assertTrue(cooldown.debugDetails(Double.NaN, true).contains("Loading for up to 60 more ticks."));
		cooldown.respawn(777);
		assertEquals("§8||||||||||", cooldown.debugSummary(0.0, true));
		assertTrue(cooldown.debugDetails(0.0, true).contains("Waiting for the client to load."));
		cooldown.playerLoaded();
		for (int tick = 0; tick < 5; tick++) cooldown.tick();
		assertEquals("§d||||||||||", cooldown.debugSummary(4.0, true));
		assertEquals("§7Last confirmed reset  §fRespawn\n§7Elapsed client ticks  §f5\n§7Attack speed  §f4.00",
			cooldown.debugDetails(4.0, true));
	}

	@Test
	void barDistinguishesGuaranteedPossibleAndUnreachedCharge() {
		AttackCooldown cooldown = new AttackCooldown();
		assertEquals("§8||||||||||", cooldown.debugSummary(1.0, true));
		cooldown.tick();
		cooldown.tick();
		cooldown.possibleReset(AttackCooldown.ResetCause.SWING, true);
		assertEquals("§d|§6||||§8|||||", cooldown.debugSummary(4.0, true));
	}

	@Test
	void invalidAttackSpeedsCannotProveAChargedAttack() {
		AttackCooldown cooldown = new AttackCooldown();
		for (int tick = 0; tick < 30; tick++) cooldown.tick();
		for (double speed : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
			assertFalse(cooldown.definitelyCharged(speed));
		}
	}

	@Test
	void samplePreservesElapsedTicksForUnknownSpeedAndZeroChargeForZeroSpeed() {
		AttackCooldown cooldown = new AttackCooldown();
		cooldown.tick();
		var unknown = cooldown.sample(Double.NaN, true);
		assertEquals(1, unknown.minTicks());
		assertEquals(1, unknown.maxTicks());
		assertNull(unknown.attackSpeed());
		assertNull(unknown.minStrength());
		assertNull(unknown.maxStrength());

		var zero = cooldown.sample(0.0, false);
		assertNull(zero.maxTicks());
		assertEquals(0.0, zero.attackSpeed());
		assertEquals(0.0F, zero.minStrength());
		assertEquals(0.0F, zero.maxStrength());
	}

	@Test
	void slowerWeaponsUseTheirOwnRechargeDelay() {
		AttackCooldown cooldown = new AttackCooldown();
		for (int tick = 0; tick < 10; tick++) cooldown.tick();
		assertFalse(cooldown.definitelyCharged(1.6D));
		cooldown.tick();
		assertTrue(cooldown.definitelyCharged(1.6D));
	}
	@Test
	void usesStrictClientChargeBoundary() {
		AttackCooldown cooldown = new AttackCooldown();

		for (int tick = 0; tick < 4; tick++) {
			cooldown.tick();
		}

		assertFalse(cooldown.definitelyCharged(4.0D));
		cooldown.tick();
		assertTrue(cooldown.definitelyCharged(4.0D));
	}

	@Test
	void attackResetsTheLowerBound() {
		AttackCooldown cooldown = new AttackCooldown();
		for (int tick = 0; tick < 5; tick++) {
			cooldown.tick();
		}

		cooldown.reset();

		assertEquals(0, cooldown.minimumTicksSinceLastAttack());
		assertFalse(cooldown.definitelyCharged(4.0D));
	}

	@Test
	void viaVersionAttackSpeedChargesAfterOneTick() {
		AttackCooldown cooldown = new AttackCooldown();

		assertFalse(cooldown.definitelyCharged(15.9D));
		cooldown.tick();
		assertTrue(cooldown.definitelyCharged(15.9D));
	}

	@Test
	void sameTickSlotOscillationPreservesChargedAttack() {
		AttackCooldown cooldown = chargedCooldown("diamond_sword", 777);
		int chargedTicks = cooldown.minimumTicksSinceLastAttack();

		slotUpdate("stone", 777, 0).run();
		slotUpdate("diamond_sword", 777, 0).run();
		cooldown.tick(inventory);

		assertEquals(chargedTicks + 1, cooldown.minimumTicksSinceLastAttack());
		assertTrue(cooldown.definitelyCharged(4.0D));
	}

	@Test
	void persistentSlotChangeResetsOnTheNextClientTick() {
		AttackCooldown cooldown = chargedCooldown("diamond_sword", 777);

		Runnable ack = slotUpdate("stone", 777, 0);
		cooldown.tick(inventory);
		assertTrue(cooldown.definitelyCharged(4.0D));
		ack.run();
		cooldown.tick(inventory);

		assertEquals(0, cooldown.minimumTicksSinceLastAttack());
		assertFalse(cooldown.definitelyCharged(4.0D));
	}

	@Test
	void respawnStartsWithAnEmptyRememberedHandEvenWhenTheWeaponIsKept() {
		AttackCooldown cooldown = chargedCooldown("diamond_sword", 768);
		cooldown.respawn(768);
		cooldown.tick(inventory);
		assertEquals(0, cooldown.minimumTicksSinceLastAttack());
		cooldown.tick(inventory);
		assertEquals(1, cooldown.minimumTicksSinceLastAttack());
	}

	@Test
	void onlyClientsThrough12110ResumeOnTheSixtiethLoadingTick() {
		for (int protocol : new int[]{769, 773, 774, 777}) {
			AttackCooldown cooldown = new AttackCooldown();
			cooldown.respawn(protocol);
			for (int tick = 0; tick < 59; tick++) cooldown.tick();
			assertEquals(0, cooldown.minimumTicksSinceLastAttack());
			cooldown.tick();
			assertEquals(protocol < 774 ? 1 : 0, cooldown.minimumTicksSinceLastAttack());
		}
	}

	@Test
	void legacyDataValueChangeResetsForNonDamageableItems() {
		AttackCooldown cooldown = chargedCooldown("stone", 340);
		slotUpdate("stone", 340, 1).run();
		cooldown.tick(inventory);

		assertEquals(0, cooldown.minimumTicksSinceLastAttack());
	}

	@Test
	void durabilityChangeDoesNotResetForDamageableItems() {
		AttackCooldown cooldown = chargedCooldown("diamond_sword", 340);
		slotUpdate("diamond_sword", 340, 1).run();
		cooldown.tick(inventory);

		assertTrue(cooldown.definitelyCharged(4.0D));
	}

	@Test
	void unknownHandLeavesBothCooldownOutcomesPossible() {
		AttackCooldown cooldown = chargedCooldown("stone", 777);
		inventory.selectHotbarSlot(1);
		cooldown.tick(inventory);
		assertFalse(cooldown.definitelyCharged(4.0D));
		assertTrue(cooldown.possiblyCharged(4.0D));
	}

	private Runnable slotUpdate(String name, int protocol, int data) {
		ItemStack item = new ItemStack(MinecraftKey.withDefaultNamespace(name), 1, protocol);
		if (protocol < 393) item.setLegacyData((short) data);
		return inventory.update(protocol, 0, false, Map.of(36, item), false, null);
	}

	private AttackCooldown chargedCooldown(String name, int protocol) {
		AttackCooldown cooldown = new AttackCooldown();
		slotUpdate(name, protocol, 0).run();
		for (int tick = 0; tick <= 5; tick++) cooldown.tick(inventory);
		assertTrue(cooldown.definitelyCharged(4.0D));
		return cooldown;
	}
}
