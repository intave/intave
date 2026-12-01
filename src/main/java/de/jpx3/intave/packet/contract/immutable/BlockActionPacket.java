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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketContract;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.share.MinecraftKey;

public interface BlockActionPacket extends PacketContract, BlockAddressed {
	@Nullable MinecraftKey blockType();

	int action();

	int data();

	@Override
	default boolean appliesTo(ConnectionState state, PacketType packetType) {
		return state == ConnectionState.PLAY && packetType == PacketType.Server.BLOCK_ACTION;
	}
}
