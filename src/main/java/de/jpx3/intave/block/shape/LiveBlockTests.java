/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.block.shape;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.test.IntegrationTests;
import de.jpx3.intave.test.Severity;
import de.jpx3.intave.test.Test;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.ServerProtocolVersion;
import de.jpx3.intave.world.World;

import java.io.File;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;

import static de.jpx3.intave.share.BlockPosition.ORIGIN;
import static de.jpx3.intave.version.ProtocolVersions.*;

public final class LiveBlockTests extends IntegrationTests {
  private final int protocol = ServerProtocolVersion.current();
  private final BlockRegistry registry = Blocks.forProtocol(protocol);
  private final User user = UserFactory.createFallback();
  private final World air = (x, y, z) -> null;
  private final MockSimulationEnvironment environment = new MockSimulationEnvironment(user);
  private final List<String> differences = new ArrayList<>();
  private final Map<String, Integer> counts = new LinkedHashMap<>();
  private String context;

  public LiveBlockTests() {
    super("blocks");
    user.meta().protocol().setProtocolVersion(protocol);
  }

  @Test(testCode = "server-registry", severity = Severity.ERROR)
  public void compareServerBlocks() throws ReflectiveOperationException {
    BitSet seen = new BitSet();
    Set<Object> blocks = Collections.newSetFromMap(new IdentityHashMap<>());
    if (protocol < VER_1_13) {
      compareLegacy(seen, blocks);
    } else {
      compareFlattened(seen, blocks);
    }
    for (int id = registry.stateIdAtOrAfter(0); id >= 0; id = registry.stateIdAtOrAfter(id + 1)) {
      if (!seen.get(id)) {
        context = "State " + id;
        difference("extra state", null, registry.stateById(id));
      }
    }
    if (blocks.isEmpty() || seen.isEmpty()) {
      fail("Empty Minecraft block registry");
    }
    String summary = "Checked " + blocks.size() + " blocks and " + seen.cardinality() + " states on protocol " + protocol;
    IntaveLogger.logger().info(summary);
    File report = new File("intave-block-differences.txt");
    Resources.resourceFromFile(report).write(differences);
    if (!differences.isEmpty()) {
      String first = differences.get(0);
      fail(summary + ", differences " + counts + ". First difference: "
        + first.substring(0, Math.min(first.length(), 240)) + ". See " + report.getAbsolutePath());
    }
  }

  private void compareFlattened(BitSet seen, Set<Object> blocks) throws ReflectiveOperationException {
    NativeBlockStates server = new NativeBlockStates(protocol);
    for (Object nativeState : server.states) {
      int id = server.stateId(nativeState);
      Object block = server.block(nativeState);
      String data = server.data(nativeState);
      context = "State " + id + " " + data;
      if (id < 0 || seen.get(id)) {
        fail(context + " has an invalid or duplicate server ID");
      }
      seen.set(id);
      blocks.add(block);
      if (!registry.hasStateId(id)) {
        difference("missing state", data, null);
        continue;
      }
      BlockState state = registry.stateById(id);
      check("wire ID", id, registry.stateId(state));
      check("block data", data, serialized(state));
      server.checkFluid(this, nativeState, state.fluid());
      if (nativeState == server.defaultState(block)) {
        check("block ID", server.blockId(block), registry.blockId(state.block().material()));
        check("block", state.block(), registry.blockById(server.blockId(block)));
        check("default state", id, registry.defaultStateId(state.block().material()));
        server.checkProperties(this, block, nativeState, state.block().properties(protocol));
      }
      shape("outline", server.outline(nativeState), state.outlineShape(user, air, ORIGIN));
      shape("collision", server.collision(nativeState), state.collisionShape(user, air, ORIGIN));
      shape("interaction", server.interaction(nativeState), state.interactionShape(user, air, ORIGIN));
      if (server.hasInsideShape()) {
        shape("entity inside", server.inside(nativeState),
          state.block().entityInsideCollisionShape(state, air, ORIGIN, environment));
      }
    }
    for (Object block : server.blocks) {
      if (!blocks.contains(block)) {
        context = "Block " + server.blockId(block);
        difference("missing server states", block, null);
      }
    }
  }

  private void compareLegacy(BitSet seen, Set<Object> blocks) throws ReflectiveOperationException {
    try (LegacyBlockStates server = new LegacyBlockStates(protocol)) {
      BlockPosition pos = LegacyBlockStates.POSITION;
      // Iterate slots: different tripwire metadata values share a single native state.
      for (int id = 0; id < 256 * 16; id++) {
        Object entry = server.byId(id);
        if (entry == null) {
          continue;
        }
        Object block = server.block(entry);
        Object nativeState = server.decode(block, id & 15);
        context = "State " + id + " " + nativeState;
        blocks.add(block);
        seen.set(id);
        if (!registry.hasStateId(id)) {
          difference("missing state", nativeState, null);
          continue;
        }
        BlockState state = registry.stateById(id);
        int blockId = server.blockId(block);
        check("block ID", blockId, id >> 4);
        if (registry.blockById(blockId) != null) {
          check("block", state.block(), registry.blockById(blockId));
        }
        check("wire alias", state, registry.stateById(server.stateId(entry)));
        check("wire ID", state, registry.stateById(registry.stateId(state)));
        check("metadata", nativeState, server.decode(block, registry.legacyVariantId(id)));
        server.checkProperties(this, block, nativeState, state);
        server.setState(nativeState);
        shape("collision", server.collision(block, nativeState), state.collisionShape(user, air, pos), pos);
        shape("outline", server.outline(block, nativeState), state.outlineShape(user, air, pos), pos);
      }
    }
  }

  private String serialized(BlockState state) {
    String name = state.block().material().name().toLowerCase(Locale.ROOT);
    if (name.equals("short_grass") && protocol < VER_1_20_3) {
      name = "grass";
    } else if (name.equals("dirt_path") && protocol < VER_1_17) {
      name = "grass_path";
    } else if (name.equals("iron_chain") && protocol < VER_1_21_9) {
      name = "chain";
    }
    StringJoiner properties = new StringJoiner(",", "[", "]").setEmptyValue("");
    state.namedProperties().forEach((key, value) -> properties.add(key + "=" + value));
    return "minecraft:" + name + properties;
  }

  void check(String property, Object expected, Object actual) {
    if (!Objects.equals(expected, actual)) {
      difference(property, expected, actual);
    }
  }

  private void difference(String property, Object expected, Object actual) {
    counts.merge(property, 1, Integer::sum);
    differences.add(context + " " + property + " server=" + expected + " Intave=" + actual);
  }

  private void shape(String kind, List<BoundingBox> expected, BlockShape shape) {
    shape(kind, expected, shape, ORIGIN);
  }

  private void shape(String kind, List<BoundingBox> expected, BlockShape shape, BlockPosition position) {
    // Placement applies the position-dependent offsets of plants even at the origin.
    List<BoundingBox> actual = shape.toWorldSpace(position).elementaryBoxes();
    if (expected.equals(actual)) {
      return;
    }
    if (!expected.isEmpty() && !actual.isEmpty()) {
      List<BoundingBox> local = new ArrayList<>(actual.size());
      for (BoundingBox box : actual) {
        local.add(BoundingBox.fromLocalBounds(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ));
      }
      // Equivalent unions can have different box orders, splits and overlaps.
      VoxelShape nativeShape = VoxelShape.fromBoxes(expected);
      VoxelShape intaveShape = VoxelShape.fromBoxes(local);
      if (nativeShape.subtract(intaveShape).isEmpty() && intaveShape.subtract(nativeShape).isEmpty()) {
        return;
      }
    }
    difference(kind, expected, actual);
  }
}
