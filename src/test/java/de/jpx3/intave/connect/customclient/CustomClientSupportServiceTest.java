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

import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.injection.Binding;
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

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.ConnectionState.CONFIGURATION;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Client.CUSTOM_PAYLOAD_IN;
import static de.jpx3.intave.packet.contract.PacketType.Server.CUSTOM_PAYLOAD_OUT;
import static org.junit.jupiter.api.Assertions.*;

final class CustomClientSupportServiceTest {
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private final EmbeddedChannel channel = new EmbeddedChannel();
  private Binding binding;
  private MetadataBundle metadata;
  private CustomClientSupportConfig config;
  private String kickReason;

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
        case "setCustomClientSupport" -> config = (CustomClientSupportConfig) args[0];
        case "kick" -> kickReason = (String) args[0];
        default -> throw new AssertionError(method);
      });
    metadata = new MetadataBundle(null, user);
    metadata.connection().lastCCCInfoMessageSent = Long.MAX_VALUE;
    setBindingField("user", user);
    setBindingField("connectionState", PLAY);
    setBindingField("protocolVersion", 777);
    linker.linkSubscriptionsIn(new CustomClientSupportService(null));
  }

  @AfterEach
  void disconnect() {
    linker.disable();
    binding.close();
    channel.finishAndReleaseAll();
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

  private void receive(String tag, String key, String content) {
    ConnectionState state = binding.connectionState();
    ByteBuf frame = Unpooled.buffer();
    VARINT.encode(frame, PacketTypeRegistries.serverbound().idOf(state, CUSTOM_PAYLOAD_IN, binding.protocolVersion()));
    VARINT_STRING.encode(frame, tag);
    VARINT_STRING.encode(frame, key);
    if (content != null) VARINT_STRING.encode(frame, content);
    channel.writeInbound(frame);
    ByteBuf forwarded = channel.readInbound();
    try {
      assertSame(frame, forwarded, "A read-only subscription must forward the original frame");
    } finally {
      if (forwarded != null) forwarded.release();
    }
  }

  private void assertAcknowledgement(String tag) {
    ByteBuf frame = channel.readOutbound();
    assertNotNull(frame);
    try {
      assertEquals(PacketTypeRegistries.clientbound().idOf(PLAY, CUSTOM_PAYLOAD_OUT, binding.protocolVersion()), VARINT.decode(frame));
      assertEquals(tag, VARINT_STRING.decode(frame));
      assertEquals("clientconfig", VARINT_STRING.decode(frame));
      assertEquals("received", VARINT_STRING.decode(frame));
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
