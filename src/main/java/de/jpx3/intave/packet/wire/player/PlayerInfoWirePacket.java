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
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInfoPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerListRemoval;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.PlayerInfoAction;
import de.jpx3.intave.share.PlayerProfile;
import io.netty.buffer.ByteBuf;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.count;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.enumValue;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.optionalCodecOf;
import static de.jpx3.intave.share.PlayerInfoAction.*;

public final class PlayerInfoWirePacket {
	private PlayerInfoWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol5.class, Protocol47.class, Protocol759.class, Protocol761.class,
			Protocol765.class, Protocol768.class, Protocol769.class);
	}

	private static final class Entry {
		final UUID id;
		// Keep the name, signed profile properties and public keys exactly as sent.
		byte[] rawProfile = {0, 0};
		String name = "";
		PlayerProfile addedProfile;
		byte[] key = {0};
		int gameMode, latency, listOrder;
		boolean listed, showHat;
		ChatComponent displayName;

		Entry(UUID id) {
			this.id = id;
		}

		void readProfile(ByteBuf in) {
			int start = in.readerIndex();
			name = VARINT_STRING.decode(in);
			int properties = count(in, in.readableBytes() / 3);
			for (int i = 0; i < properties; i++) {
				skipLengthPrefixed(in); // property name
				skipLengthPrefixed(in); // value
				if (in.readBoolean()) skipLengthPrefixed(in); // signature
			}
			rawProfile = copyRange(in, start);
		}

		void writeProfile(ByteBuf out) {
			if (addedProfile == null) {
				out.writeBytes(rawProfile);
				return;
			}
			VARINT_STRING.encode(out, addedProfile.name);
			VARINT.encode(out, addedProfile.properties.size());
			for (PlayerProfile.Property property : addedProfile.properties) {
				VARINT_STRING.encode(out, property.name);
				VARINT_STRING.encode(out, property.value);
				out.writeBoolean(property.signature != null);
				if (property.signature != null) VARINT_STRING.encode(out, property.signature);
			}
		}

		void readKey(ByteBuf in, boolean hasSessionId) {
			int start = in.readerIndex();
			if (in.readBoolean()) {
				if (hasSessionId) in.skipBytes(16);
				in.skipBytes(Long.BYTES); // expiration
				skipLengthPrefixed(in); // public key
				skipLengthPrefixed(in); // signature
			}
			key = copyRange(in, start);
		}

		private static void skipLengthPrefixed(ByteBuf in) {
			in.skipBytes(count(in, in.readableBytes()));
		}

		private static byte[] copyRange(ByteBuf in, int start) {
			byte[] data = new byte[in.readerIndex() - start];
			in.getBytes(start, data);
			return data;
		}
	}

	abstract static class Base extends AbstractMutable implements MutablePlayerInfoPacket {
		static final PlayerInfoAction[] LEGACY = {ADD_PLAYER, UPDATE_GAME_MODE, UPDATE_LATENCY, UPDATE_DISPLAY_NAME, REMOVE_PLAYER};
		static final PlayerInfoAction[] MODERN = {ADD_PLAYER, INITIALIZE_CHAT, UPDATE_GAME_MODE, UPDATE_LISTED,
			UPDATE_LATENCY, UPDATE_DISPLAY_NAME, UPDATE_LIST_ORDER, UPDATE_HAT};

		private final PlayerInfoAction[] wireActions;
		private final int actionCount;
		private final boolean profileKey;
		private final StreamCodec<ByteBuf, ByteBuf, ChatComponent> displayNameCodec;
		protected EnumSet<PlayerInfoAction> actions;
		protected final List<Entry> entries = new ArrayList<>();

		Base(PlayerInfoAction[] wireActions, int actionCount, boolean profileKey, StreamCodec<ByteBuf, ByteBuf, ChatComponent> display) {
			this.wireActions = wireActions;
			this.actionCount = actionCount;
			this.profileKey = profileKey;
			displayNameCodec = optionalCodecOf(display);
			actions = (wireActions == LEGACY) ? EnumSet.of(ADD_PLAYER) : EnumSet.noneOf(PlayerInfoAction.class);
		}

		@Override
		public Set<PlayerInfoAction> actions() {
			return Collections.unmodifiableSet(actions);
		}

		@Override
		public void setActions(Set<PlayerInfoAction> value) {
			if ((wireActions == LEGACY) && (value.size() != 1))
				throw new IllegalArgumentException("Expected one player-info action");
			if (!new HashSet<>(Arrays.asList(wireActions).subList(0, actionCount)).containsAll(value)) {
				throw new IllegalArgumentException("Unsupported player-info actions " + value);
			}
			actions = EnumSet.noneOf(PlayerInfoAction.class);
			actions.addAll(value);
			markMutated();
		}

		@Override
		public void setAddPlayerActions() {
			setActions(wireActions == LEGACY ? EnumSet.of(ADD_PLAYER)
				: EnumSet.of(ADD_PLAYER, UPDATE_GAME_MODE, UPDATE_LISTED, UPDATE_LATENCY, UPDATE_DISPLAY_NAME));
		}

		@Override
		public List<UUID> playerIds() {
			List<UUID> ids = new ArrayList<>(entries.size());
			for (Entry entry : entries) ids.add(entry.id);
			return Collections.unmodifiableList(ids);
		}

		@Override
		public void forEachAddedProfile(BiConsumer<UUID, String> consumer) {
			if (actions.contains(ADD_PLAYER)) {
				for (Entry entry : entries) consumer.accept(entry.id, entry.name);
			}
		}

		@Override
		public OptionalInt updatedGameModeId(UUID player) {
			if (actions.contains(UPDATE_GAME_MODE)) {
				// The client applies repeated entries for the same UUID in wire order.
				for (int i = entries.size() - 1; i >= 0; i--) {
					Entry entry = entries.get(i);
					if (entry.id.equals(player)) {
						return OptionalInt.of(entry.gameMode);
					}
				}
			}
			return OptionalInt.empty();
		}

		@Override
		public void appendPlayer(PlayerProfile profile, int latency, int gameModeId, boolean listed, ChatComponent displayName) {
			Entry entry = new Entry(profile.id);
			entry.addedProfile = profile;
			entry.name = profile.name;
			entry.latency = latency;
			entry.gameMode = gameModeId;
			entry.listed = listed;
			entry.displayName = displayName;
			entries.add(entry);
			markMutated();
		}

		@Override
		public void setPlayerIds(List<UUID> ids) {
			// Reordering or filtering an ID moves its complete entry, including repeated UUIDs.
			Map<UUID, Deque<Entry>> byId = new HashMap<>();
			for (Entry entry : entries) byId.computeIfAbsent(entry.id, ignored -> new ArrayDeque<>()).add(entry);
			List<Entry> selected = new ArrayList<>(ids.size());
			for (UUID id : ids) {
				Deque<Entry> matches = byId.get(Objects.requireNonNull(id));
				selected.add(((matches == null) || matches.isEmpty()) ? new Entry(id) : matches.removeFirst());
			}
			entries.clear();
			entries.addAll(selected);
			markMutated();
		}

		final void read(ByteBuf in) {
			actions.clear();
			if (wireActions == LEGACY) {
				actions.add(enumValue(LEGACY, VARINT.decode(in)));
			} else {
				int mask = in.readUnsignedByte();
				if ((mask >>> actionCount) != 0) throw new IllegalArgumentException("Unknown player-info action mask " + mask);
				for (int i = 0; i < actionCount; i++) if ((mask & (1 << i)) != 0) actions.add(wireActions[i]);
			}
			int count = count(in, in.readableBytes() / 16);
			for (int i = 0; i < count; i++) {
				Entry entry = new Entry(ByteBufStreamCodecs.UUID.decode(in));
				for (int a = 0; a < actionCount; a++) {
					if (actions.contains(wireActions[a])) readAction(in, entry, wireActions[a]);
				}
				entries.add(entry);
			}
		}

		final void write(ByteBuf out) {
			if (wireActions == LEGACY) {
				VARINT.encode(out, Arrays.asList(LEGACY).indexOf(actions.iterator().next()));
			} else {
				int mask = 0;
				for (int i = 0; i < actionCount; i++) if (actions.contains(wireActions[i])) mask |= 1 << i;
				out.writeByte(mask);
			}
			VARINT.encode(out, entries.size());
			for (Entry entry : entries) {
				ByteBufStreamCodecs.UUID.encode(out, entry.id);
				for (int a = 0; a < actionCount; a++) {
					if (actions.contains(wireActions[a])) writeAction(out, entry, wireActions[a]);
				}
			}
		}

		private void readAction(ByteBuf in, Entry entry, PlayerInfoAction action) {
			switch (action) {
				case ADD_PLAYER:
					entry.readProfile(in);
					if (wireActions == LEGACY) {
						entry.gameMode = VARINT.decode(in);
						entry.latency = VARINT.decode(in);
						entry.displayName = displayNameCodec.decode(in);
						if (profileKey) entry.readKey(in, false);
					}
					break;
				case INITIALIZE_CHAT:
					entry.readKey(in, true);
					break;
				case UPDATE_GAME_MODE:
					entry.gameMode = VARINT.decode(in);
					break;
				case UPDATE_LISTED:
					entry.listed = in.readBoolean();
					break;
				case UPDATE_LATENCY:
					entry.latency = VARINT.decode(in);
					break;
				case UPDATE_DISPLAY_NAME:
					entry.displayName = displayNameCodec.decode(in);
					break;
				case UPDATE_LIST_ORDER:
					entry.listOrder = VARINT.decode(in);
					break;
				case UPDATE_HAT:
					entry.showHat = in.readBoolean();
					break;
				case REMOVE_PLAYER:
					break;
			}
		}

		private void writeAction(ByteBuf out, Entry entry, PlayerInfoAction action) {
			switch (action) {
				case ADD_PLAYER:
					entry.writeProfile(out);
					if (wireActions == LEGACY) {
						VARINT.encode(out, entry.gameMode);
						VARINT.encode(out, entry.latency);
						displayNameCodec.encode(out, entry.displayName);
						if (profileKey) out.writeBytes(entry.key);
					}
					break;
				case INITIALIZE_CHAT:
					out.writeBytes(entry.key);
					break;
				case UPDATE_GAME_MODE:
					VARINT.encode(out, entry.gameMode);
					break;
				case UPDATE_LISTED:
					out.writeBoolean(entry.listed);
					break;
				case UPDATE_LATENCY:
					VARINT.encode(out, entry.latency);
					break;
				case UPDATE_DISPLAY_NAME:
					displayNameCodec.encode(out, entry.displayName);
					break;
				case UPDATE_LIST_ORDER:
					VARINT.encode(out, entry.listOrder);
					break;
				case UPDATE_HAT:
					out.writeBoolean(entry.showHat);
					break;
				case REMOVE_PLAYER:
					break;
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

	abstract static class Legacy extends Base implements MutablePlayerListRemoval {
		Legacy(boolean profileKey) {
			super(LEGACY, LEGACY.length, profileKey, ChatComponent.JSON_CODEC);
		}

		@Override
		public void setRemovedPlayerIds(List<UUID> ids) {
			setPlayerIds(ids);
			setActions(EnumSet.of(REMOVE_PLAYER));
		}
	}

	static final class Protocol5 extends Legacy {
		// 1.7 lists a single name. Use the same name-derived identity for a later removal.
		static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = StreamCodec.of(
			(output, packet) -> {
				if (packet.entries.size() != 1) throw new IllegalArgumentException("Expected one player list entry");
				Entry entry = packet.entries.get(0);
				VARINT_STRING.encode(output, entry.name);
				output.writeBoolean(!packet.actions.contains(REMOVE_PLAYER)).writeShort(entry.latency);
			}, input -> {
				Protocol5 packet = new Protocol5();
				String name = VARINT_STRING.decode(input);
				Entry entry = new Entry(UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
				entry.name = name;
				packet.actions = EnumSet.of(input.readBoolean() ? ADD_PLAYER : REMOVE_PLAYER);
				entry.latency = input.readShort();
				packet.entries.add(entry);
				return packet;
			});

		Protocol5() { super(false); }
		@Override public boolean appliesTo(int protocol) { return protocol == 5; }
	}

	static final class Protocol47 extends Legacy {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC = codec(Protocol47::new);

		Protocol47() {
			super(false);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return (protocol >= 47) && (protocol < 759);
		}
	}

	static final class Protocol759 extends Legacy {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC = codec(Protocol759::new);

		Protocol759() {
			super(true);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return (protocol >= 759) && (protocol < 761);
		}
	}

	static final class Protocol761 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol761> STREAM_CODEC = codec(Protocol761::new);

		Protocol761() {
			super(MODERN, 6, false, ChatComponent.JSON_CODEC);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return (protocol >= 761) && (protocol < 765);
		}
	}

	static final class Protocol765 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC = codec(Protocol765::new);

		Protocol765() {
			super(MODERN, 6, false, ChatComponent.NBT_CODEC);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return (protocol >= 765) && (protocol < 768);
		}
	}

	static final class Protocol768 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC = codec(Protocol768::new);

		Protocol768() {
			super(MODERN, 7, false, ChatComponent.NBT_CODEC);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return (protocol >= 768) && (protocol < 769);
		}
	}

	static final class Protocol769 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol769> STREAM_CODEC = codec(Protocol769::new);

		Protocol769() {
			super(MODERN, 8, false, ChatComponent.NBT_CODEC);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 769;
		}
	}
}
