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

package de.jpx3.intave.check.network.filter;

import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.network.Filter;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.Mountable;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;

public final class HealthFilter extends CheckPart<Filter> {
  public HealthFilter(Filter parent) {
    super(parent);
  }

  @OnSend(cancellationPolicy = RECEIVE_CANCELLED)
  public void depriveHealth(User user, MutableEntityMetadataPacket packet) {
    if (user.entityId() == packet.entityId()) {
      return;
    }
    Entity entity = user.meta().connection().serverEntityById(packet.entityId());
    if (entity == null || entity instanceof Mountable || !entity.hasTypeData()) {
      return;
    }
    EntityTypeData type = entity.typeData();
    if (type.isLivingEntity() && !type.isBoss()) {
      packet.maskNonZeroHealth(Math.max(1, (float) (Math.random() * 20.0)));
    }
  }
}
