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

package de.jpx3.intave.packet.wire.tabcomplete;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableTabCompleteResponsePacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.ChatComponent;
import io.netty.buffer.ByteBuf;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;

public final class TabCompleteResponseWirePacket {
	private TabCompleteResponseWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol5.class, Protocol393.class, Protocol765.class);
	}

	public static MutableTabCompleteResponsePacket reply(int protocol, int transactionId, int start, int length, List<String> names) {
		Base packet = WirePackets.createPlayPacket(PacketType.Server.TAB_COMPLETE_OUT, protocol);
		packet.id = transactionId;
		if (packet.replacementStart() >= 0) packet.setReplacementRange(start, length);
		packet.setSuggestions(names);
		return packet;
	}

	private static final class Suggestion {
		final String text;
		final ChatComponent tooltip;

		Suggestion(String text, ChatComponent tooltip) {
			this.text = text;
			this.tooltip = tooltip;
		}
	}

	abstract static class Base extends AbstractMutable implements MutableTabCompleteResponsePacket {
		private final List<Suggestion> suggestions = new ArrayList<>();
		private final StreamCodec<ByteBuf, ByteBuf, ChatComponent> tooltipCodec;
		private int id, start, length;

		Base(StreamCodec<ByteBuf, ByteBuf, ChatComponent> componentCodec) {
			tooltipCodec = componentCodec == null ? null : optionalCodecOf(componentCodec);
		}

		@Override public int transactionId() { return id; }

		@Override public int replacementStart() { return tooltipCodec == null ? -1 : start; }

		@Override public int replacementLength() { return tooltipCodec == null ? -1 : length; }

		@Override public void setReplacementRange(int start, int length) {
			if (tooltipCodec == null) throw new UnsupportedOperationException("Legacy completions have no replacement range");
			if (start < 0 || length < 0) throw new IllegalArgumentException("Negative replacement range");
			this.start = start;
			this.length = length;
			markMutated();
		}

		@Override public void addSuggestion(String text) {
			for (Suggestion suggestion : suggestions) {
				if (suggestion.text.equalsIgnoreCase(text)) return;
			}
			suggestions.add(new Suggestion(text, null));
			markMutated();
		}

		@Override public List<String> suggestions() {
			List<String> result = new ArrayList<>(suggestions.size());
			for (Suggestion suggestion : suggestions) result.add(suggestion.text);
			return Collections.unmodifiableList(result);
		}

		@Override public void setSuggestions(List<String> value) {
			suggestions.clear();
			for (String text : value) suggestions.add(new Suggestion(text, null));
			markMutated();
		}

		@Override public void removeSuggestionsIf(Predicate<String> hidden) {
			if (suggestions.removeIf(s -> hidden.test(s.text))) markMutated();
		}

		final void read(ByteBuf in) {
			if (tooltipCodec != null) {
				id = VARINT.decode(in);
				start = VARINT.decode(in);
				length = VARINT.decode(in);
			}
			int count = count(in, in.readableBytes());
			for (int i = 0; i < count; i++) {
				String text = VARINT_STRING.decode(in);
				suggestions.add(new Suggestion(text, tooltipCodec == null ? null : tooltipCodec.decode(in)));
			}
		}

		final void write(ByteBuf out) {
			if (tooltipCodec != null) {
				VARINT.encode(out, id);
				VARINT.encode(out, start);
				VARINT.encode(out, length);
			}
			VARINT.encode(out, suggestions.size());
			for (Suggestion suggestion : suggestions) {
				VARINT_STRING.encode(out, suggestion.text);
				if (tooltipCodec != null) tooltipCodec.encode(out, suggestion.tooltip);
			}
		}

		static <P extends Base> StreamCodec<ByteBuf, ByteBuf, P> codec(Supplier<P> factory) {
			return StreamCodec.of((out, packet) -> packet.write(out), in -> {
				P packet = factory.get();
				packet.read(in);
				return packet;
			});
		}
	}

	static final class Protocol5 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = codec(Protocol5::new);
		Protocol5() { super(null); }
		@Override public boolean appliesTo(int protocol) { return (protocol == 5 || protocol >= 47) && protocol < 393; }
	}

	static final class Protocol393 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol393> STREAM_CODEC = codec(Protocol393::new);
		Protocol393() { super(ChatComponent.JSON_CODEC); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 393 && protocol < 765; }
	}

	static final class Protocol765 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC = codec(Protocol765::new);
		Protocol765() { super(ChatComponent.NBT_CODEC); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 765; }
	}
}
