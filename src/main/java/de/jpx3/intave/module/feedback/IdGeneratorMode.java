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

package de.jpx3.intave.module.feedback;

import de.jpx3.intave.user.User;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiFunction;

public enum IdGeneratorMode {
  FULL_RANDOM((user, last) -> (long) (user.meta().connection().feedbackUserKeyRandom.nextInt(FeedbackSender.MAX_USER_KEY - FeedbackSender.MIN_USER_KEY) + FeedbackSender.MIN_USER_KEY)),
  POSITIVE_RANDOM((user, last) -> (long) (user.meta().connection().feedbackUserKeyRandom.nextInt(FeedbackSender.MAX_USER_KEY))),
  NEGATIVE_RANDOM(POSITIVE_RANDOM.generator.andThen(key -> -key)),
  SPOOF_GRIM((user, last) -> last == Long.MIN_VALUE || last <= Short.MIN_VALUE || last > 0 ? 0L : (last - 1)),
  SPOOF_VULCAN((user, last) -> last == Long.MIN_VALUE ? 0L : (last == 0 || last < Short.MIN_VALUE || last >= -1 ? (long) Short.MIN_VALUE : last + 1)),
  SPOOF_MATRIX((user, last) -> last < 100 || last >= Short.MAX_VALUE ? 100L : (last + 1)),
  SPOOF_KARHU((user, last) -> last == Long.MIN_VALUE ? (long) (Short.MIN_VALUE + 1) : (last == Short.MIN_VALUE + 1 || last <= Short.MIN_VALUE + 2 || last > -3000 ? -3000L : last - 1)),
  SPOOF_VERUS((user, last) -> last < 200 || last >= Short.MAX_VALUE ? (long) ThreadLocalRandom.current().nextInt(200, 20000) : (last + 1)),
  SPOOF_POLAR((user, last) -> last == Long.MIN_VALUE ? -2900L : (last == -2900 || last <= -2899 || last > -250 ? -250L : last - 1));

  private static final IdGeneratorMode[] SPOOF_MODES = {
    SPOOF_GRIM, SPOOF_VULCAN, SPOOF_MATRIX, SPOOF_KARHU, SPOOF_VERUS, SPOOF_POLAR
  };

  private final BiFunction<? super User, ? super Long, Long> generator;

  IdGeneratorMode(BiFunction<? super User, ? super Long, Long> generator) {
    this.generator = generator;
  }

  public long generate(User user, long lastId) {
    return this.generator.apply(user, lastId);
  }

  public static IdGeneratorMode highestCompatibility() {
    return NEGATIVE_RANDOM;
  }

  private static final long MILLIS_PER_DAY = 86_400_000L;

  public static IdGeneratorMode modeForDay(long epochDay) {
    long mixed = (epochDay ^ 0x517cc1b727220a95L) * 0x9e3779b97f4a7c15L;
    mixed = (mixed ^ (mixed >>> 30)) * 0xbf58476d1ce4e5b9L;
    mixed = (mixed ^ (mixed >>> 27)) * 0x94d049bb133111ebL;
    mixed ^= (mixed >>> 31);
    return SPOOF_MODES[(int) Long.remainderUnsigned(mixed, SPOOF_MODES.length)];
  }

  public static IdGeneratorMode modeOfTheDay() {
    return modeForDay(System.currentTimeMillis() / MILLIS_PER_DAY);
  }
}
