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
import de.jpx3.intave.packet.contract.immutable.OpenSignEditorPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.BlockPosition;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class OpenSignEditorWirePacket {
	private OpenSignEditorWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(Protocol768.class, Protocol777.class));
	}

	static abstract class Base extends AbstractMutable implements OpenSignEditorPacket {
		private final BlockPosition position;
		private final boolean front;

		Base(BlockPosition position, boolean front) {
			this.position = new BlockPosition(position);
			this.front = front;
		}

		@Override
		public BlockPosition blockPosition() {
			return new BlockPosition(position);
		}

		@Override
		public boolean frontText() {
			return front;
		}
	}

	static final class Protocol768 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC = StreamCodec.compound(
			BlockPosition.WIRE_STREAM_CODEC, Base::blockPosition,
			ByteBufStreamCodecs.BOOLEAN, Base::frontText,
			Protocol768::new
		);

		Protocol768() {
			this(BlockPosition.ORIGIN, true);
		}

		Protocol768(BlockPosition position, boolean front) {
			super(position, front);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 768 && protocol < 777;
		}
	}

	static final class Protocol777 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol777> STREAM_CODEC = StreamCodec.compound(
			BlockPosition.WIRE_STREAM_CODEC, Base::blockPosition,
			ByteBufStreamCodecs.VARINT, Protocol777::textSlot,
			Protocol777::new
		);
		private final int textSlot;

		Protocol777() {
			this(BlockPosition.ORIGIN, 1);
		}

		Protocol777(BlockPosition position, int textSlot) {
			super(position, textSlot == 1);
			this.textSlot = textSlot;
		}

		int textSlot() {
			return textSlot;
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 777;
		}
	}
}
