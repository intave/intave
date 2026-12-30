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

package de.jpx3.intave.user;

import ac.intave.cloud.protocol.Packet;
import ac.intave.cloud.protocol.listener.Serverbound;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import ac.intave.access.UnsupportedFallbackOperationException;
import ac.intave.access.player.trust.TrustFactor;
import ac.intave.access.player.trust.TrustFactorResolver;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.variant.BlockVariantNativeAccess;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.fluid.FluidFlow;
import de.jpx3.intave.block.inside.BlockInsideCheck;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.MetaCheck;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.connect.customclient.CustomClientSupportConfig;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.i18n.MessageRecipient;
import de.jpx3.intave.module.actionbar.DisplayType;
import de.jpx3.intave.module.feedback.EmptyFeedbackCallback;
import de.jpx3.intave.module.feedback.FeedbackObserver;
import de.jpx3.intave.module.feedback.FeedbackOptions;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.violation.placeholder.Placeholders;
import de.jpx3.intave.module.violation.placeholder.PlayerContext;
import de.jpx3.intave.module.violation.placeholder.UserContext;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableSingleBlockChangePacket;
import de.jpx3.intave.packet.contract.mutable.MutableWindowCloseInPacket;
import de.jpx3.intave.packet.contract.mutable.MutableWindowCloseOutPacket;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.contract.mutable.MutableExperiencePacket;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.player.collider.complex.Collider;
import de.jpx3.intave.player.collider.simple.SimpleCollider;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.InventoryMetadata;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.user.permission.PermissionCache;
import de.jpx3.intave.user.storage.Storage;
import de.jpx3.intave.version.ServerProtocolVersion;
import de.jpx3.intave.world.World;
import net.md_5.bungee.api.chat.BaseComponent;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongFunction;
import java.util.function.Predicate;

import static de.jpx3.intave.packet.contract.PacketType.*;

/**
 * A {@link User} serves as a {@link Player}-oriented extension companion, providing meta storage,
 * a permission cache, player-specified computationals and player-specific attribute accessors and mutators.
 * Every player has a {@link User} storage assigned, accessible via {@link UserRepository#userOf(Player)}.
 *
 * @see UserFactory
 * @see UserRepository
 * @see PlayerUser
 * @see FallbackUser
 */
public interface User extends MessageRecipient {
  UUID id();

  /** The player's entity ID in packets on this connection. */
  default int entityId() {
    Integer entityId = meta().connection().playerEntityId;
    return entityId == null ? player().getEntityId() : entityId;
  }

  /**
   * Retrieve the player's "handle", the NMS-container-object of a player entity
   *
   * @return the players "handle"
   * @throws UnsupportedFallbackOperationException when no player is present
   */
  Object playerHandle();

  /**
   * Retrieve the packet binding installed on the player's connection.
   *
   * @return the player's packet binding
   * @throws UnsupportedFallbackOperationException when no player is present
   * @throws UnsupportedOperationException when the user has no network connection
   * @throws IllegalStateException when the packet handlers are not installed
   */
  Binding binding();

  default ConnectionState connectionState() {
    return binding().connectionState();
  }

  /**
   * Retrieve the {@link User}-associated player
   *
   * @return the player
   * @throws UnsupportedFallbackOperationException when no player is present
   */
  Player player();

  @Override
  default String name() {
	  if (hasPlayer()) {
		  return player().getName();
	  } else {
      return "None";
    }
  }

  /**
   * Retrieve a user's {@link MetadataBundle}
   *
   * @return a users {@link MetadataBundle}
   */
  MetadataBundle meta();

  /**
   * Retrieve the {@link World} view associated with this user
   *
   * @return the world
   */
  World world();

  /**
   * Internal setup function, do not call
   */
  void delayedSetup();

  /**
   * Let the user know that his protocol version has changed
   */
  void applyNewProtocolVersion();

  /**
   * Retrieve whether the associated player joined in the last 5 seconds
   *
   * @return whether the player joined recently
   */
  boolean justJoined();

  /**
   * Retrieve the join-timestamp of the associated player
   * When no player is present, return System.currentTimeMillies()
   *
   * @return the join-timestamp of the associated player
   */
  long joined();

  /**
   * Retrieve if this {@link User} is {@link Player}-associated or a fallback
   *
   * @return if a player is present
   */
  boolean hasPlayer();

  /**
   * Tick-synchronization aka. feedback.
   * Sends a transaction packet immediately, callback is triggered when response is received.
   * If sent whilst an outbound packet is in outbound queue, the callback is in the correct inbound packet order - before.
   * Can't be replayed or dropped by the client.
   *
   * @param callback the callback
   */
  void tickFeedback(EmptyFeedbackCallback callback);

  /**
   * Same as {@link #tickFeedback(EmptyFeedbackCallback)}, but with options
   * @param callback the callback
   * @param options the options, as defined in {@link FeedbackOptions}
   */
  default void tickFeedback(EmptyFeedbackCallback callback, int options) {
    tickFeedback(callback);
  }

  /**
   * Same as {@link #tickFeedback(EmptyFeedbackCallback)}, but will bundle the transaction packet with the given event
   */
  void packetTickFeedback(PacketSendEvent event, EmptyFeedbackCallback callback);

  /**
   * Same as {@link #packetTickFeedback(PacketSendEvent, EmptyFeedbackCallback)}, but with options
   * @param event the packet event
   * @param callback the callback
   * @param options the options, as defined in {@link FeedbackOptions}
   */
  default void packetTickFeedback(PacketSendEvent event, EmptyFeedbackCallback callback, int options) {
    packetTickFeedback(event, callback);
  }

  /**
   * Double tick-synchronization.
   * Sandwiches a packet between two feedback packets.
   * @param event the packet event
   * @param before first before
   * @param after second before
   */
  void doubleTickFeedback(PacketSendEvent event, EmptyFeedbackCallback before, EmptyFeedbackCallback after);

  /**
   * Same as {@link #doubleTickFeedback(PacketSendEvent, EmptyFeedbackCallback, EmptyFeedbackCallback)}, but with options
   * @param event the packet event
   * @param callback first callback
   * @param callback2 second callback
   * @param options the options, as defined in {@link FeedbackOptions}
   */
  default void doubleTickFeedback(PacketSendEvent event, EmptyFeedbackCallback callback, EmptyFeedbackCallback callback2, int options) {
    doubleTickFeedback(event, callback, callback2);
  }

  /**
   * Same as {@link #doubleTickFeedback(PacketSendEvent, EmptyFeedbackCallback, EmptyFeedbackCallback)}, but with a {@link FeedbackObserver}
   * Feedback observer is notified when the packet is sent and when the response is received.
   * @param event the packet event
   * @param callback first callback
   * @param callback2 second callback
   * @param tracker a tracker
   */
  void doubleTracedTickFeedback(PacketSendEvent event, EmptyFeedbackCallback callback, EmptyFeedbackCallback callback2, FeedbackObserver tracker);

  /**
   * Same as {@link #doubleTracedTickFeedback(PacketSendEvent, EmptyFeedbackCallback, EmptyFeedbackCallback, FeedbackObserver)}, but with options
   * @param event the packet event
   * @param callback first callback
   * @param callback2 second callback
   * @param tracker a tracker
   * @param options the options, as defined in {@link FeedbackOptions}
   */
  default void doubleTracedTickFeedback(PacketSendEvent event, EmptyFeedbackCallback callback, EmptyFeedbackCallback callback2, FeedbackObserver tracker, int options) {
    doubleTracedTickFeedback(event, callback, callback2, tracker);
  }

  default boolean isDead() {
    return meta().abilities().health <= 0.0F;
  }

  default boolean isDeadOnServer() {
    return meta().abilities().unsynchronizedHealth <= 0.0F;
  }

  /**
   * Generate-if-absent and retrieve custom check metadata
   *
   * @param classTarget the metadata class
   * @return custom check metadata
   * @see MetaCheck
   * @see MetaCheckPart
   */
  default CheckCustomMetadata checkMetadata(Class<? extends CheckCustomMetadata> classTarget) {
    return checkMetadata(classTarget, user -> newMetadata(classTarget));
  }

  default CheckCustomMetadata newMetadata(Class<? extends CheckCustomMetadata> initializeMe) {
    try {
      return initializeMe.newInstance();
    } catch (RuntimeException exception) {
      throw exception;
    } catch (Exception exception) {
      throw new IllegalStateException(exception);
    }
  }

  /**
   * Generate-if-absent and retrieve custom check metadata
   *
   * @param classTarget the metadata class
   * @return custom check metadata
   * @see MetaCheck
   * @see MetaCheckPart
   */
  CheckCustomMetadata checkMetadata(Class<? extends CheckCustomMetadata> classTarget, @Nullable Function<? super User, ? extends CheckCustomMetadata> generator);

  /**
   * Retrieve custom client settings
   *
   * @return custom client settings
   */
  CustomClientSupportConfig customClientSupport();

  /**
   * Set custom client settings settings
   *
   * @param customClientSupportConfig the new client settings
   */
  void setCustomClientSupport(CustomClientSupportConfig customClientSupportConfig);

  /**
   * Retrieve the player's permission cache
   *
   * @return the player's permission cache
   */
  PermissionCache permissionCache();

  Storage mainStorage();

  default boolean storageLoaded() {
    return false;
  }

  void onStorageReady(Consumer<? super Storage> consumer);

  void notifyStorageLoadSubscribers();

  <T extends Storage> T storageOf(Class<T> storageClass);

  /**
   * Retrieve the player's block state cache
   *
   * @return the player's block state cache
   * @see BlockCache
   */
  BlockCache blockCache();

  /**
   * Retrieve the {@link User}-associated {@link Collider}
   *
   * @return the complex collider processor
   */
  Collider collider();

  /**
   * Retrieve the {@link User}-associated {@link FluidFlow}
   * @return
   */
  FluidFlow fluidflow();

  /**
   * Retrieve the {@link User}-associated {@link SimpleCollider}
   *
   * @return the simple collider processor
   */
  SimpleCollider simplifiedCollider();

  /**
   * Retrieve the list of {@link BlockInsideCheck}s that are used for this user.
   * Can be mutiple since 1.21.9 and 1.21.10 share a protocolversion (thanks mojang)
   */
  List<BlockInsideCheck> blockInsideChecks();

  /**
   * Retrieve the placeholder associated with the present {@link Player}
   * If no player is present, a fallback placeholder is available.
   *
   * @return the player-associated placeholder
   * @see Placeholders
   */
  PlayerContext playerContext();

  /**
   * Retrieve the placeholder associated with the present {@link User}
   *
   * @return the user-associated placeholder
   * @see Placeholders
   */
  UserContext userContext();

  /**
   * Retrieve the users {@link TrustFactor}
   *
   * @return the users trustfactor
   * @see TrustFactor
   * @see TrustFactorResolver
   */
  TrustFactor trustFactor();

  /**
   * Override the users {@link TrustFactor}
   *
   * @param trustFactor the new trustfactor
   * @see TrustFactor
   * @see TrustFactorResolver
   */
  void setTrustFactor(TrustFactor trustFactor);

  int trustFactorSetting(String key);

  void applyMessageChannels(long playerId, Set<String> active);

  /**
   * Retrieves whether a player is subscribed to a {@link MessageChannel}
   *
   * @param channel the message channel to check
   * @return true when the player is subscribed, false when not
   */
  boolean receives(MessageChannel channel);

  /**
   * Toggles whether a player is subscribed to a {@link MessageChannel}
   *
   * @param channel the message channel to toggle
   */
  void toggleReceive(MessageChannel channel);

  /**
   * Overrides the constraint for a message-channel.
   * It constrains the messages of the message-channel to only be sent
   * when the player causing the message obeys certain constrains, specified via {@link Predicate} of type {@link Player}.
   *
   * @param channel    the selected channel
   * @param constraint the player contraint
   */
  void setChannelConstraint(MessageChannel channel, Predicate<Player> constraint);

  /**
   * Returns whether a message-channel has been constraint
   *
   * @param channel the selected channel
   * @return true if a constraint is present, false if not
   */
  boolean hasChannelConstraint(MessageChannel channel);

  /**
   * Retrieve the constraint of a selected message channel
   *
   * @param channel the selected channel
   * @return the channels constraint
   */
  Predicate<Player> channelPlayerConstraint(MessageChannel channel);

  /**
   * Removes a channels constraint
   *
   * @param channel the selected channel
   */
  void removeChannelConstraint(MessageChannel channel);

  /**
   * Apply an {@link AttackNerfStrategy} to a player
   *
   * @param strategy the strategy to apply
   * @param source the check activating the mitigation, if known
   * @param checkId  the check id (for debug purposes)
   */
  void nerf(AttackNerfStrategy strategy, @Nullable Class<? extends Check> source, String checkId);

  default void nerf(AttackNerfStrategy strategy, String checkId) {
    nerf(strategy, null, checkId);
  }

  /**
   * Apply a one time use {@link AttackNerfStrategy} to a player
   *
   * @param strategy the strategy to apply
   * @param source the check activating the mitigation, if known
   * @param checkId  the check id (for debug purposes)
   */
  void nerfOnce(AttackNerfStrategy strategy, @Nullable Class<? extends Check> source, String checkId);

  default void nerfOnce(AttackNerfStrategy strategy, String checkId) {
    nerfOnce(strategy, null, checkId);
  }

  /**
   * Apply an {@link AttackNerfStrategy} permanently.
   *
   * @param strategy the strategy to apply
   * @param source the check activating the mitigation, if known
   * @param checkId  the check id (for debug purposes)
   */
  void nerfPermanently(AttackNerfStrategy strategy, @Nullable Class<? extends Check> source, String checkId);

  default void nerfPermanently(AttackNerfStrategy strategy, String checkId) {
    nerfPermanently(strategy, null, checkId);
  }

  /**
   * Retrieve a player's packet latency
   *
   * @return a player's packet latency
   */
  int latency();

  /**
   * Retrieve a player's packet latency jitter
   * The jitter describes the amount of fluctuations in a players latency
   *
   * @return a player's packet latency jitter
   */
  int latencyJitter();

  /**
   * Retrieve a player's protocol version.
   * See <a href="https://wiki.vg/Protocol_version_numbers">protocol versions</a> for more information.
   *
   * @return a player's protocol version
   */
  int protocolVersion();

  /**
   * Retrieve the {@link HitboxSize} of a {@link Pose}.
   * This is {@link User}-dependant due to changes of boundaries between Minecraft versions.
   *
   * @param pose the selected pose
   * @return the hitbox boundaries
   */
  HitboxSize sizeOf(Pose pose);

  /**
   * Clear any relevant type translations of the user
   */
  void clearTypeTranslations();

  /**
   * Apply a Material-type translation from a source to a target material
   * All systems will reinterpret the material, effectively replacing it
   *
   * @param from the source material
   * @param to   the new, target material
   */
  void applyTypeTranslation(Material from, Material to);

  /**
   * Lookup a type translation
   *
   * @param source the material source
   * @return the translated {@link Material}
   */
  Material typeTranslationOf(Material source);

  String actionDisplayOf(DisplayType type, Language language);

  @Deprecated
  String currentActionDisplay();

  @Deprecated
  void setCurrentActionDisplay(String currentActionDisplay);

  @Deprecated
  String overrideActionDisplay();

  @Deprecated
  void setOverrideActionDisplay(String overrideActionDisplay);

  void pushActionDisplayToSubscribers(DisplayType type, Function<Language, String> message);

  UUID actionTarget();

  void setActionTarget(UUID target);

  boolean anyActionSubscriptions();

  void addActionReceiver(UUID subscriber, DisplayType type);

  void removeActionSubscription(UUID id);

  /**
   * Note a hard transaction response
   */
  void noteFeedbackFault();

  /**
   * Disconnect a player
   *
   * @param reason the reason
   */
  void kick(String reason);

  @Override
  default Language language() {
    ProtocolMetadata protocol = meta().protocol();
    return protocol.languagePreference.get().resolve(protocol.locale());
  }

  void sendRichMessage(BaseComponent message);

  default void teleport(Position position) {
    teleport(
      PositionMoveRotation.withoutMotion(position, Rotation.zero()),
      Relative.RELATIVE_ROTATION
    );
  }

  default void teleport(Position position, Motion motion) {
    teleport(
      PositionMoveRotation.withoutRotation(position, motion),
      Relative.RELATIVE_ROTATION
    );
  }

  default void teleportRelative(Position deltaPosition) {
    teleport(
      PositionMoveRotation.noMotionRelativePosition(deltaPosition),
      Relative.RELATIVE_POSITION_AND_ROTATION
    );
  }

  default void teleport(PositionMoveRotation change, Set<Relative> relativeSet) {
    teleport(change, relativeSet, null);
  }

  void teleport(PositionMoveRotation change, Set<Relative> relativeSet, Runnable onSent);

  void movementCorrection(PositionMoveRotation change, Runnable onSent);

  void movementCorrection(MovementCorrection correction, Runnable onSent);

  default void sendVelocity(Motion motion) {
    sendVelocity(entityId(), motion);
  }

  default void sendVelocity(int entityId, Motion motion) {
    MutableEntityVelocityPacket packet = WirePackets.createPlayPacket(Server.ENTITY_VELOCITY, protocolVersion());
    packet.setEntityId(entityId);
    packet.setMotion(motion.copy());
    PacketSender.send(this, packet);
  }

  default void sendExperienceLevel(int level) {
    if (hasPlayer()) {
      MutableExperiencePacket packet = WirePackets.createPlayPacket(Server.EXPERIENCE, protocolVersion());
      packet.setLevel(level);
      PacketSender.send(this, packet);
    }
  }

  /** Release item use on the server without passing the synthetic dig through the checks. */
  default void sendItemRelease(Material itemType) {
    if (receives(MessageChannel.DEBUG_ITEM_USE)) {
      sendMessage(IntavePlugin.prefix() + "Applying item usage reset as requested");
    }
    InventoryMetadata inventory = meta().inventory();
    long now = System.currentTimeMillis();
    if (ItemProperties.isBow(itemType) || ItemProperties.isBow(inventory.activeItemType())) {
      inventory.blockNextArrow = true;
      inventory.lastBlockArrowRequest = now;
      if (receives(MessageChannel.DEBUG_ITEM_USE)) {
        sendMessage(IntavePlugin.prefix() + "Requesting arrow block as player is also holding a bow on item usage reset");
      }
    }
    inventory.lastFoodConsumptionBlockRequest = now;
    Binding binding = binding();
    MutableBlockDigPacket release = WirePackets.createPlayPacket(Client.BLOCK_DIG, binding.protocolVersion());
    release.setAction(PlayerDigAction.RELEASE_USE_ITEM);
    binding.sendServerboundPacketSilently(release);
    if (IntaveControl.DEBUG_ITEM_USAGE) {
      sendMessage(ChatColor.DARK_PURPLE + "Release item");
    }
  }

  default void closeInventory() {
    if (!hasPlayer()) {
      return;
    }
    Binding binding = binding();
    binding.executeOnEventLoop(() -> {
      if (!binding.isActivePlayConnection()) {
        return;
      }
      int protocol = binding.protocolVersion();
      int containerId = meta().inventory().playerInventory().sentMenuId();

      // Let the server release the menu without treating the synthetic close as player input.
      MutableWindowCloseInPacket serverbound = WirePackets.createPlayPacket(Client.CLOSE_WINDOW, protocol);
      serverbound.setContainerId(containerId);
      binding.sendServerboundPacketSilently(serverbound);

      MutableWindowCloseOutPacket clientbound = WirePackets.createPlayPacket(Server.CLOSE_WINDOW, protocol);
      clientbound.setContainerId(containerId);
      PacketSender.send(this, clientbound);
    });
  }

  default void refreshInventory() {
    Synchronizer.synchronize(this, player()::updateInventory);
  }

  /**
   * Returns whether a client-supplied block target is close enough to inspect without
   * risking distant chunk loads or block-cache thrashing.
   */
  default boolean canInspectBlockTarget(BlockPosition target) {
    if (target == null) {
      return false;
    }
    MovementMetadata movement = meta().movement();
    double maxDistance = Math.max(16.0, meta().abilities().blockInteractionRange() + 4.0);
    double maxDistanceSquared = maxDistance * maxDistance;
    double targetX = target.getX() + 0.5;
    double targetY = target.getY() + 0.5;
    double targetZ = target.getZ() + 0.5;
    double dx = movement.positionX() - targetX;
    double dy = movement.positionY() - targetY;
    double dz = movement.positionZ() - targetZ;
    if (dx * dx + dy * dy + dz * dz <= maxDistanceSquared) {
      return true;
    }
    double ldx = movement.lastPositionX() - targetX;
    double ldy = movement.lastPositionY() - targetY;
    double ldz = movement.lastPositionZ() - targetZ;
    return ldx * ldx + ldy * ldy + ldz * ldz <= maxDistanceSquared;
  }

  /** Native block state IDs are only valid for a client using the server protocol. */
  default boolean sendBlockUpdate(Location location) {
    int protocol = binding().protocolVersion();
    if (protocol != ServerProtocolVersion.current()) {
      return false;
    }
    // A queued refresh may outlive a region change. Even a loaded chunk can belong to another thread.
    if (!Synchronizer.isOwnedByCurrentRegion(location)) {
      return false;
    }
    if (!VolatileBlockAccess.isInLoadedChunk(location.getWorld(), location.getBlockX(), location.getBlockZ())) {
      return false;
    }
    int serverStateId = BlockVariantNativeAccess.wireStateId(VolatileBlockAccess.blockAccess(location));
    MutableSingleBlockChangePacket packet = WirePackets.createPlayPacket(Server.BLOCK_CHANGE, protocol);
    packet.setBlockUpdate(new BlockUpdate(new BlockPosition(location), serverStateId));
    PacketSender.send(this, packet);
    return true;
  }

  /**
   * Unregister a user
   */
  void unregister();

  /**
   * Resets a players sprint variant synchronously
   */
  void refreshSprintState(Consumer<Void> callback);

  default void refreshSprintState() {
    refreshSprintState(null);
  }

  void transmitCloudPacket(LongFunction<? extends Packet<Serverbound>> packetGenerator);
}
