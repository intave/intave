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

package de.jpx3.intave.module.actionbar;

import com.google.gson.JsonPrimitive;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.StringTag;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.ActionBarDisplay;
import de.jpx3.intave.packet.contract.immutable.OutboundChat;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.user.User;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.channel.local.LocalAddress;
import io.netty.channel.local.LocalServerChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.TRUSTED_TAG;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

final class ActionBarDisplayerTest {
  private static final UUID TARGET = new UUID(7, 8);
  private static final String JSON = "{\"text\":\"message\",\"color\":\"red\",\"bold\":true}";
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private final ActionBarDisplayer displayer = new ActionBarDisplayer();
  private volatile UUID target;
  private Binding binding;
  private final User receiver = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
    (proxy, method, args) -> switch (method.getName()) {
      case "hasPlayer" -> true;
      case "actionTarget" -> target;
      case "binding" -> binding;
      default -> throw new AssertionError(method);
    });

  @BeforeEach void link() { linker.linkSubscriptionsIn(displayer); }
  @AfterEach void unlink() { linker.disable(); }

  @Test
  void onlyGameInfoChatIsSuppressedOnLegacyClients() {
    for (int protocol : PacketTypeRegistries.clientbound().supportedProtocolVersions()) {
      if (protocol >= 759) continue;
      if (protocol == 5) {
        assertDelivery(protocol, CHAT_OUT, false, out -> VARINT_STRING.encode(out, JSON));
        continue;
      }
      for (int position : new int[]{0, 1, 2}) {
        assertDelivery(protocol, CHAT_OUT, position == 2, out -> {
          VARINT_STRING.encode(out, JSON);
          out.writeByte(position);
          if (protocol >= 735) out.writeLong(123).writeLong(456);
        });
      }
    }
  }

  @Test
  void titleActionsOnlySuppressTheActionBarVariant() {
    for (int protocol : new int[]{47, 210, 315, 754}) {
      int times = protocol < 315 ? 2 : 3;
      for (int action = 0; action <= times + 2; action++) {
        int id = action;
        assertDelivery(protocol, TITLE, protocol >= 315 && id == 2, out -> {
          VARINT.encode(out, id);
          if (id < times) VARINT_STRING.encode(out, JSON);
          if (id == times) out.writeInt(10).writeInt(70).writeInt(20);
        });
      }
    }
  }

  @Test
  void modernClientsSuppressDedicatedActionBarsAndSystemOverlays() {
    for (int protocol : PacketTypeRegistries.clientbound().supportedProtocolVersions()) {
      if (protocol >= 755) assertDelivery(protocol, SET_ACTION_BAR_TEXT, true, out -> component(out, protocol));
      if (protocol < 759) continue;
      var signedChat = WirePackets.createPlayPacket(CHAT_OUT, protocol);
      assertFalse(signedChat instanceof ActionBarDisplay);
      target = TARGET;
      assertEquals(1, PacketEventBus.dispatch(new PacketSendEvent(receiver, signedChat)).size());
      for (boolean overlay : new boolean[]{false, true}) {
        assertDelivery(protocol, SYSTEM_CHAT, overlay, out -> {
          component(out, protocol);
          if (protocol == 759) VARINT.encode(out, overlay ? 2 : 1);
          else out.writeBoolean(overlay);
        });
      }
    }
  }

  private static void component(ByteBuf out, int protocol) {
    if (protocol < 765) {
      VARINT_STRING.encode(out, JSON);
    } else {
      var tag = new CompoundTag();
      tag.put("text", new StringTag("message"));
      tag.put("color", new StringTag("red"));
      TRUSTED_TAG.encode(out, tag);
    }
  }

  private void assertDelivery(int protocol, Server type, boolean overlay, Consumer<ByteBuf> payload) {
    var packet = (Packet & ActionBarDisplay) roundTrip(CLIENTBOUND, type, protocol, payload);
    assertEquals(overlay, packet.isActionBar());
    target = TARGET;
    assertEquals(overlay, PacketEventBus.dispatch(new PacketSendEvent(receiver, packet)).isEmpty(), type + " " + protocol);
    target = null;
    assertEquals(1, PacketEventBus.dispatch(new PacketSendEvent(receiver, packet)).size());
  }

  @Test
  void ownRecordBarReachesTheSubscribedClientAndQueuedUpdatesExpire() throws Exception {
    String text = "§aHistory §7| \"A\" \\ P";
    var loop = new DefaultEventLoop();
    var channel = new LocalServerChannel();
    var writes = new LinkedBlockingQueue<byte[]>();
    try {
      channel.pipeline().addLast("capture", new ChannelOutboundHandlerAdapter() {
        @Override public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
          ByteBuf bytes = (ByteBuf) message;
          try {
            writes.add(ByteBufUtil.getBytes(bytes));
          } finally {
            bytes.release();
          }
          promise.setSuccess();
        }
      });
      channel.pipeline().addLast("via-decoder", new ChannelInboundHandlerAdapter());
      channel.pipeline().addLast("via-encoder", new ChannelOutboundHandlerAdapter());
      loop.register(channel).sync();
      channel.bind(LocalAddress.ANY).sync();
      try (Binding connection = Binding.bind(channel)) {
        binding = connection;
        setBindingField("user", receiver);
        setBindingField("connectionState", PLAY);
        setBindingField("protocolVersion", 5);
        target = TARGET;
        displayer.sendDisplay(receiver, TARGET, text);
        loop.submit(() -> assertTrue(writes.isEmpty())).sync();
        for (int protocol : new int[]{47, 754, 755, 764, 765, 776}) {
          setBindingField("protocolVersion", protocol);
          target = TARGET;
          displayer.sendDisplay(receiver, TARGET, text);
          byte[] frame = writes.poll(5, SECONDS);
          assertNotNull(frame);
          ByteBuf bytes = Unpooled.wrappedBuffer(frame);
          try {
            Server type = protocol < 755 ? CHAT_OUT : SET_ACTION_BAR_TEXT;
            assertEquals(PacketTypeRegistries.clientbound().idOf(PLAY, type, protocol), VARINT.decode(bytes.duplicate()));
            OutboundChat sent = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, bytes);
            assertEquals(new JsonPrimitive(text).toString(), sent.lineJson(0));
            assertTrue(sent.isActionBar());
          } finally {
            bytes.release();
          }
          channel.writeAndFlush(Unpooled.wrappedBuffer(frame)).sync();
          assertTrue(writes.isEmpty());
          target = null;
          channel.writeAndFlush(Unpooled.wrappedBuffer(frame)).sync();
          assertArrayEquals(frame, writes.poll());
        }

        target = TARGET;
        loop.submit(() -> {
          displayer.sendDisplay(receiver, TARGET, text);
          assertNotNull(writes.poll(), "An on-loop send should write inline");
          // Keep the loop busy until the other thread has queued its send.
          CompletableFuture.runAsync(() -> displayer.sendDisplay(receiver, TARGET, text)).get(5, SECONDS);
          target = null;
          return null;
        }).sync();
        loop.submit(() -> assertTrue(writes.isEmpty())).sync();
        target = TARGET;
        setBindingField("connectionState", ConnectionState.CONFIGURATION);
        displayer.sendDisplay(receiver, TARGET, text);
        loop.submit(() -> assertTrue(writes.isEmpty())).sync();
      }
    } finally {
      channel.close().sync();
      loop.shutdownGracefully(0, 5, SECONDS).sync();
    }
  }

  private void setBindingField(String name, Object value) throws ReflectiveOperationException {
    var field = Binding.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(binding, value);
  }
}
