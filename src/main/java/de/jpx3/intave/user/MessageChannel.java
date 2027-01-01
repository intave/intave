/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.user;

import de.jpx3.intave.gc.GarbageCollector;
import org.bukkit.entity.Player;

import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

import static de.jpx3.intave.user.permission.IntavePermissions.ALERT_RECEIVE;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_CORRECTIONS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DEBUG;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_FLAGS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_VIOLATIONS;

public enum MessageChannel {
	DEBUG_BLOCK_CACHE(COMMAND_DEBUG),
	DEBUG_CHUNKS(COMMAND_DEBUG),
	DEBUG_PING(COMMAND_DEBUG),
	DEBUG_FEEDBACK(COMMAND_DEBUG),
	DEBUG_PACKETS(COMMAND_DEBUG),
	DEBUG_COLLISIONS(COMMAND_DEBUG),
	DEBUG_WATER(COMMAND_DEBUG),
	DEBUG_BLOCK(COMMAND_DEBUG),
	DEBUG_BLOCKS(COMMAND_DEBUG),
	DEBUG_PRIVATE_BLOCKS(COMMAND_DEBUG),
	DEBUG_ENTITY(COMMAND_DEBUG),
	DEBUG_COOLDOWN(COMMAND_DEBUG),
	DEBUG_HITBOXES(COMMAND_DEBUG),
	DEBUG_HITBOX(COMMAND_DEBUG),
	DEBUG_HITBOX_CHANGES(COMMAND_DEBUG),
	DEBUG_HITRAY(COMMAND_DEBUG),
	DEBUG_INVENTORY(COMMAND_DEBUG),
	DEBUG_ITEM_USE(COMMAND_DEBUG),
	DEBUG_MOUNTS(COMMAND_DEBUG),
	DEBUG_MOVEMENT(COMMAND_DEBUG),
	DEBUG_MOTION(COMMAND_DEBUG),
	DEBUG_INPUT(COMMAND_DEBUG),
	DEBUG_CLOUD_PACKETS(COMMAND_DEBUG),
	DEBUG_PACKET_HOLD(COMMAND_DEBUG),
	DEBUG_PLAYER_ACTIONS(COMMAND_DEBUG),
	DEBUG_NERFS(COMMAND_DEBUG),
	DEBUG_POSITION(COMMAND_DEBUG),
	DEBUG_REACH(COMMAND_DEBUG),
	DEBUG_TELEPORT(COMMAND_DEBUG),
	DIAGNOSTIC_FLAGS(COMMAND_DIAGNOSTICS_FLAGS),
	CORRECTIONS(COMMAND_CORRECTIONS),
	VIOLATION_FINE(COMMAND_VIOLATIONS),
	VIOLATION_SIMPLE(COMMAND_VIOLATIONS),
	ALERTS(ALERT_RECEIVE);

	private final String id = name().toLowerCase(Locale.ROOT);
	private final String permission;
	private final Set<Player> receivers = GarbageCollector.watch(new CopyOnWriteArraySet<>());
	private final Set<Player> receiverView = Collections.unmodifiableSet(receivers);

	MessageChannel(String permission) {
		this.permission = permission;
	}

	public String id() {
		return id;
	}

	public String permission() {
		return permission;
	}

	public Set<Player> receivers() {
		return receiverView;
	}

	void setSubscribed(Player player, boolean subscribed) {
		if (subscribed) {
			receivers.add(player);
		} else {
			receivers.remove(player);
		}
	}
}
