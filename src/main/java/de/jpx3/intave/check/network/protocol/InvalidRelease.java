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

package de.jpx3.intave.check.network.protocol;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.InventoryMetadata;
import org.bukkit.ChatColor;

import static de.jpx3.intave.packet.ListenerStage.BEFORE;

public final class InvalidRelease extends CheckPart<Protocol> {
	private static final Correction RESET_ITEM = Correction.builderFor(Protocol.class)
		.withType(CorrectionType.ITEM_USE_PREVENTION)
		.withReason("invalid_release")
		.build();

	public InvalidRelease(Protocol parentCheck) {
		super(parentCheck);
	}

	@OnReceive(stage = BEFORE)
	public void checkValidateRelease(User user, BlockDigPacket packet) {
		if (user.protocolVersion() < 47) {
			return;
		}
		if (packet.action() == PlayerDigAction.RELEASE_USE_ITEM) {
			Direction face = packet.direction();
			// Vanilla always sends DOWN
			// Fix https://github.com/Raven-APlus/RavenAPlus/blob/master/src/main/java/keystrokesmod/module/impl/movement/noslow/IntaveNoSlow.java
			if (face != Direction.DOWN) {
				Violation violation = Violation.builderFor(Protocol.class)
					.forUser(user).withTranslatedMessage("violation.release").withDetails("face " + (face == null ? "unknown" : face.getName()))
					.withVL(3)
					.build();
				Modules.violationProcessor().processViolation(violation);
				InventoryMetadata inventory = user.meta().inventory();
				inventory.lastFoodConsumptionBlockRequest = System.currentTimeMillis();
				inventory.releaseItemNextTick(RESET_ITEM);
				if (user.receives(MessageChannel.DEBUG_ITEM_USE)) {
					user.sendMessage(IntavePlugin.prefix() + "Requesting item usage reset because of " + ChatColor.RED + "an invalid release packet");
				}
			}
		}
	}
}
