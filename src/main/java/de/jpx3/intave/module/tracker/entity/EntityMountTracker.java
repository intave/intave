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

package de.jpx3.intave.module.tracker.entity;

import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.LinkedHashSet;
import java.util.Set;

final class EntityMountTracker {
  void applyAttachment(User observer, int passengerId, int vehicleId) {
    if (vehicleId == -1) {
      detach(observer, passengerId);
    } else {
      Entity vehicle = observer.meta().connection().entityBy(vehicleId);
      if (present(vehicle)) attach(observer, vehicle, passengerId);
    }
  }

  void applyPassengers(User observer, int vehicleId, int[] passengers) {
    ConnectionMetadata connection = observer.meta().connection();
    Entity vehicle = connection.entityBy(vehicleId);
    // ClientPacketListener also ignores passenger updates for unknown vehicles.
    if (!present(vehicle)) return;

    boolean wasDriver = connection.isFirstPassenger(vehicleId, observer.entityId());
    Set<Integer> desired = new LinkedHashSet<>();
    for (int passengerId : passengers) {
      if (passengerId == observer.entityId() || present(connection.entityBy(passengerId))) {
        desired.add(passengerId);
      }
    }
    // This map includes the local player, who has no tracked passenger Entity.
    for (int passengerId : connection.sittingOn(vehicleId)) {
      if (!desired.contains(passengerId)) detach(observer, passengerId);
    }
    vehicle.clearPassengers();
    for (int passengerId : desired) {
      attach(observer, vehicle, passengerId);
    }
    // noteMount rebuilds the order one seat at a time. Only the complete list identifies the driver.
    boolean driver = connection.isFirstPassenger(vehicleId, observer.entityId());
    MovementMetadata movement = observer.meta().movement();
    if (wasDriver != driver && movement.vehicle() == vehicle) {
      movement.updateMountDriver(driver);
    }
  }

  void removeEntity(ConnectionMetadata connection, int entityId, Entity removed) {
    for (int passengerId : connection.sittingOn(entityId)) {
      unlinkPassenger(connection, passengerId, connection.entityBy(passengerId));
    }
    unlinkPassenger(connection, entityId, removed);
  }

  private void attach(User observer, Entity vehicle, int passengerId) {
    ConnectionMetadata connection = observer.meta().connection();
    Entity passenger = connection.entityBy(passengerId);
    boolean localPlayer = passengerId == observer.entityId();
    if (!localPlayer && !present(passenger)) return;

    if (present(passenger)) {
      Entity previous = passenger.vehicle();
      if (previous != null && previous != vehicle) previous.removePassenger(passenger);
      if (!vehicle.passengers().contains(passenger)) vehicle.addPassenger(passenger);
      passenger.mountToEntity(vehicle);
    }
    connection.noteMount(passengerId, vehicle.entityId());
    if (localPlayer) {
      MovementMetadata movement = observer.meta().movement();
      if (movement.vehicle() == vehicle) return;
      if (movement.isInVehicle()) movement.dismountRidingEntity("Vehicle switch", false);
      movement.setVehicle(vehicle);
    }
  }

  private void detach(User observer, int passengerId) {
    ConnectionMetadata connection = observer.meta().connection();
    unlinkPassenger(connection, passengerId, connection.entityBy(passengerId));
    if (passengerId == observer.entityId()) {
      // The server has already changed the mount; teleporting here would undo it.
      observer.meta().movement().dismountRidingEntity("Dismount", false);
    }
  }

  private void unlinkPassenger(ConnectionMetadata connection, int passengerId, Entity passenger) {
    if (present(passenger)) {
      Entity vehicle = passenger.vehicle();
      if (vehicle != null) vehicle.removePassenger(passenger);
      passenger.unmountFromEntity();
    }
    connection.noteDismount(passengerId);
  }

  private boolean present(Entity entity) {
    return entity != null && !(entity instanceof Entity.Destroyed);
  }
}
