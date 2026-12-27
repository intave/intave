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

package de.jpx3.intave.share;

import de.jpx3.intave.share.opt.PackedIntCube;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PackedIntCubeTest {
  @Test
  void linearAccessAndCopiesUseTheSamePackedLayout() {
    PackedIntCube cube = new PackedIntCube(4, 3);
    assertEquals(3 * Long.BYTES, cube.byteSize());
    cube.set(1, 1, 1, 7);
    assertEquals(7, cube.get(21));
    assertThrows(IndexOutOfBoundsException.class, () -> cube.get(-1));
    assertThrows(IndexOutOfBoundsException.class, () -> cube.set(64, 1));
    cube.setMutable(false);
    assertFalse(cube.set(21, 0));
    PackedIntCube copy = cube.mutableCopy();
    assertEquals(cube.hash(), copy.hash());
    assertTrue(copy.set(21, 0));
    assertEquals(0, copy.get(1, 1, 1));
    assertEquals(7, cube.get(21));
    assertNotEquals(cube.hash(), copy.hash());
  }

  @Test
  void mutabilityCanBeDisabledAndReenabled() {
    PackedIntCube cube = new PackedIntCube(2);
    assertTrue(cube.isMutable());
    assertTrue(cube.set(1, 0, 0, 1));
    long hash = cube.hash();
    assertTrue(cube.set(1, 0, 0, 1));

    cube.setMutable(false);
    assertFalse(cube.isMutable());
    assertFalse(cube.set(1, 0, 0, 1));
    assertFalse(cube.set(1, 0, 0, 17));
    assertEquals(1, cube.get(1, 0, 0));
    assertEquals(1, cube.bitsPerEntry());
    assertEquals(hash, cube.hash());

    cube.setMutable(true);
    assertTrue(cube.isMutable());
    assertTrue(cube.set(1, 0, 0, 17));
    assertEquals(17, cube.get(1, 0, 0));
    assertNotEquals(hash, cube.hash());
  }

  @Test
  void hashDependsOnCellPositionsAndValuesAcrossPackingWidths() {
    PackedIntCube cube = new PackedIntCube(3);
    long emptyHash = cube.hash();
    assertNotEquals(emptyHash, new PackedIntCube(2).hash());
    cube.set(1, 0, 0, 1);
    long oneCellHash = cube.hash();
    assertNotEquals(emptyHash, oneCellHash);
    assertEquals(oneCellHash, cube.hash());
    cube.set(1, 0, 0, 1);
    assertEquals(oneCellHash, cube.hash());
    for (int bits = 1; bits <= Integer.SIZE; bits++) {
      PackedIntCube other = new PackedIntCube(3, bits);
      other.set(1, 0, 0, 1);
      assertEquals(oneCellHash, other.hash());
    }
    cube.set(1, 0, 0, 0);
    cube.set(0, 1, 0, 1);
    assertNotEquals(oneCellHash, cube.hash());
    cube.set(0, 1, 0, 0);
    cube.set(1, 0, 0, Integer.MIN_VALUE);
    assertNotEquals(oneCellHash, cube.hash());
    cube.set(1, 0, 0, 1);
    assertEquals(oneCellHash, cube.hash());
  }

  @Test
  void growsThroughEveryWidthAndPreservesTheWholeCube() {
    int side = 5;
    PackedIntCube store = new PackedIntCube(side);
    int[][][] expected = new int[side][side][side];
    Random random = new Random(19835);
    assertEquals(side, store.sideLength());
    assertEquals(1, store.bitsPerEntry());
    assertCube(expected, store);

    for (int bits = 1; bits <= Integer.SIZE; bits++) {
      int firstValueAtWidth = 1 << (bits - 1);
      store.set(4, 3, 2, firstValueAtWidth);
      expected[4][3][2] = firstValueAtWidth;
      assertEquals(bits, store.bitsPerEntry());
      assertCube(expected, store);

      int mask = (int) ((1L << bits) - 1);
      for (int x = 0; x < side; x++) {
        for (int y = 0; y < side; y++) {
          for (int z = 0; z < side; z++) {
            int value = random.nextInt() & mask;
            store.set(x, y, z, value);
            expected[x][y][z] = value;
          }
        }
      }
      assertCube(expected, store);
    }
  }

  @Test
  void clearingValuesAtEveryInitialWidthLeavesAdjacentCellsIntact() {
    int side = 5;
    for (int bits = 1; bits <= Integer.SIZE; bits++) {
      PackedIntCube store = new PackedIntCube(side, bits);
      int maximum = (int) ((1L << bits) - 1);
      int[][][] expected = new int[side][side][side];
      for (int x = 0; x < side; x++) {
        for (int y = 0; y < side; y++) {
          for (int z = 0; z < side; z++) {
            store.set(x, y, z, maximum);
            expected[x][y][z] = maximum;
          }
        }
      }
      for (int x = 0; x < side; x++) {
        for (int y = 0; y < side; y++) {
          for (int z = (x + y) % 2; z < side; z += 2) {
            store.set(x, y, z, 0);
            expected[x][y][z] = 0;
          }
        }
      }
      assertEquals(bits, store.bitsPerEntry());
      assertCube(expected, store);
    }
  }

  @Test
  void widensOverlappingEntriesWithinTheSameThreeWords() {
    // 27 entries at either 5 or 6 bits occupy three words, with entries crossing word boundaries.
    PackedIntCube store = new PackedIntCube(3, 5);
    int[][][] expected = new int[3][3][3];
    for (int y = 0; y < 3; y++) {
      for (int z = 0; z < 3; z++) {
        for (int x = 0; x < 3; x++) {
          int value = 1 + x + 3 * z + 9 * y;
          store.set(x, y, z, value);
          expected[x][y][z] = value;
        }
      }
    }
    store.set(0, 0, 0, 32);
    expected[0][0][0] = 32;
    assertEquals(6, store.bitsPerEntry());
    assertCube(expected, store);
  }

  @Test
  void growsDirectlyToTheRequiredWidthForSparseLargeValues() {
    PackedIntCube store = new PackedIntCube(2);
    store.set(1, 0, 0, 1);
    store.set(0, 1, 0, Integer.MAX_VALUE);
    assertEquals(31, store.bitsPerEntry());
    store.set(0, 0, 1, -1);
    assertEquals(32, store.bitsPerEntry());
    assertEquals(1, store.get(1, 0, 0));
    assertEquals(Integer.MAX_VALUE, store.get(0, 1, 0));
    assertEquals(-1, store.get(0, 0, 1));
    store.set(0, 0, 1, Integer.MIN_VALUE);
    assertEquals(Integer.MIN_VALUE, store.get(0, 0, 1));
  }

  @Test
  void rejectsInvalidSizesWidthsAndCoordinatesBeforeChangingTheStore() {
    for (int side : new int[]{-1, 0, 1291, Integer.MAX_VALUE}) {
      assertThrows(IllegalArgumentException.class, () -> new PackedIntCube(side));
    }
    assertThrows(IllegalArgumentException.class, () -> new PackedIntCube(1, 0));
    assertThrows(IllegalArgumentException.class, () -> new PackedIntCube(1, 33));
    PackedIntCube store = new PackedIntCube(1);
    for (int outside : new int[]{-1, 1}) {
      assertThrows(IndexOutOfBoundsException.class, () -> store.get(outside, 0, 0));
      assertThrows(IndexOutOfBoundsException.class, () -> store.get(0, outside, 0));
      assertThrows(IndexOutOfBoundsException.class, () -> store.get(0, 0, outside));
      assertThrows(IndexOutOfBoundsException.class, () -> store.set(outside, 0, 0, -1));
      assertThrows(IndexOutOfBoundsException.class, () -> store.set(0, outside, 0, -1));
      assertThrows(IndexOutOfBoundsException.class, () -> store.set(0, 0, outside, -1));
    }
    assertEquals(1, store.bitsPerEntry());
    assertEquals(0, store.get(0, 0, 0));
  }

  private static void assertCube(int[][][] expected, PackedIntCube store) {
    for (int x = 0; x < expected.length; x++) {
      for (int y = 0; y < expected[x].length; y++) {
        for (int z = 0; z < expected[x][y].length; z++) {
          assertEquals(expected[x][y][z], store.get(x, y, z));
        }
      }
    }
  }
}
