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

import com.viaversion.nbt.tag.StringTag;
import com.viaversion.nbt.tag.Tag;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.codec.transform.PentaFunction;
import de.jpx3.intave.codec.transform.TriFunction;
import de.jpx3.intave.packet.contract.immutable.OpenScreenPacket;
import de.jpx3.intave.packet.contract.mutable.MutableWindowAddressed;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.util.*;

public final class OpenScreenWirePacket {
	private OpenScreenWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(
			Protocol5.class, Protocol47.class,
			Protocol393.class,
			Protocol477.class,
			Protocol573.class,
			Protocol735.class,
			Protocol765.class, Protocol778.class
		));
	}

	static abstract class Base extends AbstractMutable implements OpenScreenPacket, MutableWindowAddressed {
		static final StreamCodec<ByteBuf, ByteBuf, String> JSON_TITLE = ByteBufStreamCodecs.stringCodec(262144);
		static final List<String> MENUS_477 = Arrays.asList(
			"generic_9x1", "generic_9x2", "generic_9x3", "generic_9x4", "generic_9x5", "generic_9x6",
			"generic_3x3", "anvil", "beacon", "blast_furnace", "brewing_stand", "crafting", "enchantment",
			"furnace", "grindstone", "hopper", "lectern", "loom", "merchant", "shulker_box", "smoker",
			"cartography", "stonecutter"
		);
		static final List<String> MENUS_573 = new ArrayList<>(MENUS_477);
		static final List<String> MENUS_735;
		static final List<String> MENUS_765;
		static {
			MENUS_573.set(MENUS_573.indexOf("cartography"), "cartography_table");
			MENUS_735 = new ArrayList<>(MENUS_573);
			MENUS_735.add(MENUS_735.indexOf("smoker"), "smithing");
			MENUS_765 = new ArrayList<>(MENUS_735);
			MENUS_765.add(MENUS_765.indexOf("anvil"), "crafter_3x3");
		}

		static String menuName(List<String> registry, int id) {
			return id >= 0 && id < registry.size() ? "minecraft:" + registry.get(id) : "unknown";
		}

		protected int containerId;

		Base(int containerId) {
			this.containerId = containerId;
		}

		@Override
		public final int containerId() {
			return containerId;
		}

		@Override
		public final void setContainerId(int containerId) {
			markMutated();
			this.containerId = containerId;
		}
	}

	static final class Protocol5 extends Protocol47 {
		private static final String[] MENUS = {
			"minecraft:container", "minecraft:crafting_table", "minecraft:furnace", "minecraft:dispenser",
			"minecraft:enchanting_table", "minecraft:brewing_stand", "minecraft:villager", "minecraft:beacon",
			"minecraft:anvil", "minecraft:hopper", "minecraft:dropper", "EntityHorse"
		};
		private int menu;
		private String title = "";
		private boolean customTitle;

		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = StreamCodec.of(
			(out, packet) -> {
				out.writeByte(packet.containerId()).writeByte(packet.menu);
				ByteBufStreamCodecs.VARINT_STRING.encode(out, packet.title);
				out.writeByte(packet.slots()).writeBoolean(packet.customTitle);
				packet.horseEntityId().ifPresent(out::writeInt);
			}, in -> {
				int id = in.readUnsignedByte(), menu = in.readUnsignedByte();
				if (menu >= MENUS.length) throw new IllegalArgumentException("Invalid legacy menu " + menu);
				String title = ByteBufStreamCodecs.VARINT_STRING.decode(in);
				int slots = in.readUnsignedByte();
				boolean custom = in.readBoolean();
				return new Protocol5(id, menu, title, slots, custom, menu == 11 ? OptionalInt.of(in.readInt()) : OptionalInt.empty());
			});

		Protocol5() {}
		private Protocol5(int id, int menu, String title, int slots, boolean custom, OptionalInt horse) {
			super(id, MENUS[menu], new com.google.gson.JsonPrimitive(title).toString(), slots, horse);
			this.menu = menu;
			this.title = title;
			this.customTitle = custom;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 5;
		}
	}

	static class Protocol47 extends Base {
		private static final StreamCodec<ByteBuf, ByteBuf, String> MENU_TYPE = ByteBufStreamCodecs.stringCodec(32);
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			codec(ByteBufStreamCodecs.VARINT_STRING, Protocol47::new);

		private final String menuType;
		private final String titleJson;
		private final int slots;
		private final OptionalInt horseEntityId;

		public Protocol47() {
			this(0, "minecraft:container", "\"\"", 0, OptionalInt.empty());
		}

		public Protocol47(int containerId, String menuType, String titleJson, int slots, OptionalInt horseEntityId) {
			super(containerId);
			this.menuType = Objects.requireNonNull(menuType);
			this.titleJson = Objects.requireNonNull(titleJson);
			if ("EntityHorse".equals(menuType) != horseEntityId.isPresent()) {
				throw new IllegalArgumentException("Only EntityHorse windows carry a horse entity ID");
			}
			if (slots < 0 || slots > 255) throw new IllegalArgumentException("Invalid legacy slot count " + slots);
			this.slots = slots;
			this.horseEntityId = horseEntityId;
		}

		static <T extends Protocol47> StreamCodec<ByteBuf, ByteBuf, T> codec(
			StreamCodec<ByteBuf, ByteBuf, String> titleCodec,
			PentaFunction<Integer, String, String, Integer, OptionalInt, T> constructor
		) {
			return StreamCodec.of((output, packet) -> packet.write(output, titleCodec), input -> {
				int containerId = input.readUnsignedByte();
				String type = MENU_TYPE.decode(input);
				String title = titleCodec.decode(input);
				int slots = input.readUnsignedByte();
				OptionalInt entityId = "EntityHorse".equals(type) ? OptionalInt.of(input.readInt()) : OptionalInt.empty();
				return constructor.apply(containerId, type, title, slots, entityId);
			});
		}

		final void write(ByteBuf output, StreamCodec<ByteBuf, ByteBuf, String> titleCodec) {
			if (containerId() < 0 || containerId() > 255) throw new IllegalArgumentException("Invalid legacy window ID " + containerId());
			output.writeByte(containerId());
			MENU_TYPE.encode(output, menuType);
			titleCodec.encode(output, titleJson);
			output.writeByte(slots);
			horseEntityId.ifPresent(output::writeInt);
		}

		public String menuType() {
			return menuType;
		}

		public String titleJson() {
			return titleJson;
		}

		public int slots() {
			return slots;
		}

		public OptionalInt horseEntityId() {
			return horseEntityId;
		}

		@Override
		public boolean isBeaconMenu() {
			return "minecraft:beacon".equals(menuType);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 47 && protocolVersion < 393;
		}
	}

	static final class Protocol393 extends OpenScreenWirePacket.Protocol47 {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol393> STREAM_CODEC =
			codec(JSON_TITLE, Protocol393::new);

		public Protocol393() {
		}

		public Protocol393(int containerId, String menuType, String titleJson, int slots, OptionalInt horseEntityId) {
			super(containerId, menuType, titleJson, slots, horseEntityId);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 393 && protocolVersion < 477;
		}
	}

	static class Protocol477 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol477> STREAM_CODEC =
			codec(Protocol477::new);

		static <T extends Protocol477> StreamCodec<ByteBuf, ByteBuf, T> codec(TriFunction<Integer, Integer, String, T> factory) {
			return StreamCodec.compound(
				ByteBufStreamCodecs.VARINT, Protocol477::containerId,
				ByteBufStreamCodecs.VARINT, Protocol477::menuId,
				JSON_TITLE, Protocol477::titleJson,
				factory
			);
		}

		private static final int BEACON_MENU_ID = 8;
		private final int menuId;
		private final String titleJson;

		public Protocol477() {
			this(0, 0, "\"\"");
		}

		public Protocol477(int containerId, int menuId, String titleJson) {
			super(containerId);
			this.menuId = menuId;
			this.titleJson = Objects.requireNonNull(titleJson);
		}

		public int menuId() {
			return menuId;
		}

		public String titleJson() {
			return titleJson;
		}

		@Override
		public String menuType() {
			return menuName(MENUS_477, menuId);
		}

		@Override
		public boolean isBeaconMenu() {
			return menuId == BEACON_MENU_ID;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 477 && protocolVersion < 573;
		}
	}

	static final class Protocol573 extends Protocol477 {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol573> STREAM_CODEC = codec(Protocol573::new);

		Protocol573() {}

		Protocol573(int containerId, int menuId, String title) {
			super(containerId, menuId, title);
		}

		@Override
		public String menuType() {
			return menuName(MENUS_573, menuId());
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 573 && protocol < 735;
		}
	}

	static final class Protocol735 extends Protocol477 {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol735> STREAM_CODEC = codec(Protocol735::new);

		Protocol735() {}

		Protocol735(int containerId, int menuId, String title) {
			super(containerId, menuId, title);
		}

		@Override
		public String menuType() {
			return menuName(MENUS_735, menuId());
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 735 && protocol < 765;
		}
	}

	static class Protocol765 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC =
			codec(Protocol765::new);

		static <T extends Protocol765> StreamCodec<ByteBuf, ByteBuf, T> codec(TriFunction<Integer, Integer, Tag, T> factory) {
			return StreamCodec.compound(
				ByteBufStreamCodecs.VARINT, Protocol765::containerId,
				ByteBufStreamCodecs.VARINT, Protocol765::menuId,
				ByteBufStreamCodecs.TRUSTED_TAG, Protocol765::title,
				factory
			);
		}

		// The crafter was inserted before the beacon in the 1.20.3 menu registry.
		private static final int BEACON_MENU_ID = 9;
		private final int menuId;
		private final Tag title;

		public Protocol765() {
			this(0, 0, new StringTag(""));
		}

		public Protocol765(int containerId, int menuId, Tag title) {
			super(containerId);
			this.menuId = menuId;
			this.title = title.copy();
		}

		public int menuId() {
			return menuId;
		}

		public Tag title() {
			return title.copy();
		}

		@Override
		public String menuType() {
			return menuName(MENUS_765, menuId);
		}

		@Override
		public boolean isBeaconMenu() {
			return menuId == BEACON_MENU_ID;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 765 && protocolVersion < 778;
		}
	}

	static final class Protocol778 extends Protocol765 {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol778> STREAM_CODEC = codec(Protocol778::new);
		private static final List<String> MENUS = new ArrayList<>(MENUS_765);
		static {
			MENUS.add(8, "jukebox");
		}

		Protocol778() {}

		Protocol778(int containerId, int menuId, Tag title) {
			super(containerId, menuId, title);
		}

		@Override
		public String menuType() {
			return menuName(MENUS, menuId());
		}

		@Override
		public boolean isBeaconMenu() {
			return menuId() == 10;
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 778;
		}
	}
}
