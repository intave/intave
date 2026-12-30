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
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.fluid.FluidFlow;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.inside.BlockInsideCheck;
import de.jpx3.intave.block.inside.BlockInsideChecks;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.connect.customclient.CustomClientSupportConfig;
import de.jpx3.intave.module.actionbar.DisplayType;
import de.jpx3.intave.module.feedback.EmptyFeedbackCallback;
import de.jpx3.intave.module.feedback.FeedbackObserver;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.violation.placeholder.PlayerContext;
import de.jpx3.intave.module.violation.placeholder.UserContext;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.player.collider.Colliders;
import de.jpx3.intave.player.collider.complex.Collider;
import de.jpx3.intave.player.collider.simple.SimpleCollider;
import de.jpx3.intave.player.meta.IntaveMetadataValue;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.MovementCorrection;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.share.Relative;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.permission.PermissionCache;
import de.jpx3.intave.user.storage.PlayerStorage;
import de.jpx3.intave.user.storage.Storage;
import de.jpx3.intave.user.storage.Storages;
import de.jpx3.intave.world.NonSharedWorld;
import de.jpx3.intave.world.World;
import net.md_5.bungee.api.chat.BaseComponent;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.*;

final class TestUser implements User {
  private final Map<Class<? extends CheckCustomMetadata>, CheckCustomMetadata> metadataPool = new ConcurrentHashMap<>();
  private final Player player;
  private PlayerStorage storage;
  private final MetadataBundle meta;
  private final World world = new NonSharedWorld();
  private final Map<Pose, HitboxSize> poseSizes;
  private final BiFunction<User, String, Object> callback;
  private final CustomClientSupportConfig customClientSupportConfig = CustomClientSupportConfig.createDefault();

  private final Collider collider;
  private final FluidFlow fluidFlow;
  private final SimpleCollider simpleCollider;

  TestUser(Player player, BiFunction<User, String, Object> callback) {
    this.player = player;

    Integer protocolVersion = (Integer) callback.apply(this, "protocolVersion");
    if (protocolVersion == null) {
      protocolVersion = 0;
    }

    player.setMetadata("intave.testplayer.gliding", IntaveMetadataValue.of(false));
    player.setMetadata("intave.testplayer.protocolversion", IntaveMetadataValue.of(protocolVersion));

    UUID id = player.getUniqueId();
    if (id != null) {
      this.storage = Storages.emptyPlayerStorageFor(id);
    }
    this.callback = callback;
    this.meta = new MetadataBundle(player, this);

    meta.protocol().setProtocolVersion(protocolVersion);

    this.poseSizes = Pose.poseSizesByVersion(protocolVersion);
    meta.setup();
    meta.movement().setupDefaults();

    this.collider = Colliders.suitableComplexColliderProcessorFor(this);
    this.fluidFlow = Fluids.suitableFluidflowFor(this);
    this.simpleCollider = Colliders.suitableSimpleColliderProcessorFor(this);
  }

  @Override
  public UUID id() {
    return player.getUniqueId();
  }

  @Override
  public Object playerHandle() {
    return null;
  }

	@Override
  public Binding binding() {
    Binding binding = (Binding) callback.apply(this, "binding");
    if (binding == null) throw new UnsupportedOperationException("Test user has no packet binding");
    return binding;
  }

  @Override
  public ConnectionState connectionState() {
    Binding binding = (Binding) callback.apply(this, "binding");
    return binding != null ? binding.connectionState() : ConnectionState.PLAY;
  }

  @Override
  public Player player() {
    return player;
  }

  @Override
  public MetadataBundle meta() {
    return meta;
  }

  @Override
  public World world() {
    return world;
  }

  @Override
  public void delayedSetup() {

  }

  @Override
  public void applyNewProtocolVersion() {
    meta.abilities().applyClientProtocol(meta.protocol().protocolVersion());
  }

  @Override
  public boolean justJoined() {
    return callback.apply(this, "justJoined").equals(true);
  }

  @Override
  public long joined() {
    return (long) callback.apply(this, "joined");
  }

  @Override
  public boolean hasPlayer() {
    return true;
  }

  @Override
  public CheckCustomMetadata checkMetadata(Class<? extends CheckCustomMetadata> metaClass) {
    return metadataPool.computeIfAbsent(metaClass, initializeMe -> {
      try {
        return initializeMe.newInstance();
      } catch (RuntimeException exception) {
        throw exception;
      } catch (Exception exception) {
        throw new IllegalStateException(exception);
      }
    });
  }

  @Override
  public CheckCustomMetadata checkMetadata(Class<? extends CheckCustomMetadata> classTarget, Function<? super User, ? extends CheckCustomMetadata> generator) {
    return metadataPool.computeIfAbsent(classTarget, initializeMe -> generator.apply(this));
  }

  @Override
  public CustomClientSupportConfig customClientSupport() {
    return customClientSupportConfig;
  }

  @Override
  public void setCustomClientSupport(CustomClientSupportConfig customClientSupportConfig) {

  }

  @Override
  public PermissionCache permissionCache() {
    return null;
  }

  @Override
  public Storage mainStorage() {
    return storage;
  }

  @Override
  public void onStorageReady(Consumer<? super Storage> consumer) {

  }

  @Override
  public void notifyStorageLoadSubscribers() {

  }

  @Override
  public <T extends Storage> T storageOf(Class<T> storageClass) {
    return storage.storageOf(storageClass);
  }

  @Override
  public BlockCache blockCache() {
    return (BlockCache) callback.apply(this, "blockCache");
  }

  @Override
  public Collider collider() {
    Collider collider = (Collider) callback.apply(this, "collider");
	  return collider == null ? this.collider : collider;
  }

  @Override
  public SimpleCollider simplifiedCollider() {
    SimpleCollider simplifiedCollider = (SimpleCollider) callback.apply(this, "simplifiedCollider");
    return simplifiedCollider == null ? this.simpleCollider : simplifiedCollider;
  }

  @Override
  public List<BlockInsideCheck> blockInsideChecks() {
    List<BlockInsideCheck> blockInsideChecks = (List<BlockInsideCheck>) callback.apply(this, "blockInsideChecks");
    return blockInsideChecks == null ? BlockInsideChecks.suitableFor(this) : blockInsideChecks;
  }

  @Override
  public FluidFlow fluidflow() {
    FluidFlow fluidFlow = (FluidFlow) callback.apply(this, "waterflow");
    return fluidFlow == null ? this.fluidFlow : fluidFlow;
  }

  @Override
  public PlayerContext playerContext() {
    return null;
  }

  @Override
  public UserContext userContext() {
    return null;
  }

  @Override
  public TrustFactor trustFactor() {
    return (TrustFactor) callback.apply(this, "trustFactor");
  }

  @Override
  public void setTrustFactor(TrustFactor trustFactor) {

  }

  @Override
  public int trustFactorSetting(String key) {
    return 0;
  }

  @Override
  public void applyMessageChannels(long playerId, Set<String> active) {
  }

  @Override
  public boolean receives(MessageChannel channel) {
    return false;
  }

  @Override
  public void toggleReceive(MessageChannel channel) {

  }

  @Override
  public void setChannelConstraint(MessageChannel channel, Predicate<Player> constraint) {

  }

  @Override
  public boolean hasChannelConstraint(MessageChannel channel) {
    return false;
  }

  @Override
  public Predicate<Player> channelPlayerConstraint(MessageChannel channel) {
    return null;
  }

  @Override
  public void removeChannelConstraint(MessageChannel channel) {

  }

  @Override
  public void nerf(AttackNerfStrategy strategy, Class<? extends Check> source, String checkId) {

  }

  @Override
  public void nerfOnce(AttackNerfStrategy strategy, Class<? extends Check> source, String checkId) {

  }

  @Override
  public void nerfPermanently(AttackNerfStrategy strategy, Class<? extends Check> source, String checkId) {

  }

  @Override
  public int latency() {
    return (int) callback.apply(this, "latency");
  }

  @Override
  public int latencyJitter() {
    return (int) callback.apply(this, "latencyJitter");
  }

  @Override
  public int protocolVersion() {
    return (int) callback.apply(this, "protocolVersion");
  }

  @Override
  public HitboxSize sizeOf(Pose pose) {
    return poseSizes.get(pose).scaled(pose.scale(this));
  }

  @Override
  public void clearTypeTranslations() {

  }

  @Override
  public void applyTypeTranslation(Material from, Material to) {

  }

  @Override
  public Material typeTranslationOf(Material source) {
    return null;
  }

  @Override
  public String actionDisplayOf(DisplayType type, Language language) {
    return null;
  }

  @Override
  public String currentActionDisplay() {
    return null;
  }

  @Override
  public void setCurrentActionDisplay(String currentActionDisplay) {

  }

  @Override
  public String overrideActionDisplay() {
    return null;
  }

  @Override
  public void setOverrideActionDisplay(String overrideActionDisplay) {

  }

  @Override
  public void pushActionDisplayToSubscribers(DisplayType type, Function<Language, String> message) {

  }

  @Override
  public UUID actionTarget() {
    return null;
  }

  @Override
  public void setActionTarget(UUID target) {

  }

  @Override
  public boolean anyActionSubscriptions() {
    return false;
  }

  @Override
  public void addActionReceiver(UUID subscriber, DisplayType type) {

  }

  @Override
  public void removeActionSubscription(UUID id) {

  }

  @Override
  public void noteFeedbackFault() {

  }

  @Override
  public void kick(String reason) {

  }

  @Override
  public void sendMessage(String message) {

  }

  @Override
  public void sendRichMessage(BaseComponent message) {
  }

  @Override
  public void teleport(PositionMoveRotation change, Set<Relative> relativeSet, Runnable onSent) {

  }

  @Override
  public void movementCorrection(PositionMoveRotation change, Runnable onSent) {

  }

  @Override
  public void movementCorrection(MovementCorrection correction, Runnable onSent) {

  }

  @Override
  public void sendVelocity(Motion motion) {

  }

  @Override
  public void unregister() {
    meta.connection().feedback().close();
  }

  @Override
  public void refreshSprintState(Consumer<Void> callback) {

  }

  @Override
  public void transmitCloudPacket(LongFunction<? extends Packet<Serverbound>> packetGenerator) {

  }

  @Override
  public void tickFeedback(EmptyFeedbackCallback callback) {

  }

  @Override
  public void packetTickFeedback(PacketSendEvent event, EmptyFeedbackCallback callback) {

  }

  @Override
  public void doubleTickFeedback(PacketSendEvent event, EmptyFeedbackCallback before, EmptyFeedbackCallback after) {

  }

  @Override
  public void doubleTracedTickFeedback(PacketSendEvent event, EmptyFeedbackCallback callback, EmptyFeedbackCallback callback2, FeedbackObserver tracker) {

  }
}
