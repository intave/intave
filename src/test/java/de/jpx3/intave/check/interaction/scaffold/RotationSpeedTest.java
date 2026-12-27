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

package de.jpx3.intave.check.interaction.scaffold;

import de.jpx3.intave.share.BlockPosition;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RotationSpeedTest {
  @Test
  void bridgeScanSurvivesEvictionOfTheOldestPlacement() {
    // Simulate another placement evicting the oldest block as the scan starts.
    List<RotationSpeed.PlacedBlock> history = new CopyOnWriteArrayList<>() {
      @Override
      public RotationSpeed.PlacedBlock get(int index) {
        if (size() == 12) {
          remove(0);
        }
        return super.get(index);
      }

      @Override
      public Iterator<RotationSpeed.PlacedBlock> iterator() {
        Iterator<RotationSpeed.PlacedBlock> snapshot = super.iterator();
        if (size() == 12) {
          remove(0);
        }
        return snapshot;
      }
    };
    for (int x = 0; x < 12; x++) {
      history.add(placement(x));
    }
    assertTrue(RotationSpeed.isBridgeCreation(history));
    assertEquals(11, history.size());
  }

  @Test
  void bridgeRequiresFourSamplesAndMoreThanThirtyPercentConnectedPairs() {
    List<RotationSpeed.PlacedBlock> history = new ArrayList<>();
    for (int x = 0; x < 3; x++) {
      history.add(placement(x));
    }
    assertFalse(RotationSpeed.isBridgeCreation(history));
    history.add(placement(3));
    assertTrue(RotationSpeed.isBridgeCreation(history));
    for (int x = 4; x < 11; x++) {
      history.add(placement(x * 2));
    }
    assertFalse(RotationSpeed.isBridgeCreation(history));
  }

  @Test
  void verticalStackIsNotABridge() {
    List<RotationSpeed.PlacedBlock> history = new ArrayList<>();
    for (int y = 64; y < 68; y++) {
      history.add(new RotationSpeed.PlacedBlock(new BlockPosition(0, y, 0), new BlockPosition(0, y - 1, 0)));
    }
    assertFalse(RotationSpeed.isBridgeCreation(history));
  }

  private static RotationSpeed.PlacedBlock placement(int x) {
    return new RotationSpeed.PlacedBlock(new BlockPosition(x, 64, 0), new BlockPosition(x - 1, 64, 0));
  }

  @Test
  void ignoresSamplesOutsideTheRotationWindow() {
    List<RotationSpeed.RotationSample> history = new ArrayList<>();
    RotationSpeed.recordRotation(history, 100.0F, 0);
    RotationSpeed.recordRotation(history, 200.0F, 4999);

    assertEquals(200.0, RotationSpeed.rotationSum(history, 5001));
    assertEquals(1, history.size());
  }

  @Test
  void keepsSamplesOnTheWindowBoundary() {
    List<RotationSpeed.RotationSample> history = new ArrayList<>();
    RotationSpeed.recordRotation(history, 100.0F, 0);

    // Samples exactly on the cutoff remain part of the active window.
    assertEquals(100.0, RotationSpeed.rotationSum(history, 5000));
    assertEquals(1, history.size());
  }

  @Test
  void capsTheNumberOfRotationSamples() {
    List<RotationSpeed.RotationSample> history = new ArrayList<>();
    for (int i = 0; i < 101; i++) {
      RotationSpeed.recordRotation(history, 1.0F, i);
    }

    assertEquals(100, history.size());
    assertEquals(100.0, RotationSpeed.rotationSum(history, 101));
  }
}
