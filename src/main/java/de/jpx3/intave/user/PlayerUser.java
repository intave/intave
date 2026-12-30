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
import com.google.common.collect.Maps;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import ac.intave.access.IntaveInternalException;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.accessbackend.player.PlayerAccessor;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.cache.BlockCaches;
import de.jpx3.intave.block.fluid.FluidFlow;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.inside.BlockInsideCheck;
import de.jpx3.intave.block.inside.BlockInsideChecks;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.gc.GarbageCollector;
import de.jpx3.intave.connect.customclient.CustomClientSupportConfig;
import de.jpx3.intave.diagnostic.ConsoleOutput;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.actionbar.DisplayType;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.EmptyFeedbackCallback;
import de.jpx3.intave.module.feedback.FeedbackObserver;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.mitigate.HurttimeModifier;
import de.jpx3.intave.module.violation.placeholder.PlayerContext;
import de.jpx3.intave.module.violation.placeholder.UserContext;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.contract.mutable.MutableUpdateHealthPacket;
import de.jpx3.intave.player.FaultKicks;
import de.jpx3.intave.player.collider.Colliders;
import de.jpx3.intave.player.collider.complex.Collider;
import de.jpx3.intave.player.collider.simple.SimpleCollider;
import de.jpx3.intave.reflect.PlayerChannel;
import de.jpx3.intave.reflect.access.ReflectiveHandleAccess;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.MovementCorrection;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.share.Relative;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.user.permission.BukkitPermissionCheck;
import de.jpx3.intave.user.permission.ExpiringPermissionCache;
import de.jpx3.intave.user.permission.PermissionCache;
import de.jpx3.intave.user.storage.PlayerStorage;
import de.jpx3.intave.user.storage.Storage;
import de.jpx3.intave.user.storage.Storages;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.NonSharedWorld;
import de.jpx3.intave.world.World;
import net.md_5.bungee.api.chat.BaseComponent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.lang.ref.Reference;
import java.lang.ref.SoftReference;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongFunction;
import java.util.function.Predicate;

import static de.jpx3.intave.module.feedback.FeedbackOptions.SELF_SYNCHRONIZATION;

final class PlayerUser implements User {
  private final Map<Class<? extends CheckCustomMetadata>, CheckCustomMetadata> metadataPool = new ConcurrentHashMap<>();
  private final Reference<Player> player;
  private final int entityId;
  private final Reference<Object> playerHandle;
	private final MetadataBundle metadata;
  private final PermissionCache permissionCache;
  private final MessageChannelSubscriptions subscriptions;
  private final Map<MessageChannel, Predicate<Player>> channelConstraints = Maps.newConcurrentMap();
  private final Map<Material, Material> typeTranslations = Maps.newEnumMap(Material.class);
  private final BlockCache blockStateAccess;
  private final long birth = System.currentTimeMillis();
  private final Map<UUID, DisplayType> actionSubscriptions = GarbageCollector.watch(Maps.newConcurrentMap());
  private final Map<DisplayType, Function<Language, String>> actionDisplay = Maps.newConcurrentMap();
  private final UserContext playerPlaceholderContext = UserContext.createFor(this);
  private final PlayerContext playerContext;
  private final PlayerStorage storage;
  private final Lock storageSubscriptionLock = new ReentrantLock();
  private final Queue<Reference<Runnable>> storageSubscriptionQueue = new ArrayDeque<>();

  private volatile Binding binding;
  private World world = new NonSharedWorld();
  private Collider collider;
  private FluidFlow fluidFlow;
  private SimpleCollider simpleCollider;
  private List<BlockInsideCheck> blockInsideChecks;
  private Map<Pose, HitboxSize> poseSizes;
  private CustomClientSupportConfig customClientConfig = CustomClientSupportConfig.createDefault();
  private String currentActionDisplay = "", overrideActionDisplay = "";
  private volatile UUID actionTarget = null;
  private volatile TrustFactor trustFactor = TrustFactor.DARK_RED;
  private volatile boolean storageLoaded;
  private boolean disconnectQueued = false;

  PlayerUser(Player player) {
    this(player, null);
  }

  PlayerUser(Player player, @Nullable Binding binding) {
    this.binding = binding;
    this.player = new WeakReference<>(player);
    this.entityId = player.getEntityId();
    this.subscriptions = new MessageChannelSubscriptions(this);
    this.playerHandle = new WeakReference<>(ReflectiveHandleAccess.handleOf(player));
    this.metadata = new MetadataBundle(player, this);
    PlayerAccessor.of(this).connection().bind(binding);
    this.permissionCache = ExpiringPermissionCache.withDefaultExpirationTime();
    this.blockStateAccess = BlockCaches.cacheForPlayer(player);
    this.collider = Colliders.suitableComplexColliderProcessorFor(this);
    this.fluidFlow = Fluids.suitableFluidflowFor(this);
    this.simpleCollider = Colliders.suitableSimpleColliderProcessorFor(this);
    this.blockInsideChecks = BlockInsideChecks.suitableFor(this);
    this.playerContext = PlayerContext.of(player);
    this.storage = Storages.emptyPlayerStorageFor(player.getUniqueId());
    this.poseSizes = Pose.poseSizesByVersion(metadata.protocol().protocolVersion());
    this.metadata.setup();
    // Initial settings can arrive in configuration, before play packet tracking.
    if (MinecraftVersions.VER1_20_2.atOrAbove()) {
      try {
        metadata.protocol().setLocale((String) Player.class.getMethod("getLocale").invoke(player));
      } catch (ReflectiveOperationException ignored) {
        // Older Bukkit APIs only provide the locale through subsequent settings packets.
      }
    }
  }

  @Override
  public void delayedSetup() {
    Player player = player();
    ProtocolMetadata clientData = meta().protocol();
    clientData.refresh(player);
    applyNewProtocolVersion();
    outputVersionJoinInfo();
  }

  @Override
  public void applyNewProtocolVersion() {
    metadata.abilities().applyClientProtocol(metadata.protocol().protocolVersion());
    this.fluidFlow = Fluids.suitableFluidflowFor(this);
    this.collider = Colliders.suitableComplexColliderProcessorFor(this);
    this.simpleCollider = Colliders.suitableSimpleColliderProcessorFor(this);
    this.blockInsideChecks = BlockInsideChecks.suitableFor(this);
    this.poseSizes = Pose.poseSizesByVersion(metadata.protocol().protocolVersion());
    BlockTypeAccess.setupTranslationsFor(this);
    meta().movement().setupDefaults();
  }

  private void outputVersionJoinInfo() {
    Player player = player();
    ProtocolMetadata clientData = meta().protocol();
    if (!ConsoleOutput.CLIENT_VERSION_DEBUG) {
      return;
    }
    String string = player.getName() + " joined with version " + clientData.versionString() + "/" + clientData.protocolVersion();
    if (clientData.outdatedClient()) {
      string += " (behind)";
    }
    string += " and locale " + clientData.locale();
    IntaveLogger.logger().info(string);
  }

  @Override
  public UUID id() {
    return player().getUniqueId();
  }

  @Override
  public MetadataBundle meta() {
    return this.metadata;
  }

  @Override
  public Object playerHandle() {
    return playerHandle.get();
  }

	@Override
  public Binding binding() {
    Binding binding = this.binding;
    if (binding == null) {
      binding = Binding.of(PlayerChannel.channelOf(player()));
      this.binding = binding;
      PlayerAccessor.of(this).connection().bind(binding);
    }
    return binding;
  }

  @Override
  public World world() {
    return world;
  }

  @Override
  public int entityId() {
    return entityId;
  }

  @Override
  public Player player() {
    Player player = this.player.get();
    if (player == null) {
      throw new IntaveInternalException("Player be gone");
    }
    return player;
  }

  @Override
  public boolean justJoined() {
    return System.currentTimeMillis() - birth < 5000;
  }

  @Override
  public long joined() {
    return birth;
  }

  @Override
  public boolean hasPlayer() {
    return true;
  }

  private boolean isOnline(OfflinePlayer player) {
    return player != null && (player.isOnline() || Bukkit.getPlayer(player.getUniqueId()) != null);
  }

  @Override
  public CheckCustomMetadata checkMetadata(
    Class<? extends CheckCustomMetadata> metaClass,
    Function<? super User, ? extends CheckCustomMetadata> generator
  ) {
    // Avoid computeIfAbsent's locking on the common read path.
    CheckCustomMetadata cached = metadataPool.get(metaClass);
    if (cached != null) {
      return cached;
    }
    return metadataPool.computeIfAbsent(metaClass, key -> generator.apply(this));
  }

  @Override
  public PermissionCache permissionCache() {
    return permissionCache;
  }

  @Override
  public CustomClientSupportConfig customClientSupport() {
    return customClientConfig;
  }

  @Override
  public void setCustomClientSupport(CustomClientSupportConfig config) {
    this.customClientConfig = config;
  }

  @Override
  public Storage mainStorage() {
    return storage;
  }

  @Override
  public boolean storageLoaded() {
    return storageLoaded;
  }

  @Override
  public void onStorageReady(Consumer<? super Storage> consumer) {
    try {
      storageSubscriptionLock.lock();
      if (storageLoaded) {
        consumer.accept(storage);
      } else {
        storageSubscriptionQueue.add(new SoftReference<>(() -> consumer.accept(storage)));
      }
    } finally {
      storageSubscriptionLock.unlock();
    }
  }

  @Override
  public void notifyStorageLoadSubscribers() {
    try {
      storageSubscriptionLock.lock();
      storageLoaded = true;
      Reference<Runnable> runnableRef;
      Runnable runnable;
      while ((runnableRef = storageSubscriptionQueue.poll()) != null && (runnable = runnableRef.get()) != null) {
        runnable.run();
      }
    } finally {
      storageSubscriptionLock.unlock();
    }
  }

  @Override
  public <T extends Storage> T storageOf(Class<T> storageClass) {
    return storage.storageOf(storageClass);
  }

  @Override
  public BlockCache blockCache() {
    return blockStateAccess;
  }

  @Override
  public Collider collider() {
    return collider;
  }

  @Override
  public FluidFlow fluidflow() {
    return fluidFlow;
  }

  @Override
  public SimpleCollider simplifiedCollider() {
    return simpleCollider;
  }

  @Override
  public List<BlockInsideCheck> blockInsideChecks() {
    return blockInsideChecks;
  }

  @Override
  public PlayerContext playerContext() {
    return playerContext;
  }

  @Override
  public TrustFactor trustFactor() {
    return trustFactor;
  }

  @Override
  public void setTrustFactor(TrustFactor trustFactor) {
    this.trustFactor = trustFactor;
  }

  @Override
  public int trustFactorSetting(String key) {
    return Modules.trustFactors().setting(key, trustFactor);
  }

  @Override
  public void applyMessageChannels(long playerId, Set<String> active) {
    subscriptions.apply(playerId, active);
  }

  @Override
  public boolean receives(MessageChannel channel) {
    return subscriptions.active(channel) && BukkitPermissionCheck.permissionCheck(player(), channel.permission());
  }

  @Override
  public void toggleReceive(MessageChannel channel) {
    subscriptions.toggle(channel);
  }

  @Override
  public void setChannelConstraint(MessageChannel channel, Predicate<Player> constraint) {
    channelConstraints.put(channel, constraint);
  }

  @Override
  public boolean hasChannelConstraint(MessageChannel channel) {
    return channelConstraints.containsKey(channel);
  }

  @Override
  public Predicate<Player> channelPlayerConstraint(MessageChannel channel) {
    return channelConstraints.get(channel);
  }

  @Override
  public void nerf(AttackNerfStrategy strategy, Class<? extends Check> source, String checkId) {
    if (trustFactor().atLeast(TrustFactor.BYPASS)) {
      return;
    }
    Modules.mitigate().combat().mitigate(this, strategy, source, checkId);
  }

  @Override
  public void nerfOnce(AttackNerfStrategy strategy, Class<? extends Check> source, String checkId) {
    if (trustFactor().atLeast(TrustFactor.BYPASS)) {
      return;
    }
    Modules.mitigate().combat().mitigateOnce(this, strategy, source, checkId);
  }

  @Override
  public void nerfPermanently(AttackNerfStrategy strategy, Class<? extends Check> source, String checkId) {
    if (trustFactor().atLeast(TrustFactor.BYPASS)) {
      return;
    }
    Modules.mitigate().combat().mitigatePermanently(this, strategy, source, checkId);
  }

  @Override
  public void removeChannelConstraint(MessageChannel channel) {
    channelConstraints.remove(channel);
  }

  @Override
  public int latency() {
    return (int) (meta().connection().transactionPingAverage() + 0.5);
  }

  @Override
  public int latencyJitter() {
    return meta().connection().latencyJitter;
  }

  @Override
  public int protocolVersion() {
    return binding().protocolVersion();
  }

  @Override
  public UserContext userContext() {
    return playerPlaceholderContext;
  }

  @Override
  public HitboxSize sizeOf(Pose pose) {
    return poseSizes.get(pose).scaled(pose.scale(this));
  }

  @Override
  public void clearTypeTranslations() {
    typeTranslations.clear();
    blockStateAccess.invalidateAll();
  }

  @Override
  public void applyTypeTranslation(Material from, Material to) {
    typeTranslations.put(from, to);
  }

  @Override
  public Material typeTranslationOf(Material source) {
    return typeTranslations.get(source);
  }

  public String actionDisplayOf(DisplayType type, Language language) {
    Function<Language, String> display = actionDisplay.get(type);
    return display == null ? null : display.apply(language);
  }

  public String currentActionDisplay() {
    return currentActionDisplay;
  }

  public void setCurrentActionDisplay(String currentActionDisplay) {
    this.currentActionDisplay = currentActionDisplay;
  }

  public String overrideActionDisplay() {
    return overrideActionDisplay;
  }

  public void setOverrideActionDisplay(String overrideActionDisplay) {
    this.overrideActionDisplay = overrideActionDisplay;
  }

  public void pushActionDisplayToSubscribers(DisplayType type, Function<Language, String> message) {
    if (message == null) {
      return;
    }
    this.actionDisplay.put(type, message);
  }

  public UUID actionTarget() {
    return actionTarget;
  }

  public void setActionTarget(UUID target) {
    this.actionTarget = target;
  }

  public boolean anyActionSubscriptions() {
    return !actionSubscriptions.isEmpty();
  }

  public void addActionReceiver(UUID subscriber, DisplayType type) {
    actionSubscriptions.put(subscriber, type);
  }

  public void removeActionSubscription(UUID id) {
    actionSubscriptions.remove(id);
  }

  @Override
  public void noteFeedbackFault() {
    ConnectionMetadata connectionData = metadata.connection();
    if (!justJoined() && connectionData.lastReceivedTransactionNum > 100 && connectionData.feedbackFaults++ > 10 && FaultKicks.FEEDBACK_FAULTS) {
      if (ConsoleOutput.FAULT_KICKS) {
        IntaveLogger.logger().info(player().getName() + " will be removed for repeated feedback faults");
      }
      kick("Repeated feedback faults");
    }
  }

  @Override
  public synchronized void kick(String reason) {
    if (disconnectQueued) {
      return;
    }
    disconnectQueued = true;
    if (ConsoleOutput.FAULT_KICKS) {
      IntaveLogger.logger().info("Queuing manual disconnect of player " + player().getName() + " for " + reason.toLowerCase());
      IntaveLogger.logger().info("This measure is a security-constraint necessity, but feel free to contact us if this happens too often");
    }
    Synchronizer.synchronize(this, () -> {
      Player player = player();
      if (player.isOnline()) {
        player.kickPlayer(reason);
      }
    });
  }

  @Override
  public void sendMessage(String message) {
    if (message != null) {
	    deliverChat(player -> player.sendMessage(message));
    }
  }

  @Override
  public void sendRichMessage(BaseComponent message) {
    if (message != null) {
	    deliverChat(player -> player.spigot().sendMessage(message));
    }
  }

  private void deliverChat(Consumer<Player> send) {
    if (Bukkit.isPrimaryThread()) {
      send.accept(player());
      return;
    }
    Synchronizer.synchronize(this, () -> {
      Player player = player();
      if (player.isOnline()) {
        send.accept(player);
      }
    });
  }

  @Override
  public void teleport(PositionMoveRotation change, Set<Relative> relativeSet, Runnable onSent) {
    Modules.find(MovementDispatcher.class).teleports().teleport(this, change, relativeSet, onSent);
  }

  @Override
  public void movementCorrection(PositionMoveRotation change, Runnable onSent) {
    Modules.find(MovementDispatcher.class).teleports().movementCorrection(this, change, null, onSent);
  }

  @Override
  public void movementCorrection(MovementCorrection correction, Runnable onSent) {
    Modules.find(MovementDispatcher.class).teleports().movementCorrection(this, correction.change(), correction.onGround(), onSent);
  }

  @Override
  public void unregister() {
    HurttimeModifier.removeNoDamageTickChangeOf(this);
    subscriptions.unregister();
    Binding current = binding;
    if (current == null) {
      metadata.connection().feedback().close();
      return;
    }
    try {
      current.executeOnEventLoop(metadata.connection().feedback()::close);
    } catch (RejectedExecutionException closed) {
      metadata.connection().feedback().close();
    }
  }

  @Override
  public void refreshSprintState(Consumer<Void> callback) {
    Player player = player();
    tickFeedback(() -> {
      sendStatsUpdate(player, 0, 0);
      tickFeedback(() -> {
        tickFeedback(() -> {
          sendStatsUpdate(player, player.getFoodLevel(), player.getSaturation());
          tickFeedback(() -> {
            if (callback != null) {
              callback.accept(null);
            }
          }, SELF_SYNCHRONIZATION);
        }, SELF_SYNCHRONIZATION);
      }, SELF_SYNCHRONIZATION);
    }, SELF_SYNCHRONIZATION);
  }

  @Override
  public void transmitCloudPacket(LongFunction<? extends Packet<Serverbound>> packetGenerator) {
    IntavePlugin.singletonInstance().cloud().sendPlayerPacket(this, packetGenerator);
  }

  @Override
  public void tickFeedback(EmptyFeedbackCallback callback) {
    Modules.feedback().synchronize(this, callback);
  }

  @Override
  public void tickFeedback(EmptyFeedbackCallback callback, int options) {
    Modules.feedback().synchronize(this, callback, options);
  }

  @Override
  public void packetTickFeedback(PacketSendEvent event, EmptyFeedbackCallback callback) {
    Modules.feedback().synchronize(this, event, callback);
  }

  @Override
  public void packetTickFeedback(PacketSendEvent event, EmptyFeedbackCallback callback, int options) {
    Modules.feedback().synchronize(this, event, callback, null, options);
  }

  @Override
  public void doubleTickFeedback(PacketSendEvent event, EmptyFeedbackCallback before, EmptyFeedbackCallback after) {
    Modules.feedback().doubleSynchronize(this, event, before, after);
  }

  @Override
  public void doubleTickFeedback(PacketSendEvent event, EmptyFeedbackCallback callback, EmptyFeedbackCallback callback2, int options) {
    Modules.feedback().doubleSynchronize(this, event, callback, callback2, options);
  }

  @Override
  public void doubleTracedTickFeedback(PacketSendEvent event, EmptyFeedbackCallback callback, EmptyFeedbackCallback callback2, FeedbackObserver tracker) {
    Modules.feedback().doubleSynchronize(this, event, callback, callback2, tracker, 0);
  }

  @Override
  public void doubleTracedTickFeedback(PacketSendEvent event, EmptyFeedbackCallback callback, EmptyFeedbackCallback callback2, FeedbackObserver tracker, int options) {
    Modules.feedback().doubleSynchronize(this, event, callback, callback2, tracker, options);
  }

  private void sendStatsUpdate(Player player, int foodLevel, float saturationLevel) {
    float healthScale = (float) (player.isHealthScaled() ? player.getHealth() * player.getHealthScale() / player.getMaxHealth() : player.getHealth());
    MutableUpdateHealthPacket packet = WirePackets.createPlayPacket(PacketType.Server.UPDATE_HEALTH, protocolVersion());
    packet.setHealth(healthScale);
    packet.setFoodLevel(foodLevel);
    packet.setSaturation(saturationLevel);
    PacketSender.send(this, packet);
  }

  @Override
  public int hashCode() {
    return id().hashCode();
  }
}
