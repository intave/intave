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

package de.jpx3.intave.check.interaction;

import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.interaction.scaffold.*;
import de.jpx3.intave.check.interaction.scaffold.clicking.FastPlace;
import de.jpx3.intave.check.interaction.scaffold.clicking.Stability;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Plane;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.event.block.BlockPlaceEvent;

public final class Scaffold extends Check {
	private final CheckViolationLevelDecrementer decrementer;
  public static final String COMMON_FLAG_MESSAGE_KEY = "violation.scaffold";

  public Scaffold() {
    super("Scaffold", "scaffold");
	  this.setupSubChecks();
    decrementer = new CheckViolationLevelDecrementer(this, 0.15);
  }

  public void setupSubChecks() {
    boolean useTimings = configuration().settings().boolBy("check-timings", configuration().settings().boolBy("check_timings", true));
    appendPlayerCheckPart(Constraint.class);
    appendPlayerCheckPart(SmartSpeed.class);
    appendPlayerCheckPart(FastPlace.class);

    boolean enterprise = (ProtocolMetadata.VERSION_DETAILS & 0x200) != 0;

    try {
      appendPlayerCheckPart(Stability.class);

      if (useTimings) {
        appendPlayerCheckPart(Speed.class);
        appendPlayerCheckPart(Sneak.class);
      }
      appendPlayerCheckPart(Snap.class);
      appendPlayerCheckPart(SharpRotation.class);
      appendPlayerCheckPart(BlockRotation.class);
      // appendPlayerCheckPart(SneakAndPlace.class);
//      }
    } catch (Exception | Error e) {
      // classes might be missing
    }
    appendPlayerCheckPart(RotationSpeed.class);
//    appendPlayerCheckPart(PacketOrder.class);
    appendCheckPart(new Facing(this));
    appendPlayerCheckPart(RoundedRotation.class);

    appendPlayerCheckPart(AngleSnap.class);
    appendPlayerCheckPart(RotationFlick.class);
  }

  @BukkitEventSubscription
  public void on(BlockPlaceEvent place) {
    User user = userOf(place.getPlayer());
    decrementer.decrement(user, 0.1);
  }

  public boolean isBridgingPlacement(BlockPosition block, User user) {
    Position position = user.meta().movement().position();
    if (position.distance(block.getX(), block.getY() + 1.0, block.getZ()) >= 1.3) {
      return false;
    }

    int neighbors = 0;
    for (Direction direction : Plane.HORIZONTAL) {
      BlockPosition neighbor = block.offset(direction);
      if (!user.blocks().isChunkLoaded(neighbor.getX() >> 4, neighbor.getZ() >> 4)) {
        return false;
      }
      if (!user.blocks().typeAt(neighbor).isAir()) {
        neighbors++;
        if (neighbors >= 2) {
          return false;
        }
      }
    }
    return true;
  }

  public void applyPlacementAnalysisDamageCancel(User user, String checkId) {
//    user.nerf(AttackNerfStrategy.CANCEL_FIRST_HIT, checkId);
//    user.nerf(AttackNerfStrategy.DMG_LIGHT, checkId);
  }
}
