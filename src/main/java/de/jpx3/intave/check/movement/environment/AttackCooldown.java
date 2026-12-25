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

import ac.intave.samples.event.AttackEvent;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.feedback.FeedbackObserver;
import de.jpx3.intave.module.feedback.PendingCountingFeedbackObserver;
import de.jpx3.intave.player.inventory.PlayerInventory;

import java.util.EnumSet;

import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_21_11;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_21_4;

public final class AttackCooldown {
	public enum ResetCause {
		START("Start"), ATTACK("Attack"), STAB("Stab"),
		ITEM("Item change", "The held item may have changed."), RESPAWN("Respawn"),
		SWING("Swing", "An air miss resets charge. A block swing can preserve it."),
		DIG_ABORT("Dig abort", "Stopping a dig can reset charge. Switching blocks can preserve it."),
		UNKNOWN("Unknown", "A cooldown reset could not be confirmed.");

		private final String label;
		private final String possibleResetHint;

		ResetCause(String label) {
			this(label, label + " may have reset charge.");
		}

		ResetCause(String label, String possibleResetHint) {
			this.label = label;
			this.possibleResetHint = possibleResetHint;
		}

		public String label() {
			return label;
		}
	}

	private static final int WAIT_FOR_PLAYER_LOADED = -1;
	private static final int CLIENT_LOAD_TIMEOUT_TICKS = 60;
	private static final float CHARGED_THRESHOLD = 0.9F;
	private static final String CHARGE_BAR = "||||||||||";
	private int remainingLoadTicks;
	private int minimumTicksSinceLastAttack;
	private int ticksSinceConfirmedReset;
	private final PendingCountingFeedbackObserver attackSpeedUpdates = new PendingCountingFeedbackObserver();
	private float lastStabCharge = Float.NaN;
	private ResetCause lastReset = ResetCause.START;
	private final EnumSet<ResetCause> possibleResets = EnumSet.noneOf(ResetCause.class);
	private ItemStack lastItemInMainHand;
	private boolean lastItemKnown = true;
	private boolean receivedSlotChange;
	private ItemStack firstSelectedItem;
	private boolean firstSelectedItemKnown;

	public int minimumTicksSinceLastAttack() {
		return minimumTicksSinceLastAttack;
	}

	public void tick() {
		tick(null, true);
	}

	public void clientSlotChanged(PlayerInventory inventory) {
		if (receivedSlotChange || remainingLoadTicks != 0) {
			return;
		}
		receivedSlotChange = true;
		synchronized (inventory) {
			firstSelectedItem = inventory.equipped(EquipmentSlot.MAIN_HAND);
			firstSelectedItemKnown = inventory.isKnown(EquipmentSlot.MAIN_HAND);
		}
		if (!lastItemKnown || !firstSelectedItemKnown || changesItem(lastItemInMainHand, firstSelectedItem)) {
			possibleReset(ResetCause.ITEM, true);
		}
	}

	private static boolean changesItem(@Nullable ItemStack previous, @Nullable ItemStack next) {
		return previous == null ? next != null : next == null || !previous.keepsAttackCooldown(next);
	}


	public void tick(PlayerInventory inventory) {
		synchronized (inventory) {
			tick(inventory.equipped(EquipmentSlot.MAIN_HAND), inventory.isKnown(EquipmentSlot.MAIN_HAND));
		}
	}

	private void tick(@Nullable ItemStack hand, boolean known) {
		if (remainingLoadTicks > 0) {
			remainingLoadTicks--;
		}
		if (remainingLoadTicks != 0) {
			return;
		}

		if (minimumTicksSinceLastAttack < Integer.MAX_VALUE) {
			minimumTicksSinceLastAttack++;
		}
		if (ticksSinceConfirmedReset < Integer.MAX_VALUE) {
			ticksSinceConfirmedReset++;
		}
		if (!known || !lastItemKnown) {
			possibleReset(ResetCause.ITEM, true);
		} else if (changesItem(lastItemInMainHand, hand)) {
			reset(ResetCause.ITEM);
			// Player.tick increments before comparing hands. If the switch was already
			// observed last tick, this tick's increment survives even after an attack.
			if (receivedSlotChange && (!firstSelectedItemKnown || !changesItem(firstSelectedItem, hand))) {
				ticksSinceConfirmedReset = 1;
			}
		} else if (receivedSlotChange && (!firstSelectedItemKnown || changesItem(firstSelectedItem, hand))) {
			// Switching back can also reset charge if the first selection spanned a tick.
			possibleReset(ResetCause.ITEM, true);
		}
		receivedSlotChange = false;
		firstSelectedItem = null;
		lastItemInMainHand = hand;
		lastItemKnown = known;
	}

	public void reset() {
		reset(ResetCause.UNKNOWN);
	}

	public void reset(ResetCause cause) {
		lastReset = cause;
		possibleResets.clear();
		ticksSinceConfirmedReset = 0;
		minimumTicksSinceLastAttack = 0;
	}

	public void respawn(int clientProtocol) {
		reset(ResetCause.RESPAWN);
		receivedSlotChange = false;
		firstSelectedItem = null;
		lastItemInMainHand = null;
		lastItemKnown = true;
		if (clientProtocol >= VER_1_21_11) {
			remainingLoadTicks = WAIT_FOR_PLAYER_LOADED;
		} else if (clientProtocol >= VER_1_21_4) {
			// These clients also resume the player tick when the load timer reaches zero.
			remainingLoadTicks = CLIENT_LOAD_TIMEOUT_TICKS;
		} else {
			remainingLoadTicks = 0;
		}
	}

	public void playerLoaded() {
		remainingLoadTicks = 0;
	}

	public void possibleReset() {
		possibleReset(ResetCause.UNKNOWN, true);
	}

	/** Returns true the first time this cause introduces uncertainty since the confirmed reset. */
	public boolean possibleReset(ResetCause cause, boolean sendsTickEnd) {
		minimumTicksSinceLastAttack = 0;
		return (!sendsTickEnd || ticksSinceConfirmedReset > 0) && possibleResets.add(cause);
	}

	public boolean definitelyCharged(double attackSpeed) {
		return strengthAfter(minimumTicksSinceLastAttack, attackSpeed) > CHARGED_THRESHOLD;
	}

	public boolean possiblyCharged(double attackSpeed) {
		return strengthAfter(ticksSinceConfirmedReset, attackSpeed) > CHARGED_THRESHOLD;
	}

	public FeedbackObserver attackSpeedUpdates() {
		return attackSpeedUpdates;
	}

	/** Capture the upper bound before STAB resets both counters, even for cancelled jabs. */
	public void stab(double attackSpeed) {
		boolean reliable = remainingLoadTicks == 0 && lastItemKnown && attackSpeedUpdates.pending() == 0
			&& (lastReset == ResetCause.STAB || lastReset == ResetCause.ATTACK);
		// startAttack tests full ticks without the half-tick damage bonus.
		lastStabCharge = reliable ? strengthAfter(ticksSinceConfirmedReset, attackSpeed, 0.0F) : Float.NaN;
		reset(ResetCause.STAB);
	}

	public float lastStabCharge() {
		return lastStabCharge;
	}

	private float strengthAfter(int ticks, double attackSpeed) {
		return strengthAfter(ticks, attackSpeed, 0.5F);
	}

	private float strengthAfter(int ticks, double attackSpeed, float partialTick) {
		if (!Double.isFinite(attackSpeed) || attackSpeed < 0.0D) {
			return Float.NaN;
		}
		if (attackSpeed == 0.0D) {
			return 0.0F;
		}
		float attackDelay = (float) (1.0D / attackSpeed * 20.0D);
		return Math.min((ticks + partialTick) / attackDelay, 1.0F);
	}

	public AttackEvent.Cooldown sample(double attackSpeed, boolean sendsTickEnd) {
		Integer maxTicks = sendsTickEnd ? ticksSinceConfirmedReset : null;
		float low = strengthAfter(minimumTicksSinceLastAttack, attackSpeed);
		if (Float.isNaN(low)) {
			return new AttackEvent.Cooldown(minimumTicksSinceLastAttack, maxTicks, null, null, null);
		}
		return new AttackEvent.Cooldown(minimumTicksSinceLastAttack, maxTicks, attackSpeed, low,
			maximumStrength(attackSpeed, sendsTickEnd));
	}

	private float maximumStrength(double attackSpeed, boolean sendsTickEnd) {
		if (sendsTickEnd) {
			return strengthAfter(ticksSinceConfirmedReset, attackSpeed);
		}
		// Without tick-end packets, enough idle ticks for a full recharge may have gone unreported.
		return attackSpeed == 0.0D ? 0.0F : 1.0F;
	}

	public String debugSummary(double attackSpeed, boolean sendsTickEnd) {
		float low = strengthAfter(minimumTicksSinceLastAttack, attackSpeed);
		if (Float.isNaN(low)) {
			return "§7Charge unknown";
		}
		float high = maximumStrength(attackSpeed, sendsTickEnd);
		int certain = (int) (low * CHARGE_BAR.length());
		int possible = (int) (high * CHARGE_BAR.length());
		StringBuilder bar = new StringBuilder();
		if (certain > 0) {
			bar.append("§d").append(CHARGE_BAR, 0, certain);
		}
		if (possible > certain) {
			bar.append("§6").append(CHARGE_BAR, certain, possible);
		}
		if (possible < CHARGE_BAR.length()) {
			bar.append("§8").append(CHARGE_BAR, possible, CHARGE_BAR.length());
		}
		return bar.toString();
	}

	public String debugDetails(double attackSpeed, boolean sendsTickEnd) {
		StringBuilder details = new StringBuilder("§7Last confirmed reset  §f").append(lastReset.label)
			.append("\n§7Elapsed client ticks  §f").append(minimumTicksSinceLastAttack);
		if (!sendsTickEnd) {
			details.append("+\n§7Idle ticks can go unreported.");
		} else if (minimumTicksSinceLastAttack != ticksSinceConfirmedReset) {
			details.append('–').append(ticksSinceConfirmedReset);
		}
		details.append("\n§7Attack speed  §f").append(formatDouble(attackSpeed, 2));
		for (ResetCause cause : possibleResets) {
			details.append("\n§e").append(cause.possibleResetHint);
		}
		if (remainingLoadTicks == WAIT_FOR_PLAYER_LOADED) {
			details.append("\n§6Waiting for the client to load.");
		} else if (remainingLoadTicks > 0) {
			details.append("\n§6Loading for up to ").append(remainingLoadTicks).append(" more ticks.");
		}
		return details.toString();
	}

}
