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

package de.jpx3.intave.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Base64RuntimeCheckTest {
  @Test
  void recognizesAffectedReleaseLinesAndVendorSuffixes() {
    for (String release : new String[] {
      "1.8.0_511-perf-b33", "17.0.6+10", "17.0.21.0.3+1-LTS", "18.0.2",
      "21.0.13+9-LTS", "21.0.13.1-ea+1", "24.0.2+12", "25.0.5+7", "26", "27.0.1+11"
    }) {
      assertTrue(Base64RuntimeCheck.affectedRelease(release), release);
    }
  }

  @Test
  void skipsUnaffectedAndPatchedReleases() {
    for (String release : new String[] {
      "1.7.0_342-b01", "1.8.0_511-b33", "1.8.0_513-perf-b04", "11.0.13+8", "17.0.5+8", "17.0.6-ea+1",
      "17.0.21.1+2-LTS", "21.0.13.1+2", "25.0.5.1+2", "27.0.1.1+4", "21.0.14+1", "28",
      "unknown", "21.bad", "99999999999"
    }) {
      assertFalse(Base64RuntimeCheck.affectedRelease(release), release);
    }
  }

  @Test
  void requiresAllCpuFeaturesAsWholeFlags() {
    assertTrue(Base64RuntimeCheck.hasRequiredFeatures("avx512f  bmi2\tavx512bw avx512vbmi"));
    assertFalse(Base64RuntimeCheck.hasRequiredFeatures("avx512f bmi2 avx512bw avx512_vbmi2"));
    assertFalse(Base64RuntimeCheck.hasRequiredFeatures("avx512f bmi1 avx512bw avx512vbmi"));
  }
}
