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

package de.jpx3.intave.check.interaction.scaffold.clicking;

import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.interaction.Scaffold;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.ItemUseRequest;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AttackMetadata;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Queue;

import static de.jpx3.intave.check.interaction.Scaffold.COMMON_FLAG_MESSAGE_KEY;
import static de.jpx3.intave.item.EquipmentSlot.MAIN_HAND;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.player.ItemProperties.FISHING_ROD;

public final class Stability extends PlayerCheckPart<Scaffold> {
	private static final int BUFFER_TIMEOUT = 4000;
	private static final int BUFFER_LENGTH = 50;
	private final Queue<Long> places = new ArrayDeque<>();
	private final Queue<Long> deviations = new ArrayDeque<>();
	private double vl = 0;
	private long lastSwing = 0;
	private long started = System.currentTimeMillis();

	public Stability(User user, Scaffold parentCheck) {
		super(user, parentCheck);
	}

	@OnReceive(stage = BEFORE)
	public void receiveSwing(User user, ItemUseRequest packet) {
		if (!packet.hasBlockPosition()) {
			return;
		}

		// Calculating when the last swing was
		long lastSwing = this.lastSwing;
		long swingDifference = System.currentTimeMillis() - lastSwing;
		this.lastSwing = System.currentTimeMillis();

		// When the check is disabled, there is no need to check
		if (checkDeactivated(user, swingDifference)) {
			places.clear();
			return;
		}

		if (places.isEmpty()) {
			started = System.currentTimeMillis();
		}
		places.add(swingDifference);

		if (places.size() >= BUFFER_LENGTH) {
			long length = System.currentTimeMillis() - started;

			double standardDeviation = standardDeviation(places);
			// Necessary for the statistically low variance check
			deviations.add((long) standardDeviation);
			places.clear();
		}

		// After we got 5 deviation samples, we are going to check the deviation of these samples, if it's too low, the player is performing a long-term consistency
		if (deviations.size() >= 5) {
			double std = standardDeviation(deviations);

			long length = System.currentTimeMillis() - started;

			if (std < 10 && length < 4000) {
				int vlAdd = 1;
				vl += vlAdd;
				if (vl > 2) {
					Violation violation = Violation.builderFor(Scaffold.class)
						.forUser(user).withDefaultThreshold()
						.withTranslatedMessage(COMMON_FLAG_MESSAGE_KEY)
						.withDetails("clicking stability")
						.appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
						.withVL(2.5).build();
					Modules.violationProcessor().processViolation(violation);

					if (vl > 6) {
						//dmc45
						user.nerfPermanently(AttackNerfStrategy.GARBAGE_HITS, Scaffold.class, "45");
						user.nerf(AttackNerfStrategy.APPLY_LESS_KNOCKBACK, Scaffold.class, "45");
						user.nerf(AttackNerfStrategy.CRITICALS, Scaffold.class, "45");
						vl -= 0.2;
						vl *= 0.98;
					}
				}
			} else if (vl > 0) {
				vl -= 0.2;
				vl *= 0.98;
			}
			deviations.clear();
		}
	}

	private boolean checkDeactivated(
		User user,
		long swingDifference
	) {
		AttackMetadata attack = user.meta().attack();
		return swingDifference > BUFFER_TIMEOUT ||
			attack.inBreakProcess ||
			System.currentTimeMillis() - attack.lastBreak < 3000 ||
			user.meta().inventory().hasEquipped(MAIN_HAND, FISHING_ROD);
	}

	private double standardDeviation(Collection<? extends Number> sd) {
		double sum = 0, newSum = 0;
		for (Number v : sd) {
			sum = sum + v.doubleValue();
		}
		double mean = sum / sd.size();
		for (Number v : sd) {
			newSum = newSum + (v.doubleValue() - mean) * (v.doubleValue() - mean);
		}
		return Math.sqrt(newSum / sd.size());
	}

}
