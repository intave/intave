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

package de.jpx3.intave.packet.wire.chat;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.LegacyTitlePacket;
import de.jpx3.intave.share.ChatComponent;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.List;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;

public final class LegacyTitleWirePacket {
	private LegacyTitleWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol47.class, Protocol315.class, Protocol393.class);
	}

	static Packet create(int protocol, LegacyTitleAction action, ChatComponent text, TitleAnimationWirePacket times) {
		if (protocol < 47) {
			throw new IllegalArgumentException("Titles require 1.8 or later");
		}
		if (protocol < 315) {
			return new Protocol47(action, text, times);
		}
		if (protocol < 393) {
			return new Protocol315(action, text, times);
		}
		return new Protocol393(action, text, times);
	}

	private enum Layout {
		V1_8(VARINT_STRING.beforeAndAfter(ChatComponent::json, ChatComponent::json),
			LegacyTitleAction.TITLE, LegacyTitleAction.SUBTITLE, LegacyTitleAction.TIMES, LegacyTitleAction.CLEAR, LegacyTitleAction.RESET),
		V1_11(V1_8.textCodec, LegacyTitleAction.values()),
		V1_13(ChatComponent.JSON_CODEC, LegacyTitleAction.values());

		final StreamCodec<ByteBuf, ByteBuf, ChatComponent> textCodec;
		final List<LegacyTitleAction> actions;

		Layout(StreamCodec<ByteBuf, ByteBuf, ChatComponent> textCodec, LegacyTitleAction... actions) {
			this.textCodec = textCodec;
			this.actions = Arrays.asList(actions);
		}
	}

	abstract static class Base implements LegacyTitlePacket {
		final Layout layout;
		final LegacyTitleAction action;
		final ChatComponent text;
		final TitleAnimationWirePacket times;

		Base(Layout layout, LegacyTitleAction action, ChatComponent text, TitleAnimationWirePacket times) {
			this.layout = layout;
			this.action = action;
			this.text = text;
			this.times = times;
		}

		Base(Layout layout, ByteBuf in) {
			this.layout = layout;
			action = layout.actions.get(VARINT.decode(in));
			text = action == LegacyTitleAction.TITLE || action == LegacyTitleAction.SUBTITLE || action == LegacyTitleAction.ACTION_BAR
				? layout.textCodec.decode(in) : null;
			times = action == LegacyTitleAction.TIMES ? TitleAnimationWirePacket.STREAM_CODEC.decode(in) : null;
		}

		void write(ByteBuf out) {
			VARINT.encode(out, layout.actions.indexOf(action));
			if (text != null) {
				layout.textCodec.encode(out, text);
			}
			if (times != null) {
				TitleAnimationWirePacket.STREAM_CODEC.encode(out, times);
			}
		}

		@Override public boolean isActionBar() { return action == LegacyTitleAction.ACTION_BAR; }
	}

	static final class Protocol47 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol47::new);

		Protocol47() { this(LegacyTitleAction.CLEAR, null, null); }
		Protocol47(LegacyTitleAction action, ChatComponent text, TitleAnimationWirePacket times) { super(Layout.V1_8, action, text, times); }
		private Protocol47(ByteBuf in) { super(Layout.V1_8, in); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 47 && protocol < 315; }
	}

	static final class Protocol315 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol315> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol315::new);

		Protocol315() { this(LegacyTitleAction.CLEAR, null, null); }
		Protocol315(LegacyTitleAction action, ChatComponent text, TitleAnimationWirePacket times) { super(Layout.V1_11, action, text, times); }
		private Protocol315(ByteBuf in) { super(Layout.V1_11, in); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 315 && protocol < 393; }
	}

	static final class Protocol393 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol393> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol393::new);

		Protocol393() { this(LegacyTitleAction.CLEAR, null, null); }
		Protocol393(LegacyTitleAction action, ChatComponent text, TitleAnimationWirePacket times) { super(Layout.V1_13, action, text, times); }
		private Protocol393(ByteBuf in) { super(Layout.V1_13, in); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 393 && protocol < 755; }
	}
}
