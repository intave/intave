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

import ac.intave.samples.event.*;
import ac.intave.samples.serial.JsonWriter;
import ac.intave.samples.share.BlockUpdate;
import ac.intave.samples.share.Classifier;
import com.github.luben.zstd.ZstdOutputStream;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.module.nayoro.stream.ManualBufferedOutputStream;
import de.jpx3.intave.module.nayoro.stream.PeriodicFlushOutputStream;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.ProtocolVersionConverter;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

final class RecordEventSink extends EventSink {
  private static final int LIVE_COMPRESSION_LEVEL = 6;
  private static final int COMPRESSION_FLUSH_THRESHOLD = 128 * 1024;
  private static final long LIVE_FLUSH_INTERVAL_MILLIS = 250;

  private final long startedAt = System.currentTimeMillis();
  private long lastEventAt = startedAt;
  private long nextFlushCheck;
  private final Environment environment;
  private final OutputStream output;
  private JsonWriter writer;
  private final Set<Integer> entities = new HashSet<>();
  private final NearbyBlockTracker nearbyBlocks = new NearbyBlockTracker();
  private boolean setup = false;
  // Guarded by writeLock so an in-flight event either finishes before close or observes closure.
  private boolean closed = false;
  private final Classifier classifier;
  private final Lock writeLock = new ReentrantLock();

  public RecordEventSink(Environment environment, OutputStream output) {
    this.environment = environment;
    this.output = output;
    this.classifier = Classifier.UNKNOWN;
  }

  public RecordEventSink(Environment environment, OutputStream output, Classifier classifier) {
    this.environment = environment;
    this.output = output;
    this.classifier = classifier == null ? Classifier.UNKNOWN : classifier;
  }

  static JsonWriter openWriter(OutputStream output) throws IOException {
    OutputStream chunks = new PeriodicFlushOutputStream(output, COMPRESSION_FLUSH_THRESHOLD);
    // Frames stay open on flush by default. Some servers load a Zstd version without the setter.
    OutputStream compressed = new ZstdOutputStream(chunks, LIVE_COMPRESSION_LEVEL);
    return new JsonWriter(new BufferedWriter(new OutputStreamWriter(compressed, StandardCharsets.UTF_8)));
  }

  public synchronized void setupIfNeeded() {
    if (!setup) {
      try {
        writeLock.lock();
        JsonWriter initializedWriter = openWriter(output);
        initializedWriter.visitAny(new HeaderEvent(
          UUID.randomUUID(), "unknown", classifier, startedAt, IntavePlugin.fullVersion(), IntavePlugin.jarHash()
        ));
        writer = initializedWriter;
        setup = true;
      } catch (IOException exception) {
        throw new IllegalStateException("Could not initialize recording writer", exception);
      } finally {
        writeLock.unlock();
      }
      PlayerContainer player = environment.mainPlayer();
      int serverVersion = ProtocolVersionConverter.protocolVersionBy(MinecraftVersion.current());
      visit(new PlayerInitEvent(
        player.name(), player.uuid(), player.id(), player.version(),
        serverVersion,
        SampleTypes.position(player.position()), SampleTypes.rotation(player.rotation()),
        player.flying()
      ));
      visit(new PropertiesEvent(environment.properties()));
      environment.mainPlayer().applyIfUserPresent(user -> {
        ConnectionMetadata connection = user.meta().connection();
        for (Entity entity : connection.tracedEntities()) {
          if (connection.serverEntityById(entity.entityId()) == entity) {
            SampleTypes.emitEntitySpawn(entity, true, this::visitSelect);
          }
        }
        // Crystal lifetimes follow outgoing packets, including those still awaiting feedback.
        for (Entity entity : connection.serverEntities()) {
          if (entity.hasTypeData() && entity.typeData().isEndCrystal()) {
            SampleTypes.emitEntitySpawn(entity, true, this::visitSelect);
          }
        }
      });
    }
  }

  @Override
  public synchronized void visit(EntitySpawnEvent event) {
    entities.add(event.id());
    visitAny(event);
  }

  @Override
  public synchronized void visit(AttackEvent event) {
    if (isIdInContextCurrent(event.source()) && isIdInContextCurrent(event.target())) {
      visitAny(event);
    }
  }

  private boolean isIdInContextCurrent(int id) {
    return entities.contains(id) || environment.mainPlayer().id() == id;
  }

  @Override
  public void visit(EntityMoveEvent event) {
    visitTracked(event.entityId(), event);
  }

  @Override
  public void visit(EntityEquipmentEvent event) {
    visitTracked(event.entityId(), event);
  }

  @Override
  public void visit(EntitySwingEvent event) {
    visitTracked(event.entityId(), event);
  }

  @Override
  public void visit(EntityShieldBlockingEvent event) {
    visitTracked(event.entityId(), event);
  }

  @Override
  public void visit(EntitySizeChangeEvent event) {
    visitTracked(event.entityId(), event);
  }

  private synchronized void visitTracked(int id, Event event) {
    if (entities.contains(id)) {
      visitAny(event);
    }
  }

  @Override
  public synchronized void visit(WorldChangeEvent event) {
    entities.clear();
    visitAny(event);
  }

  @Override
  public synchronized void visit(PlayerMoveEvent event) {
    environment.mainPlayer().applyIfUserPresent(user -> {
      MovementMetadata movement = user.meta().movement();
      double dx = movement.positionX() - movement.lastPositionX();
      double dy = movement.positionY() - movement.lastPositionY();
      double dz = movement.positionZ() - movement.lastPositionZ();
      List<BlockUpdate> updates = nearbyBlocks.dirtyNearbyBlocks(
        user.blockCache(), movement.boundingBox(), movement.lookVector(),
        Math.sqrt(dx * dx + dy * dy + dz * dz)
      );
      if (!updates.isEmpty()) {
        visitAny(new BlockUpdatesEvent(updates));
      }
    });
    visitAny(event);
  }

  @Override
  public synchronized void visit(EntityRemoveEvent event) {
    if (entities.remove(event.id())) {
      visitAny(event);
    }
  }

  @Override
  public synchronized void visitAny(Event event) {
    setupIfNeeded();
    try {
      writeLock.lock();
      if (closed) {
        return;
      }
      long now = System.currentTimeMillis();
      event.withOffset(Math.max(0, now - lastEventAt));
      lastEventAt = now;
      writer.visitAny(event);
      // Push the JSON and open Zstd frame through to the smaller cloud buffer while watched.
      if (now >= nextFlushCheck && output instanceof ManualBufferedOutputStream) {
        nextFlushCheck = now + LIVE_FLUSH_INTERVAL_MILLIS;
        if (((ManualBufferedOutputStream) output).flushThreshold() < Nayoro.DEFAULT_CLOUD_TRANSMISSION_BUFFER_SIZE) {
          writer.flush();
        }
      }
    } catch (IOException exception) {
      throw new IllegalStateException("Could not flush live recording", exception);
    } finally {
      writeLock.unlock();
    }
  }

  @Override
  public void close() {
    setupIfNeeded();
    try {
      writeLock.lock();
      if (closed) {
        return;
      }
      closed = true;
      writer.close();
    } finally {
      writeLock.unlock();
    }
  }

  @Override
  public String name() {
    return "RECORD";
  }

}
