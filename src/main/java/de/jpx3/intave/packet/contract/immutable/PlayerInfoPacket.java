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

package de.jpx3.intave.packet.contract.immutable;

import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.share.PlayerInfoAction;

import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

public interface PlayerInfoPacket extends Packet, PlayerAddressed {
	@Override
	default PacketType type() {
		return PacketType.Server.PLAYER_INFO;
	}

	Set<PlayerInfoAction> actions();

	void forEachAddedProfile(BiConsumer<UUID, String> consumer);

	OptionalInt updatedGameModeId(UUID player);

	default boolean hasAction(PlayerInfoAction action) {
		return actions().contains(action);
	}
}
