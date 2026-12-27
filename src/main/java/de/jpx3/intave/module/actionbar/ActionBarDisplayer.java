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

import de.jpx3.intave.executor.task.Task;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.ActionBarDisplay;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.player.ActionBar;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;

import java.util.UUID;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import static de.jpx3.intave.packet.ListenerPriority.LATER;

public final class ActionBarDisplayer extends Module {
  private final ClickFeeder clickFeeder = new ClickFeeder();
  private final Lock lock = new ReentrantLock();

  @Override
  public void enable() {
    Modules.linker().packetPerfect().linkSubscriptionsIn(clickFeeder);
  }

  @OnSend(priority = LATER)
  public void suppressActionBar(User receiver, Cancellable cancellation, ActionBarDisplay packet) {
    if (packet.isActionBar() && inSubscription(receiver)) {
      cancellation.setCancelled(true);
    }
  }

  public void subscribe(User receiver, User target, DisplayType type) {
    if (!receiver.hasPlayer() || !target.hasPlayer()) {
      return;
    }
    try {
      lock.lock();
      receiver.setActionTarget(target.id());
      target.addActionReceiver(receiver.id(), type);
      startTaskFor(receiver);
    } finally {
      lock.unlock();
    }
  }

  public boolean inSubscription(User receiver) {
    return receiver.actionTarget() != null;
  }

  public void unsubscribe(User receiver) {
    try {
      lock.lock();
      UUID id = receiver.actionTarget();
      receiver.setActionTarget(null);
      User target = UserRepository.userOf(id);
      target.removeActionSubscription(receiver.id());
    } finally {
      lock.unlock();
    }
  }

  private void startTaskFor(User receiver) {
    if (!receiver.hasPlayer()) {
      return;
    }
    UUID target = receiver.actionTarget();
    int[] counter = {0};
    Task[] task = new Task[1];
    task[0] = Tasks.periodicNamed("ActionBarDisplayer.update", () -> {
      boolean cancelTask = counter[0]++ >= 20 * 60 * 15 || !receiver.hasPlayer() || !receiver.player().isOnline() || !inSubscription(receiver) || receiver.actionTarget() != target;
      User targetUser = UserRepository.userOf(target);
      cancelTask |= !targetUser.hasPlayer() || !targetUser.player().isOnline() || !targetUser.anyActionSubscriptions();
      if (cancelTask) {
//        System.out.println("CANCELLED " + counter[0] + " " + !receiver.hasPlayer() + " " + !receiver.player().isOnline() + " " + !inSubscription(receiver) + " " + (receiver.actionTarget() != target) + " " + !targetUser.hasPlayer() + " " + !targetUser.player().isOnline() + " " + !targetUser.anyActionSubscriptions());
        task[0].cancel();
        unsubscribe(receiver);
        return;
      }
      String text = targetUser.actionDisplayOf(DisplayType.CLICKS, receiver.language());
      if (text != null) {
        sendDisplay(receiver, target, text);
      }
    }, 1, 1).startUserSync(receiver);
  }

  void sendDisplay(User receiver, UUID target, String text) {
    Binding binding = receiver.binding();
    binding.executeOnEventLoop(() -> {
      if (target.equals(receiver.actionTarget())) {
        ActionBar.sendActionBar(receiver, text);
      }
    });
  }

  @Override
  public void disable() {
    Modules.linker().packetPerfect().removeSubscriptionsOf(clickFeeder);
  }
}
