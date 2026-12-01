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

package de.jpx3.intave.check.world.breakspeedlimiter;

import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.world.BreakSpeedLimiter;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.event.Cancellable;

import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public final class RestartCheck extends MetaCheckPart<BreakSpeedLimiter, RestartCheck.BreakSpeedStartMeta> {
	private static final double CLOSE_ENOUGH_RESTART_DELAY_TICKS = 5.5D;
	private static final double EXPECTED_RESTART_DELAY_TICKS = 6.0D;
	private static final double MAX_STORED_RESTART_ADVANTAGE_TICKS = 20.0D;

	public RestartCheck(BreakSpeedLimiter parentCheck) {
		super(parentCheck, RestartCheck.BreakSpeedStartMeta.class);
	}

	@OnReceive(stage = AFTER, priority = NORMAL)
	public void tickUpdate(User user, OncePerTick packet) {
		if (!user.meta().movement().countsAsClientTick(packet)) return;
		ProtocolMetadata clientData = user.meta().protocol();
		if (clientData.emptyFlyingPacketsAreExplicitlySentCLIENTSIDE() || clientData.sendsClientTickEnd()) {
			metaOf(user).ticks++;
		}
	}

	public void receiveBlockAction(User user, Cancellable cancellable, PlayerDigAction digType, BlockPosition blockPosition) {
		BreakSpeedStartMeta meta = metaOf(user);
		ProtocolMetadata clientData = user.meta().protocol();

		switch (digType) {
			case START_DESTROY_BLOCK: {
				if (blockPosition == null) return;
				if (isRepeatedActiveStart(meta.breakProcess, meta.targetBlockPosition, blockPosition)) {
					return;
				}

				if (!clientData.emptyFlyingPacketsAreExplicitlySentCLIENTSIDE() && !clientData.sendsClientTickEnd()) {
					meta.breakProcess = true;
					meta.targetBlockPosition = blockPosition;
					break;
				}

				int ticksBetween = meta.ticks - meta.blockBreakTick;
				double restartDelay = resolveRestartDelayTicks(ticksBetween);
				double balance = clampBalance(meta.blockBreakStartVL, user.latency() / 50D);
				if (restartDelay >= CLOSE_ENOUGH_RESTART_DELAY_TICKS) {
					balance *= 0.9D;
				} else {
					balance += EXPECTED_RESTART_DELAY_TICKS - restartDelay;
				}
				meta.blockBreakStartVL = balance;

				if (balance > MAX_STORED_RESTART_ADVANTAGE_TICKS
					&& meta.restartFlagBreakSequence != meta.blockBreakSequence) {
					String message = "started breaking too quickly";
					String details = ((int) restartDelay) + " ticks between";
					ViolationProcessor violationProcessor = Modules.violationProcessor();
					Violation violation = Violation.builderFor(BreakSpeedLimiter.class)
						.forUser(user).withMessage(message).withDetails(details).withVL(5)
						.build();
					ViolationContext violationContext = violationProcessor.processViolation(violation);
					if (violationContext.shouldCounterThreat()) {
						cancellable.setCancelled(true);
						meta.cancelNextStop = true;
					}
					meta.restartFlagBreakSequence = meta.blockBreakSequence;
				}
				meta.breakProcess = true;
				meta.targetBlockPosition = blockPosition;
				break;
			}
			case STOP_DESTROY_BLOCK: {
				meta.blockBreakTick = meta.ticks;
				meta.blockBreakSequence++;
				meta.breakProcess = false;
				meta.targetBlockPosition = null;
				if (meta.cancelNextStop) {
					meta.cancelNextStop = false;
					cancellable.setCancelled(true);
					if (blockPosition != null) {
						parentCheck().refreshAfterCancelledBreak(user, blockPosition);
					}
				}
				break;
			}
			case ABORT_DESTROY_BLOCK:
				meta.breakProcess = false;
				meta.targetBlockPosition = null;
				meta.cancelNextStop = false;
				break;
		}
	}

	static boolean isRepeatedActiveStart(
		boolean breakProcess,
		BlockPosition targetBlockPosition,
		BlockPosition blockPosition) {
		return breakProcess && targetBlockPosition != null && targetBlockPosition.equals(blockPosition);
	}

	static double resolveRestartDelayTicks(int ticksBetween) {
		return Math.max(0, ticksBetween);
	}

	private static double clampBalance(double balance, double balanceLimit) {
		double limit = Math.max(MAX_STORED_RESTART_ADVANTAGE_TICKS, balanceLimit);
		return MathHelper.minmax(-limit, balance, limit);
	}

	public static final class BreakSpeedStartMeta extends CheckCustomMetadata {
		private BlockPosition targetBlockPosition;
		private int ticks;
		private int blockBreakTick;
		private long blockBreakSequence;
		private boolean breakProcess;
		private double blockBreakStartVL;
		private long restartFlagBreakSequence = Long.MIN_VALUE;
		private boolean cancelNextStop;
	}
}
