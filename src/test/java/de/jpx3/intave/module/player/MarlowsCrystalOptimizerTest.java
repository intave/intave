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

import de.jpx3.intave.config.SimpleToAdvancedConfigConverter;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.contract.immutable.DisconnectPacket;
import de.jpx3.intave.packet.contract.immutable.OutboundChat;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.JoinGameFixture;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.resource.Resource;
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
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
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

final class MarlowsCrystalOptimizerTest {
  private static final String OPT_OUT = "marlowcrystal:opt_out";
  private static final String ACK = "marlowcrystal:opt_out_ack";
  private static final String VERSION = "marlowcrystal:version";
  private static final String DISABLED = "notice.marlowsCrystalOptimizer";
  private static final String KICK_REASON = "kick.marlowsCrystalOptimizer";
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
    linker.linkSubscriptionsIn(new MarlowsCrystalOptimizer());
  }

  @AfterEach
  void close() {
    linker.disable();
    binding.close();
    channel.finishAndReleaseAll();
  }

  @Test
  void sendsExactlyOneEmptyOptOutAfterJoinEvenWithoutRegistration() {
    join();
    assertOptOut();
    join();
    advanceSeconds(10);
    assertTrue(channel.isActive());
    assertNull(channel.readOutbound());
  }

  @Test
  void skipsThePendingWarningIfThePlayerDisconnected() {
    join();
    assertOptOut();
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
    assertOptOut();
    assertNull(channel.readOutbound());
    receive(ACK, new byte[0]);
    assertWarning(Language.GERMAN);
    assertNull(channel.readOutbound());
  }

  @Test
  void sendsTheWarningAsSystemChatOnPre119Protocols() throws Exception {
    setBindingField("protocolVersion", 754);
    join();
    assertOptOut();
    receive("minecraft:register", OPT_OUT.getBytes(UTF_8));
    receive(ACK, new byte[0]);
    assertWarning(Language.GERMAN);
    assertNull(channel.readOutbound());
  }

  @Test
  void legacyAnnouncementDisconnectsWithoutWaitingForAnAcknowledgement() {
    join();
    assertOptOut();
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
    assertOptOut();
    receive(VERSION, new byte[]{2, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
    assertNull(channel.readOutbound());
    receive(ACK, new byte[0]);
    assertWarning(Language.GERMAN);
    assertNull(channel.readOutbound());
  }

  @Test
  void ignoresUnrelatedAndMalformedReportsThenAcceptsTheAcknowledgement() {
    join();
    assertOptOut();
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
    assertOptOut();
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
    assertOptOut();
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
    receive(ACK, new byte[0]);
    advanceSeconds(10);
    assertTrue(channel.isActive());
    assertNull(channel.readOutbound());
  }

  @Test
  void kicksAffectedBuildsWithoutSendingTheUnsafeOptOut() throws Exception {
    setBindingField("protocolVersion", 769);
    join();
    receive("minecraft:register", OPT_OUT.getBytes(UTF_8));
    assertNull(channel.readOutbound());
    receive(VERSION, new byte[]{1, 1, 0, 0});
    assertKicked(Language.GERMAN);
  }

  @Test
  void requiresTheFixedVersionAfterRegistrationOnAffectedProtocols() throws Exception {
    setBindingField("protocolVersion", 768);
    join();
    receive("minecraft:register", OPT_OUT.getBytes(UTF_8));
    advanceSeconds(5);
    assertKicked(Language.GERMAN);
  }

  @Test
  void fixedBuildGetsAFullResponseWindowAfterTheVersionArrives() throws Exception {
    setBindingField("protocolVersion", 769);
    join();
    receive("minecraft:register", OPT_OUT.getBytes(UTF_8));
    advanceSeconds(4);
    assertNull(channel.readOutbound());
    receive(VERSION, new byte[]{2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
    assertOptOut();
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
    assertOptOut();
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
    assertOptOut();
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
  void simpleConfigCanDisableTheDefaultOptOut() {
    var simple = Resources.memoryResource();
    simple.write(Resources.resourceFromJar("config.yml"));
    assertTrue(convertedOptOut(simple));
    simple.write("disable-marlows-crystal-optimizer: false\n");
    assertFalse(convertedOptOut(simple));
  }

  private boolean convertedOptOut(Resource simple) {
    var advanced = Resources.memoryResource();
    advanced.write(Resources.resourceFromJar("advanced.yml"));
    new SimpleToAdvancedConfigConverter(simple, advanced, Resources.resourceFromJar("ctvs.mx")).convert();
    var config = YamlConfiguration.loadConfiguration(new InputStreamReader(advanced.read(), UTF_8));
    return config.getBoolean("compatibility.disable-marlows-crystal-optimizer");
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
    channel.runPendingTasks();
    ByteBuf frame = channel.readOutbound();
    assertNotNull(frame);
    try {
      var packet = WirePackets.decodePacket(CLIENTBOUND, PLAY, binding.protocolVersion(), frame);
      var disconnect = assertInstanceOf(DisconnectPacket.class, packet);
      assertEquals(ChatComponent.legacy(language.text(KICK_REASON)).json(), disconnect.reason().json());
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
    advanceSeconds(1);
    ByteBuf frame = channel.readOutbound();
    assertNotNull(frame);
    try {
      var packet = WirePackets.decodePacket(CLIENTBOUND, PLAY, binding.protocolVersion(), frame);
      var chat = assertInstanceOf(OutboundChat.class, packet);
      assertEquals(OutboundChat.Channel.SYSTEM, chat.channel());
      assertEquals(ChatComponent.legacy(language.text(DISABLED)).json(), chat.message().json());
    } finally {
      frame.release();
    }
  }

  private void assertOptOut() {
    ByteBuf frame = channel.readOutbound();
    assertNotNull(frame);
    try {
      assertEquals(PacketTypeRegistries.clientbound().idOf(PLAY, CUSTOM_PAYLOAD_OUT, binding.protocolVersion()), VARINT.decode(frame));
      assertEquals(OPT_OUT, VARINT_STRING.decode(frame));
      assertFalse(frame.isReadable());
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
