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

package de.jpx3.intave.module.player;

import de.jpx3.intave.config.ConfigSchema;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.config.CrystalOptimizerMode;
import de.jpx3.intave.config.SimpleToAdvancedConfigConverter;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.contract.immutable.DisconnectPacket;
import de.jpx3.intave.packet.contract.immutable.OutboundChat;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.JoinGameFixture;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.meta.MetadataBundle;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.ConnectionState.CONFIGURATION;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.CUSTOM_PAYLOAD_IN;
import static de.jpx3.intave.packet.contract.PacketType.Client.TELEPORT_ACCEPT;
import static de.jpx3.intave.packet.contract.PacketType.Server.CUSTOM_PAYLOAD_OUT;
import static de.jpx3.intave.packet.contract.PacketType.Server.LOGIN;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

final class CrystalOptimizersTest {
  private static final String MARLOW = "Marlow's Crystal Optimizer";
  private static final String FAST_CRYSTAL = "fastcrystal:disable_fast_crystal";
  private static final String G1AX = "g1axcrystaloptimizer:server_opt_out";
  private static final String LINXFAX = "linxfaxcrystal:opt_out";
  private static final String FLECKY = "crystaloptimizersync:disable";
  private static final String DONUT = "donutsmp_crystal_optimizer:opt_out";
  private static final String OPTIPLUS = "optiplus-crystal:disable";
  private static final String SHIKARU_LEGACY = "crystaloptimizer:server_opt_out";
  private static final String SHARED_OPT_OUT = "crystaloptimizer:opt_out";
  private static final String OPT_OUT = "marlowcrystal:opt_out";
  private static final String ACK = "marlowcrystal:opt_out_ack";
  private static final String VERSION = "marlowcrystal:version";
  private static final String DISABLED = "notice.crystalOptimizer";
  private static final String KICK_REASON = "kick.crystalOptimizer";
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private final EmbeddedChannel channel = new EmbeddedChannel();
  private final MetadataBundle metadata = new MetadataBundle(null, null);
  private Binding binding;

  @BeforeEach
  void connect() throws Exception {
    channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    binding = Binding.bind(channel);
    User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "hasPlayer" -> true;
        case "binding" -> binding;
        case "protocolVersion" -> binding.protocolVersion();
        case "meta" -> metadata;
        case "translation", "language" -> InvocationHandler.invokeDefault(proxy, method, args);
        default -> throw new AssertionError(method);
      });
    metadata.protocol().setLocale("de_DE");
    setBindingField("user", user);
    setBindingField("connectionState", PLAY);
    setBindingField("protocolVersion", 777);
    linker.linkSubscriptionsIn(new CrystalOptimizers());
  }

  @AfterEach
  void close() {
    linker.disable();
    binding.close();
    channel.finishAndReleaseAll();
  }

  @Test
  void sendsEachJoinRequestOnceWithoutRequiringRegistrationOrAcknowledgements() {
    join();
    assertJoinRequests();
    join();
    advanceSeconds(10);
    assertTrue(channel.isActive());
    assertNull(channel.readOutbound());
  }

  @Test
  void skipsThePendingWarningIfThePlayerDisconnected() {
    join();
    assertJoinRequests();
    receive(ACK, new byte[0]);
    channel.close();
    advanceSeconds(1);
    assertNull(channel.readOutbound());
  }

  @Test
  void initialPositionAcknowledgementCoversLateAssociationWithoutRepeatingTheOptOut() throws Exception {
    setBindingField("protocolVersion", 776);
    for (int id = 1; id <= 2; id++) {
      ByteBuf frame = Unpooled.buffer();
      VARINT.encode(frame, PacketTypeRegistries.serverbound().idOf(PLAY, TELEPORT_ACCEPT, binding.protocolVersion()));
      VARINT.encode(frame, id);
      forward(frame);
    }
    assertJoinRequests();
    assertNull(channel.readOutbound());
    receive(ACK, new byte[0]);
    assertWarning(Language.GERMAN);
    assertNull(channel.readOutbound());
  }

  @Test
  void sendsTheWarningAsSystemChatOnPre119Protocols() throws Exception {
    setBindingField("protocolVersion", 754);
    join();
    assertJoinRequests();
    receive("minecraft:register", OPT_OUT.getBytes(UTF_8));
    receive(ACK, new byte[0]);
    assertWarning(Language.GERMAN);
    assertNull(channel.readOutbound());
  }

  @Test
  void legacyAnnouncementDisconnectsWithoutWaitingForAnAcknowledgement() {
    join();
    assertJoinRequests();
    receive("minecraft:mco", new byte[0]);
    assertKicked(Language.GERMAN);
  }

  @Test
  void legacyAnnouncementDuringConfigurationWaitsForPlayAndSkipsTheOptOut() throws Exception {
    setBindingField("connectionState", CONFIGURATION);
    receive("minecraft:mco", new byte[0]);
    assertNull(channel.readOutbound());
    setBindingField("connectionState", PLAY);
    join();
    assertKicked(Language.GERMAN);
  }

  @Test
  void registrationDuringConfigurationWaitsForPlayAndWarnsOnceInThePlayersLocale() throws Exception {
    setBindingField("connectionState", CONFIGURATION);
    receive("minecraft:register", ("other:channel\0" + OPT_OUT + "\0other:last").getBytes(UTF_8));
    assertNull(channel.readOutbound());
    setBindingField("connectionState", PLAY);
    join();
    assertJoinRequests();
    receive(VERSION, new byte[]{2, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
    assertNull(channel.readOutbound());
    receive(ACK, new byte[0]);
    assertWarning(Language.GERMAN);
    assertNull(channel.readOutbound());
  }

  @Test
  void ignoresUnrelatedAndMalformedReportsThenAcceptsTheAcknowledgement() {
    join();
    assertJoinRequests();
    receive("minecraft:brand", OPT_OUT.getBytes(UTF_8));
    receive("minecraft:register", (OPT_OUT + "_other").getBytes(UTF_8));
    receive("minecraft:unregister", OPT_OUT.getBytes(UTF_8));
    receive(ACK, new byte[]{1});
    receive(VERSION, new byte[]{2, 0});
    receive(VERSION, new byte[]{(byte) 0x80});
    assertNull(channel.readOutbound());
    receive(ACK, new byte[0]);
    receive(ACK, new byte[0]);
    assertWarning(Language.GERMAN);
    assertNull(channel.readOutbound());
  }

  @Test
  void detectedClientMustAcknowledgeWithinFiveSecondsEvenIfItRepeatsItsVersion() {
    join();
    assertJoinRequests();
    receive(VERSION, new byte[]{1, 1, 0, 0});
    advanceSeconds(4);
    assertTrue(channel.isActive());
    assertNull(channel.readOutbound());
    receive(VERSION, new byte[]{1, 1, 0, 0});
    receive(ACK, new byte[]{1});
    advanceSeconds(1);
    assertKicked(Language.GERMAN);
  }

  @Test
  void timelyAcknowledgementCancelsTheKickAndWarnsOnce() {
    join();
    assertJoinRequests();
    receive("minecraft:register", OPT_OUT.getBytes(UTF_8));
    advanceSeconds(4);
    receive(ACK, new byte[0]);
    assertWarning(Language.GERMAN);
    advanceSeconds(10);
    assertTrue(channel.isActive());
    assertNull(channel.readOutbound());
  }

  @Test
  void unsolicitedAcknowledgementAloneDoesNotTriggerAKickOrWarning() throws Exception {
    setBindingField("protocolVersion", 768);
    join();
    assertJoinRequests();
    receive(ACK, new byte[0]);
    advanceSeconds(10);
    assertTrue(channel.isActive());
    assertNull(channel.readOutbound());
  }

  @Test
  void kicksAffectedBuildsWithoutSendingTheUnsafeOptOut() throws Exception {
    setBindingField("protocolVersion", 769);
    join();
    assertJoinRequests();
    receive("minecraft:register", OPT_OUT.getBytes(UTF_8));
    assertNull(channel.readOutbound());
    receive(VERSION, new byte[]{1, 1, 0, 0});
    assertKicked(Language.GERMAN);
  }

  @Test
  void requiresTheFixedVersionAfterRegistrationOnAffectedProtocols() throws Exception {
    setBindingField("protocolVersion", 768);
    join();
    assertJoinRequests();
    receive("minecraft:register", OPT_OUT.getBytes(UTF_8));
    advanceSeconds(5);
    assertKicked(Language.GERMAN);
  }

  @Test
  void fixedBuildGetsAFullResponseWindowAfterTheVersionArrives() throws Exception {
    setBindingField("protocolVersion", 769);
    join();
    assertJoinRequests();
    receive("minecraft:register", OPT_OUT.getBytes(UTF_8));
    advanceSeconds(4);
    assertNull(channel.readOutbound());
    receive(VERSION, new byte[]{2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
    assertPayload(OPT_OUT);
    advanceSeconds(4);
    assertTrue(channel.isActive());
    receive(ACK, new byte[0]);
    assertWarning(Language.GERMAN);
    assertNull(channel.readOutbound());
  }

  @Test
  void registrationWithoutAnAcknowledgementSendsALocalizedLegacyDisconnect() throws Exception {
    setBindingField("protocolVersion", 759);
    join();
    assertJoinRequests();
    receive("minecraft:register", OPT_OUT.getBytes(UTF_8));
    metadata.protocol().setLocale("fr_FR");
    advanceSeconds(5);
    assertKicked(Language.FRENCH);
  }

  @Test
  void aVersionAnnouncementCanPrecedeTheFirstLocale() throws Exception {
    setBindingField("protocolVersion", 759);
    metadata.protocol().setLocale(null);
    join();
    assertJoinRequests();
    receive(VERSION, new byte[]{1, 1, 0, 0});
    assertNull(channel.readOutbound());
    metadata.protocol().setLocale("fr_FR");
    receive(ACK, new byte[0]);
    assertWarning(Language.FRENCH);
  }

  @Test
  void skipsClientsWithTheLegacyChannelLengthLimit() throws Exception {
    setBindingField("protocolVersion", 340);
    join();
    assertNull(channel.readOutbound());
  }

  @Test
  void shikaruUsesTheDisableActionOnlyAfterItsJoinMessage() {
    join();
    assertJoinRequests();
    receive("minecraft:register", SHARED_OPT_OUT.getBytes(UTF_8));
    receive("crystaloptimizer:join", new byte[]{1});
    receive("crystaloptimizer:version", new byte[]{1});
    receive("crystaloptimizer:version", new byte[]{1, 0, 0, 0, 1});
    assertNull(channel.readOutbound());
    receive("crystaloptimizer:join", new byte[0]);
    assertPayload(SHARED_OPT_OUT, (byte) 0, (byte) 0);
    receive("crystaloptimizer:join", new byte[0]);
    receive("crystaloptimizer:version", new byte[]{1, 0, 0, 0});
    advanceSeconds(10);
    assertTrue(channel.isActive());
    assertNull(channel.readOutbound());
  }

  @Test
  void jayUsesAnEmptyRequestOnTheSameChannel() {
    join();
    assertJoinRequests();
    receive("crystaloptimizer:version", new byte[]{1, 0, 0, 0});
    assertPayload(SHARED_OPT_OUT);
    receive("crystaloptimizer:join", new byte[0]);
    receive("crystaloptimizer:opt_out_ack", new byte[0]);
    assertWarning(Language.GERMAN, "Jays Crystal Optimizer");
    advanceSeconds(10);
    assertTrue(channel.isActive());
    assertNull(channel.readOutbound());
  }

  @Test
  void unacknowledgedVersionReportDoesNotResetTheTimeoutForJay() {
    join();
    assertJoinRequests();
    receive("crystaloptimizer:version", new byte[]{1, 0, 0, 0});
    assertPayload(SHARED_OPT_OUT);
    advanceSeconds(4);
    receive("crystaloptimizer:version", new byte[]{1, 0, 0, 0});
    advanceSeconds(1);
    assertKicked(Language.GERMAN, "Jays Crystal Optimizer");
  }

  @Test
  void kindsOlderVersionGetsAnEmptyOptOutAfterConfiguration() throws Exception {
    setBindingField("connectionState", CONFIGURATION);
    receive("kindscrystaloptimizer:version", new byte[]{1, 5, 1, 0});
    assertNull(channel.readOutbound());
    setBindingField("connectionState", PLAY);
    join();
    assertJoinRequests();
    assertPayload("kindscrystaloptimizer:opt_out");
    receive("kindscrystaloptimizer:opt_out_ack", new byte[0]);
    assertWarning(Language.GERMAN, "Kind's Crystal Optimizer");
    assertNull(channel.readOutbound());
  }

  @Test
  void kindsDisconnectOnlyBuildRequiresAnExactHandshake() {
    join();
    assertJoinRequests();
    receive("minecraft:register", "kindscrystaloptimizer:opt_out".getBytes(UTF_8));
    receive("kindscrystaloptimizer:handshake", new byte[]{1});
    advanceSeconds(10);
    assertTrue(channel.isActive());
    assertNull(channel.readOutbound());
    receive("kindscrystaloptimizer:handshake", new byte[0]);
    assertKicked(Language.GERMAN, "Kind's Crystal Optimizer");
  }

  @Test
  void hcscrRegistrationWaitsForPlayBeforeDisconnecting() throws Exception {
    setBindingField("connectionState", CONFIGURATION);
    receive("minecraft:register", "other:mod\0hcscr:imhere".getBytes(UTF_8));
    assertNull(channel.readOutbound());
    setBindingField("connectionState", PLAY);
    join();
    assertKicked(Language.GERMAN, "HCsCR");
  }

  @Test
  void ignoresLookalikesAndUnregistration() {
    join();
    assertJoinRequests();
    receive("minecraft:register", "hcscr:imhere_else\0linxfaxcrystal:opt_out_other".getBytes(UTF_8));
    receive("minecraft:unregister", "hcscr:imhere".getBytes(UTF_8));
    receive("minecraft:brand", "kindscrystaloptimizer:handshake".getBytes(UTF_8));
    advanceSeconds(10);
    assertTrue(channel.isActive());
    assertNull(channel.readOutbound());
  }

  @Test
  void acknowledgementsAndTimeoutsAreIndependentForEachOptimizer() {
    join();
    assertJoinRequests();
    receive("minecraft:register", (G1AX + "\0" + LINXFAX).getBytes(UTF_8));
    receive("g1axcrystaloptimizer:version", new byte[]{1, 0, 7, 0});
    receive("g1axcrystaloptimizer:opt_out_ack", new byte[0]);
    receive("g1axcrystaloptimizer:opt_out_ack", new byte[0]);
    receive("linxfaxcrystal:opt_out_ack", new byte[]{1});
    assertWarning(Language.GERMAN, "G1ax Crystal Optimizer");
    advanceSeconds(4);
    assertKicked(Language.GERMAN, "LinxfaX's Crystal Optimizer");
  }

  @Test
  void confirmedMarlowDoesNotHideAnotherClient() {
    join();
    assertJoinRequests();
    receive(ACK, new byte[0]);
    assertWarning(Language.GERMAN);
    receive("minecraft:register", LINXFAX.getBytes(UTF_8));
    receive("linxfaxcrystal:opt_out_ack", new byte[0]);
    assertWarning(Language.GERMAN, "LinxfaX's Crystal Optimizer");
    advanceSeconds(10);
    assertTrue(channel.isActive());
    assertNull(channel.readOutbound());
  }

  @Test
  void bothConfigsDefaultToDetectionAndBlocking() {
    var advanced = ConfigSchema.ADVANCED.defaults();
    assertEquals("DETECT_AND_BLOCK", advanced.getString("compatibility.crystal-optimizers"));
    var simple = ConfigSchema.SIMPLE.defaults();
    assertEquals("DETECT_AND_BLOCK", simple.getString("crystal-optimizers"));
    assertEquals(CrystalOptimizerMode.DETECT_AND_BLOCK, CrystalOptimizerMode.from(new ConfigSection()));
    assertEquals(CrystalOptimizerMode.DETECT_AND_BLOCK, convertedMode("crystal-optimizers: unknown\n"));
  }

  @Test
  void simpleConfigTransfersTheSelectedMode() {
    for (CrystalOptimizerMode mode : CrystalOptimizerMode.values()) {
      assertEquals(mode, convertedMode("crystal-optimizers: " + mode.name() + "\n"));
    }
    assertEquals(CrystalOptimizerMode.ALLOW, convertedMode("crystal-optimizers: allow\ndisable-crystal-optimizers: true\n"));
  }

  @Test
  void legacyOptOutSwitchesPreserveProtocolDetection() {
    assertEquals(CrystalOptimizerMode.DETECT, convertedMode("disable-crystal-optimizers: false\n"));
    assertEquals(CrystalOptimizerMode.DETECT, convertedMode("disable-marlows-crystal-optimizer: false\n"));
    assertEquals(CrystalOptimizerMode.DETECT, convertedMode("disable-fast-crystal: false\n"));
    assertEquals(CrystalOptimizerMode.DETECT_AND_BLOCK, convertedMode("disable-crystal-optimizers: true\ndisable-marlows-crystal-optimizer: false\n"));
    assertEquals(CrystalOptimizerMode.DETECT, convertedMode("disable-crystal-optimizers: false\ndisable-fast-crystal: true\n"));
  }

  private CrystalOptimizerMode convertedMode(String yaml) {
    var simple = Resources.memoryResource();
    simple.write(yaml);
    var config = SimpleToAdvancedConfigConverter.convert(ConfigSection.load(simple));
    return CrystalOptimizerMode.from(config);
  }

  private void join() {
    int id = PacketTypeRegistries.clientbound().idOf(PLAY, LOGIN, binding.protocolVersion());
    ByteBuf frame = Unpooled.buffer();
    VARINT.encode(frame, id);
    JoinGameFixture.write(frame, binding.protocolVersion(), 42);
    channel.writeOutbound(frame);
    ByteBuf forwarded = channel.readOutbound();
    try {
      assertEquals(id, VARINT.decode(forwarded));
      assertEquals(42, forwarded.readInt());
    } finally {
      forwarded.release();
    }
  }

  private void receive(String tag, byte[] payload) {
    ByteBuf frame = Unpooled.buffer();
    VARINT.encode(frame, PacketTypeRegistries.serverbound().idOf(binding.connectionState(), CUSTOM_PAYLOAD_IN, binding.protocolVersion()));
    VARINT_STRING.encode(frame, tag);
    forward(frame.writeBytes(payload));
  }

  private void forward(ByteBuf frame) {
    channel.writeInbound(frame);
    ByteBuf forwarded = channel.readInbound();
    try {
      assertSame(frame, forwarded);
    } finally {
      if (forwarded != null) {
        forwarded.release();
      }
    }
  }

  private void assertKicked(Language language) {
    assertKicked(language, MARLOW);
  }

  private void assertKicked(Language language, String mod) {
    channel.runPendingTasks();
    ByteBuf frame = channel.readOutbound();
    assertNotNull(frame);
    try {
      var packet = WirePackets.decodePacket(CLIENTBOUND, PLAY, binding.protocolVersion(), frame);
      var disconnect = assertInstanceOf(DisconnectPacket.class, packet);
      assertEquals(ChatComponent.legacy(language.text(KICK_REASON, mod)).json(), disconnect.reason().json());
    } finally {
      frame.release();
    }
    assertFalse(channel.isActive());
    assertNull(channel.readOutbound());
  }

  private void advanceSeconds(int seconds) {
    channel.advanceTimeBy(seconds, TimeUnit.SECONDS);
    channel.runScheduledPendingTasks();
  }

  private void assertWarning(Language language) {
    assertWarning(language, MARLOW);
  }

  private void assertWarning(Language language, String mod) {
    advanceSeconds(1);
    ByteBuf frame = channel.readOutbound();
    assertNotNull(frame);
    try {
      var packet = WirePackets.decodePacket(CLIENTBOUND, PLAY, binding.protocolVersion(), frame);
      var chat = assertInstanceOf(OutboundChat.class, packet);
      assertEquals(OutboundChat.Channel.SYSTEM, chat.channel());
      assertEquals(ChatComponent.legacy(language.text(DISABLED, mod)).json(), chat.message().json());
    } finally {
      frame.release();
    }
  }

  private void assertJoinRequests() {
    Set<String> expected = switch (binding.protocolVersion()) {
      case 754 -> Set.of(OPT_OUT, G1AX, FAST_CRYSTAL);
      case 759 -> Set.of(OPT_OUT, G1AX, FAST_CRYSTAL, "clientsidedcrystals:mod_disable");
      case 768 -> Set.of(G1AX, LINXFAX, FAST_CRYSTAL, OPTIPLUS, DONUT);
      case 769 -> Set.of(G1AX, LINXFAX, FAST_CRYSTAL, OPTIPLUS, DONUT, FLECKY);
      case 776, 777 -> Set.of(OPT_OUT, G1AX, LINXFAX, FAST_CRYSTAL, OPTIPLUS, DONUT, FLECKY, SHIKARU_LEGACY);
      default -> throw new AssertionError(binding.protocolVersion());
    };
    Set<String> actual = new HashSet<>();
    for (int i = 0; i < expected.size(); i++) {
      assertTrue(actual.add(readPayload(new byte[0])), "Duplicate opt-out");
    }
    assertEquals(expected, actual);
  }

  private void assertPayload(String tag, byte... data) {
    assertEquals(tag, readPayload(data));
  }

  private String readPayload(byte[] data) {
    ByteBuf frame = channel.readOutbound();
    assertNotNull(frame);
    try {
      assertEquals(PacketTypeRegistries.clientbound().idOf(PLAY, CUSTOM_PAYLOAD_OUT, binding.protocolVersion()), VARINT.decode(frame));
      String tag = VARINT_STRING.decode(frame);
      byte[] payload = new byte[frame.readableBytes()];
      frame.readBytes(payload);
      assertArrayEquals(data, payload, tag);
      return tag;
    } finally {
      frame.release();
    }
  }

  private void setBindingField(String name, Object value) throws ReflectiveOperationException {
    var field = Binding.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(binding, value);
  }
}
