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
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerDigAction;

import java.util.OptionalInt;

import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Client.BLOCK_DIG;

public interface BlockDigPacket extends PacketContract, BlockAddressed, Sequenced {
	@Nullable
	PlayerDigAction action();

	@Nullable
	Direction direction();

	@Override
	default OptionalInt sequenceNumber() {
		return OptionalInt.empty();
	}

	default boolean hasAction() {
		return action() != null;
	}

	default boolean hasDirection() {
		return direction() != null;
	}

	default boolean isCanonicalItemUseRelease() {
		return BlockPosition.ORIGIN.equals(blockPosition()) && direction() == Direction.DOWN;
	}

	@Override
	default boolean appliesTo(ConnectionState state, PacketType packetType) {
		return state == PLAY && packetType == BLOCK_DIG;
	}
}
