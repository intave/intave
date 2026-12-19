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

package de.jpx3.intave.packet.wire.window;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.packet.contract.immutable.SetPlayerInventoryPacket;
import io.netty.buffer.ByteBuf;

import java.util.*;
import java.util.function.Supplier;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;

public final class SetPlayerInventoryWirePacket {
	private SetPlayerInventoryWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol768.class, Protocol769.class, Protocol770.class, Protocol771.class, Protocol772.class,
			Protocol773.class, Protocol774.class, Protocol775.class, Protocol776.class, Protocol777.class, Protocol778.class, Protocol779.class);
	}

	static abstract class Base extends SlotItemWirePacket implements SetPlayerInventoryPacket {
		protected int slot;

		@Override
		public int containerId() {
			return -2;
		}

		@Override
		public OptionalInt revision() {
			return OptionalInt.empty();
		}

		@Override
		public Map<Integer, ItemStack> itemMap() {
			return Collections.singletonMap(slot, item());
		}

		@Override
		public boolean hasCarriedItem() {
			return false;
		}

		@Override
		public ItemStack carriedItem() {
			return null;
		}

		@Override
		public int slot() {
			return slot;
		}

		static <P extends Base> StreamCodec<ByteBuf, ByteBuf, P> codec(int protocol, Supplier<P> factory) {
			StreamCodec<ByteBuf, ByteBuf, ItemStack> items = ItemStack.codecFor(protocol);
			return StreamCodec.of((out, packet) -> {
				VARINT.encode(out, packet.slot);
				items.encode(out, packet.item);
			}, in -> {
				P packet = factory.get();
				packet.slot = VARINT.decode(in);
				packet.item = items.decode(in);
				return packet;
			});
		}
	}

	static final class Protocol768 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC = codec(768, Protocol768::new);

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 768;
		}
	}

	static final class Protocol769 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol769> STREAM_CODEC = codec(769, Protocol769::new);

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 769;
		}
	}

	static final class Protocol770 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol770> STREAM_CODEC = codec(770, Protocol770::new);

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 770;
		}
	}

	static final class Protocol771 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol771> STREAM_CODEC = codec(771, Protocol771::new);

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 771;
		}
	}

	static final class Protocol772 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol772> STREAM_CODEC = codec(772, Protocol772::new);

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 772;
		}
	}

	static final class Protocol773 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol773> STREAM_CODEC = codec(773, Protocol773::new);

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 773;
		}
	}

	static final class Protocol774 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol774> STREAM_CODEC = codec(774, Protocol774::new);

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 774;
		}
	}

	static final class Protocol775 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol775> STREAM_CODEC = codec(775, Protocol775::new);

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 775;
		}
	}

	static final class Protocol776 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol776> STREAM_CODEC = codec(776, Protocol776::new);

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 776;
		}
	}

	static final class Protocol777 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol777> STREAM_CODEC = codec(777, Protocol777::new);

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 777;
		}
	}

	static final class Protocol778 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol778> STREAM_CODEC = codec(778, Protocol778::new);

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 778;
		}
	}

	static final class Protocol779 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol779> STREAM_CODEC = codec(779, Protocol779::new);

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 779;
		}
	}
}
