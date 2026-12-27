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
import ac.intave.samples.event.EntityEquipmentEvent.Slot;
import ac.intave.samples.serial.JsonReader;
import ac.intave.samples.share.Item;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

abstract class Playback extends SinkEnvironment {
  private final JsonReader recordingReader;
  private final Map<String, String> properties = new HashMap<>();
  private final PlaybackPlayerContainer playbackPlayer = new PlaybackPlayerContainer(this);
  private final Map<Integer, PlaybackEntity> entities = new HashMap<>();
  private int movementRefreshTicks = 0;

  public Playback(InputStream stream) {
    try {
      this.recordingReader = new JsonReader(stream);
      Event firstEvent = recordingReader.nextEvent();
      if (!(firstEvent instanceof HeaderEvent)) {
        throw new IOException("Nayoro recording does not start with a header event");
      }
    } catch (IOException exception) {
      throw new IllegalArgumentException("Unable to open Nayoro recording", exception);
    }
  }

  public abstract void start();

  public abstract void stop();

  protected Event nextEvent() {
    try {
      return recordingReader.nextEvent();
    } catch (IOException exception) {
      throw new IllegalStateException("Unable to read Nayoro event", exception);
    }
  }

  protected void closeRecording() {
    try {
      recordingReader.close();
    } catch (IOException exception) {
      throw new IllegalStateException("Unable to close Nayoro recording", exception);
    }
  }

  @Override
  public PlayerContainer mainPlayer() {
    return playbackPlayer;
  }

  @Override
  public void visit(PropertiesEvent event) {
    properties.putAll(event.properties());
    visitAny(event);
  }

  @Override
  public void visit(EntitySpawnEvent event) {
    entities.put(event.id(), new PlaybackEntity(event));
    visitAny(event);
  }

  @Override
  public void visit(EntityEquipmentEvent event) {
    PlaybackEntity entity = entities.get(event.entityId());
    if (entity != null && event.slot() != null) {
      entity.equipment.put(event.slot(), event.item());
    }
    visitAny(event);
  }

  @Override
  public void visit(EntityShieldBlockingEvent event) {
    PlaybackEntity entity = entities.get(event.entityId());
    if (entity != null) entity.blockingHand = SampleTypes.playerHand(event.hand());
    visitAny(event);
  }

  @Override
  public void visit(EntitySizeChangeEvent event) {
    PlaybackEntity entity = entities.get(event.entityId());
    if (entity != null) entity.size = SampleTypes.hitboxSize(event.size());
    visitAny(event);
  }

  @Override
  public void visit(EntityRemoveEvent event) {
    entities.remove(event.id());
    visitAny(event);
  }

  @Override
  public void visit(WorldChangeEvent event) {
    entities.clear();
    visitAny(event);
  }

  @Override
  public void visit(EntityMoveEvent event) {
    entities.computeIfAbsent(event.entityId(), id -> new PlaybackEntity()).move(event);
    visitAny(event);
  }

  @Override
  public void visit(PlayerMoveEvent event) {
    if (movementRefreshTicks++ >= 5) {
      entities.values().forEach(entity -> entity.movement = 0);
      movementRefreshTicks = 0;
    }
    visitAny(event);
  }

  @Override
  public void visitAny(Event event) {
    playbackPlayer.visitSelect(event);
    Modules.linker().nayoroEvents().fireEvent(playbackPlayer, event);
  }

  @Override
  public boolean property(String name) {
    return Boolean.parseBoolean(properties.get(name));
  }

  @Override
  public Set<Integer> entities() {
    return entities.keySet();
  }

  @Override
  public Position positionOf(int entity) {
    if (entity == mainPlayer().id()) {
      return mainPlayer().position();
    }
    PlaybackEntity state = entities.get(entity);
    return state == null ? null : state.position;
  }

  @Override
  public Rotation rotationOf(int entity) {
    if (entity == mainPlayer().id()) return mainPlayer().rotation();
    PlaybackEntity state = entities.get(entity);
    return state == null ? null : state.rotation.copy();
  }

  @Override
  public HitboxSize hitboxSizeOf(int entity) {
    PlaybackEntity state = entities.get(entity);
    return state == null ? null : state.size;
  }

  @Override
  public Item equipment(int entity, Slot slot) {
    PlaybackEntity state = entities.get(entity);
    return state == null ? null : state.equipment.get(slot);
  }

  @Override
  public PlayerHand blockingHand(int entity) {
    PlaybackEntity state = entities.get(entity);
    return state == null ? null : state.blockingHand;
  }

  @Override
  public boolean entityMoved(int entity, double distance) {
    PlaybackEntity state = entities.get(entity);
    return state != null && state.movement >= distance;
  }

  @Override
  public boolean inSight(int entity) {
    PlaybackEntity state = entities.get(entity);
    return state != null && state.inSight;
  }

  @Override
  public Map<String, String> properties() {
    return properties;
  }

  private static final class PlaybackEntity {
    private final Position position = Position.mutableEmpty();
    private final Rotation rotation = Rotation.zero();
    private final Map<Slot, Item> equipment = new EnumMap<>(Slot.class);
    private HitboxSize size;
    private PlayerHand blockingHand;
    private double movement;
    private boolean inSight;

    PlaybackEntity() {
    }

    PlaybackEntity(EntitySpawnEvent spawn) {
      size = SampleTypes.hitboxSize(spawn.size());
      if (spawn.position() != null) {
        position.setX(spawn.position().x());
        position.setY(spawn.position().y());
        position.setZ(spawn.position().z());
      }
    }

    void move(EntityMoveEvent event) {
      double distance = 0;
      if (event.applyX()) {
        distance += Math.abs(position.getX() - event.x());
        position.setX(event.x());
      }
      if (event.applyY()) {
        distance += Math.abs(position.getY() - event.y());
        position.setY(event.y());
      }
      if (event.applyZ()) {
        distance += Math.abs(position.getZ() - event.z());
        position.setZ(event.z());
      }
      event.setPosition(SampleTypes.position(position));
      if (event.applyYaw()) rotation.setYaw(event.yaw());
      if (event.applyPitch()) rotation.setPitch(event.pitch());
      event.setRotation(SampleTypes.rotation(rotation));
      movement += Math.min(distance, 1);
      inSight = event.inSight();
    }
  }
}
