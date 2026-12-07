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
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.ActionBarPacket;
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

	enum Action { TITLE, SUBTITLE, ACTION_BAR, TIMES, CLEAR, RESET }

	static Packet create(int protocol, Action action, ChatComponent text, TitleAnimationWirePacket times) {
		Base packet;
		if (protocol < 315) packet = new Protocol47(action, text, times);
		else if (protocol < 393) packet = new Protocol315(action, text, times);
		else packet = new Protocol393(action, text, times);
		return packet;
	}

	private enum Layout {
		V1_8(VARINT_STRING.beforeAndAfter(ChatComponent::json, ChatComponent::json),
			Action.TITLE, Action.SUBTITLE, Action.TIMES, Action.CLEAR, Action.RESET),
		V1_11(V1_8.textCodec, Action.values()),
		V1_13(ChatComponent.JSON_CODEC, Action.values());

		final StreamCodec<ByteBuf, ByteBuf, ChatComponent> textCodec;
		final List<Action> actions;

		Layout(StreamCodec<ByteBuf, ByteBuf, ChatComponent> textCodec, Action... actions) {
			this.textCodec = textCodec;
			this.actions = Arrays.asList(actions);
		}
	}

	abstract static class Base implements ActionBarPacket {
		final Layout layout;
		final Action action;
		final ChatComponent text;
		final TitleAnimationWirePacket times;

		Base(Layout layout, Action action, ChatComponent text, TitleAnimationWirePacket times) {
			this.layout = layout;
			this.action = action;
			this.text = text;
			this.times = times;
		}

		Base(Layout layout, ByteBuf in) {
			this.layout = layout;
			action = layout.actions.get(VARINT.decode(in));
			text = action == Action.TITLE || action == Action.SUBTITLE || action == Action.ACTION_BAR
				? layout.textCodec.decode(in) : null;
			times = action == Action.TIMES ? TitleAnimationWirePacket.STREAM_CODEC.decode(in) : null;
		}

		void write(ByteBuf out) {
			VARINT.encode(out, layout.actions.indexOf(action));
			if (text != null) layout.textCodec.encode(out, text);
			if (times != null) TitleAnimationWirePacket.STREAM_CODEC.encode(out, times);
		}

		@Override public boolean isActionBar() { return action == Action.ACTION_BAR; }
		@Override
		public PacketType type() {
			return PacketType.Server.TITLE;
		}
	}

	static final class Protocol47 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol47::new);

		Protocol47() { this(Action.CLEAR, null, null); }
		Protocol47(Action action, ChatComponent text, TitleAnimationWirePacket times) { super(Layout.V1_8, action, text, times); }
		private Protocol47(ByteBuf in) { super(Layout.V1_8, in); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 47 && protocol < 315; }
	}

	static final class Protocol315 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol315> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol315::new);

		Protocol315() { this(Action.CLEAR, null, null); }
		Protocol315(Action action, ChatComponent text, TitleAnimationWirePacket times) { super(Layout.V1_11, action, text, times); }
		private Protocol315(ByteBuf in) { super(Layout.V1_11, in); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 315 && protocol < 393; }
	}

	static final class Protocol393 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol393> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol393::new);

		Protocol393() { this(Action.CLEAR, null, null); }
		Protocol393(Action action, ChatComponent text, TitleAnimationWirePacket times) { super(Layout.V1_13, action, text, times); }
		private Protocol393(ByteBuf in) { super(Layout.V1_13, in); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 393 && protocol < 755; }
	}
}
