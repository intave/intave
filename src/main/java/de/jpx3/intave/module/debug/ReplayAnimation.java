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

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.contract.mutable.MutableMountEntityPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInfoPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerListRemoval;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.CameraWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityLookWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.packet.wire.payload.EntityHeadRotationWirePacket;
import de.jpx3.intave.packet.wire.payload.NamedSoundEffectWirePacket;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.MovingObjectPosition;
import de.jpx3.intave.share.PlayerProfile;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.raytrace.UniversalRaytracer;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_METADATA;
import static de.jpx3.intave.packet.contract.PacketType.Server.MOUNT;
import static de.jpx3.intave.packet.contract.PacketType.Server.PLAYER_INFO;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_20_2;

/** One private recording and playback, driven by the viewer's event loop even while the camera is detached. */
final class ReplayAnimation {
  static final int ENTITY_COUNT = 6;

  // Timeline in 50 ms ticks. Only the recording advances the timecode during playback.
  private static final int CLIP_LENGTH = 25;
  private static final int TICKS_PER_FRAME = 2;
  private static final int LAST_FRAME = CLIP_LENGTH + (CLIP_LENGTH - 1) * TICKS_PER_FRAME;
  private static final int PAUSE = LAST_FRAME + 3; // Let the client's last player interpolation finish.
  private static final int TURN = PAUSE + 32;
  private static final int EYE_CONTACT = TURN + 26;
  private static final int BLACKOUT = EYE_CONTACT + 21;
  private static final int REVEAL = BLACKOUT + 4;
  private static final int FADE_TICKS = 5;
  private static final double START_DISTANCE = 4.8;
  private static final double FINAL_DISTANCE = 3.4;
  private static final double CLOSE_UP = 0.53;

  private final User user;
  private final int protocol;
  private final PlayerProfile profile;
  private final int actor, camera, label, top, bottom, curtain;
  private final Consumer<int[]> finished;
  private final UniversalRaytracer raytracer = new UniversalRaytracer();
  private final Frame[] clip = new Frame[CLIP_LENGTH];
  private final int impactTick = REVEAL + ThreadLocalRandom.current().nextInt(20, 37);
  private Rotation cameraRotation;
  private RawVector3d towardCamera;
  private Position pausedView;
  private int tick;
  private volatile boolean stopped;

  ReplayAnimation(User user, PlayerProfile profile, int firstId, Consumer<int[]> finished) {
    this.user = user;
    this.protocol = user.protocolVersion();
    this.profile = profile;
    this.finished = finished;
    actor = firstId;
    camera = firstId + 1;
    label = firstId + 2;
    top = firstId + 3;
    bottom = firstId + 4;
    curtain = firstId + 5;
  }

  // Read the signed textures on the player's owning thread. A second entity needs its own UUID.
  static PlayerProfile copyProfile(Player player) {
    List<PlayerProfile.Property> textures = new ArrayList<>();
    Object profile = invokeIfSupported(player, "getPlayerProfile");
    Object serialized = profile == null ? null : invokeIfSupported(profile, "serialize");
    Object properties = serialized instanceof Map ? ((Map<?, ?>) serialized).get("properties") : null;
    if (properties instanceof List<?>) {
      for (Object property : (List<?>) properties) {
        if (!(property instanceof Map)) {
          continue;
        }
        Map<?, ?> entry = (Map<?, ?>) property;
        if ("textures".equals(entry.get("name")) && entry.get("value") instanceof String) {
          textures.add(new PlayerProfile.Property("textures", (String) entry.get("value"), (String) entry.get("signature")));
        }
      }
    }
    // The client picks a default skin by UUID hash when no texture is available.
    UUID id = player.getUniqueId();
    UUID copy = new UUID(id.getMostSignificantBits() ^ 1L, id.getLeastSignificantBits() ^ 1L);
    return new PlayerProfile(copy, player.getName(), textures);
  }

  // ViaVersion can connect display-capable clients to servers predating these Bukkit methods.
  private static Object invokeIfSupported(Object target, String method) {
    try {
      Class<?> owner = target instanceof Player ? Player.class : target.getClass();
      return owner.getMethod(method).invoke(target);
    } catch (NoSuchMethodException unavailable) {
      return null;
    } catch (ReflectiveOperationException failure) {
      IntaveLogger.report("Replay failed to call " + method, failure);
      return null;
    }
  }

  void advance() {
    if (stopped) return;
    if (!user.binding().isActivePlayConnection()) {
      stop(false);
      return;
    }
    try {
      if (tick < CLIP_LENGTH) {
        record();
      } else if (tick <= LAST_FRAME) {
        int elapsed = tick - CLIP_LENGTH;
        if (elapsed % TICKS_PER_FRAME == 0) replay(elapsed / TICKS_PER_FRAME);
      } else if (tick < impactTick) {
        pausedReplay();
      } else if (tick == impactTick) {
        impact();
      } else if (tick == impactTick + 7) {
        fadeToBlack(FADE_TICKS);
        silence();
      } else if (tick == impactTick + 13) {
        kick();
        return;
      }
      tick++;
      user.binding().eventLoop().schedule(this::advance, 50, TimeUnit.MILLISECONDS);
    } catch (RuntimeException ex) {
      stop(true);
      IntaveLogger.report("Failed to play the private replay", ex);
    }
  }

  private void record() {
    MovementMetadata movement = user.meta().movement();
    clip[tick] = new Frame(movement);
    Position anchor = clip[tick].feet.add(0, movement.eyeHeight(), 0);
    String text = "§c§lREC" + timecode(tick);
    if (tick == 0) {
      silence();
      spawnDisplay(label, anchor);
      send(EntityMetadataWirePacket.billboardPanel(protocol, label, ChatComponent.legacy(text),
        -0.75f, 0.72f, -2f, 0.4f));
    } else {
      send(EntityPositionWirePacket.teleport(protocol, label, anchor));
      caption(text);
    }
  }

  private static String timecode(int frame) {
    return String.format(Locale.ROOT, "  §700:%02d:%02d", frame / 20, frame % 20);
  }

  private void replay(int index) {
    Frame frame = clip[index];
    if (index == 0) {
      chooseAngle(clip[CLIP_LENGTH - 1]);
      spawnActor(frame);
      attachCamera(cameraPosition(frame, START_DISTANCE));
    } else {
      send(EntityPositionWirePacket.teleport(protocol, actor, frame.feet, frame.look));
      send(EntityHeadRotationWirePacket.of(protocol, actor, pack(frame.look.yaw())));
      double progress = (double) index / (CLIP_LENGTH - 1);
      double distance = FINAL_DISTANCE + (START_DISTANCE - FINAL_DISTANCE) * (1 - progress) * (1 - progress);
      Position view = cameraPosition(frame, distance);
      send(EntityPositionWirePacket.teleport(protocol, camera, view, cameraRotation));
      if (index == CLIP_LENGTH - 1) pausedView = view;
    }
    caption("§c▶  §f§lREPLAY" + timecode(index));
  }

  private void spawnActor(Frame frame) {
    MutablePlayerInfoPacket info = WirePackets.createPlayPacket(PLAYER_INFO, protocol);
    info.setAddPlayerActions();
    info.appendPlayer(profile, 0, 0, false, null);
    send(info);
    EntitySpawnWirePacket.player(protocol, actor, profile.id, frame.feet, pack(frame.look.yaw()), pack(frame.look.pitch()))
      .forEach(this::send);
    send(EntityMetadataWirePacket.playerSkinParts(protocol, actor, (byte) 0x7f));
  }

  private void chooseAngle(Frame last) {
    // Prefer an elevated view over the shoulder. Try lower side views under ceilings or against walls.
    Position eyes = last.eyes();
    double best = -1;
    for (int offset : new int[]{-24, 24, -70, 70, -120, 120, -160, 160}) {
      Rotation angle = new Rotation(last.look.yaw() + offset, offset == -24 ? 18 : 4);
      double yaw = Math.toRadians(angle.yaw()), pitch = Math.toRadians(angle.pitch());
      RawVector3d back = new RawVector3d(Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), -Math.cos(yaw) * Math.cos(pitch));
      double distance = clearDistance(eyes, back, FINAL_DISTANCE);
      if (distance > best) {
        best = distance;
        cameraRotation = angle;
        towardCamera = back;
      }
      if (distance == FINAL_DISTANCE) break;
    }
  }

  private double clearDistance(Position eyes, RawVector3d back, double distance) {
    MovingObjectPosition wall = raytracer.raytraceLoaded(user, eyes, eyes.add(back.scale(distance)));
    return wall == null ? distance : Math.max(CLOSE_UP, eyes.distance(wall.hitVec.toPosition()) - 0.2);
  }

  private Position cameraPosition(Frame frame, double distance) {
    Position eyes = frame.eyes();
    return eyes.add(towardCamera.scale(clearDistance(eyes, towardCamera, distance)));
  }

  private void attachCamera(Position view) {
    spawnDisplay(camera, view);
    send(EntityPositionWirePacket.teleport(protocol, camera, view, cameraRotation));
    // Match the remote player's three-tick interpolation and carry the entire overlay with the camera.
    if (protocol >= VER_1_20_2) send(EntityMetadataWirePacket.displayTeleportDuration(protocol, camera, 3));
    spawnDisplay(top, view);
    spawnDisplay(bottom, view);
    spawnDisplay(curtain, view);
    // The camera ray clears the centre of the shot, but terrain can still intersect either bar.
    send(EntityMetadataWirePacket.billboardRectangle(protocol, top, 0xff050507, -8, 1, -2, 16, 5, true));
    send(EntityMetadataWirePacket.billboardRectangle(protocol, bottom, 0xff050507, -8, -6, -2, 16, 5, true));
    // Keep the fade between the lens and even the closest part of the face.
    send(EntityMetadataWirePacket.billboardRectangle(protocol, curtain, 0, -1, -0.5f, -0.15f, 2, 1));
    MutableMountEntityPacket mount = WirePackets.createPlayPacket(MOUNT, protocol);
    mount.setEntityId(camera);
    mount.setPassengerIds(new int[]{label, top, bottom, curtain});
    send(mount);
    PacketSender.send(user, new CameraWirePacket(camera));
  }

  private void pausedReplay() {
    // Let the frozen timecode establish the pause. The first movement is barely a flinch.
    if (tick == PAUSE) {
      silence();
      caption("§c§lⅡ  §f§lPAUSED" + timecode(CLIP_LENGTH - 1));
    } else if (tick == PAUSE + 12) {
      footstep(6, -2, 0.4f);
    } else if (tick == PAUSE + 20) {
      turn(0.08f);
    } else if (tick == PAUSE + 27) {
      footstep(3, -0.5, 0.55f);
    } else if (tick >= TURN && tick < EYE_CONTACT) {
      float progress = (tick - TURN + 1f) / (EYE_CONTACT - TURN);
      turn(0.08f + 0.72f * progress * progress);
    } else if (tick == EYE_CONTACT) {
      turn(1); // Snap the last few degrees straight into the lens.
      sound(pausedView, "entity.warden.heartbeat", 0.55f, 0.8f);
    } else if (tick > BLACKOUT - FADE_TICKS && tick <= BLACKOUT) {
      fadeToBlack(tick - (BLACKOUT - FADE_TICKS));
    } else if (tick == BLACKOUT + 1) {
      silence();
      hideActor(true);
    } else if (tick > REVEAL && tick <= REVEAL + FADE_TICKS) {
      fadeToBlack(REVEAL + FADE_TICKS - tick);
    } else if (tick == REVEAL + 7) {
      // The shot is empty. The missing third step lands just behind the viewer.
      footstep(0.65, 0.6, 0.75f);
    }
  }

  private void turn(float progress) {
    Rotation pose = clip[CLIP_LENGTH - 1].look;
    float yaw = pose.yaw() + (float) Math.IEEEremainder(cameraRotation.yaw() + 180 - pose.yaw(), 360) * progress;
    float pitch = pose.pitch() + (-cameraRotation.pitch() - pose.pitch()) * progress;
    // Keep body yaw frozen while the head turns past the shoulder.
    send(EntityLookWirePacket.of(protocol, actor, pack(pose.yaw()), pack(pitch), true));
    send(EntityHeadRotationWirePacket.of(protocol, actor, pack(yaw)));
  }

  private void fadeToBlack(int ticks) {
    int alpha = 255 * ticks / FADE_TICKS;
    send(EntityMetadataWirePacket.textDisplayBackgroundColor(protocol, curtain, alpha << 24));
  }

  private void hideActor(boolean hidden) {
    MutableEntityMetadataPacket metadata = WirePackets.createPlayPacket(ENTITY_METADATA, protocol);
    metadata.setEntityId(actor);
    metadata.setEntityFlags((byte) (hidden ? 0x20 : 0));
    send(metadata);
  }

  private void impact() {
    Position closeUp = clip[CLIP_LENGTH - 1].eyes().add(towardCamera.scale(CLOSE_UP));
    if (protocol >= VER_1_20_2) send(EntityMetadataWirePacket.displayTeleportDuration(protocol, camera, 0));
    send(EntityPositionWirePacket.teleport(protocol, camera, closeUp, cameraRotation));
    hideActor(false);
    sound(closeUp, "entity.warden.attack_impact", 0.85f, 0.65f);
    sound(closeUp, "entity.enderman.scream", 0.5f, 0.7f);
  }

  private void footstep(double behind, double right, float volume) {
    // Sound follows the detached camera, which can be several blocks from the real player.
    double yaw = Math.toRadians(cameraRotation.yaw());
    double sin = Math.sin(yaw), cos = Math.cos(yaw);
    Position source = pausedView.add(behind * sin - right * cos, -1.3, -behind * cos - right * sin);
    sound(source, "block.deepslate.step", volume, 0.7f);
  }

  private void sound(Position source, String name, float volume, float pitch) {
    // The detached camera suspends movement updates. PacketDelayer can hold normal sounds until the kick.
    send(NamedSoundEffectWirePacket.master(protocol, MinecraftKey.withDefaultNamespace(name), source, volume, pitch,
      ThreadLocalRandom.current().nextLong()));
  }

  private void silence() {
    Synchronizer.synchronize(user, () -> {
      if (!stopped && user.player().isOnline()) invokeIfSupported(user.player(), "stopAllSounds");
    });
  }

  private void kick() {
    Synchronizer.synchronize(user, () -> {
      try {
        Player player = user.player();
        if (!stopped && player.isOnline()) player.kickPlayer("§4§lINTAVE\n\n§fYou were being watched.");
      } finally {
        // A plugin can cancel the kick. Give the player back their camera in that case.
        user.binding().executeOnEventLoop(() -> stop(user.binding().isActivePlayConnection()));
      }
    });
  }

  void stop(boolean restore) {
    if (stopped) return;
    stopped = true;
    if (restore && cameraRotation != null) {
      PacketSender.send(user, new CameraWirePacket(user.entityId()));
      send(MutablePlayerListRemoval.create(protocol, Collections.singletonList(profile.id)));
    }
    finished.accept(restore ? new int[]{actor, camera, label, top, bottom, curtain} : new int[0]);
  }

  private void spawnDisplay(int id, Position position) {
    send(EntitySpawnWirePacket.textDisplay(protocol, id, UUID.randomUUID(), position));
  }

  private void caption(String text) {
    send(EntityMetadataWirePacket.textDisplayContent(protocol, label, text));
  }

  private void send(Packet packet) {
    PacketSender.sendSilently(user, packet);
  }

  private static byte pack(float degrees) {
    return EntityLookWirePacket.packRadians(Math.toRadians(degrees));
  }

  private static final class Frame {
    final Position feet;
    final Rotation look;

    Frame(MovementMetadata movement) {
      feet = movement.position();
      look = movement.rotation();
    }

    Position eyes() {
      return feet.add(0, 1.62, 0);
    }
  }
}
