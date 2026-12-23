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

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutableBlockBreakAnimationPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.BlockPosition;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.UNSIGNED_BYTE;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;

public final class BlockBreakAnimationWirePacket {
	private BlockBreakAnimationWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(Protocol5.class, Protocol47.class, Protocol477.class));
	}

	abstract static class Base extends AbstractMutable implements MutableBlockBreakAnimationPacket {
		private int entityId;
		private BlockPosition position;
		private int progress;

		Base(int entityId, BlockPosition position, int progress) {
			this.entityId = entityId;
			this.position = position;
			this.progress = progress;
		}

		@Override
		public int entityId() {
			return entityId;
		}

		@Override
		public void setEntityId(int value) {
			markMutated();
			entityId = value;
		}

		@Override
		public BlockPosition blockPosition() {
			return position;
		}

		@Override
		public void setBlockPosition(BlockPosition value) {
			position = Objects.requireNonNull(value, "position");
			markMutated();
		}

		@Override
		public int progress() {
			return progress;
		}

		@Override
		public void setProgress(int value) {
			if ((value & ~255) != 0) {
				throw new IllegalArgumentException("Invalid block break progress: " + value);
			}
			markMutated();
			progress = value;
		}
	}

	static final class Protocol5 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = StreamCodec.compound(
			VARINT, Base::entityId, BlockPosition.STREAM_CODEC, Base::blockPosition,
			UNSIGNED_BYTE, Base::progress, Protocol5::new
		);

		Protocol5() {
			this(0, BlockPosition.ORIGIN, 0);
		}

		private Protocol5(int entityId, BlockPosition position, int progress) {
			super(entityId, position, progress);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 5;
		}
	}

	static final class Protocol47 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC = StreamCodec.compound(
			VARINT, Base::entityId, BlockPosition.LEGACY_STREAM_CODEC, Base::blockPosition,
			UNSIGNED_BYTE, Base::progress, Protocol47::new
		);

		Protocol47() {
			this(0, BlockPosition.ORIGIN, 0);
		}

		private Protocol47(int entityId, BlockPosition position, int progress) {
			super(entityId, position, progress);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 47 && protocol < 477;
		}
	}

	static final class Protocol477 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol477> STREAM_CODEC = StreamCodec.compound(
			VARINT, Base::entityId, BlockPosition.WIRE_STREAM_CODEC, Base::blockPosition,
			UNSIGNED_BYTE, Base::progress, Protocol477::new
		);

		Protocol477() {
			this(0, BlockPosition.ORIGIN, 0);
		}

		private Protocol477(int entityId, BlockPosition position, int progress) {
			super(entityId, position, progress);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 477;
		}
	}
}
