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

package de.jpx3.intave.packet.wire.block;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerDigAction;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.OptionalInt;

public final class BlockDigWirePacket {
	private BlockDigWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(
			Protocol5.class, Protocol47.class,
			Protocol477.class,
			Protocol759.class,
			Protocol777.class, Protocol778.class
		));
	}

	static abstract class Base extends AbstractMutable implements MutableBlockDigPacket {
		protected BlockPosition blockPosition;
		protected Direction direction;
		protected int actionId, sequence;

		protected Base() {
			this(0, BlockPosition.ORIGIN, Direction.DOWN, 0);
		}

		protected Base(
			int actionId, BlockPosition blockPosition,
			Direction direction, int sequence
		) {
			this.actionId = actionId;
			this.blockPosition = blockPosition;
			this.direction = direction;
			this.sequence = sequence;
		}

		@Override
		public BlockPosition blockPosition() {
			return this.blockPosition;
		}

		@Override
		public void setBlockPosition(BlockPosition value) {
			markMutated();
			this.blockPosition = value;
		}

		@Override
		public Direction direction() {
			return this.direction;
		}

		@Override
		public void setDirection(Direction value) {
			markMutated();
			this.direction = value;
		}

		@Override
		public abstract PlayerDigAction action();

		@Override
		public abstract void setAction(PlayerDigAction value);

		public int actionId() {
			return actionId;
		}

		public int sequence() {
			return sequence;
		}
	}

	static final class Protocol5 extends Protocol47 {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = StreamCodec.compound(
			ByteBufStreamCodecs.UNSIGNED_BYTE, Base::actionId,
			BlockPosition.BYTE_Y_STREAM_CODEC, Base::blockPosition,
			ByteBufStreamCodecs.UNSIGNED_BYTE, Protocol5::faceId,
			Protocol5::new
		);

		private static final Direction[] DIRECTIONS = Direction.values();
		private boolean noFace;

		Protocol5() {}

		private Protocol5(int action, BlockPosition position, int face) {
			// ViaRewind maps the legacy no-face sentinel to DOWN on the server.
			super(action, position, face == 255 ? Direction.DOWN : ByteBufStreamCodecs.enumValue(DIRECTIONS, face));
			noFace = face == 255;
		}

		private int faceId() { return noFace ? 255 : direction.ordinal(); }

		@Override
		public void setDirection(Direction value) {
			super.setDirection(value);
			noFace = false;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 5;
		}
	}

	static class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.VARINT, Base::actionId,
				BlockPosition.LEGACY_STREAM_CODEC, Base::blockPosition,
				ByteBufStreamCodecs.enumCodec(Direction.values(), ByteBufStreamCodecs.UNSIGNED_BYTE), Base::direction,
				Protocol47::new
			);

		public Protocol47() {
			super();
		}

		public Protocol47(int actionId, BlockPosition blockPosition, Direction direction) {
			super(actionId, blockPosition, direction, 0);
		}

		@Override
		public PlayerDigAction action() {
			int ordinal = actionId;

			return ordinal >= 0 && ordinal < 8 ? PlayerDigAction.values()[ordinal] : null;
		}

		@Override
		public void setAction(PlayerDigAction value) {
			markMutated();
			if (value == PlayerDigAction.CANCEL_USE_ITEM) throw new IllegalArgumentException("Cancel item use requires 26.4");
			if (value == PlayerDigAction.CHANGE_DESTROY_DIRECTION) {
				throw new IllegalArgumentException("Direction changes require 26.3");
			} else {
				actionId = value.ordinal();
			}
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 47 && protocolVersion < 477;
		}
	}

	static final class Protocol477 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol477> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.VARINT, Base::actionId,
				BlockPosition.WIRE_STREAM_CODEC, Base::blockPosition,
				ByteBufStreamCodecs.enumCodec(Direction.values(), ByteBufStreamCodecs.UNSIGNED_BYTE), Base::direction,
				Protocol477::new
			);

		public Protocol477() {
			super();
		}

		public Protocol477(
			int actionId, BlockPosition blockPosition, Direction direction) {
			super(actionId, blockPosition, direction, 0);
		}

		@Override
		public PlayerDigAction action() {
			int ordinal = actionId;

			return ordinal >= 0 && ordinal < 8 ? PlayerDigAction.values()[ordinal] : null;
		}

		@Override
		public void setAction(PlayerDigAction value) {
			markMutated();
			if (value == PlayerDigAction.CANCEL_USE_ITEM) throw new IllegalArgumentException("Cancel item use requires 26.4");
			if (value == PlayerDigAction.CHANGE_DESTROY_DIRECTION) {
				throw new IllegalArgumentException("Direction changes require 26.3");
			} else {
				actionId = value.ordinal();
			}
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 477 && protocolVersion < 759;
		}
	}

	static class Protocol759 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.VARINT, Base::actionId,
				BlockPosition.WIRE_STREAM_CODEC, Base::blockPosition,
				ByteBufStreamCodecs.enumCodec(Direction.values(), ByteBufStreamCodecs.UNSIGNED_BYTE), Base::direction,
				ByteBufStreamCodecs.VARINT, Base::sequence,
				Protocol759::new
			);

		public Protocol759() {
			super();
		}

		public Protocol759(
			int actionId, BlockPosition blockPosition, Direction direction, int sequence) {
			super(actionId, blockPosition, direction, sequence);
		}

		@Override
		public OptionalInt sequenceNumber() {
			return OptionalInt.of(sequence);
		}

		@Override
		public PlayerDigAction action() {
			int ordinal = actionId;

			return ordinal >= 0 && ordinal < 8 ? PlayerDigAction.values()[ordinal] : null;
		}

		@Override
		public void setAction(PlayerDigAction value) {
			markMutated();
			if (value == PlayerDigAction.CANCEL_USE_ITEM) throw new IllegalArgumentException("Cancel item use requires 26.4");
			if (value == PlayerDigAction.CHANGE_DESTROY_DIRECTION) {
				throw new IllegalArgumentException("Direction changes require 26.3");
			} else {
				actionId = value.ordinal();
			}
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 759 && protocolVersion < 777;
		}
	}

	static final class Protocol777 extends Protocol759 {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol777> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.VARINT, Protocol777::actionId,
				BlockPosition.WIRE_STREAM_CODEC, Protocol777::blockPosition,
				ByteBufStreamCodecs.enumCodec(Direction.values(), ByteBufStreamCodecs.UNSIGNED_BYTE), Protocol777::direction,
				ByteBufStreamCodecs.VARINT, Protocol777::sequence,
				Protocol777::new
			);

		public Protocol777() {
			super();
		}

		public Protocol777(
			int actionId, BlockPosition blockPosition,
			Direction direction, int sequence
		) {
			super(actionId, blockPosition, direction, sequence);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 777;
		}

		@Override
		public PlayerDigAction action() {
			int ordinal = (actionId > 1) ? actionId - 1 : actionId;
			if (actionId == 1) return PlayerDigAction.CHANGE_DESTROY_DIRECTION;
			return ordinal >= 0 && ordinal < 8 ? PlayerDigAction.values()[ordinal] : null;
		}

		@Override
		public void setAction(PlayerDigAction value) {
			markMutated();
			if (value == PlayerDigAction.CANCEL_USE_ITEM) throw new IllegalArgumentException("Cancel item use requires 26.4");
			if (value == PlayerDigAction.CHANGE_DESTROY_DIRECTION) {
				actionId = 1;
			} else {
				actionId = value.ordinal() + ((value.ordinal() >= 1) ? 1 : 0);
			}
		}
	}

	static final class Protocol778 extends Protocol759 {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol778> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.VARINT, Protocol778::actionId,
				BlockPosition.WIRE_STREAM_CODEC, Protocol778::blockPosition,
				ByteBufStreamCodecs.enumCodec(Direction.values(), ByteBufStreamCodecs.UNSIGNED_BYTE), Protocol778::direction,
				ByteBufStreamCodecs.VARINT, Protocol778::sequence,
				Protocol778::new
			);

		public Protocol778() {
			super();
		}

		public Protocol778(
			int actionId, BlockPosition blockPosition,
			Direction direction, int sequence
		) {
			super(actionId, blockPosition, direction, sequence);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 778;
		}

		private static final List<PlayerDigAction> ACTIONS = Arrays.asList(
			PlayerDigAction.START_DESTROY_BLOCK, PlayerDigAction.CHANGE_DESTROY_DIRECTION,
			PlayerDigAction.ABORT_DESTROY_BLOCK, PlayerDigAction.STOP_DESTROY_BLOCK,
			PlayerDigAction.DROP_ALL_ITEMS, PlayerDigAction.DROP_ITEM, PlayerDigAction.RELEASE_USE_ITEM,
			PlayerDigAction.CANCEL_USE_ITEM, PlayerDigAction.SWAP_HELD_ITEMS, PlayerDigAction.STAB
		);

		@Override
		public PlayerDigAction action() {
			return actionId >= 0 && actionId < ACTIONS.size() ? ACTIONS.get(actionId) : null;
		}

		@Override
		public void setAction(PlayerDigAction value) {
			actionId = ACTIONS.indexOf(java.util.Objects.requireNonNull(value));
			markMutated();
		}
	}
}
