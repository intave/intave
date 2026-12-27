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

import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;

public final class PackedIntCube {
  private final int sideLength;
  private final int cellCount;
  private boolean mutable = true;
  private int bitsPerEntry;
  private long[] words;
  private long cachedHash;
  private volatile boolean hashValid;

  public PackedIntCube(int sideLength) {
    this(sideLength, 1);
  }

  public PackedIntCube(int sideLength, int initialBitsPerEntry) {
    if (sideLength <= 0 || (long) sideLength * sideLength > Integer.MAX_VALUE / sideLength) {
      throw new IllegalArgumentException("Section volume must fit in a positive int");
    }
    if (initialBitsPerEntry < 1 || initialBitsPerEntry > Integer.SIZE) {
      throw new IllegalArgumentException("Bits per entry must be between 1 and 32");
    }
    this.sideLength = sideLength;
    this.cellCount = sideLength * sideLength * sideLength;
    this.bitsPerEntry = initialBitsPerEntry;
    this.words = new long[wordCount(initialBitsPerEntry)];
  }

  private PackedIntCube(PackedIntCube source) {
    sideLength = source.sideLength;
    cellCount = source.cellCount;
    bitsPerEntry = source.bitsPerEntry;
    words = source.words.clone();
  }

  public PackedIntCube mutableCopy() {
    return new PackedIntCube(this);
  }

  public int byteSize() {
    return words.length * Long.BYTES;
  }

  public int sideLength() {
    return sideLength;
  }

  public int bitsPerEntry() {
    return bitsPerEntry;
  }

  public boolean isMutable() {
    return mutable;
  }

  public void setMutable(boolean mutable) {
    this.mutable = mutable;
  }

  public long hash() {
    if (hashValid) {
      return cachedHash;
    }
    Hasher hasher = Hashing.murmur3_128().newHasher();
    hasher.putInt(sideLength);
    for (int i = 0; i < cellCount; i++) {
      hasher.putInt(read(i));
    }
    cachedHash = hasher.hash().asLong();
    hashValid = true;
    return cachedHash;
  }

  public int get(int x, int y, int z) {
    return read(index(x, y, z));
  }

  public int get(int index) {
    checkIndex(index);
    return read(index);
  }

  public boolean set(int x, int y, int z, int value) {
    if (!mutable) {
      return false;
    }
    setValue(index(x, y, z), value);
    return true;
  }

  public boolean set(int index, int value) {
    if (!mutable) {
      return false;
    }
    checkIndex(index);
    setValue(index, value);
    return true;
  }

  private void setValue(int index, int value) {
    if (hashValid) {
      if (read(index) == value) {
        return;
      }
      hashValid = false;
    }
    int requiredBits = Integer.SIZE - Integer.numberOfLeadingZeros(value);
    if (requiredBits > bitsPerEntry) {
      grow(requiredBits);
    }
    write(words, bitsPerEntry, index, value);
  }

  private int wordCount(int bits) {
    return (int) (((long) cellCount * bits + 63) >>> 6);
  }

  private void grow(int newBits) {
    int length = wordCount(newBits);
    long[] target = length > words.length ? new long[length] : words;
    for (int i = cellCount - 1; i >= 0; i--) {
      write(target, newBits, i, read(i));
    }
    words = target;
    bitsPerEntry = newBits;
  }

  private int index(int x, int y, int z) {
    if (x < 0 || x >= sideLength || y < 0 || y >= sideLength || z < 0 || z >= sideLength) {
      throw new IndexOutOfBoundsException("Position (" + x + ", " + y + ", " + z + ") outside section of side " + sideLength);
    }
    return (y * sideLength + z) * sideLength + x;
  }

  private void checkIndex(int index) {
    if (index < 0 || index >= cellCount) {
      throw new IndexOutOfBoundsException("Cell index " + index + " outside cube of side " + sideLength);
    }
  }

  private int read(int index) {
    long bitIndex = (long) index * bitsPerEntry;
    int firstWord = (int) (bitIndex >>> 6);
    int lastWord = (int) ((bitIndex + bitsPerEntry - 1) >>> 6);
    int offset = (int) (bitIndex & 63);
    long value = (words[firstWord] >>> offset) | (words[lastWord] << (Long.SIZE - offset));
    return (int) (value & ((1L << bitsPerEntry) - 1));
  }

  private static void write(long[] target, int bits, int index, int value) {
    long bitIndex = (long) index * bits;
    int word = (int) (bitIndex >>> 6);
    int offset = (int) (bitIndex & 63);
    long mask = (1L << bits) - 1;
    long field = value & mask;
    target[word] = (target[word] & ~(mask << offset)) | (field << offset);
    if (offset + bits > Long.SIZE) {
      int firstWordBits = Long.SIZE - offset;
      long spillMask = mask >>> firstWordBits;
      target[word + 1] = (target[word + 1] & ~spillMask) | (field >>> firstWordBits);
    }
  }
}
