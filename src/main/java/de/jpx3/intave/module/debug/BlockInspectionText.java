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

package de.jpx3.intave.module.debug;

import de.jpx3.intave.block.BlockProperties;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.share.*;

import java.util.Locale;
import java.util.StringJoiner;

import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19_4;

final class BlockInspectionText extends InspectionText {
  private final String outlineLabel;

  BlockInspectionText(int protocol, int stateId, BlockState state) {
    super(protocol);
    outlineLabel = "Outline";
    line(null, "#" + stateId + "  " + state, "white");
  }

  BlockInspectionText(int protocol, BlockState state, MovingObjectPosition hit, Position eyes) {
    super(protocol);
    outlineLabel = "Selection";
    String material = state.material().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    line(null, Character.toUpperCase(material.charAt(0)) + material.substring(1), "white");
    BlockPosition pos = hit.getBlockPos();
    Direction face = hit.sideHit;
    String faceName = face == Direction.UP ? "top" : face == Direction.DOWN ? "bottom" : face.getName();
    String target = pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + "   " + faceName + " face";
    if (protocol >= VER_1_19_4) {
      RawVector3d point = hit.hitVec;
      target += "   " + formatDouble(eyes.distance(point.x(), point.y(), point.z()), 2) + " blocks";
    }
    line(null, target, "gray");
  }

  void shapes(int collision, int selection, int selectionOnly) {
    int shared = selection - selectionOnly;
    if (shared == collision && shared == selection) {
      line("block/orange_concrete", "Collision + " + outlineLabel.toLowerCase(Locale.ROOT) + "   " + boxes(shared), "gold");
      return;
    }
    if (collision == 0) {
      line(null, "No collision", "gray");
    } else {
      line("block/orange_concrete", "Collision   " + boxes(collision), "gold");
    }
    String overlap = shared > 0 ? " (" + shared + " shared)" : "";
    line(selectionOnly > 0 ? "block/cyan_concrete" : "block/orange_concrete",
      outlineLabel + "   " + boxes(selection) + overlap, selectionOnly > 0 ? "aqua" : "gold");
  }

  private String boxes(int count) {
    return count + (count == 1 ? " box" : " boxes");
  }

  void fluid(Fluid fluid, boolean details) {
    if (fluid.isDry()) {
      if (details) {
        line("item/bucket", "Dry", "gray");
      }
      return;
    }
    String text = fluid.isOfWater() ? "Water" : "Lava";
    if (fluid.isSource()) {
      text += " source";
    }
    if (fluid.falling()) {
      text += " (falling)";
    }
    if (details) {
      text += "   Level " + fluid.level() + "   Height " + formatDouble(fluid.height(), 2);
    }
    line(fluid.isOfWater() ? "item/water_bucket" : "item/lava_bucket", text, "white");
  }

  void details(BlockState state, MovingObjectPosition hit) {
    if (protocol >= VER_1_19_4) {
      BlockPosition pos = hit.getBlockPos();
      RawVector3d point = hit.hitVec;
      line("block/gold_block", "Local hit   " + formatDouble(point.x() - pos.x(), 2) + ", "
        + formatDouble(point.y() - pos.y(), 2) + ", " + formatDouble(point.z() - pos.z(), 2), "white");
    }
    StringJoiner properties = new StringJoiner(", ");
    state.namedProperties().forEach((key, value) -> properties.add(key + "=" + value));
    line(null, "State index " + state.indexInBlock() + (properties.length() == 0 ? "" : "   " + properties), "gray");

    BlockProperties physics = state.block().properties(protocol);
    line("item/iron_boots", "Speed ×" + physics.speedFactor() + "   Jump ×" + physics.jumpFactor(), "white");
    line("block/ice", "Slip " + physics.friction() + "   Bounce " + physics.bounceRestitution(), "white");
    StringJoiner traits = new StringJoiner(", ");
    if (physics.climbable()) {
      traits.add(physics.climbableSneakLimit() ? "Climbable (sneak limit)" : "Climbable");
    }
    if (physics.soulSpeedAffected()) {
      traits.add("Soul Speed");
    }
    if (physics.suffocates()) {
      traits.add("Suffocates");
    }
    if (traits.length() > 0) {
      line(null, traits.toString(), "gray");
    }
  }

  void terrain(boolean prediction, boolean override, boolean details) {
    if (!details && !prediction && !override) {
      return;
    }
    StringJoiner status = new StringJoiner(" + ");
    if (prediction) {
      status.add("client prediction");
    }
    if (override) {
      status.add("override");
    }
    line(null, "Terrain   " + (status.length() == 0 ? "confirmed" : status), prediction || override ? "yellow" : "gray");
  }
}
