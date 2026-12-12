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

package de.jpx3.intave.user;

import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DEBUG;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_NOTIFY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_VIOLATIONS;

/**
 * Class generated using IntelliJ IDEA
 * Created by Richard Strunk 2021
 */

public enum MessageChannel {
	DEBUG_BLOCK_CACHE(COMMAND_DEBUG, false),
	DEBUG_CHUNKS(COMMAND_DEBUG, false),
	DEBUG_PING(COMMAND_DEBUG, false),
	DEBUG_PACKETS(COMMAND_DEBUG, false),
	DEBUG_COLLISIONS(COMMAND_DEBUG, false),
	DEBUG_WATER(COMMAND_DEBUG, false),
	DEBUG_BLOCK(COMMAND_DEBUG, false),
	DEBUG_ENTITY(COMMAND_DEBUG, false),
	DEBUG_COOLDOWN(COMMAND_DEBUG, false),
	DEBUG_HITBOXES(COMMAND_DEBUG, false),
	DEBUG_HITBOX(COMMAND_DEBUG, false),
	DEBUG_HITBOX_CHANGES(COMMAND_DEBUG, false),
	DEBUG_HITRAY(COMMAND_DEBUG, false),
	DEBUG_INVENTORY(COMMAND_DEBUG, false),
	DEBUG_ITEM_USE(COMMAND_DEBUG, false),
	DEBUG_MOUNTS(COMMAND_DEBUG, false),
	DEBUG_MOVEMENT(COMMAND_DEBUG, false),
	DEBUG_MOTION(COMMAND_DEBUG, false),
	DEBUG_INPUT(COMMAND_DEBUG, false),
	DEBUG_CLOUD_PACKETS(COMMAND_DEBUG, false),
	DEBUG_PACKET_HOLD(COMMAND_DEBUG, false),
	DEBUG_PLAYER_ACTIONS(COMMAND_DEBUG, false),
	DEBUG_NERFS(COMMAND_DEBUG, false),
	DEBUG_POSITION(COMMAND_DEBUG, false),
	DEBUG_REACH(COMMAND_DEBUG, false),
	DEBUG_TELEPORT(COMMAND_DEBUG, false),
	NOTIFY(COMMAND_NOTIFY, true),
	VIOLATION_FINE(COMMAND_VIOLATIONS, false),
	VIOLATION_SIMPLE(COMMAND_VIOLATIONS, false),

	;

	final String permission;
	final boolean enabledByDefault;

	MessageChannel(String permission, boolean enabledByDefault) {
		this.permission = permission;
		this.enabledByDefault = enabledByDefault;
	}

	public String permission() {
		return permission;
	}

	public boolean isEnabledByDefault() {
		return enabledByDefault;
	}
}
