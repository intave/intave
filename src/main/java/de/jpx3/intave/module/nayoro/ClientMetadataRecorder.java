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

package de.jpx3.intave.module.nayoro;

import ac.intave.samples.event.ClientMetadataEvent;
import ac.intave.samples.event.EventSink;
import ac.intave.samples.share.ClientSettings;
import com.google.common.collect.MapMaker;
import de.jpx3.intave.module.linker.packet.PacketEventSubscriber;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.contract.immutable.PayloadInPacket;
import de.jpx3.intave.packet.wire.client.ClientSettingsWirePacket.Preferences;
import de.jpx3.intave.packet.wire.payload.PayloadInWirePacket;
import de.jpx3.intave.packet.wire.payload.PayloadInWirePacket.ChannelRegistration;
import de.jpx3.intave.user.User;

import java.util.Iterator;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.function.Predicate;

public final class ClientMetadataRecorder implements PacketEventSubscriber {
  // A reconnect gets a fresh User, even if the previous session for that UUID is still being cleaned up.
  private final ConcurrentMap<User, State> states = new MapMaker().weakKeys().makeMap();
  private final Function<User, Set<EventSink>> sinks;

  ClientMetadataRecorder(Function<User, Set<EventSink>> sinks) {
    this.sinks = sinks;
  }

  @OnReceive
  public void settings(User user, Preferences packet) {
    ClientSettings settings = new ClientSettings(packet.locale(), packet.viewDistance(),
      enumValue(ClientSettings.ChatVisibility.values(), packet.chatVisibility()), packet.chatColors(),
      packet.skinParts(), packet.mainHand() == null ? null : ClientSettings.MainHand.valueOf(packet.mainHand().name()),
      packet.textFilteringEnabled(), packet.allowsListing(),
      enumValue(ClientSettings.ParticleStatus.values(), packet.particleStatus()));
    update(user, state -> {
      if (settings.equals(state.settings)) return false;
      state.settings = settings;
      return true;
    });
  }

  private static <T> T enumValue(T[] values, Integer ordinal) {
    return ordinal != null && ordinal >= 0 && ordinal < values.length ? values[ordinal] : null;
  }

  @OnReceive
  public void payload(User user, PayloadInPacket packet) {
    String brand = packet.clientBrand().orElse(null);
    if (brand != null) {
      update(user, state -> {
        if (Objects.equals(brand, state.brand)) return false;
        state.brand = brand;
        return true;
      });
    } else if (packet instanceof PayloadInWirePacket) {
      ((PayloadInWirePacket) packet).channelRegistration()
        .ifPresent(change -> update(user, state -> state.apply(change)));
    }
  }

  private void update(User user, Predicate<State> change) {
    State state = states.computeIfAbsent(user, ignored -> new State());
    Iterator<EventSink> recipients;
    ClientMetadataEvent snapshot;
    synchronized (state) {
      if (!change.test(state)) return;
      // The copy-on-write iterator fixes who was subscribed at the instant of this change.
      recipients = sinks.apply(user).iterator();
      if (!recipients.hasNext()) return;
      snapshot = state.snapshot();
    }
    recipients.forEachRemaining(snapshot::accept);
  }

  void start(User user, EventSink sink) {
    State state = states.computeIfAbsent(user, ignored -> new State());
    synchronized (state) {
      Set<EventSink> live = sinks.apply(user);
      if (live.contains(sink)) return;
      state.snapshot().accept(sink);
      live.add(sink);
    }
  }

  private static final class State {
    private static final int MAX_CHANNEL_CHARACTERS = 192 * 1024;
    private ClientSettings settings;
    private String brand;
    private final Set<String> channels = new TreeSet<>();
    private int channelCharacters;
    private boolean overflow;

    boolean apply(ChannelRegistration change) {
      if (overflow) return false;
      boolean changed = false;
      for (String name : change.names()) {
        if (change.register() ? channels.add(name) : channels.remove(name)) {
          changed = true;
          channelCharacters += (change.register() ? 1 : -1) * (name.length() + 4);
          if (channelCharacters > MAX_CHANNEL_CHARACTERS) {
            channels.clear();
            overflow = true;
            break;
          }
        }
      }
      return changed;
    }

    ClientMetadataEvent snapshot() {
      // Subscriptions begin after association. Only witnessed registrations can be confirmed,
      // and observing their removal cannot prove the connection has no other channels.
      return new ClientMetadataEvent(settings, brand, channels.isEmpty() ? null : channels, null, null);
    }
  }
}
