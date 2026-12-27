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

package de.jpx3.intave.packet.wire.connection;

import com.viaversion.nbt.tag.CompoundTag;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.JoinGamePacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.GlobalPosition;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.world.DimensionTypes;
import de.jpx3.intave.world.WorldHeight;
import io.netty.buffer.ByteBuf;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;
import static de.jpx3.intave.packet.wire.connection.JoinGameWirePacket.Field.*;

public final class JoinGameWirePacket {
	private JoinGameWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(
			Protocol5.class, Protocol47.class, Protocol108.class, Protocol477.class, Protocol573.class, Protocol735.class,
			Protocol751.class, Protocol757.class, Protocol759.class, Protocol763.class, Protocol764.class,
			Protocol766.class, Protocol768.class, Protocol776.class, Protocol777.class, Protocol778.class
		));
	}

	static abstract class Base implements JoinGamePacket {
		private final Layout layout;
		private boolean decoded;
		private int entityId;
		private boolean hardcore;
		private int gameMode;
		private int previousMode = -1;
		private int dimensionId;
		private String dimensionKey;
		private CompoundTag dimensionData;
		private CompoundTag registries;
		private List<String> worlds;
		private String world;
		private String levelType;
		private int difficulty;
		private long seed;
		private int maxPlayers;
		private int viewDistance;
		private int simulationDistance;
		private boolean reducedDebugInfo;
		private boolean showDeathScreen;
		private boolean limitedCrafting;
		private boolean debug;
		private boolean flat;
		private GlobalPosition deathLocation;
		private int portalCooldown;
		private int seaLevel;
		private boolean onlineMode;
		private boolean enforcesSecureChat;

		private Base(Layout layout) {
			this.layout = layout;
		}

		@Override
		public final boolean appliesTo(int protocol) {
			return protocol >= layout.firstProtocol && protocol < layout.endProtocol;
		}

		@Override
		public final @Nullable WorldHeight.Bounds readDimension(int protocol, DimensionTypes types) {
			if (protocol < 755) {
				return DimensionTypes.LEGACY;
			}
			if (!decoded) {
				return null;
			}
			if (isDimensionTypeDataAvailable()) {
				return DimensionTypes.bounds(dimensionData);
			}
			if (isRegistryDataAvailable()) {
				types.readRegistry(registries);
			}
			return isDimensionTypeIdAvailable() ? types.get(dimensionId) : types.get(dimensionTypeKey());
		}

		private void requireDecoded() {
			if (!decoded) {
				throw new IllegalStateException("Join Game requires the world's login data");
			}
		}

		private void requireAvailable(Field field) {
			if (!layout.available.contains(field)) {
				throw new UnsupportedOperationException(field + " is unavailable in " + getClass().getSimpleName());
			}
			requireDecoded();
		}

		@Override public int entityId() { return entityId; }
		@Override public boolean hardcore() { requireDecoded(); return hardcore; }
		@Override public int gameModeId() { requireDecoded(); return gameMode; }
		@Override public int maxPlayers() { requireDecoded(); return maxPlayers; }

		@Override
		public boolean isPreviousGameModeAvailable() {
			return layout.available.contains(PREVIOUS_MODE) || layout.available.contains(PREVIOUS_MODE_VARINT);
		}

		@Override public int previousGameModeId() { return previousMode; }

		@Override
		public boolean isLegacyDimensionIdAvailable() {
			return layout.available.contains(DIMENSION_BYTE) || layout.available.contains(DIMENSION_INT);
		}

		@Override
		public int legacyDimensionId() {
			if (!isLegacyDimensionIdAvailable()) {
				throw new UnsupportedOperationException("No legacy dimension ID in " + getClass().getSimpleName());
			}
			requireDecoded();
			return dimensionId;
		}

		@Override public boolean areWorldKeysAvailable() { return layout.available.contains(WORLDS); }

		@Override
		public List<MinecraftKey> worldKeys() {
			requireAvailable(WORLDS);
			List<MinecraftKey> keys = new ArrayList<>(worlds.size());
			for (String key : worlds) {
				keys.add(MinecraftKey.parse(key));
			}
			return Collections.unmodifiableList(keys);
		}

		@Override public boolean isLastDeathLocationAvailable() { return layout.available.contains(DEATH_LOCATION); }

		@Override
		public @Nullable MinecraftKey lastDeathDimension() {
			return deathLocation == null ? null : deathLocation.dimension();
		}

		@Override
		public @Nullable BlockPosition lastDeathPosition() {
			return deathLocation == null ? null : deathLocation.position();
		}

		@Override public boolean isRegistryDataAvailable() { return layout.available.contains(REGISTRIES); }
		@Override public CompoundTag registryData() { requireAvailable(REGISTRIES); return registries.copy(); }

		@Override public boolean isDimensionTypeIdAvailable() { return layout.available.contains(DIMENSION_ID); }
		@Override public int dimensionTypeId() { requireAvailable(DIMENSION_ID); return dimensionId; }

		@Override public boolean isDimensionTypeKeyAvailable() { return layout.available.contains(DIMENSION_KEY); }
		@Override public MinecraftKey dimensionTypeKey() { requireAvailable(DIMENSION_KEY); return MinecraftKey.parse(dimensionKey); }

		@Override public boolean isDimensionTypeDataAvailable() { return layout.available.contains(DIMENSION_NBT); }
		@Override public CompoundTag dimensionTypeData() { requireAvailable(DIMENSION_NBT); return dimensionData.copy(); }

		@Override public boolean isWorldKeyAvailable() { return layout.available.contains(WORLD); }
		@Override public MinecraftKey worldKey() { requireAvailable(WORLD); return MinecraftKey.parse(world); }

		@Override public boolean isLevelTypeAvailable() { return layout.available.contains(LEVEL_TYPE); }
		@Override public String levelType() { requireAvailable(LEVEL_TYPE); return levelType; }

		@Override public boolean isDifficultyIdAvailable() { return layout.available.contains(DIFFICULTY); }
		@Override public int difficultyId() { requireAvailable(DIFFICULTY); return difficulty; }

		@Override public boolean isHashedSeedAvailable() { return layout.available.contains(SEED); }
		@Override public long hashedSeed() { requireAvailable(SEED); return seed; }

		@Override public boolean isViewDistanceAvailable() { return layout.available.contains(VIEW_DISTANCE); }
		@Override public int viewDistance() { requireAvailable(VIEW_DISTANCE); return viewDistance; }

		@Override public boolean isSimulationDistanceAvailable() { return layout.available.contains(SIMULATION_DISTANCE); }
		@Override public int simulationDistance() { requireAvailable(SIMULATION_DISTANCE); return simulationDistance; }

		@Override public boolean isReducedDebugInfoAvailable() { return layout.available.contains(REDUCED_DEBUG); }
		@Override public boolean reducedDebugInfo() { requireAvailable(REDUCED_DEBUG); return reducedDebugInfo; }

		@Override public boolean isDeathScreenAvailable() { return layout.available.contains(DEATH_SCREEN); }
		@Override public boolean showDeathScreen() { requireAvailable(DEATH_SCREEN); return showDeathScreen; }

		@Override public boolean isLimitedCraftingAvailable() { return layout.available.contains(LIMITED_CRAFTING); }
		@Override public boolean limitedCrafting() { requireAvailable(LIMITED_CRAFTING); return limitedCrafting; }

		@Override public boolean isDebugWorldAvailable() { return layout.available.contains(DEBUG); }
		@Override public boolean debugWorld() { requireAvailable(DEBUG); return debug; }

		@Override public boolean isFlatWorldAvailable() { return layout.available.contains(FLAT); }
		@Override public boolean flatWorld() { requireAvailable(FLAT); return flat; }

		@Override public boolean isPortalCooldownAvailable() { return layout.available.contains(PORTAL_COOLDOWN); }
		@Override public int portalCooldown() { requireAvailable(PORTAL_COOLDOWN); return portalCooldown; }

		@Override public boolean isSeaLevelAvailable() { return layout.available.contains(SEA_LEVEL); }
		@Override public int seaLevel() { requireAvailable(SEA_LEVEL); return seaLevel; }

		@Override public boolean isOnlineModeAvailable() { return layout.available.contains(ONLINE_MODE); }
		@Override public boolean onlineMode() { requireAvailable(ONLINE_MODE); return onlineMode; }

		@Override public boolean isSecureChatEnforcementAvailable() { return layout.available.contains(SECURE_CHAT); }
		@Override public boolean enforcesSecureChat() { requireAvailable(SECURE_CHAT); return enforcesSecureChat; }
	}

	static final class Protocol5 extends Base {
		private static final Layout LAYOUT = new Layout(5, 6,
			PACKED_GAME_MODE, DIMENSION_BYTE, DIFFICULTY, MAX_PLAYERS_BYTE, LEVEL_TYPE);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = LAYOUT.codec(Protocol5::new);

		Protocol5() {
			super(LAYOUT);
		}
	}

	static final class Protocol47 extends Base {
		private static final Layout LAYOUT = new Layout(47, 108,
			PACKED_GAME_MODE, DIMENSION_BYTE, DIFFICULTY, MAX_PLAYERS_BYTE, LEVEL_TYPE, REDUCED_DEBUG);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC = LAYOUT.codec(Protocol47::new);

		Protocol47() {
			super(LAYOUT);
		}
	}

	static final class Protocol108 extends Base {
		private static final Layout LAYOUT = new Layout(108, 477,
			PACKED_GAME_MODE, DIMENSION_INT, DIFFICULTY, MAX_PLAYERS_BYTE, LEVEL_TYPE, REDUCED_DEBUG);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol108> STREAM_CODEC = LAYOUT.codec(Protocol108::new);

		Protocol108() {
			super(LAYOUT);
		}
	}

	static final class Protocol477 extends Base {
		private static final Layout LAYOUT = new Layout(477, 573,
			PACKED_GAME_MODE, DIMENSION_INT, MAX_PLAYERS_BYTE, LEVEL_TYPE, VIEW_DISTANCE, REDUCED_DEBUG);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol477> STREAM_CODEC = LAYOUT.codec(Protocol477::new);

		Protocol477() {
			super(LAYOUT);
		}
	}

	static final class Protocol573 extends Base {
		private static final Layout LAYOUT = new Layout(573, 735,
			PACKED_GAME_MODE, DIMENSION_INT, SEED, MAX_PLAYERS_BYTE, LEVEL_TYPE, VIEW_DISTANCE,
			REDUCED_DEBUG, DEATH_SCREEN);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol573> STREAM_CODEC = LAYOUT.codec(Protocol573::new);

		Protocol573() {
			super(LAYOUT);
		}
	}

	static final class Protocol735 extends Base {
		private static final Layout LAYOUT = new Layout(735, 751,
			PACKED_GAME_MODE, PREVIOUS_MODE, WORLDS, REGISTRIES, DIMENSION_KEY, WORLD, SEED,
			MAX_PLAYERS_BYTE, VIEW_DISTANCE, REDUCED_DEBUG, DEATH_SCREEN, DEBUG, FLAT);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol735> STREAM_CODEC = LAYOUT.codec(Protocol735::new);

		Protocol735() {
			super(LAYOUT);
		}
	}

	static final class Protocol751 extends Base {
		private static final Layout LAYOUT = new Layout(751, 757,
			HARDCORE, GAME_MODE, PREVIOUS_MODE, WORLDS, REGISTRIES, DIMENSION_NBT, WORLD, SEED,
			MAX_PLAYERS, VIEW_DISTANCE, REDUCED_DEBUG, DEATH_SCREEN, DEBUG, FLAT);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol751> STREAM_CODEC = LAYOUT.codec(Protocol751::new);

		Protocol751() {
			super(LAYOUT);
		}
	}

	static final class Protocol757 extends Base {
		private static final Layout LAYOUT = new Layout(757, 759,
			HARDCORE, GAME_MODE, PREVIOUS_MODE, WORLDS, REGISTRIES, DIMENSION_NBT, WORLD, SEED,
			MAX_PLAYERS, VIEW_DISTANCE, SIMULATION_DISTANCE, REDUCED_DEBUG, DEATH_SCREEN, DEBUG, FLAT);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol757> STREAM_CODEC = LAYOUT.codec(Protocol757::new);

		Protocol757() {
			super(LAYOUT);
		}
	}

	static final class Protocol759 extends Base {
		private static final Layout LAYOUT = new Layout(759, 763,
			HARDCORE, GAME_MODE, PREVIOUS_MODE, WORLDS, REGISTRIES, DIMENSION_KEY, WORLD, SEED,
			MAX_PLAYERS, VIEW_DISTANCE, SIMULATION_DISTANCE, REDUCED_DEBUG, DEATH_SCREEN, DEBUG, FLAT,
			DEATH_LOCATION);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC = LAYOUT.codec(Protocol759::new);

		Protocol759() {
			super(LAYOUT);
		}
	}

	static final class Protocol763 extends Base {
		private static final Layout LAYOUT = new Layout(763, 764,
			HARDCORE, GAME_MODE, PREVIOUS_MODE, WORLDS, REGISTRIES, DIMENSION_KEY, WORLD, SEED,
			MAX_PLAYERS, VIEW_DISTANCE, SIMULATION_DISTANCE, REDUCED_DEBUG, DEATH_SCREEN, DEBUG, FLAT,
			DEATH_LOCATION, PORTAL_COOLDOWN);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol763> STREAM_CODEC = LAYOUT.codec(Protocol763::new);

		Protocol763() {
			super(LAYOUT);
		}
	}

	static final class Protocol764 extends Base {
		private static final Layout LAYOUT = new Layout(764, 766,
			HARDCORE, WORLDS, MAX_PLAYERS, VIEW_DISTANCE, SIMULATION_DISTANCE, REDUCED_DEBUG, DEATH_SCREEN,
			LIMITED_CRAFTING, DIMENSION_KEY, WORLD, SEED, GAME_MODE, PREVIOUS_MODE, DEBUG, FLAT,
			DEATH_LOCATION, PORTAL_COOLDOWN);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol764> STREAM_CODEC = LAYOUT.codec(Protocol764::new);

		Protocol764() {
			super(LAYOUT);
		}
	}

	static final class Protocol766 extends Base {
		private static final Layout LAYOUT = new Layout(766, 768,
			HARDCORE, WORLDS, MAX_PLAYERS, VIEW_DISTANCE, SIMULATION_DISTANCE, REDUCED_DEBUG, DEATH_SCREEN,
			LIMITED_CRAFTING, DIMENSION_ID, WORLD, SEED, GAME_MODE, PREVIOUS_MODE, DEBUG, FLAT,
			DEATH_LOCATION, PORTAL_COOLDOWN, SECURE_CHAT);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol766> STREAM_CODEC = LAYOUT.codec(Protocol766::new);

		Protocol766() {
			super(LAYOUT);
		}
	}

	static final class Protocol768 extends Base {
		private static final Layout LAYOUT = new Layout(768, 776,
			HARDCORE, WORLDS, MAX_PLAYERS, VIEW_DISTANCE, SIMULATION_DISTANCE, REDUCED_DEBUG, DEATH_SCREEN,
			LIMITED_CRAFTING, DIMENSION_ID, WORLD, SEED, GAME_MODE, PREVIOUS_MODE, DEBUG, FLAT,
			DEATH_LOCATION, PORTAL_COOLDOWN, SEA_LEVEL, SECURE_CHAT);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC = LAYOUT.codec(Protocol768::new);

		Protocol768() {
			super(LAYOUT);
		}
	}

	static final class Protocol776 extends Base {
		private static final Layout LAYOUT = new Layout(776, 777,
			HARDCORE, WORLDS, MAX_PLAYERS, VIEW_DISTANCE, SIMULATION_DISTANCE, REDUCED_DEBUG, DEATH_SCREEN,
			LIMITED_CRAFTING, DIMENSION_ID, WORLD, SEED, GAME_MODE, PREVIOUS_MODE, DEBUG, FLAT,
			DEATH_LOCATION, PORTAL_COOLDOWN, SEA_LEVEL, ONLINE_MODE, SECURE_CHAT);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol776> STREAM_CODEC = LAYOUT.codec(Protocol776::new);

		Protocol776() {
			super(LAYOUT);
		}
	}

	static final class Protocol777 extends Base {
		private static final Layout LAYOUT = new Layout(777, 778,
			HARDCORE, WORLDS, MAX_PLAYERS, VIEW_DISTANCE, SIMULATION_DISTANCE, REDUCED_DEBUG, DEATH_SCREEN,
			LIMITED_CRAFTING, DIMENSION_ID, WORLD, SEED, GAME_MODE_VARINT, PREVIOUS_MODE_VARINT, DEBUG, FLAT,
			DEATH_LOCATION, PORTAL_COOLDOWN, SEA_LEVEL, ONLINE_MODE, SECURE_CHAT);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol777> STREAM_CODEC = LAYOUT.codec(Protocol777::new);

		Protocol777() {
			super(LAYOUT);
		}
	}

	static final class Protocol778 extends Base {
		private static final Layout LAYOUT = new Layout(778, Integer.MAX_VALUE,
			HARDCORE, WORLDS, MAX_PLAYERS, VIEW_DISTANCE, SIMULATION_DISTANCE, REDUCED_DEBUG, DEATH_SCREEN,
			LIMITED_CRAFTING, DIMENSION_ID, WORLD, GAME_MODE_VARINT, PREVIOUS_MODE_VARINT, FLAT,
			DEATH_LOCATION, PORTAL_COOLDOWN, SEA_LEVEL, ONLINE_MODE, SECURE_CHAT);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol778> STREAM_CODEC = LAYOUT.codec(Protocol778::new);

		Protocol778() {
			super(LAYOUT);
		}
	}

	enum Field {
		PACKED_GAME_MODE(UNSIGNED_BYTE, p -> p.gameMode | (p.hardcore ? 8 : 0), (p, value) -> {
			p.hardcore = (value & 8) != 0;
			p.gameMode = value & ~8;
		}),
		HARDCORE(BOOLEAN, p -> p.hardcore, (p, v) -> p.hardcore = v),
		GAME_MODE(UNSIGNED_BYTE, p -> p.gameMode, (p, v) -> p.gameMode = v),
		GAME_MODE_VARINT(VARINT, p -> p.gameMode, (p, v) -> p.gameMode = v),
		PREVIOUS_MODE(SIGNED_BYTE, p -> p.previousMode, (p, v) -> p.previousMode = v),
		PREVIOUS_MODE_VARINT(VARINT, p -> p.previousMode + 1, (p, v) -> p.previousMode = v - 1),
		DIMENSION_BYTE(SIGNED_BYTE, p -> p.dimensionId, (p, v) -> p.dimensionId = v),
		DIMENSION_INT(INTEGER, p -> p.dimensionId, (p, v) -> p.dimensionId = v),
		DIMENSION_ID(VARINT, p -> p.dimensionId, (p, v) -> p.dimensionId = v),
		DIMENSION_KEY(VARINT_STRING, p -> p.dimensionKey, (p, v) -> p.dimensionKey = v),
		DIMENSION_NBT(NAMED_COMPOUND_TAG, p -> p.dimensionData, (p, v) -> p.dimensionData = requireTag(v)),
		REGISTRIES(NAMED_COMPOUND_TAG, p -> p.registries, (p, v) -> p.registries = requireTag(v)),
		WORLDS(VARINT_STRING.toListCodec(StreamCodec.of(VARINT::encode, input -> count(input, input.readableBytes()))),
			p -> p.worlds, (p, v) -> p.worlds = v),
		WORLD(VARINT_STRING, p -> p.world, (p, v) -> p.world = v),
		LEVEL_TYPE(stringCodec(16), p -> p.levelType, (p, v) -> p.levelType = v),
		DIFFICULTY(UNSIGNED_BYTE, p -> p.difficulty, (p, v) -> p.difficulty = v),
		SEED(LONG, p -> p.seed, (p, v) -> p.seed = v),
		MAX_PLAYERS_BYTE(UNSIGNED_BYTE, p -> p.maxPlayers, (p, v) -> p.maxPlayers = v),
		MAX_PLAYERS(VARINT, p -> p.maxPlayers, (p, v) -> p.maxPlayers = v),
		VIEW_DISTANCE(VARINT, p -> p.viewDistance, (p, v) -> p.viewDistance = v),
		SIMULATION_DISTANCE(VARINT, p -> p.simulationDistance, (p, v) -> p.simulationDistance = v),
		REDUCED_DEBUG(BOOLEAN, p -> p.reducedDebugInfo, (p, v) -> p.reducedDebugInfo = v),
		DEATH_SCREEN(BOOLEAN, p -> p.showDeathScreen, (p, v) -> p.showDeathScreen = v),
		LIMITED_CRAFTING(BOOLEAN, p -> p.limitedCrafting, (p, v) -> p.limitedCrafting = v),
		DEBUG(BOOLEAN, p -> p.debug, (p, v) -> p.debug = v),
		FLAT(BOOLEAN, p -> p.flat, (p, v) -> p.flat = v),
		DEATH_LOCATION(GlobalPosition.OPTIONAL_STREAM_CODEC, p -> p.deathLocation, (p, v) -> p.deathLocation = v),
		PORTAL_COOLDOWN(VARINT, p -> p.portalCooldown, (p, v) -> p.portalCooldown = v),
		SEA_LEVEL(VARINT, p -> p.seaLevel, (p, v) -> p.seaLevel = v),
		ONLINE_MODE(BOOLEAN, p -> p.onlineMode, (p, v) -> p.onlineMode = v),
		SECURE_CHAT(BOOLEAN, p -> p.enforcesSecureChat, (p, v) -> p.enforcesSecureChat = v);

		private final BiConsumer<ByteBuf, Base> read;
		private final BiConsumer<ByteBuf, Base> write;

		<T> Field(StreamCodec<ByteBuf, ByteBuf, T> codec, Function<Base, T> get, BiConsumer<Base, T> set) {
			read = (input, packet) -> set.accept(packet, codec.decode(input));
			write = (output, packet) -> codec.encode(output, get.apply(packet));
		}

		private static CompoundTag requireTag(CompoundTag tag) {
			if (tag == null) {
				throw new IllegalArgumentException("Missing Join Game NBT compound");
			}
			return tag;
		}
	}

	private static final class Layout {
		private final int firstProtocol;
		private final int endProtocol;
		private final Field[] fields;
		private final EnumSet<Field> available;

		private Layout(int firstProtocol, int endProtocol, Field... fields) {
			this.firstProtocol = firstProtocol;
			this.endProtocol = endProtocol;
			this.fields = fields;
			this.available = EnumSet.copyOf(Arrays.asList(fields));
		}

		private <P extends Base> StreamCodec<ByteBuf, ByteBuf, P> codec(Supplier<P> factory) {
			return StreamCodec.of(this::write, input -> {
				P packet = factory.get();
				read(input, packet);
				return packet;
			});
		}

		private void read(ByteBuf input, Base packet) {
			packet.entityId = input.readInt();
			for (Field field : fields) {
				field.read.accept(input, packet);
			}
			packet.decoded = true;
		}

		private void write(ByteBuf output, Base packet) {
			packet.requireDecoded();
			output.writeInt(packet.entityId);
			for (Field field : fields) {
				field.write.accept(output, packet);
			}
		}
	}
}
