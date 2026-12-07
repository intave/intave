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

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.item.ItemRegistry;
import de.jpx3.intave.packet.contract.immutable.ItemCooldownPacket;
import de.jpx3.intave.share.MinecraftKey;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;

public final class ItemCooldownWirePacket {
	private ItemCooldownWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.asList(Protocol107.class, Protocol768.class));
	}

	abstract static class Base implements ItemCooldownPacket {
		private final int duration;

		Base(int duration) {
			this.duration = duration;
		}

		@Override
		public int duration() {
			return duration;
		}
	}

	static final class Protocol107 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol107> STREAM_CODEC = StreamCodec.compound(
			VARINT, packet -> packet.itemId, VARINT, Base::duration, Protocol107::new
		);
		private final int itemId;

		Protocol107() {
			this(0, 0);
		}

		private Protocol107(int itemId, int duration) {
			super(duration);
			this.itemId = itemId;
		}

		@Override
		public MinecraftKey cooldownGroup(int protocol) {
			return ItemRegistry.forProtocol(protocol).keyById(itemId);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 107 && protocol < 768;
		}
	}

	static final class Protocol768 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC = StreamCodec.compound(
			MinecraftKey.STREAM_CODEC, packet -> packet.group, VARINT, Base::duration, Protocol768::new
		);
		private final MinecraftKey group;

		Protocol768() {
			this(MinecraftKey.withDefaultNamespace("air"), 0);
		}

		private Protocol768(MinecraftKey group, int duration) {
			super(duration);
			this.group = group;
		}

		@Override
		public MinecraftKey cooldownGroup(int protocol) {
			return group;
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 768;
		}
	}
}
