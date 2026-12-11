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

package de.jpx3.intave.module.feedback.key;

import de.jpx3.intave.module.feedback.FeedbackQueue;
import de.jpx3.intave.module.feedback.IdGeneratorMode;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;

abstract class ShortKeyGenerator implements KeyGenerator {
	protected boolean sharesTransactionSequence() {
		return true;
	}

	@Override
	public final long next(User user, long lastKey) {
		ConnectionMetadata connection = user.meta().connection();
		FeedbackQueue queue = connection.feedbackQueue();
		long now = System.currentTimeMillis();
		connection.feedbackUserKeyRandom.setSeed(now ^ System.nanoTime() ^ queue.size() ^ user.id().hashCode());
		boolean sequenced = sharesTransactionSequence();
		long effectiveLast = sequenced ? connection.lastShortFeedbackKey : lastKey;
		IdGeneratorMode mode = sequenced ? IdGeneratorMode.modeOfTheDay() : IdGeneratorMode.FULL_RANDOM;
		for (int attempt = 0; attempt < 100; attempt++) {
			long key = mode.generate(user, effectiveLast);
			if (key < Short.MIN_VALUE || key > Short.MAX_VALUE) {
				key = IdGeneratorMode.highestCompatibility().generate(user, effectiveLast);
			}
			if (key != effectiveLast && !queue.hasUserKey(key)) {
				if (sequenced) {
					connection.lastShortFeedbackKey = key;
				}
				return key;
			}
			// A sequential mode would keep producing the same occupied key.
			if (mode != IdGeneratorMode.highestCompatibility()) {
				mode = IdGeneratorMode.FULL_RANDOM;
			}
		}
		// The queue can track duplicate keys if the available range is exhausted.
		long fallback = IdGeneratorMode.FULL_RANDOM.generate(user, effectiveLast);
		if (sequenced) {
			connection.lastShortFeedbackKey = fallback;
		}
		return fallback;
	}
}
