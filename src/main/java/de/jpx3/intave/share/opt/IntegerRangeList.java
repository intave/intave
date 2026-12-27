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

package de.jpx3.intave.share.opt;

import java.util.AbstractList;
import java.util.Collection;
import java.util.Iterator;
import java.util.RandomAccess;
import java.util.Spliterator;
import java.util.stream.IntStream;

public final class IntegerRangeList extends AbstractList<Integer> implements RandomAccess {
	private final int minInclusive;
	private final int maxInclusive;

	public IntegerRangeList(int minInclusive, int maxInclusive) {
		this.minInclusive = minInclusive;
		this.maxInclusive = maxInclusive;
	}

	@Override
	public Integer get(int index) {
		if (index < 0 || index >= size()) {
			throw new IndexOutOfBoundsException("Index: " + index + ", size: " + size());
		}
		return minInclusive + index;
	}

	@Override
	public int size() {
		long length = (long) maxInclusive - minInclusive + 1;
		return (int) Math.min(Math.max(0L, length), Integer.MAX_VALUE);
	}

	@Override
	public Iterator<Integer> iterator() {
		return IntStream.rangeClosed(minInclusive, maxInclusive).iterator();
	}

	@Override
	public Spliterator<Integer> spliterator() {
		if (isEmpty()) {
			return super.spliterator();
		}
		return IntStream.rangeClosed(minInclusive, maxInclusive).spliterator();
	}

	@Override
	public boolean contains(Object element) {
		if (!(element instanceof Integer)) {
			return false;
		}
		int value = (Integer) element;
		return value >= minInclusive && value <= maxInclusive;
	}

	@Override
	public int indexOf(Object element) {
		if (!contains(element)) {
			return -1;
		}
		long index = (long) (Integer) element - minInclusive;
		if (index >= Integer.MAX_VALUE) {
			throw new ArithmeticException("Range index exceeds the list size limit: " + index);
		}
		return (int) index;
	}

	@Override
	public int lastIndexOf(Object element) {
		return indexOf(element);
	}

	@Override
	public boolean containsAll(Collection<?> values) {
		if (values instanceof IntegerRangeList) {
			IntegerRangeList range = (IntegerRangeList) values;
			return range.isEmpty() || (minInclusive <= range.minInclusive && maxInclusive >= range.maxInclusive);
		}
		return super.containsAll(values);
	}

	@Override
	public boolean equals(Object other) {
		if (other instanceof IntegerRangeList) {
			IntegerRangeList range = (IntegerRangeList) other;
			return (minInclusive == range.minInclusive && maxInclusive == range.maxInclusive) || (isEmpty() && range.isEmpty());
		}
		return super.equals(other);
	}
}
