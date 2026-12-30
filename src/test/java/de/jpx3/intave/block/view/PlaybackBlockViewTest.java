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

package de.jpx3.intave.block.view;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.module.test.record.BlockStateKey;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.PacketTerrain;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class PlaybackBlockViewTest {
	@Test
	void replayedLegacyFencesUseTheCurrentNeighborsOfEachPosition() {
		MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
		var user = PacketTerrain.client(47);
		var recording = MovementRecording.createFor(user);
		var fence = Blocks.forProtocol(47).get(Material.OAK_FENCE).defaultBlockState();
		recording.recordBlockState(fence);
		var position = new BlockPosition(-1, 64, 0);
		var key = BlockStateKey.of(fence.material(), fence.indexInBlock());
		var view = new PlaybackBlockView(recording, Map.of(position, key));
		var movement = new MockSimulationEnvironment(user);
		assertEquals(-0.375, view.collisionShapeAt(movement, view.stateAt(position), -1, 64, 0).max(Axis.X_AXIS));
		view.updateBlocks(Map.of(position.east(), key));
		assertEquals(0, view.collisionShapeAt(movement, view.stateAt(position), -1, 64, 0).max(Axis.X_AXIS));
	}

	@Test
	void replayDistinguishesUnseenTerrainFromExplicitAir() {
		MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
		var position = new BlockPosition(0, 64, 0);
		var view = new PlaybackBlockView(MovementRecording.create());
		assertNull(view.knownStateAt(position));
		assertTrue(view.stateAt(position).isAir());
		view.updateBlocks(Map.of(position, BlockStateKey.air()));
		assertSame(Blocks.AIR.defaultBlockState(), view.knownStateAt(position));
		view.invalidateAll();
		assertNull(view.knownStateAt(position));
	}

	@Test
	void replayRechecksScaffoldingForEachCandidateDespiteRecordedCollisionBoxes() {
		MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
		var user = PacketTerrain.client(Blocks.LATEST_PROTOCOL);
		var recording = MovementRecording.createFor(user);
		var state = Blocks.get(Material.SCAFFOLDING).defaultBlockState();
		var key = BlockStateKey.of(state.material(), state.indexInBlock());
		recording.recordBlockState(state);
		recording.collisionShapes().put(key.type(), Map.of(key.stateIndex(), BlockShapes.originCube()));
		var position = new BlockPosition(0, 64, 0);
		var view = new PlaybackBlockView(recording, Map.of(position, key));
		var movement = new MockSimulationEnvironment(user);
		movement.setPositionY(65);
		assertTrue(view.collisionShapeAt(position).isCubic());
		assertEquals(65, view.collisionShapeAt(movement, state, 0, 64, 0).max(Axis.Y_AXIS));
		movement.setSneaking(true);
		assertTrue(view.collisionShapeAt(movement, state, 0, 64, 0).isEmpty());
		assertTrue(view.collisionShapeAt(position).isCubic());
	}

	@Test
	void replayedStateRestoresPropertiesWithoutANativeRegistry() {
		MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
		MovementRecording recording = MovementRecording.create();
		var bubble = Blocks.get(Material.BUBBLE_COLUMN).defaultBlockState().withProperty(BlockStateProperties.DRAG, false);
		recording.recordBlockState(bubble);
		PlaybackBlockView blockView = new PlaybackBlockView(recording);
		BlockPosition position = BlockPosition.of(12, 34, 56);
		blockView.updateBlocks(Map.of(position, BlockStateKey.of(Material.BUBBLE_COLUMN, bubble.indexInBlock())));

		World world = FakeWorldFactory.createWorld(
			(methodName, _) -> "isChunkLoaded".equals(methodName) ? true : null
		);
		UUID playerId = UUID.randomUUID();
		Player player = FakePlayerFactory.createPlayer(
			(methodName, _) -> switch (methodName) {
				case "getWorld" -> world;
				case "getLocation" -> new Location(world, 0, 0, 0);
				case "getUniqueId" -> playerId;
				default -> null;
			}
		);
		User user = UserFactory.createTestUserFor(player, (usr, key) -> switch (key) {
			case "blocks" -> blockView;
			case "protocolVersion" -> 47;
			default -> null;
		});

		var state = user.blocks().stateAt(position);
		assertEquals(Material.BUBBLE_COLUMN, state.material());
		assertEquals(false, state.property(BlockStateProperties.DRAG));
	}
}
