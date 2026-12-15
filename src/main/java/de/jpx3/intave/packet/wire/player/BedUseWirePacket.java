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
import de.jpx3.intave.packet.contract.mutable.MutableBedUsePacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.BlockPosition;
import io.netty.buffer.ByteBuf;

public final class BedUseWirePacket {
	private BedUseWirePacket() {}

	public static java.util.List<Class<?>> registeredClasses() {
		return java.util.Arrays.asList(Protocol5.class, Protocol47.class);
	}

	static abstract class Base extends AbstractMutable implements MutableBedUsePacket {
		protected int entityId;
		protected BlockPosition blockPosition;

		Base() {
			this(0, BlockPosition.ORIGIN);
		}

		Base(int entityId, BlockPosition blockPosition) {
			this.entityId = entityId;
			this.blockPosition = blockPosition;
		}

		@Override
		public int entityId() {
			return this.entityId;
		}

		@Override
		public void setEntityId(int value) {
			markMutated();
			this.entityId = value;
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
	}

	static final class Protocol5 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.INTEGER, Protocol5::entityId,
				BlockPosition.BYTE_Y_STREAM_CODEC, Protocol5::blockPosition,
				Protocol5::new
			);

		Protocol5() {}

		Protocol5(int entityId, BlockPosition blockPosition) {
			super(entityId, blockPosition);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 5;
		}
	}

	static final class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.VARINT, Protocol47::entityId,
				BlockPosition.LEGACY_STREAM_CODEC, Protocol47::blockPosition,
				Protocol47::new
			);

		Protocol47() {}

		Protocol47(int entityId, BlockPosition blockPosition) {
			super(entityId, blockPosition);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 47 && protocolVersion < 477;
		}
	}
}
