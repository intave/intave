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

package de.jpx3.intave.user.storage;

import com.google.common.io.ByteArrayDataInput;
import com.google.common.io.ByteArrayDataOutput;
import org.jetbrains.annotations.NotNull;

import java.io.EOFException;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class StorageViolationEvents implements Storage, Iterable<StorageViolationEvent> {
  private static final int SESSION_TABLE_VERSION = 1;
  private final Collection<StorageViolationEvent> parent;

  public StorageViolationEvents() {
    this(new ArrayList<>());
  }

  public StorageViolationEvents(Collection<StorageViolationEvent> parent) {
    this.parent = new ArrayList<>(parent);
  }

  public int size() {
    return parent.size();
  }

  public boolean isEmpty() {
    return size() == 0;
  }

  public StorageViolationEvent first() {
    Iterator<StorageViolationEvent> iterator = parent.iterator();
    return iterator.hasNext() ? iterator.next() : null;
  }

  public StorageViolationEvent newest() {
    return stream()
      .max(Comparator.comparing(StorageViolationEvent::timestamp))
      .orElse(null);
  }

  public StorageViolationEvents sortedByAge() {
    return new StorageViolationEvents(
      stream()
        .sorted(Comparator.comparing(StorageViolationEvent::timePassedSince))
        .collect(Collectors.toList())
    );
  }

  public StorageViolationEvents withoutViolationsOlderThan(
    long value, TimeUnit unit
  ) {
    return filter(
      event -> event.timePassedSince() < unit.toMillis(value)
    );
  }

  public double matchFactor(
    Predicate<? super StorageViolationEvent> predicate
  ) {
    return (double) numMatching(predicate) / size();
  }

  public long numMatching(
    Predicate<? super StorageViolationEvent> predicate
  ) {
    return stream().filter(predicate).count();
  }

  public StorageViolationEvents fromCheck(String check) {
    return filter(event -> event.checkName().equalsIgnoreCase(check));
  }

  public StorageViolationEvents filter(
    Predicate<? super StorageViolationEvent> predicate
  ) {
    List<StorageViolationEvent> filtered = stream()
      .filter(predicate)
      .collect(Collectors.toList());
    return new StorageViolationEvents(filtered);
  }

  public Stream<StorageViolationEvent> stream() {
    return parent.stream();
  }

  @NotNull
  @Override
  public Iterator<StorageViolationEvent> iterator() {
    return parent.iterator();
  }

  @Override
  public void forEach(Consumer<? super StorageViolationEvent> action) {
    parent.forEach(action);
  }

  @Override
  public Spliterator<StorageViolationEvent> spliterator() {
    return parent.spliterator();
  }

  @Override
  public void writeTo(ByteArrayDataOutput output) {
    output.writeInt(size());
    for (StorageViolationEvent violation : this) {
      violation.writeTo(output);
    }
  }

  void writeLegacyTo(ByteArrayDataOutput output) {
    output.writeInt(size());
    for (StorageViolationEvent violation : this) violation.writeLegacyTo(output);
  }

  void writeSessionStarts(ByteArrayDataOutput output) {
    output.writeByte(SESSION_TABLE_VERSION);
    output.writeInt(size());
    for (StorageViolationEvent violation : this) output.writeLong(violation.sessionStart());
  }

  void readOptionalSessionStarts(ByteArrayDataInput input) {
    int version;
    try {
      version = input.readUnsignedByte();
    } catch (IllegalStateException failure) {
      // Guava wraps EOF when the original record ends at the player terminator.
      if (failure.getCause() instanceof EOFException) return;
      throw failure;
    }
    if (version != SESSION_TABLE_VERSION || input.readInt() != size()) {
      throw new IllegalStateException("Invalid player history session table");
    }
    for (StorageViolationEvent violation : this) violation.readSessionStart(input);
  }

  @Override
  public void readFrom(ByteArrayDataInput input) {
    readFrom(input, 2);
  }

  @Override
  public void readFrom(ByteArrayDataInput input, int storedVersion) {
    int violations = input.readInt();
    for (int i = 0; i < violations; i++) {
      StorageViolationEvent violation = new StorageViolationEvent();
      violation.readFrom(input, storedVersion);
      add(violation);
    }
  }

  @Override
  public boolean sameContentsAs(Storage other) {
    if (!(other instanceof StorageViolationEvents)) {
      return false;
    }
    StorageViolationEvents otherEvents = (StorageViolationEvents) other;
    return size() == otherEvents.size() && stream().allMatch(
      event -> otherEvents.stream().anyMatch(event::sameContentsAs)
    );
  }

  public void add(StorageViolationEvent event) {
    parent.add(event);
  }
}
