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

package de.jpx3.intave.cloud.protocol;

import ac.intave.cloud.protocol.packets.player.ServerboundICER;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class AttestationsTest {
  @Test
  void registrationDoesNotWaitForRetryWrite() {
    Attestations pending = new Attestations();
    pending.add(new Attestation(new ServerboundICER(), 3, 0, SECONDS));
    Attestation report = new Attestation(new ServerboundICER(), 3, 60, SECONDS);

    try (var sender = Executors.newSingleThreadExecutor()) {
      pending.forEachResendable(ignored -> {
        var registration = sender.submit(() -> pending.add(report));
        assertDoesNotThrow(() -> registration.get(5, SECONDS));
      });
    }

    assertTrue(pending.contains(report.idempotencyKey()));
  }

  @Test
  void confirmationDuringAWriteStopsTheNextRetry() {
    Attestations pending = new Attestations();
    var first = new ServerboundICER();
    var second = new ServerboundICER();
    pending.add(new Attestation(first, 3, 0, SECONDS));
    pending.add(new Attestation(second, 3, 0, SECONDS));
    var initialRequests = List.of(first.requestId(), second.requestId());
    List<UUID> retries = new ArrayList<>();

    pending.forEachResendable(packet -> {
      retries.add(packet.requestId());
      pending.confirm(initialRequests);
    });

    assertEquals(1, retries.size());
    assertFalse(pending.contains(first.idempotencyToken()));
    assertFalse(pending.contains(second.idempotencyToken()));
  }

  @Test
  void lateConfirmationForFirstRequestStopsRetries() {
    Attestations pending = new Attestations();
    ServerboundICER report = new ServerboundICER();
    Attestation attestation = new Attestation(report, 3, 0, SECONDS);
    pending.add(attestation);
    UUID firstRequest = report.requestId();
    assertNotNull(firstRequest);

    List<UUID> retries = new ArrayList<>();
    pending.forEachResendable(packet -> {
      assertEquals(attestation.idempotencyKey(), packet.idempotencyToken());
      retries.add(packet.requestId());
    });
    assertEquals(1, retries.size());
    assertNotEquals(firstRequest, retries.get(0));

    pending.confirm(List.of(firstRequest));
    pending.forEachResendable(packet -> retries.add(packet.requestId()));
    assertFalse(pending.contains(attestation.idempotencyKey()));
    assertEquals(1, retries.size());
  }
}
