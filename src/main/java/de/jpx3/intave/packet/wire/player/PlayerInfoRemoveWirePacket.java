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

package de.jpx3.intave.packet.wire.player;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInfoRemovePacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.count;

public class PlayerInfoRemoveWirePacket extends AbstractMutable implements MutablePlayerInfoRemovePacket {
	public static final StreamCodec<ByteBuf, ByteBuf, PlayerInfoRemoveWirePacket> STREAM_CODEC =
		StreamCodec.of(
			(output, packet) -> {
				ByteBufStreamCodecs.VARINT.encode(output, packet.playerIds.size());
				for (UUID id : packet.playerIds) {
					output.writeLong(id.getMostSignificantBits());
					output.writeLong(id.getLeastSignificantBits());
				}
			},
			input -> {
				int count = count(input, input.readableBytes() / 16);
				List<UUID> playerIds = new ArrayList<>(count);
				for (int i = 0; i < count; i++)
					playerIds.add(new UUID(input.readLong(), input.readLong()));
				return new PlayerInfoRemoveWirePacket(playerIds);
			});

	protected List<UUID> playerIds;

	// The mutable contract historically exposed live IDs. Reading them in AFTER must stay clean.
	private final List<UUID> view = new AbstractList<UUID>() {
		@Override public int size() { return playerIds.size(); }
		@Override public UUID get(int index) { return playerIds.get(index); }

		@Override public UUID set(int index, UUID value) {
			UUID previous = playerIds.set(index, value);
			markMutated();
			return previous;
		}

		@Override public void add(int index, UUID value) {
			playerIds.add(index, value);
			modCount++;
			markMutated();
		}

		@Override public UUID remove(int index) {
			UUID previous = playerIds.remove(index);
			modCount++;
			markMutated();
			return previous;
		}
	};

	public PlayerInfoRemoveWirePacket() {
		this(new ArrayList<>());
	}

	public PlayerInfoRemoveWirePacket(List<UUID> playerIds) {
		this.playerIds = new ArrayList<>(playerIds);
	}

	@Override
	public List<UUID> playerIds() {
		return view;
	}

	@Override
	public void setPlayerIds(List<UUID> value) {
		markMutated();
		this.playerIds = new ArrayList<>(value);
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= 761;
	}
}
