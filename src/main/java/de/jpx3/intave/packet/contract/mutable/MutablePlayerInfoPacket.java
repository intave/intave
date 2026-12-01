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

package de.jpx3.intave.packet.contract.mutable;

import de.jpx3.intave.packet.contract.immutable.PlayerInfoPacket;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.PlayerInfoAction;
import de.jpx3.intave.share.PlayerProfile;

import java.util.Set;

public interface MutablePlayerInfoPacket extends PlayerInfoPacket, MutablePlayerAddressed, Mutable {
	void setActions(Set<PlayerInfoAction> actions);

	/** Selects the actions that add a profile with its game mode, listing, latency and display name. */
	void setAddPlayerActions();

	void appendPlayer(PlayerProfile profile, int latency, int gameModeId, boolean listed, ChatComponent displayName);
}
