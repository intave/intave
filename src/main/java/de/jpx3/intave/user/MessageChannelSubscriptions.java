package de.jpx3.intave.user;

import ac.intave.cloud.protocol.packets.player.ServerboundSetMessageChannels;

import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

public final class MessageChannelSubscriptions {
  private static final long NOT_LOADED = -1;
  private static final Set<MessageChannel> SESSION_ONLY = EnumSet.of(MessageChannel.DIAGNOSTIC_FLAGS, MessageChannel.CORRECTIONS);

  private final User user;
  private final Set<MessageChannel> pending = EnumSet.noneOf(MessageChannel.class);
  private volatile EnumSet<MessageChannel> sessionChannels = EnumSet.noneOf(MessageChannel.class);
  private volatile Set<String> active = Collections.emptySet();
  private long playerId = NOT_LOADED;
  private boolean closed;

  public MessageChannelSubscriptions(User user) {
    this.user = user;
    replaceActive(Collections.singleton(MessageChannel.ALERTS.id()));
  }

  public boolean active(MessageChannel channel) {
    return SESSION_ONLY.contains(channel) ? sessionChannels.contains(channel) : active.contains(channel.id());
  }

  public synchronized void toggle(MessageChannel channel) {
    if (closed) {
	    return;
    }

    if (SESSION_ONLY.contains(channel)) {
      EnumSet<MessageChannel> updated = sessionChannels.clone();
      if (!updated.remove(channel)) {
        updated.add(channel);
      }
      sessionChannels = updated;
      channel.setSubscribed(user.player(), updated.contains(channel));
      return;
    }

    Set<String> updated = new HashSet<>(active);
    if (active(channel)) {
	    updated.remove(channel.id());
    } else {
	    updated.add(channel.id());
    }

    replaceActive(updated);
    pending.add(channel);
    if (playerId != NOT_LOADED) {
	    save();
    }
  }

  public synchronized void apply(long id, Set<String> saved) {
    if (closed) {
	    return;
    }

    // A reply to a local change acknowledges it without replaying an older selection.
    if (id == playerId && !pending.isEmpty()) {
      if (saved.equals(active)) {
	      pending.clear();
      }
      return;
    }

    playerId = id;
    replaceActive(mergePending(saved));
    if (active.equals(saved)) {
	    pending.clear();
    } else {
	    save();
    }
  }

  // A login snapshot may arrive after the player has already toggled a channel.
  private Set<String> mergePending(Set<String> saved) {
    Set<String> merged = new HashSet<>(saved);
    for (MessageChannel channel : SESSION_ONLY) {
      merged.remove(channel.id());
    }
    for (MessageChannel channel : pending) {
      if (active(channel)) {
	      merged.add(channel.id());
      } else {
	      merged.remove(channel.id());
      }
    }
    return merged;
  }

  private void replaceActive(Set<String> updated) {
    for (MessageChannel channel : MessageChannel.values()) {
      if (SESSION_ONLY.contains(channel)) {
        continue;
      }
      boolean enabled = updated.contains(channel.id());
      if (enabled != active(channel)) {
	      channel.setSubscribed(user.player(), enabled);
      }
    }
    active = updated;
  }

  private void save() {
    Set<String> snapshot = active;
    user.transmitCloudPacket(id -> new ServerboundSetMessageChannels(id, snapshot));
  }

  public synchronized void unregister() {
    closed = true;
    for (MessageChannel channel : sessionChannels) {
      channel.setSubscribed(user.player(), false);
    }
    sessionChannels = EnumSet.noneOf(MessageChannel.class);
    replaceActive(Collections.emptySet());
  }
}
