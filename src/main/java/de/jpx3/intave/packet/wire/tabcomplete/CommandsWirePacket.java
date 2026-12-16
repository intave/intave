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
import de.jpx3.intave.packet.contract.mutable.MutableCommandsPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;

public final class CommandsWirePacket {
	private CommandsWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol393.class, Protocol759.class, Protocol778.class);
	}

	abstract static class Base extends AbstractMutable implements MutableCommandsPacket {
		private static final int LITERAL = 1, ARGUMENT = 2, EXECUTABLE = 4, REDIRECT = 8, SUGGESTIONS = 16;
		private final Set<String> additions = new LinkedHashSet<>();
		private final Map<Integer, String> children = new LinkedHashMap<>();
		private int nodeCount = 1;
		private byte[] nodes = new byte[0];
		private boolean passthrough;

		@Override public void addServerCommand(String label) {
			if (!passthrough && !children.containsValue(label) && additions.add(label)) markMutated();
		}

		@Override public void removeServerCommandsIf(Predicate<String> hidden) {
			// Disconnect only the root edges. Redirects and argument nodes retain their original indices.
			if (children.values().removeIf(label -> label != null && hidden.test(label))) markMutated();
			if (additions.removeIf(hidden)) markMutated();
		}

		final void read(ByteBuf in) {
			nodeCount = count(in, in.readableBytes());
			// Vanilla enumerates breadth-first, with root node zero and its index at the end.
			// Leave other layouts intact rather than interpreting arbitrary argument parser data.
			if (in.getByte(in.readerIndex()) != 0 || in.getByte(in.writerIndex() - 1) != 0) {
				passthrough = true;
				nodes = bytes(in, in.readableBytes());
				return;
			}
			in.skipBytes(1);
			int childCount = count(in, in.readableBytes());
			int lastChild = 0;
			for (int i = 0; i < childCount; i++) {
				int index = VARINT.decode(in);
				children.put(index, null);
				lastChild = Math.max(lastChild, index);
			}
			// Keep every existing node and index verbatim, including version-specific parsers.
			readRootLabels(in.duplicate(), lastChild);
			nodes = bytes(in, in.readableBytes() - 1);
			in.skipBytes(1);
		}

		private void readRootLabels(ByteBuf in, int lastChild) {
			for (int i = 1; i <= lastChild && i < nodeCount; i++) {
				int flags = in.readUnsignedByte();
				if ((flags & 3) != LITERAL) break;
				int size = count(in, in.readableBytes());
				for (int j = 0; j < size; j++) VARINT.decode(in);
				if ((flags & REDIRECT) != 0) VARINT.decode(in);
				children.replace(i, VARINT_STRING.decode(in));
			}
		}

		final void write(ByteBuf out) {
			if (passthrough) {
				VARINT.encode(out, nodeCount);
				out.writeBytes(nodes);
				return;
			}
			int argument = nodeCount + additions.size();
			VARINT.encode(out, additions.isEmpty() ? nodeCount : argument + 1);
			out.writeByte(0);
			VARINT.encode(out, children.size() + additions.size());
			for (int index : children.keySet()) VARINT.encode(out, index);
			for (int i = nodeCount; i < argument; i++) VARINT.encode(out, i);
			out.writeBytes(nodes);
			for (String label : additions) {
				out.writeByte(LITERAL | EXECUTABLE);
				VARINT.encode(out, 1);
				VARINT.encode(out, argument);
				VARINT_STRING.encode(out, label);
			}
			if (!additions.isEmpty()) {
				// All shortcuts share one greedy argument whose suggestions come from the server.
				out.writeByte(ARGUMENT | EXECUTABLE | SUGGESTIONS);
				VARINT.encode(out, 0);
				VARINT_STRING.encode(out, "args");
				writeServerArgument(out);
			}
			VARINT.encode(out, 0);
		}

		abstract void writeServerArgument(ByteBuf out);

		static <P extends Base> StreamCodec<ByteBuf, ByteBuf, P> codec(Supplier<P> factory) {
			return StreamCodec.of((out, packet) -> packet.write(out), in -> {
				P packet = factory.get();
				packet.read(in);
				return packet;
			});
		}
	}

	static final class Protocol393 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol393> STREAM_CODEC = codec(Protocol393::new);
		@Override public boolean appliesTo(int protocol) { return protocol >= 393 && protocol < 759; }
		@Override void writeServerArgument(ByteBuf out) {
			VARINT_STRING.encode(out, "brigadier:string");
			VARINT.encode(out, 2); // Greedy phrase
			VARINT_STRING.encode(out, "minecraft:ask_server");
		}
	}

	static final class Protocol759 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC = codec(Protocol759::new);
		@Override public boolean appliesTo(int protocol) { return protocol >= 759 && protocol < 778; }
		@Override void writeServerArgument(ByteBuf out) {
			VARINT.encode(out, 5); // brigadier:string
			VARINT.encode(out, 2); // Greedy phrase
			VARINT_STRING.encode(out, "minecraft:ask_server");
		}
	}

	static final class Protocol778 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol778> STREAM_CODEC = codec(Protocol778::new);
		@Override public boolean appliesTo(int protocol) { return protocol >= 778; }
		@Override void writeServerArgument(ByteBuf out) {
			VARINT.encode(out, 20); // minecraft:greedy_string
			VARINT.encode(out, 0); // minecraft:ask_server
		}
	}
}
