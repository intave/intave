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

package de.jpx3.intave.check.world;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.world.breakspeedlimiter.CompletionDurationCheck;
import de.jpx3.intave.check.world.breakspeedlimiter.RestartCheck;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;

import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.share.PlayerDigAction.*;

public final class BreakSpeedLimiter extends Check {
  private final CheckViolationLevelDecrementer decrementer;
  private final RestartCheck restart = new RestartCheck(this);
  private final CompletionDurationCheck completion = new CompletionDurationCheck(this);

  public BreakSpeedLimiter(IntavePlugin plugin) {
    super("BreakSpeedLimiter", "breakspeedlimiter");
    setupParts();
    decrementer = new CheckViolationLevelDecrementer(this, 0.15);
    startDecrementTask();
  }

  private void startDecrementTask() {
    Tasks.periodicNamed(
      "BreakSpeedLimiter.decrement",
      () -> UserRepository.applyOnOnlineUsers(user -> decrementer.decrement(user, 0.05)),
      40, 40
    ).startAsync();
  }

  public void setupParts() {
    appendCheckParts(completion, restart);
  }

  // Finish the break and schedule any block correction before Civbreak handles the stop at LATER.
  @OnReceive(priority = EARLY)
  public void receiveBlockAction(User user, Cancellable cancellable, BlockDigPacket packet) {
    if (cancellable.isCancelled()) {
      return;
    }
    PlayerDigAction action = packet.action();
    if (action != START_DESTROY_BLOCK && action != ABORT_DESTROY_BLOCK && action != STOP_DESTROY_BLOCK) {
      return;
    }
    BlockPosition position = packet.blockPosition();
    // Completion still needs to finish the break when restart cancels this stop.
    restart.receiveBlockAction(user, cancellable, action, position);
    completion.receiveBlockAction(user, cancellable, action, position);
  }

  public void refreshAfterCancelledBreak(User user, BlockPosition position) {
    Player player = user.player();
    Location location = position.toLocation(player.getWorld());
    Synchronizer.synchronize(user, () -> {
      player.updateInventory();
      user.sendBlockUpdate(location);
    });
  }
}
