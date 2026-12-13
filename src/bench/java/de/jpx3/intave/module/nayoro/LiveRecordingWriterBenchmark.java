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

package de.jpx3.intave.module.nayoro;

import ac.intave.samples.event.Event;
import ac.intave.samples.event.PlayerMoveEvent;
import ac.intave.samples.serial.JsonReader;
import ac.intave.samples.serial.JsonWriter;
import ac.intave.samples.serial.ZstdStreams;
import ac.intave.samples.share.Position;
import ac.intave.samples.share.Rotation;
import de.jpx3.intave.module.nayoro.stream.PeriodicFlushOutputStream;
import org.openjdk.jmh.annotations.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Supply a JSONL/Zstd fixture with -p recording=path to measure captured events. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(3)
public class LiveRecordingWriterBenchmark {
  private static final int EVENT_COUNT = 10_000;
  @Param({"generated"})
  public String recording;
  private final List<Event> events = new ArrayList<>(EVENT_COUNT);

  @Setup
  public void setUp() throws IOException {
    if (recording.equals("generated")) {
      for (int i = 0; i < EVENT_COUNT; i++) {
        PlayerMoveEvent move = PlayerMoveEvent.create(1, 0,
          new Position(i / 10.0, 64, Math.sin(i / 20.0)), new Rotation(i % 360, 10),
          true, true, false, false, false, false, false, false, false, false, "STANDING");
        move.withOffset(50);
        events.add(move);
      }
    } else {
      try (JsonReader reader = new JsonReader(Files.newInputStream(Path.of(recording)))) {
        while (events.size() < EVENT_COUNT) {
          Event event = reader.nextEvent();
          if (event == null) break;
          events.add(event);
        }
      }
    }
    if (events.isEmpty()) throw new IllegalArgumentException("The recording contains no events");
    ByteArrayOutputStream live = liveRecording();
    ByteArrayOutputStream defaults = samplesDefault();
    if (!Arrays.equals(decompress(live), decompress(defaults))) {
      throw new AssertionError("The two writers must produce identical JSONL");
    }
    System.out.printf("Recording fixture: %d events, %d bytes live, %d bytes with samples defaults%n",
      events.size(), live.size(), defaults.size());
  }

  private static byte[] decompress(ByteArrayOutputStream encoded) throws IOException {
    try (InputStream input = ZstdStreams.decompressionStream(new ByteArrayInputStream(encoded.toByteArray()))) {
      return input.readAllBytes();
    }
  }

  @Benchmark
  public ByteArrayOutputStream liveRecording() throws IOException {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    writeEvents(RecordEventSink.openWriter(output));
    return output;
  }

  @Benchmark
  public ByteArrayOutputStream samplesDefault() throws IOException {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    writeEvents(new JsonWriter(new PeriodicFlushOutputStream(output, 128 * 1024)));
    return output;
  }

  private void writeEvents(JsonWriter writer) {
    try (writer) {
      for (Event event : events) writer.visitAny(event);
    }
  }
}
