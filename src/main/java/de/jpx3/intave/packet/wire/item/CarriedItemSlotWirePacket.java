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

package de.jpx3.intave.packet.wire.item;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutableHeldItemSlotOutPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class CarriedItemSlotWirePacket {
	private CarriedItemSlotWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(Protocol5.class, Protocol769.class));
	}

	abstract static class Base extends AbstractMutable implements MutableHeldItemSlotOutPacket {
		private int slot;

		Base(int slot) {
			this.slot = slot;
		}

		@Override
		public int slot() {
			return slot;
		}

		@Override
		public void setSlot(int value) {
			markMutated();
			slot = value;
		}
	}

	static final class Protocol5 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
			ByteBufStreamCodecs.SIGNED_BYTE.beforeAndAfter(Protocol5::new, Protocol5::slot);

		Protocol5() {
			this(0);
		}

		private Protocol5(int slot) {
			super(slot);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return (protocolVersion == 5 || protocolVersion >= 47) && protocolVersion < 769;
		}
	}

	static final class Protocol769 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol769> STREAM_CODEC =
			ByteBufStreamCodecs.VARINT.beforeAndAfter(Protocol769::new, Protocol769::slot);

		Protocol769() {
			this(0);
		}

		private Protocol769(int slot) {
			super(slot);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 769;
		}
	}
}
