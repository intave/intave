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

package de.jpx3.intave.module.feedback.analysis;

import de.jpx3.intave.module.feedback.key.*;

public enum FeedbackTransport {
  PING, TRANSACTION, COOKIE, RESOURCE_PACK;

  public static FeedbackTransport of(KeyGenerator generator) {
    if (generator instanceof PingKeyGenerator) return PING;
    if (generator instanceof TransactionKeyGenerator) return TRANSACTION;
    if (generator instanceof CookieKeyGenerator) return COOKIE;
    if (generator instanceof ResourcePackKeyGenerator) return RESOURCE_PACK;
    throw new IllegalArgumentException("Unsupported feedback generator " + generator);
  }
}
