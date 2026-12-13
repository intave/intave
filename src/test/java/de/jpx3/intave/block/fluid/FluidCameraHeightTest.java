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

package de.jpx3.intave.block.fluid;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.block.cache.PlaybackBlockCacheView;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.module.test.record.MaterialVariantStore;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_26_4;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class FluidCameraHeightTest {
  @Test
  void onlySourceWaterRisesToASturdyFaceAbove() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_4);
    MovementRecording recording = MovementRecording.create();
    PlaybackBlockCacheView cache = new PlaybackBlockCacheView(recording);
    World world = FakeWorldFactory.createWorld((method, args) -> "isChunkLoaded".equals(method) ? true : null);
    User user = UserFactory.createTestUserFor(
      FakePlayerFactory.createPlayer((method, args) -> switch (method) {
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, -13, 73, 21);
        default -> null;
      }),
      (usr, key) -> switch (key) {
        case "blockCache" -> cache;
        case "protocolVersion" -> VER_26_4;
        default -> null;
      }
    );
    BlockPosition above = BlockPosition.of(-13, 74, 21);
    Fluid source = Water.of(8F / 9F, 0, false);
    Fluid flowing = Water.of(7F / 9F, 1, false);
    Material slab = Material.valueOf("STONE_SLAB");
    recording.collisionShapes().put(slab, Map.of(
      0, BoundingBox.originFrom(0, 0, 0, 1, 0.5, 1),
      1, BoundingBox.originFrom(0, 0.5, 0, 1, 1, 1)
    ));
    cache.updateBlocks(Map.of(above, MaterialVariantStore.of(slab, 0)));
    assertEquals(1F, source.heightForCamera(user, -13, 73, 21));
    assertEquals(flowing.height(), flowing.heightForCamera(user, -13, 73, 21));
    cache.updateBlocks(Map.of(above, MaterialVariantStore.of(slab, 1)));
    assertEquals(source.height(), source.heightForCamera(user, -13, 73, 21));

    for (String material : new String[]{"SNOW", "HONEY_BLOCK"}) {
      cache.updateBlocks(Map.of(above, MaterialVariantStore.of(Material.valueOf(material), 0)));
      assertEquals(1F, source.heightForCamera(user, -13, 73, 21), material);
    }
    for (String material : new String[]{"OAK_LEAVES", "CHORUS_FLOWER"}) {
      Material type = Material.valueOf(material);
      recording.collisionShapes().put(type, Map.of(0, BlockShapes.originCube()));
      cache.updateBlocks(Map.of(above, MaterialVariantStore.of(type, 0)));
      assertEquals(source.height(), source.heightForCamera(user, -13, 73, 21), material);
    }
  }
}
