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

import ac.intave.samples.event.EventSink;
import ac.intave.samples.event.FlyStateUpdateEvent;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscriber;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packet.PacketEventSubscriber;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.AbilityInPacket;
import de.jpx3.intave.packet.contract.immutable.AbilityOutPacket;
import de.jpx3.intave.packet.contract.immutable.GameStateChangePacket;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserLocal;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;

import java.util.Objects;
import java.util.function.BiConsumer;

import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.GameStateChangeType.CHANGE_GAME_MODE;

/** Keeps client observations independent of the server's flight permission and state. */
public final class PlayerFlightRecorder implements PacketEventSubscriber, BukkitEventSubscriber {
  private final UserLocal<State> states = UserLocal.withInitial(State::new);
  private final BiConsumer<? super User, ? super FlyStateUpdateEvent> emitter;

  PlayerFlightRecorder(BiConsumer<? super User, ? super FlyStateUpdateEvent> emitter) {
    this.emitter = emitter;
  }

  @OnReceive(stage = BEFORE)
  public void clientAbilities(User user, AbilityInPacket packet) {
    State state = states.get(user);
    synchronized (state) {
      // A rejected request is still a client observation, not server confirmation.
      state.clientFlying = packet.requestedFlying();
      emitIfChanged(user, state);
    }
  }

  @OnSend
  public void serverAbilities(User user, AbilityOutPacket packet) {
    State state = states.get(user);
    synchronized (state) {
      state.allowFlight = packet.flyingAllowed();
      state.flySpeed = finiteSpeed(packet.flyingSpeed());
      state.serverFlying = packet.flying();
      emitIfChanged(user, state);
    }
  }

  @OnSend
  public void gameMode(User user, GameStateChangePacket packet) {
    if (packet.gameStateChangeType() != CHANGE_GAME_MODE) {
      return;
    }
    GameMode gameMode = GameMode.byId((int) (packet.value() + 0.5F));
    updateGameMode(user, gameMode == GameMode.NOT_SET ? null : gameMode.name());
  }

  @BukkitEventSubscription(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void flight(PlayerToggleFlightEvent event) {
    if (event.isCancelled()) {
      return;
    }
    User user = UserRepository.userOf(event.getPlayer());
    State state = states.get(user);
    synchronized (state) {
      // Accepted client toggles need not produce an outgoing abilities packet.
      state.serverFlying = event.isFlying();
      emitIfChanged(user, state);
    }
  }

  @BukkitEventSubscription(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void gameMode(PlayerGameModeChangeEvent event) {
    if (!event.isCancelled()) {
      updateGameMode(UserRepository.userOf(event.getPlayer()), gameModeName(event.getNewGameMode()));
    }
  }

  private static String gameModeName(org.bukkit.GameMode gameMode) {
    return gameMode == null ? null : gameMode.name();
  }

  private void updateGameMode(User user, String gameMode) {
    State state = states.get(user);
    synchronized (state) {
      state.gameMode = gameMode;
      emitIfChanged(user, state);
    }
  }

  /** Called on the player's owning thread, while the sink is still private. */
  void start(User user, EventSink sink, Runnable attachSink) {
    State state = states.get(user);
    synchronized (state) {
      Player player = user.player();
      state.allowFlight = player.getAllowFlight();
      state.flySpeed = finiteSpeed(player.getFlySpeed() / 2.0F);
      state.gameMode = gameModeName(player.getGameMode());
      state.serverFlying = player.isFlying();
      FlyStateUpdateEvent snapshot = state.snapshot();
      snapshot.accept(sink);
      state.lastEmitted = snapshot;
      attachSink.run();
    }
  }

  private void emitIfChanged(User user, State state) {
    FlyStateUpdateEvent next = state.snapshot();
    FlyStateUpdateEvent previous = state.lastEmitted;
    if (previous != null
      && Objects.equals(previous.allowFlight(), next.allowFlight())
      && Objects.equals(previous.flySpeed(), next.flySpeed())
      && Objects.equals(previous.gameMode(), next.gameMode())
      && Objects.equals(previous.clientFlying(), next.clientFlying())
      && Objects.equals(previous.serverFlying(), next.serverFlying())) {
      return;
    }
    state.lastEmitted = next;
    emitter.accept(user, next);
  }

  private static Float finiteSpeed(float speed) {
    return Float.isFinite(speed) ? speed : null;
  }

  private static final class State {
    private Boolean allowFlight;
    private Float flySpeed;
    private String gameMode;
    private Boolean clientFlying;
    private Boolean serverFlying;
    private FlyStateUpdateEvent lastEmitted;

    FlyStateUpdateEvent snapshot() {
      return new FlyStateUpdateEvent(allowFlight, flySpeed, gameMode, clientFlying, serverFlying);
    }
  }
}
