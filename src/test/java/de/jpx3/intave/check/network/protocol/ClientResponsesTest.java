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

package de.jpx3.intave.check.network.protocol;

import com.viaversion.nbt.tag.StringTag;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.ContainerSlotStatePacket;
import de.jpx3.intave.packet.contract.immutable.SetBeaconPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.chunk.ChunkBatchFinishedWirePacket;
import de.jpx3.intave.packet.wire.chunk.ChunkBatchReceivedWirePacket;
import de.jpx3.intave.packet.wire.window.SetBeaconWirePacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.WindowClickType;
import de.jpx3.intave.user.User;
import org.junit.jupiter.api.Test;

import java.util.function.Consumer;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.share.WindowClickType.*;
import static org.junit.jupiter.api.Assertions.*;

final class ClientResponsesTest extends ProtocolPacketTestBase {
  private void profiles(Consumer<User> scenario) {
    for (int protocol = 768; protocol <= 779; protocol++) {
      var user = user(protocol);
      var constraints = new Constraints(user, check);
      linker.linkSubscriptionsIn(constraints);
      send(user, WirePackets.createPlayPacket(Server.LOGIN, protocol));
      if (protocol >= 769) {
        receive(user, PLAYER_LOADED);
      }
      end(user);
      scenario.accept(user);
      linker.removeSubscriptionsOf(constraints);
    }
  }

  private void send(User user, Packet packet) {
    PacketEventBus.dispatch(new PacketSendEvent(user, packet));
  }

  private void end(User user) {
    receive(user, CLIENT_TICK_END);
    assertTrue(diagnostics.isEmpty(), diagnostics::toString);
  }

  private void conflict(User user, String reason) {
    int before = reports;
    assertFalse(receive(user, CLIENT_TICK_END).isCancelled());
    assertEquals(before + 1, reports, () -> user.protocolVersion() + " expected " + reason + " " + diagnostics);
    assertEquals(1, diagnostics.size(), diagnostics::toString);
    assertTrue(diagnostics.get(0).contains(reason), diagnostics::toString);
    diagnostics.clear();
  }

  @Test
  void loadedIsOncePerForwardedLoadEvenAcrossTicks() {
    profiles(user -> {
      int protocol = user.protocolVersion();
      if (protocol < 769) {
        return;
      }
      var respawn = WirePackets.createPlayPacket(Server.RESPAWN, protocol);
      PacketEventBus.dispatch(new PacketSendEvent(user, respawn, true));
      receive(user, PLAYER_LOADED);
      conflict(user, "duplicate player loaded");
      send(user, respawn);
      receive(user, PLAYER_LOADED);
      end(user);
      receive(user, PLAYER_LOADED);
      conflict(user, "duplicate player loaded");
      send(user, respawn);
      send(user, respawn);
      receive(user, PLAYER_LOADED);
      end(user);
      receive(user, PLAYER_LOADED);
      end(user);
    });
  }

  @Test
  void countAndRateFollowForwardedBatchesIncludingEmptyBatchesAndRespawn() {
    profiles(user -> {
      PacketEventBus.dispatch(new PacketSendEvent(user, new ChunkBatchFinishedWirePacket(1), true));
      ack(user, 3.5F);
      conflict(user, "without a batch");
      send(user, new ChunkBatchFinishedWirePacket(1));
      send(user, new ChunkBatchFinishedWirePacket(0));
      ack(user, 1.75F);
      ack(user, 1.75F);
      end(user);
      send(user, new ChunkBatchFinishedWirePacket(0));
      send(user, WirePackets.createPlayPacket(Server.RESPAWN, user.protocolVersion()));
      ack(user, 1.75F);
      if (user.protocolVersion() >= 769) {
        receive(user, PLAYER_LOADED);
      }
      end(user);
      send(user, new ChunkBatchFinishedWirePacket(0));
      ack(user, 1.76F);
      conflict(user, "impossible chunk rate");
      receive(user, CONFIGURATION_ACK);
      send(user, WirePackets.createPlayPacket(Server.LOGIN, user.protocolVersion()));
      send(user, new ChunkBatchFinishedWirePacket(0));
      ack(user, 3.5F);
      end(user);
      ack(user, 3.5F);
      conflict(user, "without a batch");
    });
  }

  @Test
  void lateAttachmentWaitsForMatchedFeedbackBeforeCheckingAcknowledgements() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(Modules.feedback());
      var user = user(779);
      linker.linkSubscriptionsIn(new Constraints(user, check));
      end(user);
      ack(user, 42F);
      sign(user, 3, true);
      end(user);
      confirm(user);
      send(user, new ChunkBatchFinishedWirePacket(1));
      ack(user, 42F);
      end(user);
      ack(user, 42F);
      conflict(user, "without a batch");
    }
  }

  @Test
  void vanillaRoundingAtBothLimitsAndSaturatedSampleWeight() {
    profiles(user -> {
      double mean = 2_000_000;
      for (int i = 1; i <= 65; i++) {
        int weight = Math.min(49, i);
        double sample = i % 2 == 0 ? mean * 3 : mean / 3;
        mean = (mean * weight + sample) / (weight + 1);
        send(user, new ChunkBatchFinishedWirePacket(8));
        ack(user, (float) (7_000_000 / mean));
      }
      end(user);
      send(user, new ChunkBatchFinishedWirePacket(8));
      ack(user, (float) (7_000_000 / mean * 1.02));
      conflict(user, "weight=49");
      for (float invalid : new float[]{0F, -1F, Float.NaN, Float.POSITIVE_INFINITY}) {
        send(user, new ChunkBatchFinishedWirePacket(8));
        ack(user, invalid);
        conflict(user, "impossible chunk rate");
      }
    });
  }

  private void ack(User user, float rate) {
    receive(user, CHUNK_BATCH_RECEIVED, new ChunkBatchReceivedWirePacket(rate));
  }

  @Test
  void aRespawnCanCloseAnEditorBeforeTheNewPlayerIsConfirmed() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(Modules.feedback());
      profiles(user -> {
        if (user.protocolVersion() != 768) {
          return;
        }
        send(user, editor(user, 3, true));
        send(user, WirePackets.createPlayPacket(Server.RESPAWN, 768));
        end(user);
        sign(user, 3, true);
        end(user);
        confirm(user);
        sign(user, 3, true);
        conflict(user, "no matching sign editor");

        open(user, 134, 9);
        send(user, WirePackets.createPlayPacket(Server.RESPAWN, 768));
        end(user);
        receive(user, BEACON);
        close(user, 134);
        end(user);
        confirm(user);
        receive(user, BEACON);
        conflict(user, "no beacon menu");
      });
    }
  }

  @Test
  void editorHistoryOverflowAllowsMultipleOutstandingRepliesUntilFeedback() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(Modules.feedback());
      profiles(user -> {
        for (int i = 0; i < 65; i++) {
          send(user, editor(user, i, true));
        }
        for (int i = 0; i < 65; i++) {
          sign(user, i, true);
        }
        end(user);
        confirm(user);
        send(user, editor(user, 81, true));
        confirm(user);
        sign(user, 81, true);
        end(user);
        sign(user, 81, true);
        conflict(user, "no matching sign editor");
      });
    }
  }

  @Test
  void signUpdatesConsumeOnlyMatchingEditorOpens() {
    profiles(user -> {
      var front = editor(user, 3, true);
      PacketEventBus.dispatch(new PacketSendEvent(user, front, true));
      sign(user, 3, true);
      conflict(user, "no matching sign editor");
      send(user, front);
      sign(user, 3, false);
      conflict(user, "no matching sign editor");
      sign(user, 4, true);
      conflict(user, "no matching sign editor");
      send(user, editor(user, 4, false));
      sign(user, 3, true);
      sign(user, 4, false);
      end(user);
      sign(user, 4, false);
      conflict(user, "no matching sign editor");
    });
  }

  private Packet editor(User user, int x, boolean front) {
    return roundTrip(CLIENTBOUND, Server.OPEN_SIGN_EDITOR, user.protocolVersion(), out -> {
      BlockPosition.WIRE_STREAM_CODEC.encode(out, new BlockPosition(x, 64, -7));
      if (user.protocolVersion() >= 777) {
        VARINT.encode(out, front ? 1 : 0);
      } else {
        out.writeBoolean(front);
      }
    });
  }

  private void sign(User user, int x, boolean front) {
    Packet packet = roundTrip(SERVERBOUND, UPDATE_SIGN, user.protocolVersion(), out -> {
      BlockPosition.WIRE_STREAM_CODEC.encode(out, new BlockPosition(x, 64, -7));
      if (user.protocolVersion() < 777) {
        out.writeBoolean(front);
      }
      for (int i = 0; i < 4; i++) {
        VARINT_STRING.encode(out, "line");
      }
      if (user.protocolVersion() >= 777) {
        VARINT.encode(out, front ? 1 : 0);
      }
    });
    receive(user, UPDATE_SIGN, packet);
  }

  @Test
  void ignoredEditorOpenCanLeaveAnEarlierEditorVisible() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(Modules.feedback());
      profiles(user -> {
        send(user, editor(user, 3, true));
        send(user, editor(user, 4, false));
        confirm(user);
        sign(user, 3, true);
        end(user);
        sign(user, 4, false);
        conflict(user, "no matching sign editor");
      });
    }
  }

  @Test
  void crafterToggleRequiresAMatchingPickupOrEnablingSwap() {
    profiles(user -> {
      toggle(user, 2, false);
      conflict(user, "no crafter open");
      open(user, 134, 7);
      toggle(user, 2, false);
      click(user, 134, 2, PICKUP);
      toggle(user, 2, true);
      click(user, 134, 2, SWAP);
      end(user);
      toggle(user, 9, false);
      conflict(user, "invalid crafter slot");
      toggle(user, 2, false);
      click(user, 134, 2, SWAP);
      conflict(user, "expected crafter click");
      toggle(user, 2, true);
      click(user, 134, 3, PICKUP);
      conflict(user, "expected crafter click");
      toggle(user, 2, true);
      click(user, 135, 2, PICKUP);
      conflict(user, "expected crafter click");
      toggle(user, 2, true);
      conflict(user, "missing WINDOW_CLICK");
      toggle(user, 2, true);
      receive(user, SETTINGS);
      click(user, 134, 2, PICKUP);
      conflict(user, "missing WINDOW_CLICK");
    });
  }

  private void toggle(User user, int slot, boolean enabled) {
    ContainerSlotStatePacket packet = roundTrip(SERVERBOUND, CONTAINER_SLOT_STATE_CHANGED, user.protocolVersion(), out -> {
      VARINT.encode(out, slot);
      VARINT.encode(out, 134);
      out.writeBoolean(enabled);
    });
    assertEquals(slot, packet.slot());
    assertEquals(134, packet.containerId());
    assertEquals(enabled, packet.enabled());
    receive(user, CONTAINER_SLOT_STATE_CHANGED, packet);
  }

  private void click(User user, int container, int slot, WindowClickType type) {
    int protocol = user.protocolVersion();
    Packet packet = roundTrip(SERVERBOUND, WINDOW_CLICK, protocol, out -> {
      VARINT.encode(out, container);
      VARINT.encode(out, 0);
      out.writeShort(slot).writeByte(0);
      VARINT.encode(out, type.ordinal());
      VARINT.encode(out, 0);
      if (protocol >= 770) {
        out.writeBoolean(false);
      } else {
        ItemStack.codecFor(protocol).encode(out, null);
      }
    });
    receive(user, WINDOW_CLICK, packet);
  }

  @Test
  void beaconMustCloseTheSameWindowAndCannotBeReplayed() {
    profiles(user -> {
      int beacon = user.protocolVersion() >= 778 ? 10 : 9;
      open(user, 12, 7);
      receive(user, BEACON);
      conflict(user, "no beacon menu");
      open(user, 134, beacon);
      SetBeaconPacket packet = roundTrip(SERVERBOUND, BEACON, user.protocolVersion(), out -> {
        out.writeBoolean(true).writeByte(1);
        out.writeBoolean(true).writeByte(2);
      });
      assertEquals(1, packet.primaryEffect());
      assertEquals(2, packet.secondaryEffect());
      receive(user, BEACON, packet);
      receive(user, KEEP_ALIVE_IN);
      close(user, 134);
      end(user);
      receive(user, BEACON);
      conflict(user, "no beacon menu");
      open(user, 135, beacon);
      receive(user, BEACON, new SetBeaconWirePacket(1, null));
      close(user, 134);
      conflict(user, "wrong container");
      receive(user, BEACON);
      conflict(user, "missing WINDOW_CLOSE");
    });
  }

  @Test
  void oldScreenRemainsPossibleOnlyUntilTheReplacementIsAcknowledged() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(Modules.feedback());
      profiles(user -> {
        int protocol = user.protocolVersion();
        open(user, 134, 7);
        open(user, 135, protocol >= 778 ? 10 : 9);
        toggle(user, 2, true);
        click(user, 134, 2, PICKUP);
        end(user);
        confirm(user);
        toggle(user, 2, true);
        conflict(user, "no crafter open");
        receive(user, BEACON);
        close(user, 135);
        end(user);
      });
    }
  }

  private void confirm(User user) {
    send(user, roundTrip(CLIENTBOUND, Server.PING, user.protocolVersion(), out -> out.writeInt(7)));
    receive(user, PONG, roundTrip(SERVERBOUND, PONG, user.protocolVersion(), out -> out.writeInt(7)));
  }

  private void open(User user, int container, int menu) {
    send(user, roundTrip(CLIENTBOUND, Server.OPEN_WINDOW, user.protocolVersion(), out -> {
      VARINT.encode(out, container);
      VARINT.encode(out, menu);
      TRUSTED_TAG.encode(out, new StringTag("Menu"));
    }));
  }

  private void close(User user, int container) {
    receive(user, CLOSE_WINDOW, roundTrip(SERVERBOUND, CLOSE_WINDOW, user.protocolVersion(), out -> VARINT.encode(out, container)));
  }
}
