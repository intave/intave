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

package de.jpx3.intave.packet.injection;

import com.google.gson.JsonParser;
import com.viaversion.nbt.tag.StringTag;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.PingPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableExplosionPacket;
import de.jpx3.intave.packet.contract.mutable.MutableHandshakePacket;
import de.jpx3.intave.packet.contract.mutable.MutableHeldItemSlot;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.event.PacketSubscription;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.BundleDelimiterWirePacket;
import de.jpx3.intave.packet.wire.connection.PingWirePacket;
import de.jpx3.intave.packet.wire.item.HeldItemSlotWirePacket;
import de.jpx3.intave.packet.wire.window.TransactionWirePacket;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.registry.PacketTypeRegistry;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.User;
import io.netty.buffer.*;
import io.netty.channel.*;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.channel.local.LocalAddress;
import io.netty.channel.local.LocalServerChannel;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.MessageToByteEncoder;
import io.netty.handler.codec.MessageToMessageDecoder;
import io.netty.handler.codec.MessageToMessageEncoder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.zip.Deflater;

import static de.jpx3.intave.packet.wire.WirePacketTestSupport.entityVelocity;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

final class BindingTest {
  private static final String RECEIVER = "intave-decoder";
  private static final String SENDER = "intave-encoder";
  private static final Packet DELIMITER = new BundleDelimiterWirePacket();
  private final ByteArrayOutputStream errors = new ByteArrayOutputStream();
  private PrintStream originalError;
  private PrintStream capturedError;
  private AtomicReference<Map<PacketType.Client, PacketSubscription[]>> clientSubscriptions;
  private Map<PacketType.Client, PacketSubscription[]> savedClientSubscriptions;

  @Test
  void numbersIncomingPacketsPerConnectionIncludingCancelledFrames() {
    EmbeddedChannel first = channelWithViaCodecs();
    EmbeddedChannel second = channelWithViaCodecs();
    PacketType.Client type = PacketType.Client.HELD_ITEM_SLOT_IN;
    List<Long> numbers = new ArrayList<>();
    PacketSubscription listener = PacketSubscription.mutable((event, cancellation) -> {
      numbers.add(((PacketReceiveEvent) event).incomingPacketNumber());
      cancellation.setCancelled(((MutableHeldItemSlot) event.packet()).slot() == 1);
    });
    try (Binding firstBinding = bindAndPlay(first, 47); Binding secondBinding = bindAndPlay(second, 47)) {
      PacketEventBus.addListener(listener, type);
      // Each connection has already received its handshake.
      assertFalse(first.writeInbound(heldSlot(47, 1)));
      receive(second, heldSlot(47, 2));
      firstBinding.sendServerboundPacketSilently(new HeldItemSlotWirePacket(3));
      assertHeldSlot(first, 47, 3);
      receive(first, heldSlot(47, 4));
      assertEquals(List.of(2L, 2L, 3L), numbers);
      assertTraffic(firstBinding, type, 2, 6);
      assertTraffic(secondBinding, type, 1, 3);
    } finally {
      PacketEventBus.removeListener(listener);
      first.finishAndReleaseAll();
      second.finishAndReleaseAll();
    }
  }

  @Test
  void forwardsUnsubscribedPayloadsInBothDirectionsAfterListenerRemoval() {
    int protocol = 777;
    PacketType.Client inbound = PacketType.Client.KEEP_ALIVE_IN;
    PacketType.Server outbound = PacketType.Server.KEEP_ALIVE_OUT;
    List<PacketType> observed = new ArrayList<>();
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, protocol)) {
      PacketSubscription listener = PacketSubscription.of(event -> observed.add(event.packet().type()));
      PacketEventBus.addListener(listener, inbound);
      PacketEventBus.addListener(listener, outbound);
      try {
        receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY, inbound, protocol).writeLong(1));
        send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.PLAY, outbound, protocol).writeLong(2));
        assertEquals(List.of(inbound, outbound), observed);
      } finally {
        PacketEventBus.removeListener(listener);
      }

      // Only the IDs are present. Either keep-alive codec would need another eight bytes.
      ByteBuf incoming = packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY, inbound, protocol);
      int incomingIdBytes = incoming.readableBytes();
      assertTrue(channel.writeInbound(incoming));
      ByteBuf forwarded = channel.readInbound();
      try {
        assertSame(incoming, forwarded);
        assertEquals(incomingIdBytes, forwarded.readableBytes());
      } finally {
        forwarded.release();
      }
      ByteBuf outgoing = packet(PacketTypeRegistries.clientbound(), ConnectionState.PLAY, outbound, protocol);
      int outgoingIdBytes = outgoing.readableBytes();
      assertTrue(channel.writeOutbound(outgoing));
      forwarded = channel.readOutbound();
      try {
        assertSame(outgoing, forwarded);
        assertEquals(outgoingIdBytes, forwarded.readableBytes());
      } finally {
        forwarded.release();
      }
      assertTraffic(binding, inbound, 2, incomingIdBytes * 2L + Long.BYTES);
      assertTraffic(binding, outbound, 2, outgoingIdBytes * 2L + Long.BYTES);
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void countsRegistryTypesWithoutWireCodecsUsingTheReadableFrameLength() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, 777)) {
      var type = PacketType.Server.CLEAR_DIALOG;
      int id = PacketTypeRegistries.clientbound().idOf(ConnectionState.PLAY, type, 777);
      assertTrue(id >= 128);
      assertFalse(WirePackets.packetIdKnown(PacketDirection.CLIENTBOUND, ConnectionState.PLAY, id, 777));
      ByteBuf frame = Unpooled.buffer().writeByte(0);
      frame.readByte();
      ByteBufStreamCodecs.VARINT.encode(frame, id);
      send(channel, frame);
      assertTraffic(binding, type, 1, 2);
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void serverboundSendsHonorReceiveListenersAndSilentSendsBypassThem() {
    EmbeddedChannel channel = channelWithViaCodecs();
    List<Integer> observed = new ArrayList<>();
    PacketSubscription listener = PacketSubscription.mutable((event, cancellation) -> {
      MutableHeldItemSlot packet = (MutableHeldItemSlot) event.packet();
      observed.add(packet.slot());
      if (packet.slot() == 1) {
        cancellation.setCancelled(true);
      } else {
        packet.setSlot(7);
      }
    });
    try (Binding binding = bindAndPlay(channel, 47)) {
      PacketEventBus.addListener(listener, PacketType.Client.HELD_ITEM_SLOT_IN);
      channel.pipeline().addBefore("via-decoder", "decompress", decompressor());

      binding.sendServerboundPacket(new HeldItemSlotWirePacket(1));
      assertNull(channel.readInbound());
      binding.sendServerboundPacket(new HeldItemSlotWirePacket(2));
      assertHeldSlot(channel, 47, 7);
      binding.sendServerboundPacketSilently(new HeldItemSlotWirePacket(1));
      assertHeldSlot(channel, 47, 1);
      assertEquals(List.of(1, 2), observed);
    } finally {
      PacketEventBus.removeListener(listener);
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void serverboundSendRequiresPlayAndRejectsClientboundPackets() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndHandshake(channel, 47)) {
      var slot = new HeldItemSlotWirePacket(3);
      assertThrows(IllegalStateException.class, () -> binding.sendServerboundPacket(slot));
      send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.LOGIN, PacketType.Server.SUCCESS, 47));
      assertThrows(IllegalArgumentException.class, () -> binding.sendServerboundPacket(ping(1)));
      binding.close();
      binding.sendServerboundPacket(slot);
      assertNull(channel.readInbound());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void releasesTheServerboundBufferWhenTheDecoderIsMissing() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, 47)) {
      Receiver receiver = channel.pipeline().get(Receiver.class);
      channel.pipeline().remove("via-decoder");
      ByteBuf frame = heldSlot(47, 3);
      assertThrows(IllegalStateException.class, () -> receiver.receive(channel.pipeline(), frame, false));
      assertEquals(0, frame.refCnt());
      assertNull(channel.readInbound());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void inboundReplaySnapshotsThePacketAndResumesAtTheDecoderOnlyOnce() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, 769)) {
      PacketType.Client type = PacketType.Client.HELD_ITEM_SLOT_IN;
      var slot = (Packet & MutableHeldItemSlot) WirePackets.createPlayPacket(type, 769);
      slot.setSlot(3);
      Runnable replay = binding.replayTaskFor(slot);
      slot.setSlot(6);
      channel.pipeline().addBefore("via-decoder", "decompress", decompressor());
      List<Integer> observed = new ArrayList<>();
      PacketSubscription listener = PacketEventBus.addListener(
        event -> observed.add(((MutableHeldItemSlot) event.packet()).slot()), type);
      try {
        replay.run();
        replay.run();
        assertImmediatelyBefore(channel, RECEIVER, "via-decoder");
        assertHeldSlot(channel, 769, 3);
        assertTrue(observed.isEmpty());
        assertTrue(channel.writeInbound(compressionEnvelope(heldSlot(769, 6))));
        assertHeldSlot(channel, 769, 6);
        assertEquals(List.of(6), observed);
      } finally {
        PacketEventBus.removeListener(listener);
      }

      Runnable stale = binding.replayTaskFor(slot);
      send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.PLAY,
        PacketType.Server.START_CONFIGURATION, 769));
      receive(channel, compressionEnvelope(packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY,
        PacketType.Client.CONFIGURATION_ACK, 769)));
      assertEquals(ConnectionState.CONFIGURATION, binding.connectionState());
      receive(channel, compressionEnvelope(packet(PacketTypeRegistries.serverbound(), ConnectionState.CONFIGURATION,
        PacketType.Client.FINISH_CONFIGURATION, 769)));
      assertEquals(ConnectionState.PLAY, binding.connectionState());
      stale.run();
      assertNull(channel.readInbound());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void bundlesQueuedPacketsAndOmitsEmptyGroupsAfterCancellation() {
    PacketSubscription listener = PacketSubscription.mutable((event, cancellation) -> {
      PacketSendEvent send = (PacketSendEvent) event;
      int id = ((PingPacket) send.packet()).id();
      send.requireInBundle();
      send.requireInBundle();
      if (id == 1 || id == 2) {
        send.addSendBefore(ping(11));
        send.addSendAfter(ping(12));
      }
      cancellation.setCancelled(id == 2 || id == 3);
    });
    PacketEventBus.addListener(listener, PacketType.Server.PING);
    PacketSubscription unexpectedDelimiter = PacketEventBus.addListener(event -> fail("Generated delimiters must bypass subscriptions"),
      PacketType.Server.BUNDLE_DELIMITER);
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, 762)) {
      assertTrue(binding.send(ping(1)).isSuccess());
      assertBundleOutput(channel, binding, DELIMITER, ping(11), ping(1), ping(12), DELIMITER);
      assertTrue(binding.send(ping(2)).isSuccess());
      assertBundleOutput(channel, binding, DELIMITER, ping(11), ping(12), DELIMITER);
      assertTrue(binding.send(ping(3)).isSuccess());
      assertNull(channel.readOutbound());
      assertTraffic(binding, PacketType.Server.PING, 5, 25);
      assertTraffic(binding, PacketType.Server.BUNDLE_DELIMITER, 4, 4);
    } finally {
      PacketEventBus.removeListener(listener);
      PacketEventBus.removeListener(unexpectedDelimiter);
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void reusesAnOpenBundleAcrossWritesOnTheSameConnectionOnly() {
    PacketSubscription listener = PacketEventBus.addListener(event -> ((PacketSendEvent) event).requireInBundle(), PacketType.Server.PING);
    EmbeddedChannel first = channelWithViaCodecs();
    EmbeddedChannel second = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(first, 773); Binding other = bindAndPlay(second, 773)) {
      ByteBuf serverDelimiter = packet(PacketTypeRegistries.clientbound(), ConnectionState.PLAY,
        PacketType.Server.BUNDLE_DELIMITER, 773);
      assertTrue(first.writeOutbound(serverDelimiter));
      assertTrue(binding.send(ping(1)).isSuccess());
      assertTrue(other.send(ping(2)).isSuccess());
      assertBundleOutput(second, other, DELIMITER, ping(2), DELIMITER);
      assertTrue(binding.sendSilently(DELIMITER).isSuccess());
      assertTrue(binding.send(ping(3)).isSuccess());
      assertBundleOutput(first, binding, DELIMITER, ping(1), DELIMITER, DELIMITER, ping(3), DELIMITER);
    } finally {
      PacketEventBus.removeListener(listener);
      first.finishAndReleaseAll();
      second.finishAndReleaseAll();
    }
  }

  @Test
  void observesServerDelimiterForwardedWhileRepairingSenderPlacement() {
    PacketSubscription listener = PacketEventBus.addListener(event -> ((PacketSendEvent) event).requireInBundle(), PacketType.Server.PING);
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, 773)) {
      channel.pipeline().addBefore("via-encoder", "passthrough", new ChannelOutboundHandlerAdapter());
      assertTrue(channel.writeOutbound(packet(PacketTypeRegistries.clientbound(), ConnectionState.PLAY,
        PacketType.Server.BUNDLE_DELIMITER, 773)));
      channel.runPendingTasks();
      assertTrue(binding.send(ping(1)).isSuccess());
      assertTrue(binding.sendSilently(DELIMITER).isSuccess());
      assertBundleOutput(channel, binding, DELIMITER, ping(1), DELIMITER);
      assertTraffic(binding, PacketType.Server.BUNDLE_DELIMITER, 2, 2);
    } finally {
      PacketEventBus.removeListener(listener);
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void ignoresBundleRequestsOnLegacyClientsAndOutsidePlay() {
    PacketSubscription listener = PacketEventBus.addListener(event -> ((PacketSendEvent) event).requireInBundle(), PacketType.Server.PING);
    EmbeddedChannel legacy = channelWithViaCodecs();
    EmbeddedChannel modern = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(legacy, 761); Binding configuring = bindAndHandshake(modern, 773)) {
      assertTrue(binding.send(ping(1)).isSuccess());
      assertBundleOutput(legacy, binding, ping(1));

      receive(modern, packet(PacketTypeRegistries.serverbound(), ConnectionState.LOGIN, PacketType.Client.LOGIN_ACK, 773));
      assertEquals(ConnectionState.CONFIGURATION, configuring.connectionState());
      assertTrue(modern.writeOutbound(packet(PacketTypeRegistries.clientbound(), ConnectionState.CONFIGURATION,
        PacketType.Server.PING, 773).writeInt(2)));
      assertBundleOutput(modern, configuring, ping(2));
    } finally {
      PacketEventBus.removeListener(listener);
      legacy.finishAndReleaseAll();
      modern.finishAndReleaseAll();
    }
  }

  @Test
  void encodingFailureWritesNoPartOfTheBundleAndTheNextSendCanBundle() {
    PacketSubscription listener = PacketEventBus.addListener(event -> {
      PacketSendEvent send = (PacketSendEvent) event;
      send.requireInBundle();
      if (((PingPacket) send.packet()).id() == 1) {
        // Use a velocity layout from before the protocol 773 format change.
        send.addSendAfter(WirePackets.createPlayPacket(PacketType.Server.ENTITY_VELOCITY, 47));
      }
    }, PacketType.Server.PING);
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, 773)) {
      ByteBuf original = packet(PacketTypeRegistries.clientbound(), ConnectionState.PLAY, PacketType.Server.PING, 773).writeInt(1);
      assertInstanceOf(IllegalArgumentException.class, channel.writeAndFlush(original).cause());
      assertEquals(0, original.refCnt());
      assertNull(channel.readOutbound());
      assertTrue(binding.send(ping(2)).isSuccess());
      assertBundleOutput(channel, binding, DELIMITER, ping(2), DELIMITER);
    } finally {
      PacketEventBus.removeListener(listener);
      channel.finishAndReleaseAll();
    }
  }

  private static Packet ping(int id) {
    return new PingWirePacket(id);
  }

  private static void assertBundleOutput(EmbeddedChannel channel, Binding binding, Packet... expected) {
    for (Packet packet : expected) {
      ByteBuf bytes = channel.readOutbound();
      assertNotNull(bytes, () -> "Missing " + packet);
      try {
        assertEquals(PacketTypeRegistries.clientbound().idOf(binding.connectionState(), packet.type(), binding.protocolVersion()),
          ByteBufStreamCodecs.VARINT.decode(bytes));
        if (packet.type() == PacketType.Server.PING) {
          assertEquals(((PingPacket) packet).id(), bytes.readInt());
        }
        assertFalse(bytes.isReadable());
      } finally {
        bytes.release();
      }
    }
    assertNull(channel.readOutbound());
  }

  @Test
  void explicitSubscriptionBypassStillCompressesAndWritesThePacket() {
    PacketSubscription subscription = PacketEventBus.addListener(event -> fail("Already tracked teleport motion must not be tracked again"),
      PacketType.Server.ENTITY_VELOCITY);
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, 773)) {
      channel.pipeline().addBefore("via-encoder", "compress", compressor(true));
      ChannelFuture sent = binding.sendSilently(entityVelocity(1, new Motion(0.125, 0.25, 0.5))
        );
      assertTrue(sent.isSuccess(), () -> String.valueOf(sent.cause()));
      ByteBuf envelope = channel.readOutbound();
      ByteBuf packet = CompressionRescue.copyPacket(envelope);
      try {
        MutableEntityVelocityPacket decoded = WirePackets.decodePacket(PacketDirection.CLIENTBOUND, ConnectionState.PLAY, 773, packet);
        assertEquals(1, decoded.entityId());
        assertEquals(0.25, decoded.motion().motionY(), 0.001);
        assertTraffic(binding, PacketType.Server.ENTITY_VELOCITY, 1, packet.readableBytes());
      } finally {
        packet.release();
        envelope.release();
      }
      assertNull(channel.readOutbound());
    } finally {
      PacketEventBus.removeListener(subscription);
      channel.finishAndReleaseAll();
    }
  }

  @BeforeEach
  @SuppressWarnings("unchecked")
  void isolateClientSubscriptions() throws ReflectiveOperationException {
    Field field = PacketEventBus.class.getDeclaredField("CLIENT_SUBSCRIPTIONS");
    field.setAccessible(true);
    clientSubscriptions = (AtomicReference<Map<PacketType.Client, PacketSubscription[]>>) field.get(null);
    savedClientSubscriptions = clientSubscriptions.getAndSet(new EnumMap<>(PacketType.Client.class));
  }

  @AfterEach
  void restoreClientSubscriptions() {
    clientSubscriptions.set(savedClientSubscriptions);
  }

  @BeforeEach
  void captureErrors() {
    originalError = System.err;
    capturedError = new PrintStream(errors, true, StandardCharsets.UTF_8);
    System.setErr(capturedError);
  }

  @AfterEach
  void restoreErrors() {
    System.setErr(originalError);
    capturedError.close();
  }

  @Test
  void nativeSendsBypassServerEncodersAndRunSubscriptionsOnce() {
    for (boolean compressed : new boolean[]{false, true}) {
      AtomicInteger calls = new AtomicInteger();
      PacketSubscription subscription = PacketEventBus.addListener(event -> {
        calls.incrementAndGet();
        ((MutableEntityVelocityPacket) event.packet()).setEntityId(456);
      }, PacketType.Server.ENTITY_VELOCITY);
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = bindAndPlay(channel, 773)) {
        assertSame(binding, Binding.of(wrapChannel(channel, true)));
        channel.pipeline().replace("via-encoder", "via-encoder", new ChannelOutboundHandlerAdapter() {
          @Override
          public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
            fail("Native client-version bytes must not enter ViaVersion's encoder");
          }
        });
        channel.pipeline().addBefore("via-encoder", "compress", compressor(compressed));
        ChannelFuture sent = binding.send(entityVelocity(123, new Motion(8, 0.4, -8))
          );
        assertTrue(sent.isSuccess(), () -> String.valueOf(sent.cause()));
        assertEquals(1, calls.get());
        ByteBuf envelope = channel.readOutbound();
        ByteBuf packet = CompressionRescue.copyPacket(envelope);
        try {
          MutableEntityVelocityPacket decoded = WirePackets.decodePacket(PacketDirection.CLIENTBOUND, ConnectionState.PLAY, 773, packet);
          assertEquals(456, decoded.entityId());
          assertEquals(8, decoded.motion().motionX(), 0.001);
          assertEquals(-8, decoded.motion().motionZ(), 0.001);
        } finally {
          packet.release();
          envelope.release();
        }
        assertNull(channel.readOutbound());
      } finally {
        PacketEventBus.removeListener(subscription);
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void nativeCancellationKeepsQueuedFeedbackInOrder() {
    for (boolean cancel : new boolean[]{false, true}) {
      AtomicInteger feedbackCalls = new AtomicInteger();
      PacketSubscription motion = PacketSubscription.mutable((event, cancellation) -> {
        PacketSendEvent send = (PacketSendEvent) event;
        cancellation.setCancelled(cancel);
        send.addSendBefore(new PingWirePacket(11));
        send.addSendAfter(new PingWirePacket(22));
      });
      PacketEventBus.addListener(motion, PacketType.Server.EXPLOSION);
      PacketSubscription feedback = PacketEventBus.addListener(event -> feedbackCalls.incrementAndGet(), PacketType.Server.PING);
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = bindAndPlay(channel, 777)) {
			MutableExplosionPacket explosion = WirePackets.createPlayPacket(PacketType.Server.EXPLOSION, 777);
        explosion.setDefaultEffects(777);
        ChannelFuture sent = binding.send(explosion);
        assertTrue(sent.isSuccess(), () -> String.valueOf(sent.cause()));
        assertEquals(2, feedbackCalls.get());
        for (PacketType.Server type : cancel ? List.of(PacketType.Server.PING, PacketType.Server.PING)
          : List.of(PacketType.Server.PING, PacketType.Server.EXPLOSION, PacketType.Server.PING)) {
          ByteBuf packet = channel.readOutbound();
          assertNotNull(packet);
          try {
            assertEquals(PacketTypeRegistries.clientbound().idOf(ConnectionState.PLAY, type, 777), ByteBufStreamCodecs.VARINT.decode(packet));
            if (type == PacketType.Server.PING) assertEquals(channel.outboundMessages().isEmpty() ? 22 : 11, packet.readInt());
          } finally {
            packet.release();
          }
        }
        assertNull(channel.readOutbound());
      } finally {
        PacketEventBus.removeListener(motion);
        PacketEventBus.removeListener(feedback);
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void nativeSendsSkipOutsidePlayAndStillRejectInvalidPacketsInPlay() {
    EmbeddedChannel channel = channelWithViaCodecs();
    Binding binding = bindAndHandshake(channel, 47);
    User user = userWithBinding(binding);
    try {
      assertSendsSkipped(channel, user);
      send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.LOGIN, PacketType.Server.SUCCESS, 47));
      ChannelFuture invalid = PacketSender.send(user, new HeldItemSlotWirePacket(1));
      assertInstanceOf(IllegalArgumentException.class, invalid.cause());
      assertSame(invalid.cause(), assertThrows(IllegalArgumentException.class, channel::checkException));
      assertFalse(binding.send(entityVelocity(1, new Motion())).isSuccess());
      binding.close();
      assertThrows(IllegalStateException.class, () -> Binding.of(channel));
      assertSendsSkipped(channel, user);
    } finally {
      binding.close();
      channel.finishAndReleaseAll();
    }
  }

  private static void assertSendsSkipped(EmbeddedChannel channel, User user) {
    assertTrue(PacketSender.send(user, ping(1)).isCancelled());
    assertTrue(PacketSender.sendSilently(user, ping(2)).isCancelled());
    assertTrue(PacketSender.sendSilently(user, (Supplier<Packet>) () -> fail("Skipped send invoked its packet factory")).isCancelled());
    channel.runPendingTasks();
    channel.checkException();
    assertNull(channel.readOutbound());
  }

  @Test
  void sendsQueuedInPlayAreSkippedIfTheClientReconfiguresBeforeDispatch() throws Exception {
    var loop = new DefaultEventLoop();
    var channel = new LocalServerChannel();
    var pipelineErrors = new ArrayList<Throwable>();
    try {
      channel.pipeline().addLast("via-decoder", new ChannelInboundHandlerAdapter() {
        @Override public void exceptionCaught(ChannelHandlerContext context, Throwable failure) {
          pipelineErrors.add(failure);
        }
      });
      channel.pipeline().addLast("via-encoder", new ChannelOutboundHandlerAdapter());
      loop.register(channel).sync();
      channel.bind(LocalAddress.ANY).sync();
      try (Binding binding = Binding.bind(channel)) {
        cacheTestUser(binding);
        User user = userWithBinding(binding);
        List<ChannelFuture> sends = loop.submit(() -> {
          channel.pipeline().fireChannelRead(handshake(773));
          channel.pipeline().fireChannelRead(packet(PacketTypeRegistries.serverbound(), ConnectionState.LOGIN, PacketType.Client.LOGIN_ACK, 773));
          channel.pipeline().fireChannelRead(packet(PacketTypeRegistries.serverbound(), ConnectionState.CONFIGURATION, PacketType.Client.FINISH_CONFIGURATION, 773));
          assertTrue(binding.isActivePlayConnection());
          var queued = CompletableFuture.supplyAsync(() -> List.of(
            PacketSender.send(user, ping(1)),
            PacketSender.sendSilently(user, (Supplier<Packet>) () -> fail("Skipped send invoked its packet factory"))
          )).get(5, SECONDS);
          assertFalse(queued.get(0).isDone());
          assertFalse(queued.get(1).isDone());
          binding.onPacketSend(packet(PacketTypeRegistries.clientbound(), ConnectionState.PLAY, PacketType.Server.START_CONFIGURATION, 773))
            .forEach(ByteBuf::release);
          channel.pipeline().fireChannelRead(packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY, PacketType.Client.CONFIGURATION_ACK, 773));
          return queued;
        }).get(5, SECONDS);
        for (ChannelFuture send : sends) {
          assertTrue(send.await(5, SECONDS));
          assertTrue(send.isCancelled());
        }
        loop.submit(() -> assertTrue(pipelineErrors.isEmpty(), pipelineErrors::toString)).sync();
      }
    } finally {
      channel.close().sync();
      loop.shutdownGracefully(0, 5, SECONDS).sync();
    }
  }

  private static User userWithBinding(Binding binding) {
    return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, arguments) -> {
        if (method.getName().equals("binding")) return binding;
        throw new AssertionError(method);
      });
  }

  @Test
  void silentWriteFailureReachesTheCallerAndThePipeline() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, 773)) {
      User user = userWithBinding(binding);
      IllegalStateException failure = new IllegalStateException("write failed");
      channel.pipeline().addFirst("reject-write", new ChannelOutboundHandlerAdapter() {
        @Override public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
          ((ByteBuf) message).release();
          promise.setFailure(failure);
        }
      });
      ChannelFuture sent = PacketSender.sendSilently(user, () -> ping(1));
      assertSame(failure, sent.cause());
      assertSame(failure, assertThrows(IllegalStateException.class, channel::checkException));
      channel.close();
      assertSendsSkipped(channel, user);
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void matchesDirectAndWrappedChannelsForTheSameConnection() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = Binding.bind(channel)) {
      Channel wrappedChannel = wrapChannel(channel);
      assertNotEquals(wrappedChannel, channel);
      assertTrue(binding.matchesChannel(channel));
      assertTrue(binding.matchesChannel(wrappedChannel));
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void matchesChannelWhenThePipelineAlsoReturnsTheWrapper() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = Binding.bind(channel)) {
      Channel wrappedChannel = wrapChannel(channel, true);
      assertSame(wrappedChannel, wrappedChannel.pipeline().channel());
      assertNotSame(channel.pipeline(), wrappedChannel.pipeline());
      assertTrue(binding.matchesChannel(wrappedChannel));
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void matchesRawChannelWhenBoundThroughAWrappedPipeline() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = Binding.bind(wrapChannel(channel, true))) {
      assertTrue(binding.matchesChannel(channel));
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void rejectsDirectAndWrappedChannelsForAnotherConnection() {
    EmbeddedChannel channel = channelWithViaCodecs();
    EmbeddedChannel otherChannel = channelWithViaCodecs();
    try (Binding binding = Binding.bind(channel); Binding otherBinding = Binding.bind(otherChannel)) {
      assertTrue(otherBinding.matchesChannel(otherChannel));
      assertFalse(binding.matchesChannel(otherChannel));
      assertFalse(binding.matchesChannel(wrapChannel(otherChannel)));
      assertFalse(binding.matchesChannel(wrapChannel(otherChannel, true)));
    } finally {
      channel.finishAndReleaseAll();
      otherChannel.finishAndReleaseAll();
    }
  }

  @Test
  void tracksTheHandshakeConnectionState() {
    EmbeddedChannel channel = channelWithViaCodecs();
    Binding binding = Binding.bind(channel);
    assertEquals(ConnectionState.HANDSHAKING, binding.connectionState());

    ByteBuf handshake = handshake(764);

    assertTrue(channel.writeInbound(handshake));
    assertEquals(ConnectionState.LOGIN, binding.connectionState());
    release(channel.readInbound());

    binding.close();
    assertFalse(channel.finishAndReleaseAll());
  }

  @Test
  void protocol5EntersPlayAndDispatchesBeforeViaTranslation() {
    EmbeddedChannel channel = channelWithViaCodecs();
    List<Double> heights = new ArrayList<>();
    PacketSubscription listener = PacketSubscription.of(event -> {
      de.jpx3.intave.packet.contract.immutable.PlayerMovement movement =
        (de.jpx3.intave.packet.contract.immutable.PlayerMovement) event.packet();
      heights.add(movement.position().getY());
    });
    try (Binding binding = bindAndPlay(channel, 5)) {
      assertEquals(5, binding.protocolVersion());
      assertImmediatelyBefore(channel, RECEIVER, "via-decoder");
      PacketEventBus.addListener(listener, PacketType.Client.POSITION);
      receive(channel, Unpooled.buffer().writeByte(4).writeDouble(12).writeDouble(64)
        .writeDouble(65.62).writeDouble(-9).writeBoolean(true));
      assertEquals(List.of(64.0), heights);
      assertTrue(channel.isOpen());
    } finally {
      PacketEventBus.removeListener(listener);
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void explainsUnsupportedProtocolsOnLogin() {
    for (int protocol : new int[]{-1, 4, Integer.MAX_VALUE}) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = Binding.bind(channel)) {
        ByteBuf handshake = handshake(protocol);

        assertFalse(channel.writeInbound(handshake));
        assertFalse(channel.isOpen());
        assertEquals(0, handshake.refCnt());
        assertEquals(ConnectionState.HANDSHAKING, binding.connectionState());
        assertUnsupportedProtocolDisconnect(channel, protocol);
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void forwardsStatusExchangesRegardlessOfAdvertisedProtocol() {
    for (int protocol : new int[]{-1, 5, 764, Integer.MAX_VALUE}) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = Binding.bind(channel)) {
        ByteBuf handshake = handshake(protocol, ConnectionState.STATUS);
        byte[] handshakeBytes = ByteBufUtil.getBytes(handshake);
        assertTrue(channel.writeInbound(handshake));
        assertPacketBytes(handshakeBytes, channel.readInbound());
        assertEquals(ConnectionState.STATUS, binding.connectionState());
        assertEquals(protocol, binding.protocolVersion());

        byte[] request = {0};
        assertTrue(channel.writeInbound(Unpooled.copiedBuffer(request)));
        assertPacketBytes(request, channel.readInbound());

        ByteBuf response = Unpooled.buffer().writeByte(0);
        ByteBufStreamCodecs.VARINT_STRING.encode(response, "{\"description\":\"Online\"}");
        byte[] responseBytes = ByteBufUtil.getBytes(response);
        assertTrue(channel.writeOutbound(response));
        assertPacketBytes(responseBytes, channel.readOutbound());
        assertTrue(channel.isOpen());
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void forwardsDecodedPacketsWhenCompressionIsInsertedBeforeTheDecoder() {
    for (boolean compressed : new boolean[]{false, true}) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = Binding.bind(channel)) {
        channel.pipeline().addBefore("via-decoder", "decompress", decompressor());
        ByteBuf expected = handshake(764);
        ByteBuf envelope = compressionEnvelope(expected.copy(), compressed);
        try {
          assertTrue(channel.writeInbound(envelope));
          assertEquals(0, envelope.refCnt());
          assertEquals(ConnectionState.LOGIN, binding.connectionState());
          ByteBuf received = channel.readInbound();
          try {
            assertEquals(expected, received);
            assertEquals(1, received.refCnt());
          } finally {
            received.release();
          }
          assertNull(channel.readInbound());
          assertImmediatelyBefore(channel, RECEIVER, "via-decoder");

          ByteBuf nextEnvelope = compressionEnvelope(Unpooled.buffer().writeByte(127), compressed);
          assertTrue(channel.writeInbound(nextEnvelope));
          assertEquals(0, nextEnvelope.refCnt());
          ByteBuf nextPacket = channel.readInbound();
          try {
            assertEquals(127, nextPacket.readUnsignedByte());
            assertFalse(nextPacket.isReadable());
          } finally {
            nextPacket.release();
          }
          assertNull(channel.readInbound());
        } finally {
          expected.release();
        }
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void closesUnsupportedProtocolConnectionsWhileRepairingCompressionPlacement() {
    for (boolean compressed : new boolean[]{false, true}) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = Binding.bind(channel)) {
        channel.pipeline().addBefore("via-decoder", "decompress", decompressor());
        ByteBuf envelope = compressionEnvelope(handshake(Integer.MAX_VALUE), compressed);

        assertFalse(channel.writeInbound(envelope));
        assertFalse(channel.isOpen());
        assertEquals(0, envelope.refCnt());
        assertEquals(ConnectionState.HANDSHAKING, binding.connectionState());
        assertNull(channel.readInbound());
        assertUnsupportedProtocolDisconnect(channel, Integer.MAX_VALUE);
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void doesNotInspectPacketsRejectedByTheDecompressor() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = Binding.bind(channel)) {
      channel.pipeline().addBefore("via-decoder", "decompress", new MessageToMessageDecoder<ByteBuf>() {
        @Override
        protected void decode(ChannelHandlerContext context, ByteBuf envelope, List<Object> output) {
          throw new DecoderException("Rejected compression envelope");
        }
      });
      ByteBuf envelope = compressionEnvelope(handshake(764), true);

      assertThrows(DecoderException.class, () -> channel.writeInbound(envelope));
      assertEquals(0, envelope.refCnt());
      assertEquals(ConnectionState.HANDSHAKING, binding.connectionState());
      assertNull(channel.readInbound());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void loginDecodeFailureSendsAJsonReasonOnEveryClientVersion() {
    for (int protocol : new int[]{5, 47, 764, 765, 777}) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = bindAndHandshake(channel, protocol)) {
        ByteBuf packet = Unpooled.buffer(1);
        assertFalse(channel.writeInbound(packet));
        assertTrue(errors.toString(StandardCharsets.UTF_8).contains("IndexOutOfBoundsException"));
        assertFalse(channel.isOpen());
        assertEquals(0, packet.refCnt());
        assertDisconnect(channel, binding, PacketDirection.SERVERBOUND, "Unreadable packet ID");
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void closesThePlayerConnectionOnInboundPayloadDecodeFailure() {
    PacketEventBus.addListener(event -> fail("A malformed slot must not be dispatched"), PacketType.Client.HELD_ITEM_SLOT_IN);
    for (int protocol : new int[]{5, 47, 764, 765, 777}) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = bindAndPlay(channel, protocol)) {
        ByteBuf packet = packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY, PacketType.Client.HELD_ITEM_SLOT_IN, protocol);
        assertFalse(channel.writeInbound(packet));
        assertFalse(channel.isOpen());
        assertEquals(0, packet.refCnt());
        int id = PacketTypeRegistries.serverbound().idOf(ConnectionState.PLAY, PacketType.Client.HELD_ITEM_SLOT_IN, protocol);
        assertDisconnect(channel, binding, PacketDirection.SERVERBOUND, "HELD_ITEM_SLOT (ID " + id + ")");
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void rejectsEveryTruncationOfAHandshake() {
    for (int protocol : new int[]{47, 777}) {
      ByteBuf complete = handshake(protocol);
      try {
        for (int length = 0; length < complete.readableBytes(); length++) {
          EmbeddedChannel channel = channelWithViaCodecs();
          try (Binding binding = Binding.bind(channel)) {
            ByteBuf prefix = Unpooled.buffer().writeBytes(complete, complete.readerIndex(), length);
            assertFalse(channel.writeInbound(prefix), "Forwarded handshake prefix of length " + length);
            assertEquals(0, prefix.refCnt());
            assertFalse(channel.isOpen());
            assertNull(channel.readOutbound());
          } finally {
            channel.finishAndReleaseAll();
          }
        }
      } finally {
        complete.release();
      }
    }
  }

  @Test
  void handlesSeededLegacyKeepAliveBodiesOnFreshConnections() {
    int protocol = 47;
    PacketType.Client type = PacketType.Client.KEEP_ALIVE_IN;
    PacketEventBus.addListener(event -> {}, type);
    Random random = new Random(47);
    for (int sample = 0; sample < 128; sample++) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = bindAndPlay(channel, protocol)) {
        ByteBuf frame = packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY, type, protocol);
        // A legacy keep-alive contains one VarInt. End the sample at its terminator or byte budget.
        boolean complete = false;
        int byteBudget = sample % 5;
        for (int i = 0; i < byteBudget; i++) {
          int value = random.nextInt(256);
          frame.writeByte(value);
          if (value < 128) {
            complete = true;
            break;
          }
        }

        if (complete) {
          byte[] expected = ByteBufUtil.getBytes(frame);
          assertTrue(channel.writeInbound(frame), "Rejected complete sample " + sample);
          assertPacketBytes(expected, channel.readInbound());
          assertTrue(channel.isOpen());
        } else {
          assertFalse(channel.writeInbound(frame), "Forwarded incomplete sample " + sample);
          assertFalse(channel.isOpen());
        }
        assertEquals(0, frame.refCnt(), "Retained sample " + sample);
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void acceptsCompleteKeepAlivesAndRejectsEachTruncatedPayloadLength() {
    int protocol = 777;
    PacketType.Client type = PacketType.Client.KEEP_ALIVE_IN;
    PacketEventBus.addListener(event -> {}, type);
    Random random = new Random(617);
    for (int length = 0; length < Long.BYTES; length++) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = bindAndPlay(channel, protocol)) {
        byte[] payload = new byte[Long.BYTES];
        random.nextBytes(payload);
        receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY, type, protocol).writeBytes(payload));

        ByteBuf truncated = packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY, type, protocol)
          .writeBytes(payload, 0, length);
        assertFalse(channel.writeInbound(truncated), "Forwarded keep-alive payload of length " + length);
        assertEquals(0, truncated.refCnt());
        assertFalse(channel.isOpen());
        int id = PacketTypeRegistries.serverbound().idOf(ConnectionState.PLAY, type, protocol);
        assertDisconnect(channel, binding, PacketDirection.SERVERBOUND, type.registryName() + " (ID " + id + ")");
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void closesThePlayerConnectionOnOutboundChunkDecodeFailure() {
    EmbeddedChannel channel = channelWithViaCodecs();
    PacketSubscription listener = PacketEventBus.addListener(
      event -> fail("A malformed chunk must not be dispatched"), PacketType.Server.MAP_CHUNK);
    try (Binding binding = bindAndPlay(channel, 777)) {
      assertTrue(binding.sendSilently(DELIMITER).isSuccess());
      assertBundleOutput(channel, binding, DELIMITER);
      ByteBuf packet = packet(PacketTypeRegistries.clientbound(), ConnectionState.PLAY, PacketType.Server.MAP_CHUNK, 777);
      ChannelFuture write = channel.writeAndFlush(packet);
      assertInstanceOf(IndexOutOfBoundsException.class, write.cause());
      assertFalse(channel.isOpen());
      assertEquals(0, packet.refCnt());
      ByteBuf delimiter = channel.readOutbound();
      assertNotNull(delimiter);
      try {
        assertTrue(binding.isBundleDelimiter(delimiter));
      } finally {
        delimiter.release();
      }
      assertDisconnect(channel, binding, PacketDirection.CLIENTBOUND, "MAP_CHUNK (ID 46)");
    } finally {
      PacketEventBus.removeListener(listener);
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void closesTheConnectionOnRegistryDataDecodeFailure() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndHandshake(channel, 777)) {
      receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.LOGIN, PacketType.Client.LOGIN_ACK, 777));
      ByteBuf registry = packet(PacketTypeRegistries.clientbound(), ConnectionState.CONFIGURATION, PacketType.Server.REGISTRY_DATA, 777);
      ByteBufStreamCodecs.VARINT_STRING.encode(registry, "minecraft:world_clock");
      ChannelFuture write = channel.writeAndFlush(registry);
      assertInstanceOf(IndexOutOfBoundsException.class, write.cause());
      assertFalse(channel.isOpen());
      assertEquals(0, registry.refCnt());
      assertDisconnect(channel, binding, PacketDirection.CLIENTBOUND, "REGISTRY_DATA (ID 7)");
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void closesTheConnectionOnCompressionEnvelopeDecodeFailureDuringSenderRepair() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, 777)) {
      channel.pipeline().addBefore("via-encoder", "compress", new ChannelOutboundHandlerAdapter());
      ByteBuf envelope = Unpooled.buffer().writeByte(0);
      ChannelFuture write = channel.writeAndFlush(envelope);
      assertInstanceOf(IllegalArgumentException.class, write.cause());
      assertFalse(channel.isOpen());
      assertEquals(0, envelope.refCnt());
      assertDisconnect(channel, binding, PacketDirection.CLIENTBOUND, "Unreadable compression envelope");
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void waitsForTheDisconnectWriteAndDropsFurtherPackets() {
    EmbeddedChannel channel = channelWithViaCodecs();
    AtomicReference<ChannelPromise> pending = new AtomicReference<>();
    try (Binding binding = bindAndPlay(channel, 777)) {
      channel.pipeline().addFirst("delay-write", new ChannelOutboundHandlerAdapter() {
        @Override public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
          assertTrue(pending.compareAndSet(null, promise));
          context.write(message, context.newPromise());
        }
      });

      assertFalse(channel.writeInbound(Unpooled.buffer(1)));
      assertDisconnect(channel, binding, PacketDirection.SERVERBOUND, "Unreadable packet ID");
      assertTrue(channel.isOpen());
      assertFalse(binding.isActivePlayConnection());
      ByteBuf incoming = heldSlot(777, 3);
      assertFalse(channel.writeInbound(incoming));
      assertEquals(0, incoming.refCnt());

      // Frames already read from the socket can still arrive while the disconnect write is pending.
      int loggedBytes = errors.size();
      Random random = new Random(835);
      for (int i = 0; i < 256; i++) {
        byte[] bytes = new byte[1 + random.nextInt(64)];
        random.nextBytes(bytes);
        ByteBuf queued = Unpooled.wrappedBuffer(bytes);
        assertFalse(channel.writeInbound(queued), "Forwarded queued frame " + i);
        assertEquals(0, queued.refCnt(), "Retained queued frame " + i);
      }
      assertEquals(loggedBytes, errors.size(), "Queued frames produced additional error output");

      ByteBuf outgoing = Unpooled.buffer().writeByte(127);
      assertInstanceOf(java.nio.channels.ClosedChannelException.class, channel.writeAndFlush(outgoing).cause());
      assertEquals(0, outgoing.refCnt());
      assertNull(channel.readOutbound());

      pending.get().setSuccess();
      assertFalse(channel.isOpen());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void closesIfTheDisconnectWriteStalls() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndHandshake(channel, 777)) {
      channel.pipeline().addFirst("stalled-write", new ChannelOutboundHandlerAdapter() {
        @Override public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
          ((ByteBuf) message).release();
        }
      });
      assertFalse(channel.writeInbound(Unpooled.buffer(1)));
      assertTrue(channel.isOpen());
      channel.advanceTimeBy(5, SECONDS);
      channel.runScheduledPendingTasks();
      assertFalse(channel.isOpen());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void returnsTheOriginalPacketFromTheSendBinding() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndHandshake(channel, 764)) {
      ByteBuf packet = Unpooled.buffer().writeByte(127);
      try {
        List<ByteBuf> packets = binding.onPacketSend(packet);
        assertEquals(1, packets.size());
        assertSame(packet, packets.get(0));
        assertEquals(1, packet.refCnt());
        assertEquals(0, packet.readerIndex());
      } finally {
        packet.release();
      }
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void forwardsUnchangedIncomingPacketsWithoutCopying() {
    PacketEventBus.addListener(event ->
      assertEquals(3, ((MutableHeldItemSlot) event.packet()).slot()), PacketType.Client.HELD_ITEM_SLOT_IN);
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, 47)) {
      ByteBuf original = heldSlot(47, 3);
      int readerIndex = original.readerIndex();
      int writerIndex = original.writerIndex();

      assertTrue(channel.writeInbound(original));
      ByteBuf forwarded = channel.readInbound();
      try {
        assertSame(original, forwarded);
        assertEquals(readerIndex, forwarded.readerIndex());
        assertEquals(writerIndex, forwarded.writerIndex());
        assertEquals(1, forwarded.refCnt());
      } finally {
        forwarded.release();
      }
      assertNull(channel.readInbound());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void cancelsIncomingPacketsWithoutClosingTheConnection() {
    PacketEventBus.addListener(PacketSubscription.mutable((event, cancellation) -> {
      if (((MutableHeldItemSlot) event.packet()).slot() == 3) {
        // Cancellation must win even over a replacement that cannot be encoded.
        event.setPacket(() -> PacketType.Client.HELD_ITEM_SLOT_IN);
        cancellation.setCancelled(true);
      }
    }), PacketType.Client.HELD_ITEM_SLOT_IN);
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, 47)) {
      ByteBuf cancelled = heldSlot(47, 3);
      assertFalse(channel.writeInbound(cancelled));
      assertEquals(0, cancelled.refCnt());
      assertNull(channel.readInbound());
      assertTrue(channel.isOpen());
      assertEquals(ConnectionState.PLAY, binding.connectionState());

      ByteBuf next = heldSlot(47, 4);
      assertTrue(channel.writeInbound(next));
      ByteBuf forwarded = channel.readInbound();
      try {
        assertSame(next, forwarded);
        assertEquals(1, forwarded.refCnt());
      } finally {
        forwarded.release();
      }
      assertEquals("", errors.toString(StandardCharsets.UTF_8));
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void forwardsIncomingPacketMutationsAndReplacements() {
    for (boolean replace : new boolean[]{false, true}) {
      clientSubscriptions.set(new EnumMap<>(PacketType.Client.class));
      PacketEventBus.addListener(event -> {
        if (replace) {
          // A new packet need not have its mutable flag set.
          event.setPacket(new HeldItemSlotWirePacket(7));
        } else {
          ((MutableHeldItemSlot) event.packet()).setSlot(7);
        }
      }, PacketType.Client.HELD_ITEM_SLOT_IN);
      for (int protocolVersion : new int[]{47, 776}) {
        EmbeddedChannel channel = channelWithViaCodecs();
        try (Binding binding = bindAndPlay(channel, protocolVersion)) {
          ByteBuf original = heldSlot(protocolVersion, 3);
          assertTrue(channel.writeInbound(original));
          assertEquals(0, original.refCnt());
          assertHeldSlot(channel, protocolVersion, 7);
          assertTrue(channel.isOpen());
          assertEquals(ConnectionState.PLAY, binding.connectionState());
        } finally {
          channel.finishAndReleaseAll();
        }
      }
    }
  }

  @Test
  void appliesIncomingCancellationAndEditsAfterRepairingCompressionPlacement() {
    PacketEventBus.addListener(PacketSubscription.mutable((event, cancellation) -> {
      MutableHeldItemSlot packet = (MutableHeldItemSlot) event.packet();
      if (packet.slot() == 3) {
        cancellation.setCancelled(true);
      } else {
        packet.setSlot(7);
      }
    }), PacketType.Client.HELD_ITEM_SLOT_IN);
    for (boolean compressed : new boolean[]{false, true}) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = bindAndPlay(channel, 47)) {
        channel.pipeline().addBefore("via-decoder", "decompress", decompressor());
        ByteBuf cancelled = compressionEnvelope(heldSlot(47, 3), compressed);
        assertFalse(channel.writeInbound(cancelled));
        assertEquals(0, cancelled.refCnt());
        assertTrue(channel.isOpen());
        assertNull(channel.readInbound());
        assertImmediatelyBefore(channel, RECEIVER, "via-decoder");

        ByteBuf edited = compressionEnvelope(heldSlot(47, 4), compressed);
        assertTrue(channel.writeInbound(edited));
        assertEquals(0, edited.refCnt());
        assertHeldSlot(channel, 47, 7);
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void releasesIncomingPacketsWhenASubscriberThrows() {
    AssertionError failure = new AssertionError("incoming subscriber failed");
    PacketEventBus.addListener(event -> { throw failure; }, PacketType.Client.HELD_ITEM_SLOT_IN);
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndPlay(channel, 47)) {
      ByteBuf original = heldSlot(47, 3);
      assertSame(failure, assertThrows(AssertionError.class, () -> channel.writeInbound(original)));
      assertTrue(channel.isOpen());
      assertEquals(0, original.refCnt());
      assertNull(channel.readInbound());
      assertLogged("processing SERVERBOUND", failure, ConnectionState.PLAY, 47);
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void releasesIncomingAndAllocatedPacketsWhenEncodingFails() {
    PacketEventBus.addListener(event -> event.setPacket(() -> PacketType.Client.HELD_ITEM_SLOT_IN), PacketType.Client.HELD_ITEM_SLOT_IN);
    EmbeddedChannel channel = channelWithViaCodecs();
    List<ByteBuf> allocated = new ArrayList<>();
    try (Binding binding = bindAndPlay(channel, 47)) {
      channel.config().setAllocator((ByteBufAllocator) Proxy.newProxyInstance(
        ByteBufAllocator.class.getClassLoader(), new Class<?>[]{ByteBufAllocator.class},
        (proxy, method, arguments) -> {
          Object result = method.invoke(UnpooledByteBufAllocator.DEFAULT, arguments);
          if (result instanceof ByteBuf) {
            allocated.add((ByteBuf) result);
          }
          return result;
        }
      ));
      ByteBuf original = heldSlot(47, 3);

      Throwable failure = assertThrows(IllegalArgumentException.class, () -> channel.writeInbound(original));

      assertEquals(0, original.refCnt());
      assertEquals(1, allocated.size());
      assertEquals(0, allocated.get(0).refCnt());
      assertNull(channel.readInbound());
      assertEquals(ConnectionState.PLAY, binding.connectionState());
      assertLogged("processing SERVERBOUND", failure, ConnectionState.PLAY, 47);
    } finally {
      channel.finishAndReleaseAll();
      for (ByteBuf buffer : allocated) {
        if (buffer.refCnt() > 0) {
          buffer.release();
        }
      }
    }
  }

  @Test
  void forwardsEmptyOutboundBuffersWithoutReadingAPacketHeader() {
    for (boolean consumed : new boolean[]{false, true}) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = bindAndPlay(channel, 774)) {
        ByteBuf original = consumed
          ? Unpooled.buffer(1).writeByte(0).readerIndex(1)
          : channel.alloc().directBuffer(0, 1);
        ChannelFuture write = channel.writeAndFlush(original);
        ByteBuf forwarded = channel.readOutbound();
        try {
          assertTrue(write.isSuccess(), () -> String.valueOf(write.cause()));
          assertSame(original, forwarded);
          assertEquals(1, original.refCnt());
          assertEquals(consumed ? 1 : 0, original.readerIndex());
          assertFalse(forwarded.isReadable());
          assertEquals(ConnectionState.PLAY, binding.connectionState());
          assertTrue(channel.isActive());
          assertEquals("", errors.toString(StandardCharsets.UTF_8));
        } finally {
          if (forwarded != null) forwarded.release();
        }
        assertEquals(0, original.refCnt());
        assertNull(channel.readOutbound());
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void preservesEmptyEncoderWritesWhenCompressionPlacementChanges() {
    for (boolean moved : new boolean[]{false, true}) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = bindAndPlay(channel, 774)) {
        channel.pipeline().replace("via-encoder", "via-encoder", new MessageToByteEncoder<Integer>() {
          @Override
          protected void encode(ChannelHandlerContext context, Integer message, ByteBuf output) {
            // A cancelled packet produces no bytes, so Netty forwards an empty buffer.
          }
        });
        if (moved) {
          channel.pipeline().addBefore("via-encoder", "compress", new ChannelOutboundHandlerAdapter());
        }

        ChannelFuture write = channel.writeAndFlush(1);
        ByteBuf forwarded = channel.readOutbound();
        try {
          assertTrue(write.isSuccess(), () -> String.valueOf(write.cause()));
          assertNotNull(forwarded);
          assertFalse(forwarded.isReadable());
          assertEquals(ConnectionState.PLAY, binding.connectionState());
          assertTrue(channel.isActive());
          assertEquals("", errors.toString(StandardCharsets.UTF_8));
        } finally {
          if (forwarded != null) forwarded.release();
        }
        assertNull(channel.readOutbound());
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void releasesOutboundPacketsAndFailsThePromiseWhenTheBindingThrows() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndHandshake(channel, 764)) {
      ByteBuf packet = Unpooled.buffer(1).writeByte(0x80);
      ChannelFuture write = channel.writeAndFlush(packet);

      assertTrue(write.isDone());
      assertInstanceOf(IndexOutOfBoundsException.class, write.cause());
      assertLogged("processing CLIENTBOUND", write.cause(), ConnectionState.LOGIN, 764);
      assertFalse(channel.isOpen());
      assertEquals(0, packet.refCnt());
      assertDisconnect(channel, binding, PacketDirection.CLIENTBOUND, "Unreadable packet ID");
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void logsMalformedHandshakesBeforeClosingTheConnection() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = Binding.bind(channel)) {
      ByteBuf packet = Unpooled.buffer().writeByte(0);

      assertFalse(channel.writeInbound(packet));
      assertFalse(channel.isOpen());
      assertEquals(0, packet.refCnt());
      assertNull(channel.readOutbound());
      String output = errors.toString(StandardCharsets.UTF_8);
      assertTrue(output.contains("decoding handshake SERVERBOUND"), output);
      assertTrue(output.contains("state=HANDSHAKING, protocol=-1"), output);
      assertTrue(output.contains("IndexOutOfBoundsException"), output);
      assertTrue(output.contains("\tat " + Binding.class.getName()), output);
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void decodesOutgoingPacketsUsingTheClientboundRegistry() {
    EmbeddedChannel channel = channelWithViaCodecs();
    AtomicReference<Packet> observed = new AtomicReference<>();
    PacketSubscription listener = PacketEventBus.addListener(event -> observed.set(event.packet()), PacketType.Server.TRANSACTION_OUT);
    try (Binding binding = bindAndHandshake(channel, 47)) {
      send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.LOGIN, PacketType.Server.SUCCESS, 47));
      ByteBuf original = Unpooled.buffer();
      WirePackets.encodePacket(ConnectionState.PLAY, new TransactionWirePacket(3, (short) 7, true), 47, original);

      ChannelFuture write = channel.writeAndFlush(original);

      assertTrue(write.isSuccess(), () -> String.valueOf(write.cause()));
      assertSame(original, channel.readOutbound());
      original.release();
      assertEquals(7, assertInstanceOf(TransactionWirePacket.class, observed.get()).actionNumber());
      assertEquals("", errors.toString(StandardCharsets.UTF_8));
    } finally {
      PacketEventBus.removeListener(listener);
      channel.finishAndReleaseAll();
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void logsSubscriberErrorsAndPreservesTheOriginalFailure() throws ReflectiveOperationException {
    Field field = PacketEventBus.class.getDeclaredField("SERVER_SUBSCRIPTIONS");
    field.setAccessible(true);
    AtomicReference<Map<PacketType.Server, PacketSubscription[]>> subscriptions =
      (AtomicReference<Map<PacketType.Server, PacketSubscription[]>>) field.get(null);
    Map<PacketType.Server, PacketSubscription[]> saved = subscriptions.getAndSet(new EnumMap<>(PacketType.Server.class));
    AssertionError failure = new AssertionError("subscriber failed", new IllegalStateException("original cause"));
    try {
      PacketEventBus.addListener(event -> { throw failure; }, PacketType.Server.TRANSACTION_OUT);
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = bindAndHandshake(channel, 47)) {
        send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.LOGIN, PacketType.Server.SUCCESS, 47));
        ByteBuf original = Unpooled.buffer();
        WirePackets.encodePacket(ConnectionState.PLAY, new TransactionWirePacket(), 47, original);

        ChannelFuture write = channel.writeAndFlush(original);

        assertSame(failure, write.cause());
        assertEquals(0, original.refCnt());
        assertLogged("processing CLIENTBOUND", failure, ConnectionState.PLAY, 47);
        assertTrue(errors.toString(StandardCharsets.UTF_8).contains("Caused by: java.lang.IllegalStateException: original cause"));
      } finally {
        channel.finishAndReleaseAll();
      }
    } finally {
      subscriptions.set(saved);
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void outgoingCancellationPreservesQueuedPackets() throws ReflectiveOperationException {
    Field field = PacketEventBus.class.getDeclaredField("SERVER_SUBSCRIPTIONS");
    field.setAccessible(true);
    AtomicReference<Map<PacketType.Server, PacketSubscription[]>> subscriptions =
      (AtomicReference<Map<PacketType.Server, PacketSubscription[]>>) field.get(null);
    Map<PacketType.Server, PacketSubscription[]> savedSubscriptions = subscriptions.get();
    try {
      for (int queuedPackets : new int[]{0, 1, 2}) {
        subscriptions.set(new EnumMap<>(PacketType.Server.class));
        PacketEventBus.addListener(PacketSubscription.mutable((event, cancellation) -> {
          PacketSendEvent sendEvent = (PacketSendEvent) event;
          cancellation.setCancelled(true);
          if (queuedPackets >= 1) {
            sendEvent.addSendBefore(new TransactionWirePacket(3, (short) 1, true));
          }
          if (queuedPackets >= 2) {
            sendEvent.addSendAfter(new TransactionWirePacket(3, (short) 2, true));
          }
        }), PacketType.Server.KEEP_ALIVE_OUT);

        EmbeddedChannel channel = channelWithViaCodecs();
        try (Binding binding = bindAndPlay(channel, 47)) {
          ByteBuf original = packet(PacketTypeRegistries.clientbound(), ConnectionState.PLAY, PacketType.Server.KEEP_ALIVE_OUT, 47);
          ByteBufStreamCodecs.VARINT.encode(original, 42);

          ChannelFuture write = channel.writeAndFlush(original);

          assertTrue(write.isSuccess(), () -> String.valueOf(write.cause()));
          assertEquals(0, original.refCnt());
          assertTrue(channel.isOpen());
          for (int index = 0; index < queuedPackets; index++) {
            ByteBuf forwarded = channel.readOutbound();
            assertNotNull(forwarded, "Queued packet " + index + " must survive parent cancellation");
            try {
              assertEquals(1, forwarded.refCnt());
              assertEquals(PacketTypeRegistries.clientbound().idOf(ConnectionState.PLAY, PacketType.Server.TRANSACTION_OUT, 47),
                ByteBufStreamCodecs.VARINT.decode(forwarded));
              assertEquals(3, forwarded.readUnsignedByte());
              assertEquals(index + 1, forwarded.readShort());
              assertTrue(forwarded.readBoolean());
              assertFalse(forwarded.isReadable());
            } finally {
              forwarded.release();
            }
          }
          assertNull(channel.readOutbound());
          assertEquals("", errors.toString(StandardCharsets.UTF_8));
        } finally {
          channel.finishAndReleaseAll();
        }
      }
    } finally {
      subscriptions.set(savedSubscriptions);
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void releasesAllAllocatedOutboundPacketsWhenEncodingFails() throws ReflectiveOperationException {
    Field field = PacketEventBus.class.getDeclaredField("SERVER_SUBSCRIPTIONS");
    field.setAccessible(true);
    AtomicReference<Map<PacketType.Server, PacketSubscription[]>> subscriptions =
      (AtomicReference<Map<PacketType.Server, PacketSubscription[]>>) field.get(null);
    Map<PacketType.Server, PacketSubscription[]> savedSubscriptions = subscriptions.get();
    try {
      for (int precedingPackets : new int[]{0, 2}) {
        errors.reset();
        subscriptions.set(new EnumMap<>(PacketType.Server.class));
        PacketEventBus.addListener(PacketSubscription.mutable((event, cancellation) -> {
          PacketSendEvent sendEvent = (PacketSendEvent) event;
          cancellation.setCancelled(true);
          for (int index = 0; index < precedingPackets; index++) {
            sendEvent.addSendAfter(new TransactionWirePacket());
          }
          // Ping is unavailable on protocol 47.
          sendEvent.addSendAfter(new PingWirePacket());
        }), PacketType.Server.KEEP_ALIVE_OUT);

        EmbeddedChannel channel = channelWithViaCodecs();
        List<ByteBuf> allocated = new ArrayList<>();
        try (Binding binding = bindAndHandshake(channel, 47)) {
          send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.LOGIN, PacketType.Server.SUCCESS, 47));
          channel.config().setAllocator((ByteBufAllocator) Proxy.newProxyInstance(
            ByteBufAllocator.class.getClassLoader(), new Class<?>[]{ByteBufAllocator.class},
            (proxy, method, arguments) -> {
              Object result = method.invoke(UnpooledByteBufAllocator.DEFAULT, arguments);
              if (result instanceof ByteBuf) {
                allocated.add((ByteBuf) result);
              }
              return result;
            }
          ));
          ByteBuf original = packet(
            PacketTypeRegistries.clientbound(), ConnectionState.PLAY, PacketType.Server.KEEP_ALIVE_OUT, 47
          );
          ByteBufStreamCodecs.VARINT.encode(original, 42);

          ChannelFuture write = channel.writeAndFlush(original);

          assertTrue(write.isDone());
          assertInstanceOf(IllegalArgumentException.class, write.cause());
          assertLogged("processing CLIENTBOUND", write.cause(), ConnectionState.PLAY, 47);
          assertEquals(0, original.refCnt());
          assertEquals(precedingPackets + 1, allocated.size());
          for (ByteBuf buffer : allocated) {
            assertEquals(0, buffer.refCnt(), "Every allocated output must be released on encoding failure");
          }
          assertNull(channel.readOutbound());
        } finally {
          channel.finishAndReleaseAll();
          for (ByteBuf buffer : allocated) {
            if (buffer.refCnt() > 0) {
              buffer.release();
            }
          }
        }
      }
    } finally {
      subscriptions.set(savedSubscriptions);
    }
  }

  @Test
  void recompressesPacketsAfterRepairingTheSenderPlacement() {
    for (boolean compressed : new boolean[]{false, true}) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = bindAndHandshake(channel, 764)) {
        channel.pipeline().addBefore("via-encoder", "compress", compressor(compressed));
        for (int packetId : new int[]{126, 127}) {
          ByteBuf packet = Unpooled.buffer().writeByte(packetId);
          ChannelFuture write = channel.writeAndFlush(packet);

          assertTrue(write.isSuccess(), () -> String.valueOf(write.cause()));
          assertEquals(0, packet.refCnt());
          ByteBuf envelope = channel.readOutbound();
          try {
            assertEquals(compressed ? 1 : 0, ByteBufStreamCodecs.VARINT.decode(envelope.duplicate()));
            ByteBuf decoded = CompressionRescue.copyPacket(envelope);
            try {
              assertEquals(packetId, decoded.readUnsignedByte());
              assertFalse(decoded.isReadable());
            } finally {
              decoded.release();
            }
          } finally {
            envelope.release();
          }
          assertNull(channel.readOutbound());
          assertImmediatelyBefore(channel, SENDER, "via-encoder");
        }
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void entersPlayAfterLegacyLoginSuccess() {
    int protocolVersion = 763;
    EmbeddedChannel channel = channelWithViaCodecs();
    Binding binding = bindAndHandshake(channel, protocolVersion);

    send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.LOGIN, PacketType.Server.SUCCESS, protocolVersion));
    assertEquals(ConnectionState.PLAY, binding.connectionState());

    assertTraffic(binding, PacketType.Server.SUCCESS, 1, 1);
    binding.close();
    assertFalse(channel.finishAndReleaseAll());
  }

  @Test
  void followsConfigurationAcknowledgements() {
    int protocolVersion = 764;
    EmbeddedChannel channel = channelWithViaCodecs();
    Binding binding = bindAndHandshake(channel, protocolVersion);

    send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.LOGIN, PacketType.Server.SUCCESS, protocolVersion));
    assertEquals(ConnectionState.LOGIN, binding.connectionState());

    receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.LOGIN, PacketType.Client.LOGIN_ACK, protocolVersion));
    assertEquals(ConnectionState.CONFIGURATION, binding.connectionState());

    receive(channel, packet(
      PacketTypeRegistries.serverbound(),
      ConnectionState.CONFIGURATION,
      PacketType.Client.FINISH_CONFIGURATION,
      protocolVersion
    ));
    assertEquals(ConnectionState.PLAY, binding.connectionState());

    send(channel, packet(
      PacketTypeRegistries.clientbound(),
      ConnectionState.PLAY,
      PacketType.Server.START_CONFIGURATION,
      protocolVersion
    ));
    receive(channel, packet(
      PacketTypeRegistries.serverbound(),
      ConnectionState.PLAY,
      PacketType.Client.CONFIGURATION_ACK,
      protocolVersion
    ));
    assertEquals(ConnectionState.CONFIGURATION, binding.connectionState());

    binding.close();
    assertFalse(channel.finishAndReleaseAll());
  }

  @Test
  void ignoresUnsolicitedConfigurationAckInPlayAndKeepsStateOnCancelledAck() {
    int protocol = 769;
    EmbeddedChannel channel = channelWithViaCodecs();
    AtomicInteger ackEvents = new AtomicInteger();
    AtomicInteger heldSlotEvents = new AtomicInteger();
    AtomicBoolean cancelAck = new AtomicBoolean();
    PacketSubscription ackListener = PacketSubscription.mutable((event, cancellation) -> {
      ackEvents.incrementAndGet();
      if (cancelAck.get()) {
        cancellation.setCancelled(true);
      }
    });
    PacketSubscription slotListener = PacketSubscription.of(event -> heldSlotEvents.incrementAndGet());
    PacketEventBus.addListener(ackListener, PacketType.Client.CONFIGURATION_ACK);
    PacketEventBus.addListener(slotListener, PacketType.Client.HELD_ITEM_SLOT_IN);
    try (Binding binding = bindAndPlay(channel, protocol)) {
      // Unsolicited CONFIGURATION_ACK without server START_CONFIGURATION must not leave PLAY or reset listeners.
      receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY, PacketType.Client.CONFIGURATION_ACK, protocol));
      assertEquals(ConnectionState.PLAY, binding.connectionState());
      assertTrue(binding.isActivePlayConnection());
      assertEquals(0, ackEvents.get());

      // Subsequent PLAY packets continue to be dispatched normally.
      receive(channel, heldSlot(protocol, 2));
      assertEquals(1, heldSlotEvents.get());

      // Once server sends START_CONFIGURATION, a cancelled CONFIGURATION_ACK must still keep PLAY.
      send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.PLAY, PacketType.Server.START_CONFIGURATION, protocol));
      cancelAck.set(true);
      assertFalse(channel.writeInbound(packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY, PacketType.Client.CONFIGURATION_ACK, protocol)));
      assertEquals(ConnectionState.PLAY, binding.connectionState());
      assertEquals(1, ackEvents.get());

      // An uncancelled CONFIGURATION_ACK transitions to CONFIGURATION.
      cancelAck.set(false);
      receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY, PacketType.Client.CONFIGURATION_ACK, protocol));
      assertEquals(ConnectionState.CONFIGURATION, binding.connectionState());
      assertEquals(2, ackEvents.get());

      // Returning to PLAY clears the pending reconfiguration flag, so another unsolicited ACK is ignored.
      receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.CONFIGURATION, PacketType.Client.FINISH_CONFIGURATION, protocol));
      assertEquals(ConnectionState.PLAY, binding.connectionState());
      receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY, PacketType.Client.CONFIGURATION_ACK, protocol));
      assertEquals(ConnectionState.PLAY, binding.connectionState());
      assertEquals(2, ackEvents.get());
    } finally {
      PacketEventBus.removeListener(ackListener);
      PacketEventBus.removeListener(slotListener);
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void installsOnTheClientSideOfViaVersion() {
    EmbeddedChannel channel = channelWithViaCodecs();
    Binding binding = bindAndHandshake(channel, 764);

    assertImmediatelyBefore(channel, RECEIVER, "via-decoder");
    assertImmediatelyBefore(channel, SENDER, "via-encoder");

    binding.close();
    assertNull(channel.pipeline().context(RECEIVER));
    assertNull(channel.pipeline().context(SENDER));
    assertNotNull(channel.pipeline().context("via-decoder"));
    assertNotNull(channel.pipeline().context("via-encoder"));
    assertFalse(channel.finishAndReleaseAll());
  }

  @Test
  void repairsCodecPlacementAfterCompressionHandlersAreAdded() {
    EmbeddedChannel channel = channelWithViaCodecs();
    Binding binding = bindAndHandshake(channel, 764);

    channel.pipeline().addBefore("via-decoder", "decompress", decompressor());
    channel.pipeline().addBefore("via-encoder", "compress", compressor(false));

    assertTrue(channel.writeInbound(compressionEnvelope(Unpooled.buffer().writeByte(127))));
    assertTrue(channel.writeOutbound(Unpooled.buffer().writeByte(127)));
    release(channel.readInbound());
    release(channel.readOutbound());

    channel.runPendingTasks();
    assertImmediatelyBefore(channel, RECEIVER, "via-decoder");
    assertImmediatelyBefore(channel, SENDER, "via-encoder");

    assertTrue(channel.writeInbound(compressionEnvelope(Unpooled.buffer().writeByte(127))));
    assertTrue(channel.writeOutbound(Unpooled.buffer().writeByte(127)));
    release(channel.readInbound());
    release(channel.readOutbound());

    binding.close();
    assertFalse(channel.finishAndReleaseAll());
  }

  @Test
  void tracksFinishConfigurationWhenAnotherHandlerIsInsertedBeforeTheDecoder() {
    int protocol = 776;
    EmbeddedChannel channel = new EmbeddedChannel();
    channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    try (Binding binding = bindAndHandshake(channel, protocol)) {
      send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.LOGIN, PacketType.Server.SUCCESS, protocol));
      receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.LOGIN, PacketType.Client.LOGIN_ACK, protocol));
      send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.CONFIGURATION, PacketType.Server.FINISH_CONFIGURATION, protocol));

      channel.pipeline().addBefore("decoder", "plugin-decoder", new ChannelInboundHandlerAdapter());
      receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.CONFIGURATION, PacketType.Client.FINISH_CONFIGURATION, protocol));
      // Protocol 776 uses ID 10 for both play difficulty and configuration store cookie.
      ByteBuf difficulty = packet(PacketTypeRegistries.clientbound(), ConnectionState.PLAY, PacketType.Server.SERVER_DIFFICULTY, protocol)
        .writeByte(3).writeBoolean(false);
      assertTrue(channel.writeOutbound(difficulty));
      ByteBuf forwarded = channel.readOutbound();
      try {
        assertEquals("0a0300", ByteBufUtil.hexDump(forwarded));
        assertEquals(ConnectionState.PLAY, binding.connectionState());
        assertNull(channel.readInbound());
        assertNull(channel.readOutbound());
      } finally {
        forwarded.release();
      }
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void tracksLoginAckBeforeViaMovesTheLegacyDecompressor() {
    for (int protocol : new int[]{778, 779}) {
      for (int threshold : new int[]{256, 16, 0}) {
        EmbeddedChannel channel = channelWithViaCodecs();
        try (Binding binding = bindAndHandshake(channel, protocol)) {
          sendFramedLoginSuccess(channel, binding, threshold);
          receive(channel, packet(binding, PacketType.Client.OPTIONS_APPLIED));
          assertEquals(ConnectionState.LOGIN, binding.connectionState());

          // Legacy servers install decompression after Via. Via moves it on the first read.
          channel.pipeline().remove("via-compression-options");
          channel.pipeline().addAfter("via-decoder", "decompress", decompressor());
          receive(channel, compressionEnvelope(packet(binding, PacketType.Client.LOGIN_ACK), threshold == 0));
          assertEquals(ConnectionState.CONFIGURATION, binding.connectionState());
          assertTraffic(binding, PacketType.Client.LOGIN_ACK, 1, 1);

          channel.pipeline().remove("decompress");
          channel.pipeline().addBefore("via-decoder", "decompress", decompressor());
          send(channel, packet(binding, PacketType.Server.FINISH_CONFIGURATION));
          receive(channel, compressionEnvelope(packet(binding, PacketType.Client.FINISH_CONFIGURATION), threshold == 0));
          assertEquals(ConnectionState.PLAY, binding.connectionState());
          assertTraffic(binding, PacketType.Client.FINISH_CONFIGURATION, 1, 1);
        } finally {
          channel.finishAndReleaseAll();
        }
      }
    }
  }

  @Test
  void doesNotUnwrapLoginAckAfterViaHasMovedDecompression() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndHandshake(channel, 779)) {
      send(channel, packet(binding, PacketType.Server.APPLY_OPTIONS).writeByte(2));
      receive(channel, packet(binding, PacketType.Client.OPTIONS_APPLIED));
      channel.pipeline().addBefore("via-decoder", "decompress", decompressor());
      receive(channel, compressionEnvelope(compressionEnvelope(packet(binding, PacketType.Client.LOGIN_ACK))));
      assertEquals(ConnectionState.LOGIN, binding.connectionState());
      receive(channel, compressionEnvelope(packet(binding, PacketType.Client.LOGIN_ACK)));
      assertEquals(ConnectionState.CONFIGURATION, binding.connectionState());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void onlyInspectsTheFirstFrameAfterViaAppliesOptions() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndHandshake(channel, 779)) {
      receive(channel, packet(binding, PacketType.Client.OPTIONS_APPLIED));
      channel.pipeline().addAfter("via-decoder", "decompress", new ChannelInboundHandlerAdapter());
      ByteBuf malformed = compressionEnvelope(packet(binding, PacketType.Client.LOGIN_ACK).writeByte(0));
      byte[] expected = ByteBufUtil.getBytes(malformed);
      assertTrue(channel.writeInbound(malformed));
      assertPacketBytes(expected, channel.readInbound());
      assertEquals(ConnectionState.LOGIN, binding.connectionState());

      receive(channel, compressionEnvelope(packet(binding, PacketType.Client.LOGIN_ACK)));
      assertEquals(ConnectionState.LOGIN, binding.connectionState());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void tracksViaBackwardsFramedLoginBeforePaperEnablesCompression() {
    for (int threshold : new int[]{256, 16, 0}) {
      EmbeddedChannel channel = channelWithViaCodecs();
      AtomicInteger cookies = new AtomicInteger();
      PacketSubscription listener = PacketEventBus.addListener(event -> cookies.incrementAndGet(), PacketType.Server.COOKIE_REQUEST);
      try (Binding binding = bindAndHandshake(channel, 777)) {
        sendFramedLoginSuccess(channel, binding, threshold);
        assertEquals(ConnectionState.LOGIN, binding.connectionState());
        ByteBuf incoming = compressionEnvelope(packet(binding, PacketType.Client.LOGIN_ACK), threshold == 0);
        byte[] expected = ByteBufUtil.getBytes(incoming);
        assertTrue(channel.writeInbound(incoming));
        assertPacketBytes(expected, channel.readInbound());
        assertEquals(ConnectionState.CONFIGURATION, binding.connectionState());
        assertTraffic(binding, PacketType.Client.LOGIN_ACK, 1, 1);

        // ID 0 changes from cookie request to bundle delimiter.
        ByteBuf cookie = packet(binding, PacketType.Server.COOKIE_REQUEST);
        ByteBufStreamCodecs.VARINT_STRING.encode(cookie, "test:cookie");
        send(channel, cookie);
        send(channel, packet(binding, PacketType.Server.FINISH_CONFIGURATION));
        receive(channel, packet(binding, PacketType.Client.FINISH_CONFIGURATION));
        assertEquals(ConnectionState.PLAY, binding.connectionState());
        send(channel, packet(binding, PacketType.Server.BUNDLE_DELIMITER));
        assertEquals(1, cookies.get());
        assertTraffic(binding, PacketType.Server.BUNDLE_DELIMITER, 1, 1);
      } finally {
        PacketEventBus.removeListener(listener);
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void framedLoginSuccessEntersPlayDirectlyOnLegacyClients() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndHandshake(channel, 763)) {
      sendFramedLoginSuccess(channel, binding, 256);
      assertEquals(ConnectionState.PLAY, binding.connectionState());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void onlyAcceptsAnExactFramedLoginAcknowledgement() {
    for (byte[] frame : new byte[][]{{0, 3, 0}, {0, 2}, {1, 3}}) {
      EmbeddedChannel channel = channelWithViaCodecs();
      try (Binding binding = bindAndHandshake(channel, 777)) {
        sendFramedLoginSuccess(channel, binding, 256);
        assertTrue(channel.writeInbound(Unpooled.wrappedBuffer(frame.clone())));
        assertPacketBytes(frame, channel.readInbound());
        assertEquals(ConnectionState.LOGIN, binding.connectionState());
      } finally {
        channel.finishAndReleaseAll();
      }
    }
  }

  @Test
  void plainLoginSuccessDoesNotEnableFramedAcknowledgements() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndHandshake(channel, 777)) {
      send(channel, packet(binding, PacketType.Server.SET_COMPRESSION).writeByte(16));
      send(channel, packet(binding, PacketType.Server.SUCCESS));
      receive(channel, compressionEnvelope(packet(binding, PacketType.Client.LOGIN_ACK)));
      assertEquals(ConnectionState.LOGIN, binding.connectionState());
      receive(channel, packet(binding, PacketType.Client.LOGIN_ACK));
      assertEquals(ConnectionState.CONFIGURATION, binding.connectionState());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  private static void sendFramedLoginSuccess(EmbeddedChannel channel, Binding binding, int threshold) {
    ByteBuf setup = packet(binding, PacketType.Server.SET_COMPRESSION);
    ByteBufStreamCodecs.VARINT.encode(setup, threshold);

    // The payload is opaque to the binding. Pad it to exercise compression independently of the ACK.
    ByteBuf success = packet(binding, PacketType.Server.SUCCESS).writeZero(32);
    int size = success.readableBytes();
    ByteBuf outgoing = compressionEnvelope(success, size >= threshold);
    byte[] expected = ByteBufUtil.getBytes(outgoing);
    if (binding.protocolVersion() >= 778) {
      // Via sends all three frames before the sender can move back next to via-encoder.
      channel.pipeline().addBefore("via-encoder", "via-compression-options", new ChannelOutboundHandlerAdapter());
      ByteBuf options = packet(binding, PacketType.Server.APPLY_OPTIONS).writeByte(2);
      assertTrue(channel.writeOutbound(setup, options, outgoing));
      release(channel.readOutbound());
      release(channel.readOutbound());
    } else {
      send(channel, setup);
      assertTrue(channel.writeOutbound(outgoing));
    }
    assertPacketBytes(expected, channel.readOutbound());
    assertTraffic(binding, PacketType.Server.SUCCESS, 1, size);
  }

  @Test
  void tracksFinishConfigurationWhileViaMovesForCompression() {
    int protocolVersion = 776;
    EmbeddedChannel channel = channelWithViaCodecs();
    Binding binding = bindAndHandshake(channel, protocolVersion);

    send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.LOGIN, PacketType.Server.SUCCESS, protocolVersion));
    receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.LOGIN, PacketType.Client.LOGIN_ACK, protocolVersion));
    assertEquals(ConnectionState.CONFIGURATION, binding.connectionState());

    channel.pipeline().addBefore("via-decoder", "decompress", decompressor());
    receive(channel, compressionEnvelope(packet(
      PacketTypeRegistries.serverbound(),
      ConnectionState.CONFIGURATION,
      PacketType.Client.FINISH_CONFIGURATION,
      protocolVersion
    )));

    assertEquals(ConnectionState.PLAY, binding.connectionState());
    channel.runPendingTasks();
    assertImmediatelyBefore(channel, RECEIVER, "via-decoder");

    binding.close();
    assertFalse(channel.finishAndReleaseAll());
  }

  @Test
  void protocol5LoginRemainsUncompressedWhenViaRewindReplacesTheCompressor() {
    EmbeddedChannel channel = channelWithViaCodecs();
    try (Binding binding = bindAndHandshake(channel, 5)) {
      channel.pipeline().addBefore("via-encoder", "compress", compressor(true));
      channel.pipeline().replace("compress", "compress", new MessageToByteEncoder<ByteBuf>() {
        @Override
        protected void encode(ChannelHandlerContext context, ByteBuf packet, ByteBuf output) {
          output.writeBytes(packet);
        }
      });
      ByteBuf success = packet(binding, PacketType.Server.SUCCESS);
      ByteBufStreamCodecs.VARINT_STRING.encode(success, "12345678-1234-1234-1234-123456789abc");
      ByteBufStreamCodecs.VARINT_STRING.encode(success, "Alex");
      byte[] expected = ByteBufUtil.getBytes(success);
      assertTrue(channel.writeOutbound(success));
      assertPacketBytes(expected, channel.readOutbound());
      assertEquals(ConnectionState.PLAY, binding.connectionState());
      assertTraffic(binding, PacketType.Server.SUCCESS, 1, expected.length);
      assertImmediatelyBefore(channel, SENDER, "via-encoder");
      assertTrue(channel.isOpen());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void tracksLegacyLoginSuccessWhileViaMovesForCompression() {
    int protocolVersion = 763;
    EmbeddedChannel channel = channelWithViaCodecs();
    Binding binding = bindAndHandshake(channel, protocolVersion);

    channel.pipeline().addBefore("via-encoder", "compress", compressor(false));
    send(channel, packet(
      PacketTypeRegistries.clientbound(),
      ConnectionState.LOGIN,
      PacketType.Server.SUCCESS,
      protocolVersion
    ));

    assertEquals(ConnectionState.PLAY, binding.connectionState());
    channel.runPendingTasks();
    assertImmediatelyBefore(channel, SENDER, "via-encoder");

    binding.close();
    assertFalse(channel.finishAndReleaseAll());
  }

  private static Channel wrapChannel(Channel channel) {
    return wrapChannel(channel, false);
  }

  private static void assertUnsupportedProtocolDisconnect(EmbeddedChannel channel, int protocol) {
    ByteBuf frame = channel.readOutbound();
    assertNotNull(frame);
    try {
      assertEquals(0, ByteBufStreamCodecs.VARINT.decode(frame));
      String reason = new JsonParser().parse(ByteBufStreamCodecs.VARINT_STRING.decode(frame)).getAsString();
      assertEquals("Your client uses Minecraft protocol " + protocol + ", which this version of Intave does not support."
        + "\nSelect the server's Minecraft version in your launcher and reconnect, or ask server staff to update Intave.", reason);
      assertFalse(frame.isReadable());
    } finally {
      frame.release();
    }
    assertNull(channel.readOutbound());
  }

  private static void assertDisconnect(EmbeddedChannel channel, Binding binding, PacketDirection failedDirection, String packetDescription) {
    ByteBuf frame = channel.readOutbound();
    assertNotNull(frame);
    try {
      int protocol = binding.protocolVersion();
      ConnectionState state = binding.connectionState();
      assertEquals(PacketTypeRegistries.clientbound().idOf(state, PacketType.Server.DISCONNECT, protocol),
        ByteBufStreamCodecs.VARINT.decode(frame));
      String summary = failedDirection == PacketDirection.SERVERBOUND
        ? "The server could not read a packet from your Minecraft client."
        : "The server could not process an outgoing packet.";
      String reason = state == ConnectionState.LOGIN || protocol < 765
        ? new JsonParser().parse(ByteBufStreamCodecs.VARINT_STRING.decode(frame)).getAsString()
        : assertInstanceOf(StringTag.class, ByteBufStreamCodecs.TAG.decode(frame)).getValue();
      assertEquals(summary + "\n" + packetDescription + " | Phase " + state + " | Protocol " + protocol
        + "\nPlease reconnect. If this happens again, share this message with server staff.", reason);
      assertFalse(frame.isReadable());
    } finally {
      frame.release();
    }
    assertNull(channel.readOutbound());
  }

  private void assertLogged(String operation, Throwable failure, ConnectionState state, int protocol) {
    String output = errors.toString(StandardCharsets.UTF_8);
    String context = "Exception while " + operation + " packet";
    assertTrue(output.contains(context), output);
    assertEquals(output.indexOf(context), output.lastIndexOf(context), "Log each processing failure once");
    assertTrue(output.contains("state=" + state + ", protocol=" + protocol), output);
    assertTrue(output.contains("channel="), output);
    assertTrue(output.contains(failure.toString()), output);
    assertTrue(output.contains("\tat " + failure.getStackTrace()[0]), output);
  }

  private static Channel wrapChannel(Channel channel, boolean wrapPipeline) {
    return (Channel) Proxy.newProxyInstance(
      Channel.class.getClassLoader(),
      new Class<?>[]{Channel.class},
      (proxy, method, arguments) -> {
        if (method.getName().equals("equals")) {
          return proxy == arguments[0];
        }
        if (wrapPipeline && method.getName().equals("pipeline")) {
          // ProtocolLib 4.8 returns its channel wrapper from PipelineProxy.channel().
          return Proxy.newProxyInstance(
            ChannelPipeline.class.getClassLoader(),
            new Class<?>[]{ChannelPipeline.class},
            (pipelineProxy, pipelineMethod, pipelineArguments) -> pipelineMethod.getName().equals("channel")
              ? proxy
              : pipelineMethod.invoke(channel.pipeline(), pipelineArguments)
          );
        }
        return method.invoke(channel, arguments);
      }
    );
  }

  private static EmbeddedChannel channelWithViaCodecs() {
    EmbeddedChannel channel = new EmbeddedChannel();
    channel.pipeline().addLast("via-decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("via-encoder", new ChannelOutboundHandlerAdapter());
    return channel;
  }

  private static Binding bindAndHandshake(EmbeddedChannel channel, int protocolVersion) {
    Binding binding = Binding.bind(channel);
    receive(channel, handshake(protocolVersion));
    cacheTestUser(binding);
    return binding;
  }

  private static void cacheTestUser(Binding binding) {
    // Packet events need a user lookup; cache a test user without requiring a running Bukkit server.
    try {
      Field user = Binding.class.getDeclaredField("user");
      user.setAccessible(true);
      user.set(binding, Proxy.newProxyInstance(
        User.class.getClassLoader(), new Class<?>[]{User.class}, (proxy, method, arguments) -> null
      ));
    } catch (ReflectiveOperationException failure) {
      throw new AssertionError(failure);
    }
  }

  private static Binding bindAndPlay(EmbeddedChannel channel, int protocolVersion) {
    Binding binding = bindAndHandshake(channel, protocolVersion);
    send(channel, packet(PacketTypeRegistries.clientbound(), ConnectionState.LOGIN, PacketType.Server.SUCCESS, protocolVersion));
    if (binding.connectionState() == ConnectionState.LOGIN) {
      receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.LOGIN, PacketType.Client.LOGIN_ACK, protocolVersion));
      receive(channel, packet(PacketTypeRegistries.serverbound(), ConnectionState.CONFIGURATION, PacketType.Client.FINISH_CONFIGURATION, protocolVersion));
    }
    assertEquals(ConnectionState.PLAY, binding.connectionState());
    return binding;
  }

  private static ByteBuf heldSlot(int protocolVersion, int slot) {
    return packet(PacketTypeRegistries.serverbound(), ConnectionState.PLAY, PacketType.Client.HELD_ITEM_SLOT_IN, protocolVersion)
      .writeShort(slot);
  }

  private static void assertHeldSlot(EmbeddedChannel channel, int protocolVersion, int slot) {
    ByteBuf forwarded = channel.readInbound();
    try {
      assertEquals(1, forwarded.refCnt());
      assertEquals(PacketTypeRegistries.serverbound().idOf(ConnectionState.PLAY, PacketType.Client.HELD_ITEM_SLOT_IN, protocolVersion),
        ByteBufStreamCodecs.VARINT.decode(forwarded));
      assertEquals(slot, forwarded.readShort());
      assertFalse(forwarded.isReadable());
    } finally {
      forwarded.release();
    }
    assertNull(channel.readInbound());
  }

  private static ByteBuf handshake(int protocolVersion) {
    return handshake(protocolVersion, ConnectionState.LOGIN);
  }

  private static ByteBuf handshake(int protocolVersion, ConnectionState nextState) {
    // Use a supported registry version even when testing an unknown advertised protocol.
    MutableHandshakePacket packet = WirePackets.createPacket(ConnectionState.HANDSHAKING, PacketType.Client.SET_PROTOCOL, 764);
    packet.setProtocolVersion(protocolVersion);
    packet.setServerAddress("localhost");
    packet.setServerPort(25565);
    packet.setNextConnectionState(nextState);
    ByteBuf handshake = Unpooled.buffer();
    WirePackets.encodePacket(ConnectionState.HANDSHAKING, packet, 764, handshake);
    return handshake;
  }

  private static ByteBuf packet(Binding binding, PacketType type) {
    var registry = type.direction() == PacketDirection.SERVERBOUND ? PacketTypeRegistries.serverbound() : PacketTypeRegistries.clientbound();
    return packet(registry, binding.connectionState(), type, binding.protocolVersion());
  }

  private static ByteBuf packet(
    PacketTypeRegistry<?> registry,
    ConnectionState state,
    PacketType typeName,
    int protocolVersion
  ) {
    ByteBuf packet = Unpooled.buffer();
    ByteBufStreamCodecs.VARINT.encode(packet, registry.idOf(state, typeName, protocolVersion));
    return packet;
  }

  private static ByteBuf compressionEnvelope(ByteBuf packet) {
    return compressionEnvelope(packet, false);
  }

  private static ByteBuf compressionEnvelope(ByteBuf packet, boolean compressed) {
    ByteBuf envelope = Unpooled.buffer();
    try {
      ByteBufStreamCodecs.VARINT.encode(envelope, compressed ? packet.readableBytes() : 0);
      if (!compressed) {
        envelope.writeBytes(packet);
      } else {
        Deflater deflater = new Deflater();
        try {
          deflater.setInput(ByteBufUtil.getBytes(packet));
          deflater.finish();
          byte[] bytes = new byte[256];
          while (!deflater.finished()) {
            envelope.writeBytes(bytes, 0, deflater.deflate(bytes));
          }
        } finally {
          deflater.end();
        }
      }
      return envelope;
    } finally {
      assertTrue(packet.release());
    }
  }

  private static MessageToMessageDecoder<ByteBuf> decompressor() {
    return new MessageToMessageDecoder<ByteBuf>() {
      @Override
      protected void decode(ChannelHandlerContext context, ByteBuf envelope, List<Object> output) {
        output.add(CompressionRescue.copyPacket(envelope));
      }
    };
  }

  private static MessageToMessageEncoder<ByteBuf> compressor(boolean compressed) {
    return new MessageToMessageEncoder<ByteBuf>() {
      @Override
      protected void encode(ChannelHandlerContext context, ByteBuf packet, List<Object> output) {
        output.add(compressionEnvelope(packet.copy(), compressed));
      }
    };
  }

  private static void assertPacketBytes(byte[] expected, ByteBuf forwarded) {
    assertNotNull(forwarded);
    try {
      assertArrayEquals(expected, ByteBufUtil.getBytes(forwarded));
    } finally {
      forwarded.release();
    }
  }

  private static void receive(EmbeddedChannel channel, ByteBuf packet) {
    assertTrue(channel.writeInbound(packet));
    release(channel.readInbound());
  }

  private static void send(EmbeddedChannel channel, ByteBuf packet) {
    assertTrue(channel.writeOutbound(packet));
    release(channel.readOutbound());
  }

  private static void assertImmediatelyBefore(EmbeddedChannel channel, String handler, String anchor) {
    List<String> names = channel.pipeline().names();
    assertEquals(names.indexOf(handler) + 1, names.indexOf(anchor));
  }

  private static void assertTraffic(Binding binding, PacketType type, long count, long bytes) {
    var actual = binding.packetCounters().stream().filter(counter -> counter.type() == type).findFirst().orElseThrow();
    assertEquals(count, actual.count(), type.registryName());
    assertEquals(bytes, actual.bytes(), type.registryName());
  }

  private static void release(ByteBuf buffer) {
    assertTrue(buffer.release());
  }
}
