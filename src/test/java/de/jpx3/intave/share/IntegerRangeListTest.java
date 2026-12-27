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

import de.jpx3.intave.share.opt.IntegerRangeList;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.RandomAccess;
import java.util.Spliterator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class IntegerRangeListTest {
  @Test
  void includesBothBoundsAndIteratesInAscendingOrder() {
    IntegerRangeList range = new IntegerRangeList(-1, 2);
    List<Integer> expected = List.of(-1, 0, 1, 2);
    assertInstanceOf(RandomAccess.class, range);
    assertEquals(expected, range);
    assertEquals(range, expected);
    assertNotEquals(range, List.of(2, 0, -1, 1));
    assertEquals(expected.hashCode(), range.hashCode());
    assertArrayEquals(new Integer[]{-1, 0, 1, 2}, range.toArray(new Integer[0]));
    assertFalse(range.contains(-2));
    assertFalse(range.contains(3));
    assertFalse(range.contains(1L));
    assertFalse(range.contains(null));
  }

  @Test
  void indexesValuesRelativeToTheLowerBound() {
    IntegerRangeList range = new IntegerRangeList(-2, 2);
    for (int index = 0; index < range.size(); index++) {
      int value = index - 2;
      assertEquals(value, range.get(index));
      assertEquals(index, range.indexOf(value));
      assertEquals(index, range.lastIndexOf(value));
    }
    assertEquals(-1, range.indexOf(-3));
    assertEquals(-1, range.indexOf(3));
    assertEquals(-1, range.indexOf(1L));
    assertEquals(-1, range.lastIndexOf(null));
    assertEquals(List.of(-1, 0, 1), range.subList(1, 4));
    assertThrows(IndexOutOfBoundsException.class, () -> range.get(-1));
    assertThrows(IndexOutOfBoundsException.class, () -> range.get(range.size()));
  }

  @Test
  void reversedBoundsGiveAnEmptyList() {
    IntegerRangeList empty = new IntegerRangeList(Integer.MAX_VALUE, Integer.MIN_VALUE);
    assertTrue(empty.isEmpty());
    assertEquals(Collections.emptyList(), empty);
    assertEquals(new IntegerRangeList(1, 0), empty);
    assertEquals(1, empty.hashCode());
    assertTrue(empty.spliterator().hasCharacteristics(Spliterator.ORDERED));
    assertThrows(IndexOutOfBoundsException.class, () -> empty.get(0));
    assertThrows(NoSuchElementException.class, empty.iterator()::next);
  }

  @Test
  void singletonAtMaximumDoesNotWrapAround() {
    IntegerRangeList singleton = new IntegerRangeList(Integer.MAX_VALUE, Integer.MAX_VALUE);
    assertEquals(1, singleton.size());
    assertEquals(Integer.MAX_VALUE, singleton.get(0));
    assertThrows(IndexOutOfBoundsException.class, () -> singleton.get(1));
    Iterator<Integer> iterator = singleton.iterator();
    assertEquals(Integer.MAX_VALUE, iterator.next());
    assertFalse(iterator.hasNext());
    assertThrows(NoSuchElementException.class, iterator::next);
  }

  @Test
  void fullRangeRetainsItsExactLengthBeyondTheListSizeLimit() {
    IntegerRangeList all = new IntegerRangeList(Integer.MIN_VALUE, Integer.MAX_VALUE);
    IntegerRangeList nonnegative = new IntegerRangeList(0, Integer.MAX_VALUE);
    assertEquals(Integer.MAX_VALUE, all.size());
    assertEquals(1L << 32, all.spliterator().getExactSizeIfKnown());
    assertEquals(Integer.MIN_VALUE, all.get(0));
    assertEquals(-2, all.get(Integer.MAX_VALUE - 1));
    assertEquals(Integer.MAX_VALUE - 1, all.indexOf(-2));
    assertThrows(IndexOutOfBoundsException.class, () -> all.get(all.size()));
    assertTrue(all.contains(Integer.MAX_VALUE));
    assertThrows(ArithmeticException.class, () -> all.indexOf(-1));
    assertThrows(ArithmeticException.class, () -> all.indexOf(Integer.MAX_VALUE));
    assertTrue(all.containsAll(nonnegative));
    assertFalse(nonnegative.containsAll(all));
    assertFalse(all.equals(nonnegative));
  }

  @Test
  void cannotModifyTheRange() {
    IntegerRangeList range = new IntegerRangeList(1, 3);
    assertThrows(UnsupportedOperationException.class, () -> range.add(4));
    assertThrows(UnsupportedOperationException.class, () -> range.set(0, 4));
    assertThrows(UnsupportedOperationException.class, () -> range.remove(2));
    assertThrows(UnsupportedOperationException.class, range::clear);
  }
}
