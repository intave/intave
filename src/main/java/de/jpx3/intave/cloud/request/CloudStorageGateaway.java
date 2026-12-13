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

package de.jpx3.intave.cloud.request;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.access.player.storage.StorageGateway;
import de.jpx3.intave.cloud.Cloud;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;

import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.UUID;
import java.util.function.Consumer;

public final class CloudStorageGateaway implements StorageGateway {
  private static final String STORAGE_KEY = "intave.player-storage";
  private final Cloud cloud;

  public CloudStorageGateaway(Cloud cloud) {
    this.cloud = cloud;
  }

  @Override
  public void requestStorage(UUID id, Consumer<ByteBuffer> lazyReturn) {
    User user = UserRepository.userOf(id);
    if (!user.hasPlayer()) {
      // Offline UUIDs do not have a session-scoped cloud player ID.
      lazyReturn.accept(ByteBuffer.allocate(0));
      return;
    }
    cloud.requestPlayerStore(user, STORAGE_KEY, value -> {
      if (UserRepository.userOf(id) != user) {
        return;
      }
      if (value == null) {
        lazyReturn.accept(ByteBuffer.allocate(0));
        return;
      }
      JsonElement data = value.get("data");
      if (data == null || !data.isJsonPrimitive() || !data.getAsJsonPrimitive().isString()) {
        IntaveLogger.logger().warning("Missing cloud storage data for " + id);
        return;
      }
      byte[] decoded;
      try {
        decoded = Base64.getDecoder().decode(data.getAsString());
      } catch (IllegalArgumentException exception) {
        IntaveLogger.logger().warning("Invalid cloud storage data for " + id);
        return;
      }
      lazyReturn.accept(ByteBuffer.wrap(decoded));
    });
  }

  @Override
  public void saveStorage(UUID id, ByteBuffer storage) {
    User user = UserRepository.userOf(id);
    if (!user.hasPlayer() || !user.storageLoaded() || !storage.hasRemaining()) {
      return;
    }
    byte[] bytes = new byte[storage.remaining()];
    storage.duplicate().get(bytes);
    JsonObject value = new JsonObject();
    value.addProperty("data", Base64.getEncoder().encodeToString(bytes));
    cloud.setPlayerStore(user, STORAGE_KEY, value);
  }

  @Override
  public String toString() {
    return "CloudStorageGateaway";
  }
}
