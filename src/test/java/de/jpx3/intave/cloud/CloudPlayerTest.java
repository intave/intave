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

package de.jpx3.intave.cloud;

import ac.intave.access.check.Check;
import ac.intave.access.cloud.CloudAccess;
import ac.intave.access.cloud.CloudCapability;
import ac.intave.access.cloud.CloudUnavailableException;
import ac.intave.access.player.UnknownPlayerException;
import ac.intave.access.player.trust.TrustFactor;
import ac.intave.cloud.protocol.Identity;
import ac.intave.cloud.protocol.packets.ServerboundCorrection;
import ac.intave.cloud.protocol.packets.ServerboundViolation;
import ac.intave.cloud.protocol.packets.player.ClientboundRespondPlaytime;
import ac.intave.cloud.protocol.packets.player.ClientboundViolationHistoryResponse;
import ac.intave.cloud.protocol.packets.player.ServerboundRequestPlaytime;
import ac.intave.cloud.protocol.packets.player.ServerboundViolationHistoryRequest;
import ac.intave.cloud.protocol.packets.player.playtime.PlaytimeOfDay;
import ac.intave.cloud.protocol.packets.player.violation.ViolationAggregation;
import ac.intave.cloud.protocol.packets.player.violation.ViolationHistorySession;
import ac.intave.cloud.protocol.PacketRegistry;
import ac.intave.cloud.protocol.packets.ServerboundCommand;
import ac.intave.cloud.protocol.packets.base.ClientboundConfirmAttestations;
import ac.intave.cloud.protocol.packets.base.ServerboundKeepAlive;
import ac.intave.cloud.protocol.packets.player.Ban;
import ac.intave.cloud.protocol.packets.player.ClientboundBanRemoval;
import ac.intave.cloud.protocol.packets.player.ClientboundBanSnapshot;
import ac.intave.cloud.protocol.packets.player.ClientboundBanUpdate;
import ac.intave.cloud.protocol.packets.player.ServerboundBanMatch;
import ac.intave.cloud.protocol.packets.player.ServerboundBanSnapshotRequest;
import ac.intave.cloud.protocol.packets.player.ClientboundKickPlayer;
import ac.intave.cloud.protocol.packets.player.ClientboundPlayerBanResult;
import ac.intave.cloud.protocol.packets.player.ClientboundPlayerBanResult.Status;
import ac.intave.cloud.protocol.packets.player.ClientboundPlayerInfoSuggestions;
import ac.intave.cloud.protocol.packets.player.ClientboundPlayerStoreGive;
import ac.intave.cloud.protocol.packets.player.ClientboundMessageChannels;
import ac.intave.cloud.protocol.packets.player.ServerboundSetMessageChannels;
import ac.intave.cloud.protocol.packets.player.ClientboundRequestPermissions;
import ac.intave.cloud.protocol.packets.player.ClientboundSetPlayerId;
import ac.intave.cloud.protocol.packets.player.KickReasons;
import ac.intave.cloud.protocol.packets.player.ServerboundBroadcast;
import ac.intave.cloud.protocol.packets.player.ServerboundICER;
import ac.intave.cloud.protocol.packets.player.ServerboundMetadataUpdate;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerBan;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerBanList;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerBanUpload;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerUnban;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerInfoRequest;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerInfoSuggest;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerKicked;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerLogin;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerLogout;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerPermissions;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerStoreGet;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerStoreSet;
import ac.intave.cloud.protocol.packets.sampling.ClientboundSetSamplingBufferSize;
import ac.intave.cloud.protocol.packets.sampling.ServerboundPassSample;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.gson.JsonObject;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.accessbackend.IntaveAccessService;
import de.jpx3.intave.check.CheckService;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.cloud.protocol.Attestation;
import de.jpx3.intave.cloud.protocol.Attestations;
import de.jpx3.intave.cloud.protocol.CloudToken;
import de.jpx3.intave.cloud.protocol.pipeline.StandardClientRetriever;
import de.jpx3.intave.cloud.request.CloudStorageGateaway;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.executor.BackgroundExecutors;
import de.jpx3.intave.executor.BackgroundExecutors.ExecutorType;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.command.PlayerInfoCompletion;
import de.jpx3.intave.command.stages.BaseStage;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionProcessor;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.nayoro.OperationalMode;
import de.jpx3.intave.module.player.StorageLoader;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.immutable.TabCompleteResponsePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePacketTestSupport;
import de.jpx3.intave.module.tracker.player.SettingsTracker;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableClientSettingsPacket;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.payload.PayloadInWirePacket;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.MessageChannelSubscriptions;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.storage.PlayerStorage;
import de.jpx3.intave.user.storage.PlaytimeStorage;
import de.jpx3.intave.user.storage.Storages;
import de.jpx3.intave.version.MinecraftVersion;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.WriteBufferWaterMark;
import io.netty.channel.embedded.EmbeddedChannel;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import de.jpx3.intave.module.tracker.player.CloudStateNotify;
import de.jpx3.intave.user.i18n.Language;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;

import static ac.intave.cloud.protocol.Direction.CLIENTBOUND;
import static ac.intave.cloud.protocol.Direction.SERVERBOUND;
import static de.jpx3.intave.user.permission.IntavePermissions.ALERT_RECEIVE;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_BANS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_LANGUAGE;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_UNBAN;
import static org.junit.jupiter.api.Assertions.*;

final class CloudPlayerTest {
  private static final long PLAYER_ID = 4_294_967_296L;
  private final Cloud cloud = new Cloud();
  private CloudAccess access;
  private final Session session = new Session(null);
  private final EmbeddedChannel channel = new EmbeddedChannel(new StandardClientRetriever(session));
  private final UUID uuid = UUID.randomUUID();
  private final MetadataBundle metadata = new MetadataBundle(null, null);
  private IntSupplier playerProtocol = () -> 771;
  private PlayerStorage storage = Storages.emptyPlayerStorageFor(uuid);
  private boolean loaded;
  private boolean receivesAlerts;
  private boolean infoAllowed;
  private boolean languageAllowed;
  private Set<String> banPermissions = Set.of();
  private Binding binding;
  private MessageChannelSubscriptions channels;
  private final List<String> messages = new ArrayList<>();
  private final List<String> kicks = new ArrayList<>();
  private Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class},
    (proxy, method, args) -> switch (method.getName()) {
      case "equals" -> proxy == args[0];
      case "getUniqueId" -> uuid;
      case "getName" -> "Alice";
      case "getAddress" -> new InetSocketAddress("127.0.0.1", 25565);
      case "getEntityId" -> 1024;
      case "isOnline" -> true;
      case "kickPlayer" -> { kicks.add((String) args[0]); yield null; }
      case "isOp" -> false;
      case "getEffectivePermissions" -> Set.of();
      case "hasPermission" -> receivesAlerts && ALERT_RECEIVE.equals(args[0])
        || languageAllowed && COMMAND_LANGUAGE.equals(args[0])
        || banPermissions.contains(args[0])
        || infoAllowed && Set.of("intave.command.info", "intave.command.history").contains(args[0]);
      default -> throw new AssertionError(method);
    });
  private final User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class[]{User.class},
    (proxy, method, args) -> switch (method.getName()) {
      case "id" -> uuid;
      case "binding" -> binding;
      case "meta" -> metadata;
      case "name", "language", "translation", "sendTranslatedMessage" -> InvocationHandler.invokeDefault(proxy, method, args);
      case "applyMessageChannels" -> {
        channels.apply((long) args[0], (Set<String>) args[1]);
        yield null;
      }
      case "transmitCloudPacket" -> {
        cloud.sendPlayerPacket((User) proxy, (java.util.function.LongFunction) args[0]);
        yield null;
      }
      case "toggleReceive" -> {
        channels.toggle((MessageChannel) args[0]);
        yield null;
      }
      case "receives" -> channels.active((MessageChannel) args[0]) && player.hasPermission(((MessageChannel) args[0]).permission());
      case "player" -> player;
      case "hasPlayer" -> true;
      case "justJoined" -> false;
      case "trustFactor" -> TrustFactor.RED;
      case "protocolVersion" -> playerProtocol.getAsInt();
      case "sendMessage" -> messages.add((String) args[0]);
      case "mainStorage" -> storage;
      case "storageLoaded" -> loaded;
      case "notifyStorageLoadSubscribers" -> loaded = true;
      case "unregister" -> null;
      default -> throw new AssertionError(method);
    });
  private Map<ExecutorType, ExecutorService> executors;
  private ExecutorService previousExecutor;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void connect() throws ReflectiveOperationException {
    executors = (Map<ExecutorType, ExecutorService>) field(BackgroundExecutors.class, "executorServices").get(null);
    previousExecutor = executors.put(ExecutorType.IN_TIME, MoreExecutors.newDirectExecutorService());
    channels = new MessageChannelSubscriptions(user);
    cloud.configInit(new ConfigSection());
    access = new IntaveAccessService(pluginWithCloud()).cloud();
    field(Cloud.class, "session").set(cloud, session);
    field(Session.class, "channel").set(session, channel);
    field(Session.class, "started").setBoolean(session, true);
    for (var direction : List.of(CLIENTBOUND, SERVERBOUND)) {
      var names = PacketRegistry.packetNamesOf(direction);
      session.protocol().overrideAvailablePackets(direction, names);
      session.protocol().overridePacketIds(direction, new ArrayList<>(names));
    }
    UserRepository.manuallyRegisterUser(player, user);
    session.setUserId(uuid, PLAYER_ID);
  }

  @AfterEach
  void disconnect() {
    channels.unregister();
    UserRepository.unregisterUser(player);
    executors.remove(ExecutorType.IN_TIME).shutdown();
    if (previousExecutor != null) {
      executors.put(ExecutorType.IN_TIME, previousExecutor);
    }
    channel.pipeline().remove(StandardClientRetriever.class);
    channel.finishAndReleaseAll();
  }

  private void withBanConsole(BiConsumer<ConsoleCommandSender, List<String>> test) throws Exception {
    var server = field(Bukkit.class, "server");
    var previous = Bukkit.getServer();
    var executor = field(Synchronizer.class, "synchronizationExecutor");
    var previousExecutor = executor.get(null);
    var singleton = field(IntavePlugin.class, "singletonInstance");
    var previousPlugin = singleton.get(null);
    var replies = new ArrayList<String>();
    var console = (ConsoleCommandSender) Proxy.newProxyInstance(ConsoleCommandSender.class.getClassLoader(),
      new Class[]{ConsoleCommandSender.class}, (proxy, method, args) -> {
        assertEquals("sendMessage", method.getName());
        replies.add((String) args[0]);
        return null;
      });
    try {
      singleton.set(null, pluginWithCloud());
      server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class[]{Server.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "getPlayerExact" -> "Alice".equals(args[0]) ? player : null;
          case "getConsoleSender" -> console;
          default -> throw new AssertionError(method);
        }));
      executor.set(null, (Executor) Runnable::run);
      test.accept(console, replies);
    } finally {
      server.set(null, previous);
      singleton.set(null, previousPlugin);
      executor.set(null, previousExecutor);
    }
  }

  @Test
  void accessMapsTimedAndLegacySessionsAndDailyPlaytimeIndependently() {
    assertTrue(access.isCloudActive());
    assertEquals(Set.of(CloudCapability.VIOLATION_HISTORY, CloudCapability.PLAYTIME_HISTORY), access.capabilities());
    var violations = access.violationHistory(uuid);
    var playtime = access.playtimeHistory(uuid);
    var request = assertInstanceOf(ServerboundViolationHistoryRequest.class, channel.readOutbound());
    var days = assertInstanceOf(ServerboundRequestPlaytime.class, channel.readOutbound());
    assertEquals(PLAYER_ID, request.playerId());
    assertEquals(PLAYER_ID, days.playerId());
    channel.writeInbound(new ClientboundRespondPlaytime(PLAYER_ID, new PlaytimeOfDay[] {
      new PlaytimeOfDay("2026-01-03", 19, 4), new PlaytimeOfDay("2026-01-03", 1, 0)
    }, days.requestUuid()));
    assertEquals(Duration.ofSeconds(1), playtime.join().days().get(LocalDate.of(2026, 1, 3)).active());
    assertEquals(Duration.ofMillis(200), playtime.join().totals().passive());
    assertFalse(violations.isDone());
    var rows = List.of(new ViolationAggregation("physics", "details", 3));
    channel.writeInbound(new ClientboundViolationHistoryResponse(PLAYER_ID, List.of(
      new ViolationHistorySession(100L, null, 30, 10, 2, rows), new ViolationHistorySession(rows)), request.requestUuid()));
    var history = violations.join();
    assertEquals(6, history.totalViolations(Check.MOVEMENT));
    var first = history.sessions().get(0);
    assertEquals(Instant.ofEpochMilli(100L), first.startedAt().orElseThrow());
    assertTrue(first.ongoing());
    assertEquals(2, first.joins().getAsInt());
    assertEquals(Duration.ofSeconds(2), first.playtime().orElseThrow());
    assertTrue(history.sessions().get(1).startedAt().isEmpty());
  }

  @Test
  void accessRejectsMissingPlayersAndUnnegotiatedResponsePackets() {
    var unknown = access.violationHistory(UUID.randomUUID());
    assertInstanceOf(UnknownPlayerException.class, assertThrows(CompletionException.class, unknown::join).getCause());
    session.protocol().overrideAvailablePackets(CLIENTBOUND, Set.of());
    assertTrue(access.capabilities().isEmpty());
    var unsupported = access.playtimeHistory(uuid);
    assertInstanceOf(UnsupportedOperationException.class, assertThrows(CompletionException.class, unsupported::join).getCause());
    assertNull(channel.readOutbound());
  }

  @Test
  void lateLoginDoesNotSendExpiredHistoryRequests() throws ReflectiveOperationException {
    withCloudLogin(() -> {
      var history = access.violationHistory(uuid);
      assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
      channel.advanceTimeBy(11, TimeUnit.SECONDS);
      channel.runScheduledPendingTasks();
      assertInstanceOf(TimeoutException.class, assertThrows(CompletionException.class, history::join).getCause());
      session.setUserId(uuid, PLAYER_ID);
      assertInstanceOf(ServerboundMetadataUpdate.class, channel.readOutbound());
      assertNull(channel.readOutbound());
    });
  }

  @Test
  void pendingAccessRequestsFailOnTimeoutLogoutAndDisconnect() {
    var timedOut = access.violationHistory(uuid);
    var request = assertInstanceOf(ServerboundViolationHistoryRequest.class, channel.readOutbound());
    channel.advanceTimeBy(11, TimeUnit.SECONDS);
    channel.runScheduledPendingTasks();
    assertTrue(timedOut.isCompletedExceptionally());
    assertInstanceOf(TimeoutException.class, assertThrows(CompletionException.class, timedOut::join).getCause());
    session.completeViolationHistory(request.requestUuid(), List.of());
    var loggedOut = access.playtimeHistory(uuid);
    session.sendUserLogout(user);
    assertTrue(loggedOut.isCompletedExceptionally());
    assertInstanceOf(UnknownPlayerException.class, assertThrows(CompletionException.class, loggedOut::join).getCause());
    session.setUserId(uuid, PLAYER_ID);
    var disconnected = access.violationHistory(uuid);
    session.reset();
    assertTrue(disconnected.isCompletedExceptionally());
    assertInstanceOf(CloudUnavailableException.class, assertThrows(CompletionException.class, disconnected::join).getCause());
    assertFalse(access.isCloudActive());
  }

  @Test
  void banUsesTheLiveIdAndConsoleRepliesStayPrivate() throws Exception {
    withBanConsole((console, replies) -> {
      var command = BaseStage.singletonInstance();
      command.execute(console, "ban Offline 1h");
      assertTrue(replies.remove(0).contains("Offline"));
      assertNull(channel.readOutbound());
      for (var duration : Map.of("20s", 20, "5m", 300, "2H", 7200, "7d", 604800, "1w", 604800).entrySet()) {
        command.execute(console, "ban Alice " + duration.getKey());
        var ban = assertInstanceOf(ServerboundPlayerBan.class, channel.readOutbound());
        assertTrue(ban.hasIdempotencyToken());
        assertEquals(PLAYER_ID, ban.playerId());
        assertEquals(duration.getValue(), ban.durationSeconds());
      }
      session.removeUserId(user);
      command.execute(console, "unban Alice");
      var unban = assertInstanceOf(ServerboundPlayerUnban.class, channel.readOutbound());
      assertTrue(unban.hasIdempotencyToken());
      assertEquals("Alice", unban.target());
      command.execute(console, "bans");
      var list = assertInstanceOf(ServerboundPlayerBanList.class, channel.readOutbound());
      assertTrue(list.hasIdempotencyToken());
      channel.writeInbound(new ClientboundPlayerBanResult(Status.EMPTY));
      channel.writeInbound(new ClientboundConfirmAttestations(list.requestId()));
      assertEquals(List.of("[Intave] No active bans."), replies);
      assertTrue(messages.isEmpty());
      session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("PLAYER_BAN"));
      command.execute(console, "bans");
      assertTrue(replies.get(1).contains("unavailable"));
      command.execute(console, "unban Alice");
      assertTrue(replies.get(2).contains("unavailable"));
      assertNull(channel.readOutbound());
    });
  }

  @Test
  void staffCanListAndRemoveLocalBansWithoutConsoleAccess() throws Exception {
    field(Cloud.class, "session").set(cloud, null);
    var bans = (LocalBans) field(Cloud.class, "localBans").get(cloud);
    var bob = UUID.randomUUID();
    bans.ban(bob, "Bob", null, 300);
    withBanConsole((console, replies) -> {
      var command = BaseStage.singletonInstance();
      command.execute(player, "bans");
      command.execute(player, "unban Bob");
      banPermissions = Set.of(COMMAND_BANS, COMMAND_UNBAN);
      command.execute(player, "ban Bob 1h");
      assertEquals(3, messages.size());
      assertTrue(messages.stream().allMatch(line -> line.contains("do not have permission")));
      messages.clear();
      command.execute(player, "bans");
      assertTrue(messages.remove(0).contains("Bob [" + bob + "]"));
      command.execute(player, "unban " + bob);
      assertTrue(messages.remove(0).contains("Removed the local ban"));
      command.execute(player, "bans");
      assertEquals(List.of("[Intave] No active local bans."), messages);
      assertTrue(replies.isEmpty());
      assertNull(channel.readOutbound());
    });
  }

  @Test
  void cloudBanRepliesFollowTheIssuingSenderAndRespectRevocation() throws Exception {
    banPermissions = Set.of(COMMAND_BANS, COMMAND_UNBAN);
    withBanConsole((console, replies) -> {
      var command = BaseStage.singletonInstance();
      command.execute(console, "bans");
      var consoleList = assertInstanceOf(ServerboundPlayerBanList.class, channel.readOutbound());
      command.execute(player, "bans");
      var staffList = assertInstanceOf(ServerboundPlayerBanList.class, channel.readOutbound());
      command.execute(player, "unban Bob");
      var unban = assertInstanceOf(ServerboundPlayerUnban.class, channel.readOutbound());
      assertEquals("Bob", unban.target());

      channel.writeInbound(new ClientboundPlayerBanResult(Status.EMPTY));
      channel.writeInbound(new ClientboundConfirmAttestations(consoleList.requestId()));
      assertEquals("[Intave] No active bans.", replies.remove(0));
      assertTrue(messages.isEmpty());

      var bob = new Identity(UUID.randomUUID(), "Bob");
      var carol = new Identity(UUID.randomUUID(), "Carol");
      var id = UUID.randomUUID();
      channel.writeInbound(new ClientboundPlayerBanResult(Status.LISTED, new Ban(id, 1893456000000L, List.of(bob))));
      channel.writeInbound(new ClientboundConfirmAttestations(UUID.randomUUID()));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.LIST_CONTINUATION, new Ban(id, 1893456000000L, List.of(bob, carol))));
      channel.writeInbound(new ClientboundConfirmAttestations(staffList.requestId()));
      assertTrue(messages.remove(0).contains("Bob [" + bob.id() + "]"));
      assertTrue(messages.remove(0).contains("inherited from Bob"));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.UNBANNED, "Bob"));
      channel.writeInbound(new ClientboundConfirmAttestations(unban.requestId()));
      assertTrue(messages.remove(0).contains("Removed the ban for Bob"));

      command.execute(player, "bans");
      var revoked = assertInstanceOf(ServerboundPlayerBanList.class, channel.readOutbound());
      banPermissions = Set.of();
      channel.writeInbound(new ClientboundPlayerBanResult(Status.EMPTY));
      channel.writeInbound(new ClientboundConfirmAttestations(revoked.requestId()));
      assertTrue(messages.isEmpty());
      assertTrue(replies.isEmpty());
    });
  }

  @Test
  void unbanPermissionDoesNotExposeLateListsOrOtherTargets() throws Exception {
    banPermissions = Set.of(COMMAND_UNBAN);
    withBanConsole((console, replies) -> {
      BaseStage.singletonInstance().execute(player, "unban Bob");
      var unban = assertInstanceOf(ServerboundPlayerUnban.class, channel.readOutbound());
      var ban = new Ban(UUID.randomUUID(), 1893456000000L, List.of(new Identity(uuid, "Alice")));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.LISTED, ban));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.UNBANNED, "Alice"));
      channel.writeInbound(new ClientboundConfirmAttestations(UUID.randomUUID()));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.NOT_FOUND, "Bob"));
      channel.writeInbound(new ClientboundConfirmAttestations(unban.requestId()));
      assertEquals(List.of("[Intave] No active ban for Bob."), messages);
      assertTrue(replies.isEmpty());
    });
  }

  @Test
  void unsolicitedBanRepliesRenderOnlyOnConsoleAndSkipRepeatedOriginals() throws Exception {
    var alice = new Identity(uuid, "Alice");
    var bob = new Identity(UUID.randomUUID(), "Bob");
    var carol = new Identity(UUID.randomUUID(), "Carol");
    var id = UUID.randomUUID();
    withBanConsole((console, replies) -> {
      long expires = System.currentTimeMillis() + 625_000;
      var ban = new Ban(id, expires, List.of(alice));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.BANNED, ban));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.BANNED_WITH_IP, ban));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.LISTED, new Ban(id, expires, List.of(alice, bob))));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.LIST_CONTINUATION, new Ban(id, expires, List.of(alice, carol))));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.UNBANNED, "Bob"));
      assertEquals(List.of(
        "[Intave] Banned Alice for 10 minutes and 25 seconds. Account only.",
        "[Intave] Banned Alice for 10 minutes and 25 seconds. Account and IP.",
        "[Intave] Alice [" + uuid + "] ban expires in 10 minutes and 25 seconds",
        "[Intave] Bob [" + bob.id() + "] ban expires in 10 minutes and 25 seconds (inherited from Alice)",
        "[Intave] Carol [" + carol.id() + "] ban expires in 10 minutes and 25 seconds (inherited from Alice)",
        "[Intave] Removed the ban for Bob and its inherited entries."
      ), replies);
      replies.clear();
      channel.writeInbound(new ClientboundPlayerBanResult(Status.NOT_FOUND, "Bob"));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.MULTIPLE_ACCOUNTS, "Alice"));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.MULTIPLE_BANS, "Bob"));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.PLAYER_OFFLINE));
      channel.writeInbound(new ClientboundPlayerBanResult(Status.MISSING_UUID));
      assertEquals(List.of(
        "[Intave] No active ban for Bob.",
        "[Intave] Multiple accounts match Alice. Use a UUID from /intave bans.",
        "[Intave] Multiple bans cover Bob. Unban the original account from /intave bans.",
        "[Intave] Ban failed. The player is no longer connected.",
        "[Intave] Ban failed. The player has no UUID."
      ), replies);
      assertTrue(messages.isEmpty());
    });
  }

  @Test
  void localBansWorkWithoutACloudIdAndAreIgnoredOnceConnected() throws Exception {
    var sessionField = field(Cloud.class, "session");
    sessionField.set(cloud, null);
    session.removeUserId(user);
    metadata.protocol().setLocale("de_DE");
    var notify = new CloudStateNotify();
    notify.setPlugin(pluginWithCloud());
    var command = BaseStage.singletonInstance();
    withBanConsole((console, replies) -> {
      command.execute(console, "ban Alice 30s");
      assertEquals("[Intave] Locally banned Alice for 30 seconds.", replies.get(0));
      var shared = player.getAddress().getAddress();
      var event = new AsyncPlayerPreLoginEvent("Alice", shared, uuid);
      notify.on(event);
      assertEquals(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, event.getLoginResult());
      assertGermanBan(event.getKickMessage());
      assertEquals(0, cloud.checkLogin(UUID.randomUUID(), "Bob", shared));
      cloud.playerLogin(player);
      assertEquals(2, kicks.size());
      kicks.forEach(this::assertGermanBan);
      command.execute(console, "bans");
      assertTrue(replies.get(1).contains(uuid.toString()));
      assertFalse(replies.get(1).contains("127.0.0.1"));
      assertNull(channel.readOutbound());
    });

    session.setUserId(uuid, PLAYER_ID);
    sessionField.set(cloud, session);
    withBanConsole((console, replies) -> {
      cloud.playerLogin(player);
      assertLanguageRequest();
      assertEquals(2, kicks.size());
      command.execute(console, "bans");
      assertInstanceOf(ServerboundPlayerBanList.class, channel.readOutbound());
      command.execute(console, "unban Alice");
      assertInstanceOf(ServerboundPlayerUnban.class, channel.readOutbound());
      assertTrue(replies.isEmpty());
      assertNull(channel.readOutbound());
    });

    sessionField.set(cloud, null);
    withBanConsole((console, replies) -> {
      command.execute(console, "unban " + uuid);
      assertTrue(replies.get(0).contains("Removed the local ban"));
      cloud.playerLogin(player);
      assertEquals(2, kicks.size());
      command.execute(console, "bans");
      assertTrue(replies.get(1).contains("No active local bans"));
      assertNull(channel.readOutbound());
    });
  }

  private BanCache subscribeToBans(boolean shareAddresses) throws Exception {
    byte[] token = {1, 2, 3};
    var constructor = CloudToken.class.getDeclaredConstructor(String.class, int.class, byte[].class);
    constructor.setAccessible(true);
    field(Session.class, "cloudToken").set(session, constructor.newInstance("localhost", 25565, token));
    var cache = (BanCache) field(Cloud.class, "banCache").get(cloud);
    cache.configure(token, shareAddresses);
    session.synchronizeBans(cache);
    assertInstanceOf(ServerboundBanSnapshotRequest.class, channel.readOutbound());
    return cache;
  }

  @Test
  void defaultBanPolicyOnlyReportsTheAccountEvenWhenLoginAddressesAreEnabled() throws Exception {
    assertTrue(cloud.config().privacy().annotateINetAdds());
    assertFalse(cloud.config().shareBanIps());
    subscribeToBans(cloud.config().shareBanIps());
    metadata.protocol().setLocale("de_DE");
    cloud.playerLogin(player);
    assertLanguageRequest();
    var shared = player.getAddress().getAddress();
    long expires = System.currentTimeMillis() + 30000;
    var ban = new Ban(UUID.randomUUID(), expires, List.of(new Identity(uuid, "Alice")));
    channel.writeInbound(new ClientboundBanSnapshot(0, 0, true, List.of(ban)));
    session.observeBanKick(user, expires);
    var notify = new CloudStateNotify();
    notify.setPlugin(pluginWithCloud());
    var login = new AsyncPlayerPreLoginEvent("Alice", shared, uuid);
    notify.on(login);
    assertGermanBan(login.getKickMessage());
    var attempt = assertInstanceOf(ServerboundBanMatch.class, channel.readOutbound());
    assertEquals(uuid, attempt.identity().id());
    assertNull(attempt.identity().address());
    assertEquals(0, cloud.checkLogin(UUID.randomUUID(), "Bob", shared));
    assertNull(channel.readOutbound());
  }

  @Test
  void freshServerRestoresPerAccountBanLanguagesWithoutWaitingForLogin() throws Exception {
    subscribeToBans(false);
    UserRepository.unregisterUser(player);
    var notify = new CloudStateNotify();
    notify.setPlugin(pluginWithCloud());
    long expires = System.currentTimeMillis() + 30000;
    var bob = UUID.randomUUID();
    var ban = new Ban(UUID.randomUUID(), expires, List.of(new Identity(uuid, "Alice"), new Identity(bob, "Bob")),
      Map.of(uuid, "de_DE", bob, "ja_jp"));
    channel.writeInbound(new ClientboundBanSnapshot(4, 0, false, List.of(ban)));
    assertEquals(Language.ENGLISH, cloud.loginLanguage(uuid));
    channel.writeInbound(new ClientboundBanSnapshot(4, 1, true, List.of()));
    assertEquals(Language.JAPANESE, cloud.loginLanguage(bob));
    var event = new AsyncPlayerPreLoginEvent("Alice", player.getAddress().getAddress(), uuid);
    notify.on(event);
    assertEquals(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, event.getLoginResult());
    assertGermanBan(event.getKickMessage());
    assertEquals(uuid, assertInstanceOf(ServerboundBanMatch.class, channel.readOutbound()).identity().id());

    var updated = new Ban(ban.id(), expires, ban.players(), Map.of(uuid, "fr-FR", bob, "ja_jp"));
    channel.writeInbound(new ClientboundBanUpdate(5, updated));
    assertEquals(Language.FRENCH, cloud.loginLanguage(uuid));
    channel.writeInbound(new ClientboundBanUpdate(4, ban));
    assertEquals(Language.FRENCH, cloud.loginLanguage(uuid));
    channel.writeInbound(new ClientboundBanRemoval(6, ban.id()));
    assertEquals(Language.ENGLISH, cloud.loginLanguage(uuid));
    assertEquals(Language.ENGLISH, cloud.loginLanguage(bob));
  }

  @Test
  void preLoginUsesTheLastReportedLanguageAfterThePlayerIsGone() throws Exception {
    subscribeToBans(false);
    var notify = new CloudStateNotify();
    notify.setPlugin(pluginWithCloud());
    var tracker = new SettingsTracker();
    tracker.setPlugin(pluginWithCloud());
    metadata.protocol().setLocale("en_US");
    cloud.playerLogin(player);
    assertLanguageRequest();
    MutableClientSettingsPacket options = WirePackets.createPlayPacket(PacketType.Client.SETTINGS, 771);
    options.setLocale("de_de");
    tracker.receiveClientOptions(user, options);
    assertInstanceOf(ServerboundMetadataUpdate.class, channel.readOutbound());
    session.sendUserLogout(user);
    assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound());
    UserRepository.unregisterUser(player);

    var other = UUID.randomUUID();
    var ban = new Ban(UUID.randomUUID(), System.currentTimeMillis() + 30000,
      List.of(new Identity(uuid, "Alice"), new Identity(other, "Bob")), Map.of(uuid, "en_US"));
    channel.writeInbound(new ClientboundBanSnapshot(1, 0, true, List.of(ban)));
    var shared = player.getAddress().getAddress();
    var alice = new AsyncPlayerPreLoginEvent("Alice", shared, uuid);
    notify.on(alice);
    assertEquals(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, alice.getLoginResult());
    assertGermanBan(alice.getKickMessage());
    assertEquals(uuid, assertInstanceOf(ServerboundBanMatch.class, channel.readOutbound()).identity().id());
    var bob = new AsyncPlayerPreLoginEvent("Bob", shared, other);
    notify.on(bob);
    assertTrue(bob.getKickMessage().contains("You can rejoin in "));
    assertEquals(other, assertInstanceOf(ServerboundBanMatch.class, channel.readOutbound()).identity().id());
  }

  @Test
  void rejectsBeforeJoinAndReportsEachAttemptWithoutAnnouncingAPlayer() throws Exception {
    subscribeToBans(true);
    var notify = new CloudStateNotify();
    notify.setPlugin(pluginWithCloud());
    var address = player.getAddress().getAddress();
    var alice = new Ban(UUID.randomUUID(), System.currentTimeMillis() + 600000, List.of(new Identity(uuid, "Alice")));
    channel.writeInbound(new ClientboundBanSnapshot(0, 0, true, List.of(alice)));
    var bob = UUID.randomUUID();
    var allowed = new AsyncPlayerPreLoginEvent("Bob", address, bob);
    notify.on(allowed);
    assertEquals(AsyncPlayerPreLoginEvent.Result.ALLOWED, allowed.getLoginResult());
    assertNull(channel.readOutbound());
    for (UUID id : List.of(uuid, uuid, bob)) {
      String name = uuid.equals(id) ? "Alice" : "Bob";
      var event = new AsyncPlayerPreLoginEvent(name, address, id);
      notify.on(event);
      assertEquals(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, event.getLoginResult());
      assertTrue(event.getKickMessage().contains("You can rejoin in "));
      assertTrue(event.getKickMessage().contains(name + " / " + id));
      var report = assertInstanceOf(ServerboundBanMatch.class, channel.readOutbound());
      assertTrue(report.hasIdempotencyToken());
      assertEquals(id, report.identity().id());
      assertEquals(address, report.identity().address());
      assertNull(channel.readOutbound());
    }
    var denied = new AsyncPlayerPreLoginEvent("Alice", address, uuid);
    denied.disallow(AsyncPlayerPreLoginEvent.Result.KICK_WHITELIST, "Already denied");
    notify.on(denied);
    assertEquals("Already denied", denied.getKickMessage());
    assertNull(channel.readOutbound());
    channel.writeInbound(new ClientboundBanRemoval(1, alice.id()));
    assertEquals(0, cloud.checkLogin(bob, "Bob", address));
    assertEquals(0, cloud.checkLogin(uuid, "Alice", address));
  }

  @Test
  void onlyTheMatchingBanLearnsAnAddressFromAnEarlyKick() throws Exception {
    var cache = subscribeToBans(true);
    var address = player.getAddress().getAddress();
    var bob = UUID.randomUUID();
    long expires = System.currentTimeMillis() + 600000;
    var players = List.of(new Identity(uuid, "Alice"));
    var alice = new Ban(UUID.randomUUID(), expires, players);
    var later = new Ban(UUID.randomUUID(), expires + 10000, players);
    channel.writeInbound(new ClientboundBanSnapshot(0, 0, true, List.of()));
    withBanConsole((console, replies) -> channel.writeInbound(
      new ClientboundKickPlayer(PLAYER_ID, KickReasons.ban(expires), UUID.randomUUID())));
    channel.writeInbound(new ClientboundBanUpdate(1, alice));
    assertEquals(expires, cloud.checkLogin(bob, "Bob", address));
    assertInstanceOf(ServerboundBanMatch.class, channel.readOutbound());
    channel.writeInbound(new ClientboundBanRemoval(2, alice.id()));
    channel.writeInbound(new ClientboundBanUpdate(3, later));
    assertEquals(0, cloud.checkLogin(bob, "Bob", address));
    cache.disconnected(session);
    session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("PLAYER_LOGIN"));
    session.synchronizeBans(cache);
    assertEquals(0, cloud.checkLogin(uuid, "Alice", address));
    assertNull(channel.readOutbound());
  }

  @Test
  void snapshotsReplaceAtomicallyAndRevisionGapsResubscribeWithoutLeakingAddresses() throws Exception {
    var cache = subscribeToBans(false);
    var address = player.getAddress().getAddress();
    long expires = System.currentTimeMillis() + 600000;
    var identity = new Identity(uuid, "Alice");
    var alice = new Ban(UUID.randomUUID(), expires, List.of(identity));
    var longer = new Ban(UUID.randomUUID(), expires + 1000, List.of(identity));
    var expired = new Ban(UUID.randomUUID(), 1, List.of(identity));
    channel.writeInbound(new ClientboundBanSnapshot(4, 0, false, List.of(alice)));
    assertEquals(0, cloud.checkLogin(uuid, "Alice", address));
    channel.writeInbound(new ClientboundBanSnapshot(4, 1, true, List.of(expired)));
    channel.writeInbound(new ClientboundBanUpdate(5, longer));
    assertEquals(expires + 1000, cloud.checkLogin(uuid, "Alice", address));
    assertNull(assertInstanceOf(ServerboundBanMatch.class, channel.readOutbound()).identity().address());
    assertEquals(0, cloud.checkLogin(UUID.randomUUID(), "Bob", address));
    channel.writeInbound(new ClientboundBanRemoval(6, longer.id()));
    channel.writeInbound(new ClientboundBanUpdate(5, longer));
    channel.writeInbound(new ClientboundBanRemoval(8, alice.id()));
    assertInstanceOf(ServerboundBanSnapshotRequest.class, channel.readOutbound());
    channel.writeInbound(new ClientboundBanSnapshot(8, 0, false, List.of(expired)));
    assertEquals(expires, cloud.checkLogin(uuid, "Alice", address));
    assertInstanceOf(ServerboundBanMatch.class, channel.readOutbound());
    channel.writeInbound(new ClientboundBanSnapshot(8, 1, true, List.of()));
    assertEquals(0, cloud.checkLogin(uuid, "Alice", address));
    channel.writeInbound(new ClientboundBanUpdate(9, alice));
    cache.disconnected(session);
    channel.writeInbound(new ClientboundBanRemoval(10, alice.id()));
    assertEquals(expires, cloud.checkLogin(uuid, "Alice", address));
    assertNull(channel.readOutbound());
    cache.configure(new byte[]{4}, true);
    assertEquals(0, cloud.checkLogin(uuid, "Alice", address));
  }

  @Test
  void offlineUploadWaitsForNegotiationAndConfirmation() throws Exception {
    byte[] token = {1, 2, 3};
    var constructor = CloudToken.class.getDeclaredConstructor(String.class, int.class, byte[].class);
    constructor.setAccessible(true);
    field(Session.class, "cloudToken").set(session, constructor.newInstance("localhost", 25565, token));
    var bans = new LocalBans(System::currentTimeMillis);
    bans.configure(token, true);
    bans.ban(uuid, "Alice", player.getAddress().getAddress(), 300);
    session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("PLAYER_BAN"));
    session.uploadBans(bans, true);
    assertNull(channel.readOutbound());
    session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("PLAYER_BAN_UPLOAD"));
    session.uploadBans(bans, true);
    var packet = assertInstanceOf(ServerboundPlayerBanUpload.class, channel.readOutbound());
    assertTrue(packet.hasIdempotencyToken());
    channel.writeInbound(new ClientboundConfirmAttestations(UUID.randomUUID()));
    assertTrue(bans.list().get(0).startsWith("Alice "));
    channel.writeInbound(new ClientboundConfirmAttestations(packet.requestId()));
    assertEquals(List.of("No active local bans."), bans.list());
    session.uploadBans(bans, true);
    assertNull(channel.readOutbound());
  }

  @Test
  void aStaleJoinCannotKickTheCurrentSessionForTheSameUuid() throws Exception {
    field(Cloud.class, "session").set(cloud, null);
    var bans = (LocalBans) field(Cloud.class, "localBans").get(cloud);
    bans.ban(uuid, "Alice", player.getAddress().getAddress(), 300);
    Player previous = player;
    var components = capturePaperKicks();
    cloud.playerLogin(previous);
    assertTrue(components.isEmpty());
    assertTrue(kicks.isEmpty());
    cloud.playerLogin(player);
    assertEquals(1, components.size());
  }

  @Test
  void cloudAndOfflineBansDeliverLightRedPaperKicksForTheCurrentAccount() throws Exception {
    var components = capturePaperKicks();
    var bans = (LocalBans) field(Cloud.class, "localBans").get(cloud);
    long expires = bans.ban(uuid, "Alice", player.getAddress().getAddress(), 625);
    var request = UUID.randomUUID();
    withBanConsole((console, replies) ->
      channel.writeInbound(new ClientboundKickPlayer(PLAYER_ID, KickReasons.ban(expires), request)));
    assertEquals(request, session.consumeKickRequest(uuid));
    field(Cloud.class, "session").set(cloud, null);
    cloud.playerLogin(player);
    assertEquals(2, components.size());
    for (Component component : components) {
      var text = assertInstanceOf(net.kyori.adventure.text.TextComponent.class, component);
      assertEquals(NamedTextColor.RED, text.color());
      assertTrue(text.content().matches("You have been temporarily suspended for using prohibited client modifications\\."
        + "\\nYou can rejoin in 10 minutes and \\d+ seconds\\.\\n\\n"), text.content());
      assertEquals(List.of(Component.text("Alice / " + uuid, NamedTextColor.GRAY)), text.children());
    }
    assertTrue(kicks.isEmpty());
  }

  @Test
  void oldClientsOnPaperGetTheLocalizedLightRedBan() throws Exception {
    var components = capturePaperKicks();
    metadata.protocol().setLocale("de_DE");
    withCloudLogin(() -> metadata.protocol().setProtocolVersion(47));
    session.setUserId(uuid, PLAYER_ID);
    withBanConsole((console, replies) -> channel.writeInbound(
      new ClientboundKickPlayer(PLAYER_ID, KickReasons.ban(System.currentTimeMillis() + 30_000), UUID.randomUUID())));
    assertTrue(components.isEmpty());
    assertEquals(1, kicks.size());
    assertGermanBan(kicks.get(0));
  }

  private void assertGermanBan(String text) {
    assertTrue(text.matches("§cDu wurdest vorübergehend gesperrt, weil du verbotene Client-Modifikationen verwendet hast\\."
      + "\\nNoch \\d+ Sekunden, dann kannst du wieder beitreten\\.\\n\\n§7Alice / " + uuid), text);
  }

  @Test
  void paperResolvesNestedIntaveKeysAndLeavesVanillaArgumentsTranslatable() throws Exception {
    var components = capturePaperKicks();
    var item = new net.md_5.bungee.api.chat.TranslatableComponent("item.minecraft.diamond");
    var reason = KickReasons.intave("list.or", item, KickReasons.intave("argument.none"));
    reason.addExtra(KickReasons.intave("argument.only", "Alice"));
    reason.setBold(true);
    withBanConsole((console, replies) -> {
      metadata.protocol().setLocale("de_DE");
      channel.writeInbound(new ClientboundKickPlayer(PLAYER_ID, reason, UUID.randomUUID()));
      metadata.protocol().setLocale("en_US");
      channel.writeInbound(new ClientboundKickPlayer(PLAYER_ID, reason, UUID.randomUUID()));
    });
    assertEquals(2, components.size());
    String german = GsonComponentSerializer.gson().serialize(components.get(0));
    String english = GsonComponentSerializer.gson().serialize(components.get(1));
    assertTrue(german.contains("item.minecraft.diamond") && german.contains(" oder ") && german.contains("nichts"), german);
    assertTrue(german.contains("nur ") && german.contains("Alice") && german.contains("\"bold\":true"), german);
    assertFalse(german.contains("intave."), german);
    assertTrue(english.contains(" or ") && english.contains("only "), english);
    assertTrue(kicks.isEmpty());
  }

  public interface PaperPlayer extends Player {
    void kick(Component reason);
  }

  private List<Component> capturePaperKicks() {
    var components = new ArrayList<Component>();
    var delegate = Proxy.getInvocationHandler(player);
    player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{PaperPlayer.class},
      (proxy, method, args) -> {
        if (!method.getName().equals("kick")) {
          return delegate.invoke(proxy, method, args);
        }
        components.add((Component) args[0]);
        return null;
      });
    return components;
  }

  @Test
  void cloudKicksUseTheRecipientsLocaleAndKeepLiteralOperatorReasons() throws Exception {
    var executor = field(Synchronizer.class, "synchronizationExecutor");
    var previous = executor.get(null);
    try {
      executor.set(null, (Executor) Runnable::run);
      metadata.protocol().setLocale("de_DE");
      var request = UUID.randomUUID();
      channel.writeInbound(new ClientboundKickPlayer(PLAYER_ID, KickReasons.ban(System.currentTimeMillis() + 30_000), request));
      assertEquals(request, session.consumeKickRequest(uuid));
      channel.writeInbound(new ClientboundKickPlayer(PLAYER_ID, KickReasons.intave("list.or", "A", "B"), UUID.randomUUID()));
      channel.writeInbound(new ClientboundKickPlayer(PLAYER_ID, new TextComponent("Operator kick"), UUID.randomUUID()));
      assertGermanBan(kicks.remove(0));
      assertEquals(List.of("A oder B", "Operator kick"), kicks);
    } finally {
      executor.set(null, previous);
    }
  }

  @Test
  void infoCommandAndCompletionReachTheCloudAndOnlyTheNewestTransactionIsAnswered() throws Exception {
    var server = field(Bukkit.class, "server");
    var previous = Bukkit.getServer();
    var executor = field(Synchronizer.class, "synchronizationExecutor");
    var previousExecutor = executor.get(null);
    var singleton = field(IntavePlugin.class, "singletonInstance");
    var previousPlugin = singleton.get(null);
    var tasks = new ArrayList<Runnable>();
    var scheduler = (BukkitScheduler) Proxy.newProxyInstance(BukkitScheduler.class.getClassLoader(),
      new Class[]{BukkitScheduler.class}, (proxy, method, args) -> {
        assertEquals("scheduleSyncDelayedTask", method.getName());
        tasks.add((Runnable) args[1]);
        return tasks.size();
      });
    var wire = new EmbeddedChannel();
    try (var modules = new NativeFeedbackTestSupport()) {
      wire.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
      wire.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
      binding = Binding.bind(wire);
      field(Binding.class, "user").set(binding, user);
      field(Binding.class, "connectionState").set(binding, ConnectionState.PLAY);
      field(Binding.class, "protocolVersion").setInt(binding, 771);
      var plugin = pluginWithCloud();
      singleton.set(null, plugin);
      server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class[]{Server.class},
        (proxy, method, args) -> method.getName().equals("getScheduler") ? scheduler : null));
      executor.set(null, (Executor) Runnable::run);
      var completions = new PlayerInfoCompletion();
      completions.setPlugin(plugin);
      modules.register(completions);
      modules.linker.linkSubscriptionsIn(completions);

      assertFalse(complete(1, "/intave info Ste"));
      infoAllowed = true;
      assertFalse(complete(2, "/intave info St"));
      assertTrue(complete(3, "/intave info Ste"));
      assertTrue(complete(4, "/intave info Stev"));
      assertNull(channel.readOutbound());
      tasks.get(0).run();
      assertNull(channel.readOutbound());
      tasks.get(1).run();
      var request = assertInstanceOf(ServerboundPlayerInfoSuggest.class, channel.readOutbound());
      assertEquals("Stev", request.prefix());
      channel.writeInbound(new ClientboundPlayerInfoSuggestions(PLAYER_ID, UUID.randomUUID(), List.of("Steve")));
      assertNull(wire.readOutbound());
      channel.writeInbound(new ClientboundPlayerInfoSuggestions(PLAYER_ID, request.requestUuid(), List.of("Steve")));
      wire.runPendingTasks();
      var encoded = assertInstanceOf(ByteBuf.class, wire.readOutbound());
      try {
        TabCompleteResponsePacket reply = WirePackets.decodePacket(PacketDirection.CLIENTBOUND, ConnectionState.PLAY, 771, encoded);
        assertEquals(4, reply.transactionId());
        assertEquals("/intave info ".length(), reply.replacementStart());
        assertEquals(4, reply.replacementLength());
        assertEquals(List.of("Steve"), reply.suggestions());
      } finally {
        encoded.release();
      }
      tasks.get(2).run();
      assertNull(wire.readOutbound());
      BaseStage.singletonInstance().execute(player, "info Steve 151 37");
      var info = assertInstanceOf(ServerboundPlayerInfoRequest.class, channel.readOutbound());
      assertEquals(PLAYER_ID, info.playerId());
      assertEquals("Steve", info.query());
      assertEquals(151, info.targetId());
      assertEquals(37, info.sessionId());
    } finally {
      if (binding != null) binding.close();
      wire.finishAndReleaseAll();
      server.set(null, previous);
      singleton.set(null, previousPlugin);
      executor.set(null, previousExecutor);
    }
  }

  private boolean complete(int transaction, String input) {
    var packet = WirePacketTestSupport.roundTrip(PacketDirection.SERVERBOUND, PacketType.Client.TAB_COMPLETE_IN, 771, out -> {
      ByteBufStreamCodecs.VARINT.encode(out, transaction);
      ByteBufStreamCodecs.VARINT_STRING.encode(out, input);
    });
    var event = new PacketReceiveEvent(user, packet);
    PacketEventBus.dispatch(event);
    return event.isCancelled();
  }

  @Test
  void infoUsesTheViewerIdAndOnlyNegotiatedPackets() {
    assertTrue(cloud.requestPlayerInfo(user, "Offline", 11, 42));
    var info = assertInstanceOf(ServerboundPlayerInfoRequest.class, channel.readOutbound());
    assertEquals(PLAYER_ID, info.playerId());
    assertEquals("Offline", info.query());
    assertEquals(11, info.targetId());
    assertEquals(42, info.sessionId());
    assertTrue(info.hasIdempotencyToken());
    assertTrue(cloud.canSuggestPlayerInfo(user));
    var request = UUID.randomUUID();
    cloud.suggestPlayerInfo(user, request, "Off");
    var suggestion = assertInstanceOf(ServerboundPlayerInfoSuggest.class, channel.readOutbound());
    assertEquals(PLAYER_ID, suggestion.playerId());
    assertEquals(request, suggestion.requestUuid());
    assertEquals("Off", suggestion.prefix());

    session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("HELLO"));
    assertFalse(cloud.requestPlayerInfo(user, "Offline", 0, 0));
    assertFalse(cloud.canSuggestPlayerInfo(user));
    cloud.suggestPlayerInfo(user, request, "Off");
    assertNull(channel.readOutbound());
  }

  @Test
  void cloudSeesReceivePermissionEvenWhenTheProviderDoesNotEnumerateIt() throws ReflectiveOperationException {
    Field executor = field(Synchronizer.class, "synchronizationExecutor");
    Object previous = executor.get(null);
    try {
      executor.set(null, (Executor) Runnable::run);
      receivesAlerts = true;
      channel.writeInbound(new ClientboundRequestPermissions(PLAYER_ID, UUID.randomUUID()));
      var granted = assertInstanceOf(ServerboundPlayerPermissions.class, channel.readOutbound());
      assertEquals(List.of(ALERT_RECEIVE), granted.permissions());

      receivesAlerts = false;
      channel.writeInbound(new ClientboundRequestPermissions(PLAYER_ID, UUID.randomUUID()));
      var revoked = assertInstanceOf(ServerboundPlayerPermissions.class, channel.readOutbound());
      assertTrue(revoked.permissions().isEmpty());
    } finally {
      executor.set(null, previous);
    }
  }

  @Test
  void alertRecipientsFollowLocalTogglesBeforeLoginAndLogout() {
    var recipients = MessageChannel.ALERTS.receivers();
    assertTrue(recipients.contains(player));
    user.toggleReceive(MessageChannel.ALERTS);
    assertFalse(recipients.contains(player));
    user.toggleReceive(MessageChannel.ALERTS);
    assertTrue(recipients.contains(player));
    channels.unregister();
    assertFalse(recipients.contains(player));
    assertNull(channel.readOutbound());
  }

  @Test
  void flagDiagnosticsAndCorrectionsStayLocalAcrossChannelUpdatesAndEndAtLogout() {
    var flags = MessageChannel.DIAGNOSTIC_FLAGS;
    var corrections = MessageChannel.CORRECTIONS;
    user.toggleReceive(flags);
    user.toggleReceive(corrections);
    channel.writeInbound(new ClientboundMessageChannels(PLAYER_ID, Set.of("violation_fine")));
    assertTrue(channels.active(flags));
    assertTrue(channels.active(corrections));
    assertTrue(corrections.receivers().contains(player));
    assertTrue(flags.receivers().contains(player));
    assertNull(channel.readOutbound());

    user.toggleReceive(MessageChannel.ALERTS);
    var update = assertInstanceOf(ServerboundSetMessageChannels.class, channel.readOutbound());
    assertEquals(Set.of("alerts", "violation_fine"), update.active());
    channel.writeInbound(new ClientboundMessageChannels(PLAYER_ID, update.active()));
    assertTrue(channels.active(flags));
    user.toggleReceive(flags);
    assertFalse(flags.receivers().contains(player));
    user.toggleReceive(flags);
    assertNull(channel.readOutbound());

    channels.unregister();
    assertFalse(channels.active(flags));
    assertFalse(channels.active(corrections));
    assertFalse(corrections.receivers().contains(player));
    assertFalse(flags.receivers().contains(player));
    channels = new MessageChannelSubscriptions(user);
    channel.writeInbound(new ClientboundMessageChannels(PLAYER_ID, update.active()));
    assertTrue(channels.active(MessageChannel.VIOLATION_FINE));
    assertFalse(channels.active(flags));
    assertFalse(channels.active(corrections));
  }

  @Test
  void savedChannelsCannotEnableOrResaveFlagDiagnostics() {
    var flags = MessageChannel.DIAGNOSTIC_FLAGS;
    channel.writeInbound(new ClientboundMessageChannels(PLAYER_ID, Set.of(flags.id(), "violation_fine", "other")));
    assertFalse(channels.active(flags));
    assertFalse(flags.receivers().contains(player));
    var update = assertInstanceOf(ServerboundSetMessageChannels.class, channel.readOutbound());
    assertEquals(Set.of("violation_fine", "other"), update.active());
  }

  @Test
  void lateSnapshotsCannotResubscribeAPlayerAfterLogout() {
    var snapshot = new ClientboundMessageChannels(PLAYER_ID, Set.of("debug_ping"));
    channel.writeInbound(snapshot);
    assertTrue(MessageChannel.DEBUG_PING.receivers().contains(player));
    channels.unregister();
    channel.writeInbound(snapshot);
    assertFalse(MessageChannel.DEBUG_PING.receivers().contains(player));
    assertNull(channel.readOutbound());
  }

  @Test
  void togglingDuringLoginPreservesOtherSavedChannels() {
    user.toggleReceive(MessageChannel.ALERTS);
    assertNull(channel.readOutbound());
    channel.writeInbound(new ClientboundMessageChannels(PLAYER_ID, Set.of("alerts", "debug_ping", "other")));
    var update = assertInstanceOf(ServerboundSetMessageChannels.class, channel.readOutbound());
    assertEquals(Set.of("debug_ping", "other"), update.active());
    assertFalse(channels.active(MessageChannel.ALERTS));
    assertTrue(channels.active(MessageChannel.DEBUG_PING));
    assertTrue(MessageChannel.DEBUG_PING.receivers().contains(player));
  }

  @Test
  void debugAndAlertsUseOneSubscriptionSetAndIgnoreEarlierReplies() {
    assertTrue(channels.active(MessageChannel.ALERTS));
    channel.writeInbound(new ClientboundMessageChannels(PLAYER_ID, Set.of("alerts", "violation_fine")));
    assertTrue(MessageChannel.VIOLATION_FINE.receivers().contains(player));
    assertNull(channel.readOutbound());
    user.toggleReceive(MessageChannel.DEBUG_PACKETS);
    var first = assertInstanceOf(ServerboundSetMessageChannels.class, channel.readOutbound());
    assertEquals(PLAYER_ID, first.playerId());
    assertTrue(first.hasIdempotencyToken());
    assertEquals(Set.of("alerts", "debug_packets", "violation_fine"), first.active());
    user.toggleReceive(MessageChannel.ALERTS);
    var second = assertInstanceOf(ServerboundSetMessageChannels.class, channel.readOutbound());
    assertEquals(Set.of("debug_packets", "violation_fine"), second.active());
    channel.writeInbound(new ClientboundMessageChannels(PLAYER_ID, first.active()));
    assertFalse(channels.active(MessageChannel.ALERTS));
    channel.writeInbound(new ClientboundMessageChannels(PLAYER_ID, second.active()));
    assertTrue(channels.active(MessageChannel.DEBUG_PACKETS));
    assertNull(channel.readOutbound());
    assertTrue(messages.isEmpty());
  }

  @Test
  void staffAlertsUseOnePermissionAndFallBackLocallyOnlyWhenNeeded() throws ReflectiveOperationException {
    Field server = field(Bukkit.class, "server");
    Server previous = Bukkit.getServer();
    server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class[]{Server.class},
      (proxy, method, args) -> List.of(player)));
    try {
      receivesAlerts = true;
      cloud.broadcastStaffAlert("&cAlice &4Protocol &7(banned)");
      var alert = assertInstanceOf(ServerboundBroadcast.class, channel.readOutbound());
      assertTrue(alert.hasIdempotencyToken());
      assertEquals(List.of("intave.alert.receive"), alert.requiredPermissions());
      assertEquals("Alice Protocol (banned)", alert.message().toPlainText());
      assertTrue(alert.message().toLegacyText().endsWith("§cAlice §4Protocol §7(banned)"));
      assertTrue(messages.isEmpty());

      session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("HELLO"));
      cloud.broadcastStaffAlert("&cAlice &4Movement &7(kicked)");
      field(Cloud.class, "session").set(cloud, null);
      cloud.broadcastStaffAlert("&cAlice &4Protocol &7(banned)");
      user.toggleReceive(MessageChannel.ALERTS);
      cloud.broadcastStaffAlert("Muted");
      user.toggleReceive(MessageChannel.ALERTS);
      receivesAlerts = false;
      cloud.broadcastStaffAlert("Permission revoked");
      assertEquals(List.of("§cAlice §4Movement §7(kicked)", "§cAlice §4Protocol §7(banned)"), messages);
      assertNull(channel.readOutbound());
    } finally {
      server.set(null, previous);
    }
  }

  @Test
  void repliesMatchPlayerAndKeyInRequestOrderIncludingMissingKeys() {
    List<JsonObject> results = new ArrayList<>();
    assertTrue(cloud.requestPlayerStore(user, "settings", results::add));
    assertTrue(cloud.requestPlayerStore(user, "settings", results::add));
    for (int i = 0; i < 2; i++) {
      var get = assertInstanceOf(ServerboundPlayerStoreGet.class, channel.readOutbound());
      assertEquals(PLAYER_ID, get.playerId());
      assertEquals("settings", get.key());
      assertTrue(get.hasIdempotencyToken());
    }
    channel.writeInbound(new ClientboundPlayerStoreGive(0, "settings", null));
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "another", null));
    assertTrue(results.isEmpty());
    JsonObject value = new JsonObject();
    value.addProperty("enabled", true);
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", value));
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", null));
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", value));
    assertEquals(2, results.size());
    assertEquals(value, results.get(0));
    assertNull(results.get(1));
  }

  @Test
  void lateRepliesForExpiredReadsCannotCompleteANewerRead() {
    List<JsonObject> results = new ArrayList<>();
    assertTrue(cloud.requestPlayerStore(user, "settings", ignored -> fail("Expired request completed")));
    session.garbageCollectCallbacks(Long.MAX_VALUE);
    assertTrue(cloud.requestPlayerStore(user, "settings", ignored -> fail("Expired request completed")));
    session.garbageCollectCallbacks(Long.MAX_VALUE);
    assertTrue(cloud.requestPlayerStore(user, "settings", results::add));

    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", new JsonObject()));
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", null));
    assertTrue(results.isEmpty());
    JsonObject current = new JsonObject();
    current.addProperty("revision", 3);
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", current));
    assertEquals(List.of(current), results);
  }

  @Test
  void expiredReadsDoNotBlockOtherKeysOrALaterLogin() {
    List<String> results = new ArrayList<>();
    assertTrue(cloud.requestPlayerStore(user, "settings", ignored -> fail("Expired request completed")));
    session.garbageCollectCallbacks(Long.MAX_VALUE);
    assertTrue(cloud.requestPlayerStore(user, "other", ignored -> results.add("other")));
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "other", null));
    session.sendUserLogout(user);
    session.setUserId(uuid, PLAYER_ID);
    assertTrue(cloud.requestPlayerStore(user, "settings", ignored -> results.add("new login")));
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "settings", null));
    assertEquals(List.of("other", "new login"), results);
  }

  private IntavePlugin pluginWithCloud() throws ReflectiveOperationException {
    var plugin = (IntavePlugin) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(IntavePlugin.class, Object.class.getConstructor()).newInstance();
    field(IntavePlugin.class, "cloud").set(plugin, cloud);
    return plugin;
  }

  private void assertMetadata(long id, String brand, String language) {
    var update = assertInstanceOf(ServerboundMetadataUpdate.class, channel.readOutbound());
    assertTrue(update.hasIdempotencyToken());
    assertEquals(id, update.playerId());
    assertEquals(brand, update.clientBrand());
    assertEquals(language, update.language());
  }

  private void assertLanguageRequest() {
    var get = assertInstanceOf(ServerboundPlayerStoreGet.class, channel.readOutbound());
    assertEquals(PLAYER_ID, get.playerId());
    assertEquals("intave:preferred_language", get.key());
  }

  private void receiveLanguage(JsonObject value) {
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "intave:preferred_language", value));
  }

  @Test
  void languageCommandWinsOverPendingLoginAndClientSettingsUntilReset() throws Exception {
    languageAllowed = true;
    var commands = BaseStage.singletonInstance();
    var tracker = new SettingsTracker();
    tracker.setPlugin(pluginWithCloud());
    metadata.protocol().setLocale("fr_FR");
    withCloudLogin(() -> {
      cloud.playerLogin(player);
      var login = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
      commands.execute(player, "lang DE-at");
      assertSame(Language.AUSTRIAN_GERMAN, user.language());
      assertEquals(List.of(Language.AUSTRIAN_GERMAN.text("language.current")), messages);
      channel.writeInbound(new ClientboundSetPlayerId(login.identity(), PLAYER_ID));
      assertMetadata(PLAYER_ID, "Unknown", "fr_FR");
      assertLanguageRequest();
      var set = assertInstanceOf(ServerboundPlayerStoreSet.class, channel.readOutbound());
      assertEquals(PLAYER_ID, set.playerId());
      assertEquals("intave:preferred_language", set.key());
      assertEquals("de_AT", set.value().get("locale").getAsString());
      receiveLanguage(null);
      assertSame(Language.AUSTRIAN_GERMAN, user.language());

      MutableClientSettingsPacket options = WirePackets.createPlayPacket(PacketType.Client.SETTINGS, 771);
      options.setLocale("ja_jp");
      tracker.receiveClientOptions(user, options);
      assertMetadata(PLAYER_ID, "Unknown", "ja_jp");
      assertSame(Language.AUSTRIAN_GERMAN, user.language());
      assertSame(Language.AUSTRIAN_GERMAN, cloud.loginLanguage(uuid));
      messages.clear();
      commands.execute(player, "language auto");
      assertSame(Language.JAPANESE, user.language());
      assertEquals(List.of(Language.JAPANESE.text("language.automatic")), messages);
      assertSame(Language.JAPANESE, cloud.loginLanguage(uuid));
      var reset = assertInstanceOf(ServerboundPlayerStoreSet.class, channel.readOutbound());
      assertEquals(set.key(), reset.key());
      assertEquals(new JsonObject(), reset.value());
      assertNull(channel.readOutbound());
    });
  }

  @Test
  void loginLoadsTheStoredLanguageAndIgnoresInvalidValuesAndStaleReplies() throws Exception {
    languageAllowed = true;
    metadata.protocol().setLocale("fr_FR");
    var saved = new JsonObject();
    saved.addProperty("locale", "de_DE");
    cloud.playerLogin(player);
    assertLanguageRequest();
    receiveLanguage(saved);
    assertSame(Language.GERMAN, user.language());
    assertSame(Language.GERMAN, cloud.loginLanguage(uuid));
    assertEquals("fr_FR", metadata.protocol().reportedLocale());
    var commands = BaseStage.singletonInstance();
    for (String command : List.of("language", "language zz_ZZ", "language de extra")) {
      commands.execute(player, command);
      assertTrue(messages.stream().anyMatch(line -> line.contains("/intave language")));
      messages.clear();
      assertSame(Language.GERMAN, user.language());
      assertNull(channel.readOutbound());
    }

    var malformed = new JsonObject();
    malformed.add("locale", new JsonObject());
    cloud.playerLogin(player);
    assertLanguageRequest();
    receiveLanguage(malformed);
    assertSame(Language.FRENCH, user.language());
    cloud.playerLogin(player);
    assertLanguageRequest();
    withBanConsole((console, replies) -> commands.execute(player, "language auto"));
    assertInstanceOf(ServerboundPlayerStoreSet.class, channel.readOutbound());
    receiveLanguage(saved);
    assertSame(Language.FRENCH, user.language());
    assertSame(Language.FRENCH, cloud.loginLanguage(uuid));
  }

  @Test
  void languageChangesAreExplicitlyTemporaryWithoutCloudStorage() throws Exception {
    languageAllowed = true;
    var config = new ConfigSection();
    config.set("check.cloud.features.storage", false);
    cloud.configInit(config);
    cloud.playerLogin(player);
    withBanConsole((console, replies) -> BaseStage.singletonInstance().execute(player, "language de"));
    assertSame(Language.GERMAN, user.language());
    assertEquals(Language.GERMAN.text("language.temporary"), messages.get(1));
    assertNull(channel.readOutbound());

    field(Cloud.class, "session").set(cloud, null);
    cloud.configInit(new ConfigSection());
    messages.clear();
    withBanConsole((console, replies) -> BaseStage.singletonInstance().execute(player, "language traditional chinese"));
    assertSame(Language.TRADITIONAL_CHINESE, user.language());
    assertEquals(Language.TRADITIONAL_CHINESE.text("language.temporary"), messages.get(1));
    assertNull(channel.readOutbound());
  }

  @Test
  void languageChoiceIsSentBeforeLogoutEvenIfLoginIsStillPending() throws Exception {
    languageAllowed = true;
    withCloudLogin(() -> {
      cloud.playerLogin(player);
      var login = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
      BaseStage.singletonInstance().execute(player, "language french");
      session.sendUserLogout(user);
      UserRepository.unregisterUser(player);
      channel.writeInbound(new ClientboundSetPlayerId(login.identity(), PLAYER_ID));
      var write = assertInstanceOf(ServerboundPlayerStoreSet.class, channel.readOutbound());
      assertEquals("fr_FR", write.value().get("locale").getAsString());
      assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound());
      assertNull(channel.readOutbound());
    });
  }

  @Test
  void onlyChangedSettingsSendFullMetadataForMappedPlayers() throws ReflectiveOperationException {
    var tracker = new SettingsTracker();
    tracker.setPlugin(pluginWithCloud());
    var brand = PayloadInWirePacket.of("minecraft:brand", new byte[]{6, 'f', 'a', 'b', 'r', 'i', 'c'});
    tracker.receivePayloadPacket(user, brand);
    assertEquals("en_US", metadata.protocol().locale());
    assertMetadata(PLAYER_ID, "fabric", "Unknown");
    tracker.receivePayloadPacket(user, brand);
    MutableClientSettingsPacket options = WirePackets.createPlayPacket(PacketType.Client.SETTINGS, 771);
    options.setLocale("en_US");
    tracker.receiveClientOptions(user, options);
    assertMetadata(PLAYER_ID, "fabric", "en_US");
    tracker.receiveClientOptions(user, options);
    assertNull(channel.readOutbound());
    options.setLocale("ja_jp");
    tracker.receiveClientOptions(user, options);
    assertMetadata(PLAYER_ID, "fabric", "ja_jp");
    session.sendUserLogout(user);
    assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound());
    options.setLocale("de_de");
    tracker.receiveClientOptions(user, options);
    assertNull(channel.readOutbound());
  }

  private void withCloudLogin(Runnable test) throws ReflectiveOperationException {
    Field singleton = field(IntavePlugin.class, "singletonInstance");
    Object previousPlugin = singleton.get(null);
    Field version = field(MinecraftVersion.class, "currentVersion");
    Object previousVersion = version.get(null);
    try {
      singleton.set(null, pluginWithCloud());
      MinecraftVersion.setCurrent(new MinecraftVersion(1, 21, 6));
      session.removeUserId(user);
      test.run();
    } finally {
      singleton.set(null, previousPlugin);
      version.set(null, previousVersion);
    }
  }

  @Test
  void playerOnlineBeforeInjectionCanRegisterAndLoadStorage() throws ReflectiveOperationException {
    var client = new EmbeddedChannel();
    try {
      withCloudLogin(() -> {
        playerProtocol = () -> Binding.of(client).protocolVersion();
        metadata.protocol().setProtocolVersion(47);
        assertTrue(client.isActive());
        session.announceUser(user);
        var login = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
        assertEquals(47, login.playerVersion());

        var loader = new StorageLoader();
        loader.setStorageGateway(new CloudStorageGateaway(cloud));
        loader.requestStorageFor(player);
        assertNull(channel.readOutbound());
        channel.writeInbound(new ClientboundSetPlayerId(login.identity(), PLAYER_ID));
        assertMetadata(PLAYER_ID, "Unknown", "Unknown");
        var get = assertInstanceOf(ServerboundPlayerStoreGet.class, channel.readOutbound());
        assertEquals(PLAYER_ID, get.playerId());
        channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, get.key(), null));
        assertTrue(loaded);

        session.clarifyUnknownPlayerId(user, PLAYER_ID);
        assertEquals(47, assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound()).playerVersion());
        assertMetadata(PLAYER_ID, "Unknown", "Unknown");
      });
    } finally {
      client.finishAndReleaseAll();
    }
  }

  @Test
  void missingBindingAndUnknownProtocolLeaveLoginRetryable() throws ReflectiveOperationException {
    var client = new EmbeddedChannel();
    try {
      withCloudLogin(() -> {
        playerProtocol = () -> Binding.of(client).protocolVersion();
        metadata.protocol().setProtocolVersion(-1);
        assertThrows(IllegalStateException.class, () -> session.announceUser(user));
        assertNull(channel.readOutbound());

        playerProtocol = () -> 771;
        session.announceUser(user);
        assertEquals(771, assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound()).playerVersion());
      });
    } finally {
      client.finishAndReleaseAll();
    }
  }

  @Test
  void eachLoginSendsLatestMetadataOnceAfterIdAssignment() throws ReflectiveOperationException {
    withCloudLogin(() -> {
      metadata.protocol().setProtocolVersion(47);
      for (long id : List.of(PLAYER_ID, PLAYER_ID + 1)) {
        session.announceUser(user);
        var login = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
        assertEquals(771, login.playerVersion());
        if (id == PLAYER_ID) {
          metadata.protocol().setClientBrand("vanilla");
          metadata.protocol().setLocale("de_de");
          cloud.updatePlayerMetadata(user);
        }
        assertNull(channel.readOutbound());
        var assigned = new ClientboundSetPlayerId(login.identity(), id);
        channel.writeInbound(assigned);
        assertMetadata(id, "vanilla", "de_de");
        session.announceUser(user);
        assertNull(channel.readOutbound());
        session.clarifyUnknownPlayerId(user, id);
        assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
        assertMetadata(id, "vanilla", "de_de");
        assertNull(channel.readOutbound());
        session.sendUserLogout(user);
        assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound());
      }
    });
  }

  @Test
  void aBanBeforeIdAssignmentUsesTheOriginalLoginEvenAfterLogout() throws ReflectiveOperationException {
    withCloudLogin(() -> {
      session.announceUser(user);
      var first = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
      assertTrue(cloud.banPlayer(user, 7200));
      session.sendUserLogout(user);
      session.announceUser(user);
      assertNull(channel.readOutbound());
      channel.writeInbound(new ClientboundSetPlayerId(first.identity(), PLAYER_ID));
      var ban = assertInstanceOf(ServerboundPlayerBan.class, channel.readOutbound());
      assertEquals(PLAYER_ID, ban.playerId());
      assertEquals(7200, ban.durationSeconds());
      assertEquals(PLAYER_ID, assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound()).playerId());
      var second = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
      channel.writeInbound(new ClientboundSetPlayerId(second.identity(), PLAYER_ID + 1));
      assertMetadata(PLAYER_ID + 1, "Unknown", "Unknown");
      assertNull(channel.readOutbound());
    });
  }

  @Test
  void rejoinBeforeFirstIdLoadsStorageOnlyForTheNewLogin() throws ReflectiveOperationException {
    withCloudLogin(() -> {
      StorageLoader loader = new StorageLoader();
      loader.setStorageGateway(new CloudStorageGateaway(cloud));
      session.announceUser(user);
      var first = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
      loader.requestStorageFor(player);
      session.sendUserLogout(user);
      session.announceUser(user);
      loader.requestStorageFor(player);
      assertNull(channel.readOutbound());

      channel.writeInbound(new ClientboundSetPlayerId(first.identity(), PLAYER_ID));
      assertEquals(PLAYER_ID, assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound()).playerId());
      var second = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
      assertNull(channel.readOutbound());
      channel.writeInbound(new ClientboundSetPlayerId(second.identity(), PLAYER_ID + 1));
      assertMetadata(PLAYER_ID + 1, "Unknown", "Unknown");
      var get = assertInstanceOf(ServerboundPlayerStoreGet.class, channel.readOutbound());
      assertEquals(PLAYER_ID + 1, get.playerId());
      assertNull(channel.readOutbound());
      channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, get.key(), null));
      assertFalse(loaded);
      channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID + 1, get.key(), null));
      assertTrue(loaded);
    });
  }

  @Test
  void roundTripsPlayerStorageAndQueuesTheSaveBeforeLogout() {
    StorageLoader loader = new StorageLoader();
    loader.setStorageGateway(new CloudStorageGateaway(cloud));
    loader.requestStorageFor(player);
    var get = assertInstanceOf(ServerboundPlayerStoreGet.class, channel.readOutbound());
    loader.saveStorageFor(player);
    assertNull(channel.readOutbound(), "Do not replace a pending load with empty player data");
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, get.key(), null));
    assertTrue(loaded);
    storage.storageOf(PlaytimeStorage.class).incrementMinutesPlayedBy(23);
    loader.saveStorageFor(player);
    session.sendUserLogout(user);
    var set = assertInstanceOf(ServerboundPlayerStoreSet.class, channel.readOutbound());
    assertEquals(PLAYER_ID, set.playerId());
    assertEquals(get.key(), set.key());
    assertTrue(set.hasIdempotencyToken());
    assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound());

    loaded = false;
    storage = Storages.emptyPlayerStorageFor(uuid);
    session.setUserId(uuid, PLAYER_ID + 1);
    loader.requestStorageFor(player);
    assertInstanceOf(ServerboundPlayerStoreGet.class, channel.readOutbound());
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID + 1, set.key(), set.value()));
    assertTrue(loaded);
    assertEquals(23, storage.storageOf(PlaytimeStorage.class).minutesPlayed());
  }

  @Test
  void logoutAndReassignmentDiscardOutstandingCallbacks() {
    List<JsonObject> results = new ArrayList<>();
    cloud.requestPlayerStore(user, "key", results::add);
    session.sendUserLogout(user);
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "key", null));
    session.setUserId(uuid, PLAYER_ID);
    cloud.requestPlayerStore(user, "key", results::add);
    session.setUserId(UUID.randomUUID(), PLAYER_ID);
    channel.writeInbound(new ClientboundPlayerStoreGive(PLAYER_ID, "key", null));
    assertTrue(results.isEmpty());
  }

  @Test
  void kickBeforePlayerIdAssignmentStillReportsCommandsBeforeLogout() throws ReflectiveOperationException {
    withCloudLogin(() -> {
      session.announceUser(user);
      var login = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
      assertTrue(cloud.requestPlayerStore(user, "settings", ignored -> fail("Player logged out")));
      cloud.reportCommandExecution(user, "warn %player%", "warn Alice", "physics", "thresholds");
      cloud.reportCommandExecution(user, "kick %player%", "kick Alice", "physics", "thresholds");
      cloud.playerKicked(player, "Kicked by command");
      session.sendUserLogout(user);
      UserRepository.unregisterUser(player);
      assertNull(channel.readOutbound());

      channel.writeInbound(new ClientboundSetPlayerId(login.identity(), PLAYER_ID));
      var warning = assertInstanceOf(ServerboundICER.class, channel.readOutbound());
      assertEquals(PLAYER_ID, warning.playerId());
      assertEquals("warn Alice", warning.command());
      var kick = assertInstanceOf(ServerboundICER.class, channel.readOutbound());
      assertEquals(PLAYER_ID, kick.playerId());
      assertEquals("kick Alice", kick.command());
      assertTrue(kick.hasIdempotencyToken());
      var kicked = assertInstanceOf(ServerboundPlayerKicked.class, channel.readOutbound());
      assertEquals(PLAYER_ID, kicked.playerId());
      assertEquals("Kicked by command", kicked.reason());
      assertEquals(PLAYER_ID, assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound()).playerId());
      assertFalse(session.hasUserId(user));
      assertNull(channel.readOutbound());
    });
  }

  @Test
  void rejoinBeforePlayerIdAssignmentKeepsCommandReportsWithTheirLogin() throws ReflectiveOperationException {
    withCloudLogin(() -> {
      session.announceUser(user);
      var first = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
      cloud.reportCommandExecution(user, "kick %player%", "kick Alice", "physics", "thresholds");
      session.sendUserLogout(user);
      session.announceUser(user);
      cloud.reportCommandExecution(user, "warn %player%", "warn Alice", "physics", "thresholds");

      channel.writeInbound(new ClientboundSetPlayerId(first.identity(), PLAYER_ID));
      var kick = assertInstanceOf(ServerboundICER.class, channel.readOutbound());
      assertEquals(PLAYER_ID, kick.playerId());
      assertEquals("kick Alice", kick.command());
      assertEquals(PLAYER_ID, assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound()).playerId());
      var second = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
      assertNull(channel.readOutbound());

      channel.writeInbound(new ClientboundSetPlayerId(second.identity(), PLAYER_ID + 1));
      assertMetadata(PLAYER_ID + 1, "Unknown", "Unknown");
      var warning = assertInstanceOf(ServerboundICER.class, channel.readOutbound());
      assertEquals(PLAYER_ID + 1, warning.playerId());
      assertEquals("warn Alice", warning.command());
      assertNull(channel.readOutbound());
    });
  }

  @Test
  void twoKicksBeforeTheFirstPlayerIdArrivesEachCloseTheirOwnLogin() throws ReflectiveOperationException {
    withCloudLogin(() -> {
      var commands = List.of("kick Alice first", "kick Alice second");
      for (String command : commands) {
        session.announceUser(user);
        cloud.reportCommandExecution(user, command, command, "physics", "thresholds");
        session.sendUserLogout(user);
      }
      UserRepository.unregisterUser(player);

      for (int i = 0; i < commands.size(); i++) {
        var login = assertInstanceOf(ServerboundPlayerLogin.class, channel.readOutbound());
        assertNull(channel.readOutbound());
        channel.writeInbound(new ClientboundSetPlayerId(login.identity(), PLAYER_ID + i));
        var report = assertInstanceOf(ServerboundICER.class, channel.readOutbound());
        assertEquals(PLAYER_ID + i, report.playerId());
        assertEquals(commands.get(i), report.command());
        assertEquals(PLAYER_ID + i, assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound()).playerId());
      }
      assertFalse(session.hasUserId(user));
      assertNull(channel.readOutbound());
    });
  }

  @Test
  void commandReportsAreAttestedAndIndependentOfStorageSettings() {
    ConfigSection settings = new ConfigSection();
    settings.set("check.cloud.features.storage", false);
    cloud.configInit(settings);
    assertFalse(cloud.requestPlayerStore(user, "key", ignored -> fail()));
    assertFalse(cloud.setPlayerStore(user, "key", new JsonObject()));
    cloud.reportCommandExecution(user, "warn %player%", "warn Alice", "physics", "thresholds");
    var report = assertInstanceOf(ServerboundICER.class, channel.readOutbound());
    assertTrue(report.hasIdempotencyToken());
    assertEquals(PLAYER_ID, report.playerId());
    assertEquals("warn %player%", report.rawCommand());
    assertEquals("warn Alice", report.command());
    assertEquals("physics", report.check());
    assertEquals("thresholds", report.threshold());
    assertNull(channel.readOutbound());
  }

  @Test
  void bufferPacketsChangeAnOpenRecordingWithoutLosingDataOrRestartingIt() throws Exception {
    var singleton = field(IntavePlugin.class, "singletonInstance");
    var previous = singleton.get(null);
    try (var modules = new NativeFeedbackTestSupport()) {
      singleton.set(null, pluginWithCloud());
      var nayoro = new Nayoro();
      modules.register(nayoro);
      var id = UUID.randomUUID();
      try (var output = nayoro.writeStreamFor(player, null, OperationalMode.CLOUD_TRANSMISSION, id)) {
        output.write(new byte[1024]);
        output.flush();
        assertNull(channel.readOutbound());
        channel.writeInbound(new ClientboundSetSamplingBufferSize(PLAYER_ID, 1024));
        output.flush();
        var first = assertInstanceOf(ServerboundPassSample.class, channel.readOutbound());
        assertEquals(id, first.transmissionId());
        assertEquals(0, first.sampleSubIndex());
        assertEquals(1024, first.data().remaining());
        channel.writeInbound(new ClientboundSetSamplingBufferSize(PLAYER_ID, 8192));
        output.write(new byte[1024]);
        output.flush();
        assertNull(channel.readOutbound());
        output.write(new byte[7168]);
        output.flush();
        var next = assertInstanceOf(ServerboundPassSample.class, channel.readOutbound());
        assertEquals(id, next.transmissionId());
        assertEquals(1, next.sampleSubIndex());
        assertEquals(8192, next.data().remaining());
      }
      var end = assertInstanceOf(ServerboundPassSample.class, channel.readOutbound());
      assertEquals(2, end.sampleSubIndex());
      assertFalse(end.data().hasRemaining());
      assertNull(channel.readOutbound());
    } finally {
      singleton.set(null, previous);
    }
  }

  @Test
  void cloudWritesRunOnTheBackgroundExecutorInSubmissionOrderAcrossLogout() throws Exception {
    List<Thread> writers = new ArrayList<>();
    UUID kickRequest = UUID.randomUUID();
    channel.pipeline().addLast(new ChannelOutboundHandlerAdapter() {
      @Override
      public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
        writers.add(Thread.currentThread());
        context.write(message, promise);
      }
    });
    try (var worker = Executors.newSingleThreadExecutor()) {
      executors.put(ExecutorType.IN_TIME, worker).shutdown();
      CountDownLatch resume = new CountDownLatch(1);
      worker.submit(() -> {
        resume.await();
        return null;
      });
      try {
        assertTrue(cloud.sendCommand(user, "test"));
        session.rememberKickRequest(PLAYER_ID, kickRequest);
        cloud.reportCommandExecution(user, "kick %player%", "kick Alice", "physics", "thresholds");
        cloud.playerKicked(player, "Kicked");
        cloud.uploadSample(player, ByteBuffer.wrap(new byte[]{1}), UUID.randomUUID(), 0);
        assertTrue(cloud.setPlayerStore(user, "settings", new JsonObject()));
        session.sendUserLogout(user);
        session.setUserId(uuid, PLAYER_ID + 1);
        cloud.broadcastStaffAlert("alert");
        session.keepAliveTick();
        assertNull(channel.readOutbound());
      } finally {
        resume.countDown();
      }
      Thread sender = worker.submit(Thread::currentThread).get(5, TimeUnit.SECONDS);
      assertEquals(java.util.Collections.nCopies(8, sender), writers);
    }

    assertEquals(PLAYER_ID, assertInstanceOf(ServerboundCommand.class, channel.readOutbound()).playerId());
    assertEquals(PLAYER_ID, assertInstanceOf(ServerboundICER.class, channel.readOutbound()).playerId());
    var kicked = assertInstanceOf(ServerboundPlayerKicked.class, channel.readOutbound());
    assertEquals(PLAYER_ID, kicked.playerId());
    assertEquals(kickRequest, kicked.requestUuid());
    assertEquals(PLAYER_ID, assertInstanceOf(ServerboundPassSample.class, channel.readOutbound()).playerId());
    assertEquals(PLAYER_ID, assertInstanceOf(ServerboundPlayerStoreSet.class, channel.readOutbound()).playerId());
    assertEquals(PLAYER_ID, assertInstanceOf(ServerboundPlayerLogout.class, channel.readOutbound()).playerId());
    assertInstanceOf(ServerboundBroadcast.class, channel.readOutbound());
    assertInstanceOf(ServerboundKeepAlive.class, channel.readOutbound());
    assertNull(channel.readOutbound());
  }

  @Test
  void heartbeatDefersDueRetriesUntilTheChannelIsWritable() throws ReflectiveOperationException {
    cloud.reportCommandExecution(user, "warn %player%", "warn Alice", "physics", "thresholds");
    var report = assertInstanceOf(ServerboundICER.class, channel.readOutbound());
    UUID requestId = report.requestId();
    var pending = (Attestations) field(Session.class, "attestations").get(session);
    var attestation = pending.get(report.idempotencyToken());
    field(Attestation.class, "lastAttemptTime").setLong(attestation, 0L);

    var buffer = channel.unsafe().outboundBuffer();
    buffer.setUserDefinedWritability(1, false);
    assertTrue(session.active());
    assertFalse(channel.isWritable());
    session.retryMissedAttestations();
    assertNull(channel.readOutbound());
    assertEquals(requestId, report.requestId());
    assertTrue(attestation.needsRetry());

    buffer.setUserDefinedWritability(1, true);
    session.retryMissedAttestations();
    assertSame(report, channel.readOutbound());
    assertNotEquals(requestId, report.requestId());
    session.confirmAttestations(List.of(requestId));
    assertFalse(pending.contains(report.idempotencyToken()));
  }

  @Test
  void heartbeatStopsPreparingRetriesWhenTheFirstWriteFillsTheChannel() throws ReflectiveOperationException {
    var pending = (Attestations) field(Session.class, "attestations").get(session);
    var reports = new ArrayList<ServerboundICER>();
    var originalRequests = new ArrayList<UUID>();
    for (int i = 0; i < 2; i++) {
      cloud.reportCommandExecution(user, "warn %player%", "warn Alice", "physics", "thresholds");
      var report = assertInstanceOf(ServerboundICER.class, channel.readOutbound());
      reports.add(report);
      originalRequests.add(report.requestId());
      field(Attestation.class, "lastAttemptTime").setLong(pending.get(report.idempotencyToken()), 0L);
    }

    channel.config().setWriteBufferWaterMark(new WriteBufferWaterMark(1, 16));
    var stall = new ChannelOutboundHandlerAdapter() {
      @Override
      public void flush(ChannelHandlerContext context) {
        // Keep the first write in the outbound buffer until the peer catches up.
      }
    };
    channel.pipeline().addLast(stall);
    assertTrue(channel.isWritable());
    session.retryMissedAttestations();
    assertFalse(channel.isWritable());
    channel.pipeline().remove(stall);
    channel.flush();

    var sent = assertInstanceOf(ServerboundICER.class, channel.readOutbound());
    assertTrue(reports.remove(sent));
    assertNull(channel.readOutbound());
    var deferred = reports.getFirst();
    assertTrue(originalRequests.contains(deferred.requestId()));
    assertTrue(channel.isWritable());
    session.retryMissedAttestations();
    assertSame(deferred, channel.readOutbound());
    assertFalse(originalRequests.contains(deferred.requestId()));
    assertNull(channel.readOutbound());
  }

  @Test
  void heartbeatRespectsCommandReportRetryDelay() {
    cloud.reportCommandExecution(user, "warn %player%", "warn Alice", "physics", "thresholds");
    var report = assertInstanceOf(ServerboundICER.class, channel.readOutbound());
    UUID requestId = report.requestId();
    assertNotNull(requestId);

    session.retryMissedAttestations();

    assertNull(channel.readOutbound());
    assertEquals(requestId, report.requestId());
  }

  @Test
  void experimentalViolationsReachCloudWithoutChangingLocalLevelsOrEnforcing() throws ReflectiveOperationException {
    var plugin = pluginWithCloud();
    var config = new ConfigurationService();
    field(ConfigurationService.class, "configuration").set(config, ConfigSection.parse("check: {protocol: {enabled: true}}"));
    field(IntavePlugin.class, "configService").set(plugin, config);
    field(IntavePlugin.class, "checkService").set(plugin, new CheckService(plugin));
    var singleton = field(IntavePlugin.class, "singletonInstance");
    var previous = singleton.get(null);
    try {
      singleton.set(null, plugin);
      plugin.checks().checks().add(new Protocol(plugin));
      var levels = metadata.violationLevel();
      levels.violationLevel.put("protocol", Map.of("custom", 7.5));
      var violation = Violation.builderFor(Protocol.class).forUser(user).experimental()
        .withCustomThreshold("custom").withMessage("test").withDetails("details").withVL(5).build();
      var processor = new ViolationProcessor();
      var context = processor.processViolation(violation);
      assertTrue(context.completed());
      assertFalse(context.shouldCounterThreat());
      assertTrue(context.commands().isEmpty());
      assertEquals(0, levels.detectionCounter);
      assertEquals(Map.of("protocol", Map.of("custom", 7.5)), levels.violationLevel);

      var packet = assertInstanceOf(ServerboundViolation.class, channel.readOutbound());
      assertTrue(packet.experimental());
      assertEquals(PLAYER_ID, packet.playerId());
      assertEquals("protocol", packet.check());
      assertEquals("custom", packet.threshold());
      assertEquals("test", packet.message());
      assertEquals("details", packet.details());
      assertEquals(5, packet.addedViolationPoints());
      assertEquals(7.5, packet.currentVL());
      assertNull(channel.readOutbound());

      levels.violationLevel.clear();
      processor.processViolation(violation);
      assertEquals(0, assertInstanceOf(ServerboundViolation.class, channel.readOutbound()).currentVL());
      assertTrue(levels.violationLevel.isEmpty());
      assertNull(channel.readOutbound());
    } finally {
      singleton.set(null, previous);
    }
  }

  @Test
  void onlyCompletedCorrectionsReachASupportingMonolith() throws ReflectiveOperationException {
    var processor = new CorrectionProcessor(message -> {});
    processor.setPlugin(pluginWithCloud());
    var correction = Correction.builderFor(Movement.class)
      .withType(CorrectionType.MOVEMENT_SETBACK)
      .withReason("simulation_mismatch")
      .withDetails("local details")
      .build();
    var pending = processor.processCorrection(user, correction);
    assertNull(channel.readOutbound());
    pending.applied();
    pending.applied();
    var packet = assertInstanceOf(ServerboundCorrection.class, channel.readOutbound());
    assertEquals(PLAYER_ID, packet.playerId());
    assertEquals("movement", packet.check());
    assertEquals("MOVEMENT_SETBACK", packet.type());
    assertEquals("simulation_mismatch", packet.reason());
    assertNull(channel.readOutbound());

    session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("VIOLATION"));
    assertTrue(processor.apply(user, correction, () -> {}));
    assertNull(channel.readOutbound());
  }

  @Test
  void missingNegotiatedPacketsDisableOnlyTheAffectedOperations() {
    session.protocol().overrideAvailablePackets(CLIENTBOUND, Set.of("DISCONNECT"));
    assertFalse(cloud.requestPlayerStore(user, "key", ignored -> fail()));
    session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("PLAYER_LOGIN"));
    cloud.updatePlayerMetadata(user);
    assertFalse(cloud.setPlayerStore(user, "key", new JsonObject()));
    cloud.reportCommandExecution(user, "warn %player%", "warn Alice", "physics", "thresholds");
    assertNull(channel.readOutbound());
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}
