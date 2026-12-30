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

package de.jpx3.intave.check.interaction.interaction;

import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.packet.contract.immutable.RespawnPacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;

import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.share.PlayerDigAction.*;

public final class RestartCheck extends MetaCheckPart<Interaction, RestartCheck.BreakSpeedStartMeta> {
	private static final Correction EARLY_RESTART = Correction.builderFor(Interaction.class)
		.withType(CorrectionType.BLOCK_BREAK_PREVENTION)
		.withReason("early_restart")
		.build();

	private static final int EXPECTED_RESTART_DELAY_TICKS = 6;
	private static final double MAX_STORED_RESTART_ADVANTAGE_TICKS = 20.0D;

	private final CompletionDurationCheck completion;

	public RestartCheck(Interaction parentCheck, CompletionDurationCheck completion) {
		super(parentCheck, RestartCheck.BreakSpeedStartMeta.class);
		this.completion = completion;
	}

	@OnSend(stage = AFTER)
	public void sentRespawn(User user, RespawnPacket packet) {
		resetMining(user, metaOf(user));
	}

	private void resetMining(User user, BreakSpeedStartMeta meta) {
		meta.acknowledgedRespawns = user.meta().movement().acknowledgedRespawns;
		abortBreak(meta);
		// The first new break owes no restart delay to the previous player.
		meta.blockBreakTick = meta.ticks - EXPECTED_RESTART_DELAY_TICKS;
	}

	@OnReceive(stage = AFTER, priority = NORMAL)
	public void tickUpdate(User user, OncePerTick packet) {
		if (!user.meta().movement().countsAsClientTick(packet)) {
			return;
		}
		ProtocolMetadata clientData = user.meta().protocol();
		if (clientData.emptyFlyingPacketsAreExplicitlySent() || clientData.sendsClientTickEnd()) {
			metaOf(user).ticks++;
		}
	}

	@OnReceive(priority = EARLY)
	public void receiveBlockAction(User user, Cancellable cancellable, BlockDigPacket packet) {
		if (cancellable.isCancelled()) {
			return;
		}
		PlayerDigAction action = packet.action();
		if (action != START_DESTROY_BLOCK && action != ABORT_DESTROY_BLOCK && action != STOP_DESTROY_BLOCK) {
			return;
		}

		BlockPosition position = packet.blockPosition();
		// Both checks finish before Civbreak handles the stop, including when either check cancels it.
		int damageTicks = completion.receiveBlockAction(user, cancellable, action, position);
		BreakSpeedStartMeta meta = metaOf(user);
		if (meta.acknowledgedRespawns != user.meta().movement().acknowledgedRespawns) {
			resetMining(user, meta);
		}

		switch (action) {
			case START_DESTROY_BLOCK: {
				if (position == null || isRepeatedActiveStart(meta.breakProcess, meta.targetBlockPosition, position)) {
					return;
				}
				meta.breakProcess = true;
				meta.targetBlockPosition = position;
				meta.pendingRestartDelay = 0;
				ProtocolMetadata clientData = user.meta().protocol();
				if (!clientData.emptyFlyingPacketsAreExplicitlySent() && !clientData.sendsClientTickEnd()) {
					return;
				}

				int ticksBetween = meta.ticks - meta.blockBreakTick;
				// A new click can send START while vanilla still delays damage in continueDestroyBlock.
				if (ticksBetween > 0 && ticksBetween < EXPECTED_RESTART_DELAY_TICKS) {
					meta.pendingRestartDelay = ticksBetween;
				} else if (scoreRestart(user, meta, Math.max(0, ticksBetween))) {
					meta.cancelNextStop = Modules.correctionProcessor().apply(user, EARLY_RESTART, () -> cancellable.setCancelled(true));
				}
				break;
			}
			case STOP_DESTROY_BLOCK: {
				if (meta.pendingRestartDelay > 0 && meta.targetBlockPosition.equals(position)) {
					// The first damage tick counts toward the break. Ten damage ticks ending at 15
					// imply progress began at tick 6, even if the click arrived at tick 1.
					int delay = meta.pendingRestartDelay;
					if (damageTicks > 0) {
						delay = Math.max(delay, meta.ticks - meta.blockBreakTick - damageTicks + 1);
					}
					meta.cancelNextStop |= scoreRestart(user, meta, delay);
				}
				meta.pendingRestartDelay = 0;
				meta.blockBreakTick = meta.ticks;
				meta.blockBreakSequence++;
				meta.breakProcess = false;
				meta.targetBlockPosition = null;
				if (meta.cancelNextStop) {
					meta.cancelNextStop = false;
					if (!cancellable.isCancelled()) {
						boolean stopped = Modules.correctionProcessor().apply(user, EARLY_RESTART, () -> cancellable.setCancelled(true));
						if (stopped && position != null) {
							parentCheck().refreshAfterCancelledBreak(user, position);
						}
					}
				}
				break;
			}
			case ABORT_DESTROY_BLOCK:
				abortBreak(meta);
				break;
		}
	}

	private void abortBreak(BreakSpeedStartMeta meta) {
		meta.pendingRestartDelay = 0;
		meta.breakProcess = false;
		meta.targetBlockPosition = null;
		meta.cancelNextStop = false;
	}

	static boolean isRepeatedActiveStart(
		boolean breakProcess,
		BlockPosition targetBlockPosition,
		BlockPosition blockPosition) {
		return breakProcess && targetBlockPosition != null && targetBlockPosition.equals(blockPosition);
	}

	private boolean scoreRestart(User user, BreakSpeedStartMeta meta, int restartDelay) {
		double balance = clampBalance(meta.blockBreakStartVL, user.latency() / 50D);
		if (restartDelay >= EXPECTED_RESTART_DELAY_TICKS) {
			balance *= 0.9D;
		} else {
			balance += EXPECTED_RESTART_DELAY_TICKS - restartDelay;
		}
		meta.blockBreakStartVL = balance;

		if (balance > MAX_STORED_RESTART_ADVANTAGE_TICKS
			&& meta.restartFlagBreakSequence != meta.blockBreakSequence) {
			String details = restartDelay + " ticks between";
			ViolationProcessor violationProcessor = Modules.violationProcessor();
			Violation violation = Violation.builderFor(Interaction.class)
				.forUser(user).withTranslatedMessage("violation.breakStart").withDetails(details).withVL(5)
				.build();
			meta.restartFlagBreakSequence = meta.blockBreakSequence;
			return violationProcessor.processViolation(violation).shouldCounterThreat();
		}
		return false;
	}

	private static double clampBalance(double balance, double balanceLimit) {
		double limit = Math.max(MAX_STORED_RESTART_ADVANTAGE_TICKS, balanceLimit);
		return MathHelper.minmax(-limit, balance, limit);
	}

	public static final class BreakSpeedStartMeta extends CheckCustomMetadata {
		private int acknowledgedRespawns;
		private BlockPosition targetBlockPosition;
		private int ticks;
		private int blockBreakTick;
		private int pendingRestartDelay;
		private long blockBreakSequence;
		private boolean breakProcess;
		private double blockBreakStartVL;
		private long restartFlagBreakSequence = Long.MIN_VALUE;
		private boolean cancelNextStop;
	}
}
