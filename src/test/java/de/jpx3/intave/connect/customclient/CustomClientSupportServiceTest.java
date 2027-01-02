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

package de.jpx3.intave.connect.customclient;

import com.google.gson.JsonParser;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.connection.JoinGameFixture;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MetadataBundle;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.function.Consumer;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.ConnectionState.CONFIGURATION;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Client.CUSTOM_PAYLOAD_IN;
import static de.jpx3.intave.packet.contract.PacketType.Server.CUSTOM_PAYLOAD_OUT;
import static de.jpx3.intave.packet.contract.PacketType.Server.LOGIN;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

final class CustomClientSupportServiceTest {
  private static final String LABYMOD_CHANNEL = "labymod3:main";
  private static final String CLIENT_INFO = "{\"version\":\"3.9.62\"}";
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private EmbeddedChannel channel;
  private Binding binding;
  private MetadataBundle metadata;
  private CustomClientSupportConfig config;
  private String kickReason;

  @BeforeEach
  void setUp() throws Exception {
    connect(777);
    linker.linkSubscriptionsIn(new CustomClientSupportService(new ConfigSection()));
  }

  private void connect(int protocol) throws Exception {
    channel = new EmbeddedChannel();
    channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    binding = Binding.bind(channel);
    User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "hasPlayer" -> true;
        case "binding" -> binding;
        case "protocolVersion" -> binding.protocolVersion();
        case "meta" -> metadata;
        case "setCustomClientSupport" -> config = (CustomClientSupportConfig) args[0];
        case "kick" -> kickReason = (String) args[0];
        default -> throw new AssertionError(method);
      });
    metadata = new MetadataBundle(null, user);
    metadata.connection().lastCCCInfoMessageSent = Long.MAX_VALUE;
    setBindingField("user", user);
    setBindingField("connectionState", PLAY);
    setBindingField("protocolVersion", protocol);
  }

  @AfterEach
  void tearDown() {
    linker.disable();
    disconnect();
  }

  private void disconnect() {
    binding.close();
    channel.finishAndReleaseAll();
  }

  @Test
  void requestsBothRestrictionsByDefaultOnMinecraft18() throws Exception {
    setBindingField("protocolVersion", 47);
    join();
    assertBadlionBlockHitRestriction();
    assertNull(channel.readOutbound());
    receive(LABYMOD_CHANNEL, "INFO", CLIENT_INFO);
    assertPayload(LABYMOD_CHANNEL, "PERMISSIONS", "{\"BLOCKBUILD\":false}");
    assertNull(channel.readOutbound());
  }

  @Test
  void leavesClientSettingsAloneWhenBothRestrictionsAreDisabled() throws Exception {
    configure("compatibility:\n  disable-labymod-blockbuild: false\n  disable-badlion-blockhit: false\n");
    setBindingField("protocolVersion", 47);
    join();
    receive(LABYMOD_CHANNEL, "INFO", CLIENT_INFO);
    assertNull(channel.readOutbound());
    assertNull(config);
    assertNull(kickReason);
  }

  @Test
  void restrictsOnlyBadlionBlockHitAfterJoiningOnMinecraft18() throws Exception {
    configure("compatibility:\n  disable-labymod-blockbuild: false\n");
    for (int protocol : new int[]{5, 107, 777}) {
      setBindingField("protocolVersion", protocol);
      join();
      assertNull(channel.readOutbound());
    }

    setBindingField("protocolVersion", 47);
    join();
    assertBadlionBlockHitRestriction();
    receive(LABYMOD_CHANNEL, "INFO", CLIENT_INFO);
    assertNull(channel.readOutbound());

    disconnect();
    connect(47);
    join();
    assertBadlionBlockHitRestriction();
    assertNull(channel.readOutbound());
  }

  @Test
  void sendsOnlyTheBlockbuildPermissionOncePerConnection() throws Exception {
    configure("compatibility:\n  disable-badlion-blockhit: false\n");
    setBindingField("protocolVersion", 47);
    join();
    receive("LMC", "INFO", CLIENT_INFO);
    assertNull(channel.readOutbound());
    String info = "{\"version\":\"3.9.62\",\"mods\":[{\"name\":\"" + "a".repeat(150) + "\"}]}";
    receive(LABYMOD_CHANNEL, "INFO", info);
    assertPayload(LABYMOD_CHANNEL, "PERMISSIONS", "{\"BLOCKBUILD\":false}");
    receive(LABYMOD_CHANNEL, "INFO", CLIENT_INFO);
    receive("LMC", "INFO", CLIENT_INFO);
    assertNull(channel.readOutbound());
    assertNull(config);
    assertNull(kickReason);

    receive("intave", "clientconfig", "{\"legacySneakHeight\":true}");
    assertTrue(config.isLegacySneakHeight());
    assertAcknowledgement("minecraft:intave");
    assertAcknowledgement("intave:customclient");
    assertNull(channel.readOutbound());
  }

  @Test
  void sendsThePermissionAgainAfterReconnecting() throws Exception {
    setBindingField("protocolVersion", 47);
    receive(LABYMOD_CHANNEL, "INFO", CLIENT_INFO);
    assertPayload(LABYMOD_CHANNEL, "PERMISSIONS", "{\"BLOCKBUILD\":false}");
    disconnect();

    connect(47);
    receive(LABYMOD_CHANNEL, "INFO", CLIENT_INFO);
    assertPayload(LABYMOD_CHANNEL, "PERMISSIONS", "{\"BLOCKBUILD\":false}");
    assertNull(channel.readOutbound());
  }

  @Test
  void ignoresOtherProtocolsAndMalformedOrUnrelatedLabyModMessages() throws Exception {
    receive(LABYMOD_CHANNEL, "INFO", CLIENT_INFO);
    setBindingField("protocolVersion", 47);
    receive("other:main", "INFO", CLIENT_INFO);
    receive(LABYMOD_CHANNEL, "clientconfig", "{}");
    receive(LABYMOD_CHANNEL, "INFO", null);
    receive(LABYMOD_CHANNEL, "INFO", "");
    receive(LABYMOD_CHANNEL, frame -> frame.writeByte(0x80));
    receive(LABYMOD_CHANNEL, frame -> {
      VARINT_STRING.encode(frame, "INFO");
      VARINT.encode(frame, 1000);
      frame.writeByte('{');
    });
    assertNull(config);
    assertNull(kickReason);
    assertNull(channel.readOutbound());

    receive(LABYMOD_CHANNEL, "INFO", CLIENT_INFO);
    assertPayload(LABYMOD_CHANNEL, "PERMISSIONS", "{\"BLOCKBUILD\":false}");
    assertNull(channel.readOutbound());
  }

  private void configure(String yaml) {
    linker.disable();
    linker.linkSubscriptionsIn(new CustomClientSupportService(ConfigSection.parse(yaml)));
  }

  @Test
  void appliesLegacyAndNamespacedConfigsAndRepliesOnBothChannels() throws Exception {
    for (int protocol : new int[]{47, 393, 777}) {
      setBindingField("protocolVersion", protocol);
      String tag = protocol == 47 ? "InTaVe" : "minecraft:intave";
      boolean legacySneakHeight = protocol == 47;
      receive(tag, "ClientConfig", "{\"legacySneakHeight\":" + legacySneakHeight + "}");
      assertNotNull(config);
      assertEquals(legacySneakHeight, config.isLegacySneakHeight());
      assertAcknowledgement("minecraft:intave");
      assertAcknowledgement("intave:customclient");
      assertNull(channel.readOutbound());
      assertNull(kickReason);
    }
  }

  @Test
  void ignoresOtherChannelsKeysAndConfigurationState() throws Exception {
    receive("unrelated:intave", "clientconfig", "{}");
    receive("intave:customclient", "clientconfig", "{}");
    receive("minecraft:intave", "unknown", null);
    setBindingField("connectionState", CONFIGURATION);
    receive("minecraft:intave", "clientconfig", "{}");
    assertNull(config);
    assertNull(kickReason);
    assertNull(channel.readOutbound());
  }

  @Test
  void malformedConfigKicksWithoutApplyingOrAcknowledging() {
    receive("minecraft:intave", "clientconfig", null);
    assertEquals("Invalid Intave client support payload packet", kickReason);
    kickReason = null;
    receive("minecraft:intave", "clientconfig", "[]");
    assertEquals("Invalid Intave client support payload packet", kickReason);
    assertNull(config);
    assertNull(channel.readOutbound());
  }

  private void join() {
    int protocol = binding.protocolVersion();
    int id = PacketTypeRegistries.clientbound().idOf(PLAY, LOGIN, protocol);
    ByteBuf frame = Unpooled.buffer();
    VARINT.encode(frame, id);
    JoinGameFixture.write(frame, protocol, 42);
    channel.writeOutbound(frame);
    ByteBuf forwarded = channel.readOutbound();
    assertNotNull(forwarded);
    try {
      assertEquals(id, VARINT.decode(forwarded));
      assertEquals(42, forwarded.readInt());
    } finally {
      forwarded.release();
    }
  }

  private void assertBadlionBlockHitRestriction() {
    ByteBuf frame = channel.readOutbound();
    assertNotNull(frame);
    try {
      assertEquals(PacketTypeRegistries.clientbound().idOf(PLAY, CUSTOM_PAYLOAD_OUT, 47), VARINT.decode(frame));
      assertEquals("badlion:modapi", VARINT_STRING.decode(frame));
      assertEquals(JsonParser.parseString("""
        {"modsDisallowed":{"Animations":{
          "disabled":false,
          "extra_data":{"blockHit":{"disabled":true}}
        }}}
        """), JsonParser.parseString(frame.toString(UTF_8)));
    } finally {
      frame.release();
    }
  }

  private void receive(String tag, String key, String content) {
    receive(tag, frame -> {
      VARINT_STRING.encode(frame, key);
      if (content != null) {
        VARINT_STRING.encode(frame, content);
      }
    });
  }

  private void receive(String tag, Consumer<ByteBuf> payload) {
    ConnectionState state = binding.connectionState();
    ByteBuf frame = Unpooled.buffer();
    VARINT.encode(frame, PacketTypeRegistries.serverbound().idOf(state, CUSTOM_PAYLOAD_IN, binding.protocolVersion()));
    VARINT_STRING.encode(frame, tag);
    payload.accept(frame);
    channel.writeInbound(frame);
    ByteBuf forwarded = channel.readInbound();
    try {
      assertSame(frame, forwarded, "A read-only subscription must forward the original frame");
    } finally {
      if (forwarded != null) {
        forwarded.release();
      }
    }
  }

  private void assertAcknowledgement(String tag) {
    assertPayload(tag, "clientconfig", "received");
  }

  private void assertPayload(String tag, String key, String content) {
    ByteBuf frame = channel.readOutbound();
    assertNotNull(frame);
    try {
      assertEquals(PacketTypeRegistries.clientbound().idOf(PLAY, CUSTOM_PAYLOAD_OUT, binding.protocolVersion()), VARINT.decode(frame));
      assertEquals(tag, VARINT_STRING.decode(frame));
      assertEquals(key, VARINT_STRING.decode(frame));
      assertEquals(content, VARINT_STRING.decode(frame));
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
