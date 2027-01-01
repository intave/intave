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

package de.jpx3.intave.module.debug;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.collect.MapMaker;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.ConfigurationAckPacket;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.packet.contract.immutable.RespawnPacket;
import de.jpx3.intave.packet.contract.mutable.MutableSingleBlockChangePacket;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.payload.WorldParticlesWirePacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.MovingObjectPosition;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.share.PlayerProfile;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserLocal;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.world.raytrace.Raytracing;
import io.netty.channel.EventLoop;
import org.bukkit.ChatColor;

import java.util.*;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.user.MessageChannel.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public final class DebugBoxRenderer extends Module {
  private static final OverlayKind[] TICK_OVERLAYS = OverlayKind.values();
  private static final Material SELF = Material.LIME_CONCRETE;
  private static final Material ENTITY = Material.LIGHT_BLUE_CONCRETE;
  static final Material COLLISION = Material.ORANGE_CONCRETE;
  private static final Material[] GHOST_BLOCKS = {
    Material.DIAMOND_BLOCK, Material.GOLD_BLOCK, Material.EMERALD_BLOCK, Material.LAPIS_BLOCK,
    Material.REDSTONE_BLOCK, Material.IRON_BLOCK, Material.COAL_BLOCK
  };
  private static final int MAX_ENTITY_WIREFRAMES = 8;
  private static final int BLOCK_UPDATE_RADIUS = 16;
  private static final UserLocal<Cache<Position, Boolean>> RECENT_PARTICLES = UserLocal.withInitial(() ->
    CacheBuilder.newBuilder().expireAfterWrite(200, TimeUnit.MILLISECONDS).build());
  // Weak identity keys keep reconnects separate and release sessions that disconnect with debug enabled.
  private final ConcurrentMap<User, ViewerDisplays> viewers = new MapMaker().weakKeys().makeMap();
  private volatile boolean enabled;

  @Override
  public void enable() {
    enabled = true;
  }

  @Override
  public void disable() {
    enabled = false;
    viewers.forEach((user, displays) -> {
      // Queue destroys on each viewer's event loop before module shutdown detaches the bindings.
      if (!user.binding().isActivePlayConnection()) return;
      EventLoop loop = user.binding().eventLoop();
      if (loop.inEventLoop()) displays.clear(user);
      else loop.submit(() -> displays.clear(user)).syncUninterruptibly();
    });
    viewers.clear();
  }

  public void updateMovement(User user, MovementMetadata movement) {
    if (!enabled) return;
    if (user.receives(DEBUG_HITBOX)) {
      render(user, DEBUG_HITBOX, SELF, Collections.singletonMap(0, movement.boundingBox()));
    } else {
      clear(user, DEBUG_HITBOX);
    }

    if (IntaveControl.DEBUG_COLLISION_BOXES || user.receives(DEBUG_COLLISIONS)) {
      renderCollisions(user, Collision.shape(user, movement, movement.boundingBox().grow(0.1)));
    } else {
      clear(user, DEBUG_COLLISIONS);
    }
  }

  void renderCollisions(User user, BlockShape shape) {
    render(user, DEBUG_COLLISIONS, COLLISION, mergedCollisionBoxes(shape.elementaryBoxes()));
  }

  static Map<BoundingBox, BoundingBox> mergedCollisionBoxes(List<BoundingBox> input) {
    Map<BoundingBox, BoundingBox> boxes = new LinkedHashMap<>();
    for (BoundingBox box : BlockShapes.optimizedMerge(input).elementaryBoxes()) {
      boxes.put(box, box);
    }
    return boxes;
  }

  @OnReceive(stage = AFTER)
  public void onOverlayTick(User user, OncePerTick packet) {
    if (!enabled || !user.meta().movement().countsAsClientTick(packet)) return;
    ViewerDisplays displays = viewers.get(user);
    if (displays != null) {
      displays.tickDiagnostics(user);
    }
    for (OverlayKind kind : TICK_OVERLAYS) {
      if (user.receives(kind.channel) && kind.active(user, displays)) {
        if (displays == null) displays = viewers.computeIfAbsent(user, unused -> new ViewerDisplays());
        if (!enabled) return;
        displays.tick(user, kind);
      } else if (displays != null) {
        displays.clear(user, kind.channel);
      }
    }
    if (displays != null && displays.isEmpty()) viewers.remove(user, displays);
  }

  // EntityTracker advances interpolation at NORMAL in the same stage.
  @OnReceive(stage = BEFORE, priority = LATER)
  public void onEntityTick(User user, OncePerTick packet, PacketReceiveEvent event) {
    if (!enabled || event.isCancelled() || !user.meta().movement().ticksTrackedEntities(packet)) return;
    if (!user.receives(DEBUG_HITBOXES)) {
      clear(user, DEBUG_HITBOXES);
      return;
    }
    List<Entity> entities = new ArrayList<>(user.meta().connection().clientEntities());
    if (user.protocolVersion() < VER_1_19_4) {
      entities.forEach(entity -> particles(user, entity.boundingBox()));
      return;
    }
    if (entities.size() > MAX_ENTITY_WIREFRAMES) {
      Position viewer = user.meta().movement().position();
      entities.sort(Comparator.comparingDouble((Entity e) -> viewer.distanceSquared(e.position.posX, e.position.posY, e.position.posZ))
        .thenComparingInt(Entity::entityId));
    }
    Map<Integer, BoundingBox> boxes = new HashMap<>();
    for (Entity entity : entities) {
      if (boxes.size() < MAX_ENTITY_WIREFRAMES) boxes.put(entity.entityId(), entity.boundingBox());
      else particles(user, entity.boundingBox());
    }
    render(user, DEBUG_HITBOXES, ENTITY, boxes);
  }

  private void render(User user, MessageChannel channel, Material material, Map<?, BoundingBox> boxes) {
    if (boxes.isEmpty()) {
      clear(user, channel);
      return;
    }
    int protocol = user.protocolVersion();
    if (protocol < VER_1_19_4) {
      boxes.values().forEach(box -> particles(user, box));
      return;
    }
    ViewerDisplays displays = viewers.computeIfAbsent(user, unused -> new ViewerDisplays());
    if (!enabled) return;
    int stateId = Blocks.forProtocol(protocol).defaultStateId(material);
    displays.updateBoxes(user, channel, stateId, boxes);
  }

  static void particles(User user, BoundingBox box) {
    box.vertices().forEach(vertex -> sendParticle(user, vertex));
  }

  static void sendParticle(User user, Position position) {
    if (RECENT_PARTICLES.get(user).asMap().putIfAbsent(position, Boolean.TRUE) == null) {
      PacketSender.sendSilently(user, WorldParticlesWirePacket.happyVillager(user.protocolVersion(), position));
    }
  }

  public void showHitRay(User user, RawVector3d from, RawVector3d to) {
    if (!enabled) {
      return;
    }
    if (user.protocolVersion() < VER_1_19_4) {
      RawVector3d delta = to.subtract(from);
      for (int i = 0; i < 10; i++) {
        sendParticle(user, from.add(delta.scale(i / 10.0)).toPosition());
      }
      return;
    }
    user.binding().executeOnEventLoop(() -> {
      if (enabled && user.receives(DEBUG_HITRAY) && user.binding().isActivePlayConnection()) {
        viewers.computeIfAbsent(user, unused -> new ViewerDisplays()).recordHitRay(from, to);
      }
    });
  }

  public void recordHitboxChange(User user, Entity entity, Entity.HitboxChange change) {
    if (!enabled || entity == null || change == null) {
      return;
    }
    if (!user.receives(DEBUG_HITBOX_CHANGES) || user.protocolVersion() < VER_1_19_4) return;
    if (entity.entityId() == user.entityId()) return;
    user.binding().executeOnEventLoop(() -> {
      if (enabled && user.receives(DEBUG_HITBOX_CHANGES) && user.binding().isActivePlayConnection()) {
        viewers.computeIfAbsent(user, unused -> new ViewerDisplays()).recordHitboxChange(user, entity, change);
      }
    });
  }

  public void channelDisabled(User user, MessageChannel channel) {
    if (viewers.containsKey(user)) user.binding().executeOnEventLoop(() -> clear(user, channel));
  }

  public void subscribeFeedback(User user, MessageChannel channel) {
    if (channel != DEBUG_FEEDBACK && channel != DEBUG_PING) return;
    OverlayKind kind = channel == DEBUG_FEEDBACK ? OverlayKind.FEEDBACK : OverlayKind.PING;
    user.binding().executeOnEventLoop(() -> {
      if (!enabled || !user.receives(kind.channel) || !user.binding().isActivePlayConnection()) return;
      viewers.computeIfAbsent(user, unused -> new ViewerDisplays()).subscribe(user, kind);
    });
  }

  public void recordBlockUpdate(User user, BlockPosition pos, String event) {
    if (!enabled || !user.receives(DEBUG_BLOCK_CACHE) || user.protocolVersion() < VER_1_19_4) return;
    user.binding().executeOnEventLoop(() -> {
      if (!enabled || !user.receives(DEBUG_BLOCK_CACHE) || !user.binding().isActivePlayConnection()) return;
      Position viewer = user.meta().movement().position();
      if (viewer.distanceSquared(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= BLOCK_UPDATE_RADIUS * BLOCK_UPDATE_RADIUS) {
        viewers.computeIfAbsent(user, unused -> new ViewerDisplays()).recordBlockUpdate(pos, event);
      }
    });
  }

  public void recordReach(User user, double blocks) {
    if (!enabled || user.protocolVersion() < VER_1_19_4 || !Double.isFinite(blocks) || blocks < 0) return;
    viewers.computeIfAbsent(user, unused -> new ViewerDisplays()).recordReach(blocks);
  }

  public void recordPlayerAction(User user, PlayerAction action, boolean cancelled) {
    if (!enabled) return;
    String message = ActionsOverlay.describe(user, action) + (cancelled ? "  Cancelled" : "");
    if (user.protocolVersion() < VER_1_19_4 || (IntaveControl.DEBUG_PLAYER_ACTIONS && !user.receives(DEBUG_PLAYER_ACTIONS))) {
      user.sendMessage(ChatColor.DARK_AQUA + "[Actions] " + (cancelled ? ChatColor.GOLD : ChatColor.WHITE) + message);
    } else {
      viewers.computeIfAbsent(user, unused -> new ViewerDisplays()).recordPlayerAction(message);
    }
  }

  public void sortPacketTraffic(User user, PacketTrafficSort sort) {
    user.binding().executeOnEventLoop(() -> {
      if (enabled && user.receives(DEBUG_PACKETS) && user.binding().isActivePlayConnection()) {
        viewers.computeIfAbsent(user, unused -> new ViewerDisplays()).sortPacketTraffic(sort);
      }
    });
  }

  public void toggleBlockCheck(User user, Integer startId, int interval) {
    user.binding().executeOnEventLoop(() -> {
      if (!enabled || !user.binding().isActivePlayConnection()) {
        return;
      }
      ViewerDisplays displays = viewers.computeIfAbsent(user, unused -> new ViewerDisplays());
      if (displays.toggleBlockCheck(user, startId, interval)) {
        user.sendTranslatedMessage("blockcheck.on", IntavePlugin.command().path() + " diagnostics blockcheck");
      }
      if (displays.isEmpty()) {
        viewers.remove(user, displays);
      }
    });
  }

  public void showFakeGhostBlock(User user) {
    user.binding().executeOnEventLoop(() -> {
      if (!enabled || !user.binding().isActivePlayConnection()) {
        return;
      }
      MovementMetadata movement = user.meta().movement();
      Position eyes = movement.position().add(0, movement.eyeHeight(), 0);
      MovingObjectPosition hit = Raytracing.targetedBlock(user, eyes);
      if (hit == null) {
        user.sendTranslatedMessage("ghostblock.miss");
        return;
      }

      BlockPosition position = hit.getBlockPos();
      Material original = user.blocks().typeAt(position);
      Material replacement;
      do {
        replacement = GHOST_BLOCKS[ThreadLocalRandom.current().nextInt(GHOST_BLOCKS.length)];
      } while (replacement == original);

      sendPreviewBlock(user, position, Blocks.forProtocol(user.protocolVersion()).defaultStateId(replacement));
    });
  }

  static void sendPreviewBlock(User user, BlockPosition position, int stateId) {
    MutableSingleBlockChangePacket packet = WirePackets.createPlayPacket(PacketType.Server.BLOCK_CHANGE, user.protocolVersion());
    packet.setBlockUpdate(new BlockUpdate(position, stateId));
    // A preview must leave the reconstructed world untouched.
    PacketSender.sendSilently(user, packet);
  }

  public void playReplay(User user) {
    PlayerProfile profile = ReplayAnimation.copyProfile(user.player());
    user.binding().executeOnEventLoop(() -> {
      if (!enabled || !user.binding().isActivePlayConnection()) return;
      viewers.computeIfAbsent(user, unused -> new ViewerDisplays()).playReplay(user, profile);
    });
  }

  public void toggleShieldBot(User user) {
    if (user.protocolVersion() < VER_1_9) {
      user.sendTranslatedMessage("shield.version");
      return;
    }
    toggleBot(user, BotKind.SHIELD);
  }

  public void toggleAttackBot(User user) {
    toggleBot(user, BotKind.ATTACK);
  }

  private void toggleBot(User user, BotKind kind) {
    user.binding().executeOnEventLoop(() -> {
      if (!enabled || !user.binding().isActivePlayConnection()) return;
      ViewerDisplays displays = viewers.computeIfAbsent(user, unused -> new ViewerDisplays());
      boolean spawned = displays.toggleBot(user, kind);
      user.sendTranslatedMessage(kind.messageKey + (spawned ? ".on" : ".off"));
      if (displays.isEmpty()) viewers.remove(user, displays);
    });
  }

  @OnReceive(priority = LATER)
  public void interactWithBot(User user, Cancellable cancellation, EntityInteraction packet) {
    if (!enabled) return;
    ViewerDisplays displays = viewers.get(user);
    if (displays != null) displays.interact(user, cancellation, packet);
  }

  public void toggleInventory(User user) {
    if (!enabled || user.protocolVersion() < VER_1_19_4) return;
    ViewerDisplays displays = viewers.computeIfAbsent(user, unused -> new ViewerDisplays());
    if (!enabled) return;
    if (displays.isTicking(DEBUG_INVENTORY)) {
      clear(user, DEBUG_INVENTORY);
    } else {
      displays.tick(user, OverlayKind.INVENTORY);
    }
  }

  private void clear(User user, MessageChannel channel) {
    ViewerDisplays displays = viewers.get(user);
    if (displays != null) {
      displays.clear(user, channel);
      if (displays.isEmpty()) viewers.remove(user, displays);
    }
  }

  @OnSend
  public void respawn(User user, RespawnPacket packet) {
    ViewerDisplays displays = viewers.remove(user);
    if (displays != null) displays.clear(user);
  }

  @OnReceive
  public void leavePlay(User user, ConfigurationAckPacket packet) {
    ViewerDisplays displays = viewers.remove(user);
    if (displays != null) displays.leavePlay();
  }
}
