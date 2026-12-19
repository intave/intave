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

package de.jpx3.intave.packet.wire.payload;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.EntityEquipmentPacket.Slot;
import de.jpx3.intave.packet.contract.mutable.MutableEntityEquipmentPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.packet.wire.WirePackets;
import io.netty.buffer.ByteBuf;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;

public final class EntityEquipmentWirePacket {
	private EntityEquipmentWirePacket() {}

	public static MutableEntityEquipmentPacket singleSlot(int protocol, int entityId, Slot slot, ItemStack item) {
		MutableEntityEquipmentPacket packet = WirePackets.createPlayPacket(PacketType.Server.ENTITY_EQUIPMENT, protocol);
		packet.setEntityId(entityId);
		packet.setEquipment(Collections.singletonList(new EquipmentEntry(slot, item)));
		return packet;
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(
			Protocol5.class, Protocol47.class, Protocol107.class, Protocol210.class, Protocol315.class, Protocol316.class,
			Protocol335.class, Protocol393.class, Protocol401.class, Protocol404.class, Protocol477.class,
			Protocol573.class, Protocol735.class, Protocol751.class, Protocol755.class, Protocol756.class,
			Protocol757.class, Protocol759.class, Protocol761.class, Protocol762.class, Protocol763.class,
			Protocol764.class, Protocol765.class, Protocol766.class, Protocol767.class, Protocol768.class,
			Protocol769.class, Protocol770.class, Protocol771.class, Protocol772.class, Protocol773.class,
			Protocol774.class, Protocol775.class, Protocol776.class, Protocol777.class, Protocol778.class, Protocol779.class
		));
	}

	private static final class EquipmentEntry implements MutableEntityEquipmentPacket.Entry {
		private final Slot slot;
		private final ItemStack item;

		EquipmentEntry(Slot slot, ItemStack item) {
			this.slot = slot;
			this.item = item;
		}

		@Override
		public Slot slot() {
			return slot;
		}

		@Override
		public ItemStack item() {
			return item == null ? null : item.copy();
		}
	}

	static abstract class Base extends AbstractMutable implements MutableEntityEquipmentPacket {
		private static final Slot[] SLOTS = Slot.values();
		private static final Slot[] LEGACY_SLOTS = {Slot.MAIN_HAND, Slot.FEET, Slot.LEGS, Slot.CHEST, Slot.HEAD};
		private final int firstProtocol;
		private final int nextProtocol;
		int entityId;
		List<Entry> equipment = Collections.singletonList(new EquipmentEntry(Slot.MAIN_HAND, null));

		Base(int firstProtocol, int nextProtocol) {
			this.firstProtocol = firstProtocol;
			this.nextProtocol = nextProtocol;
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= firstProtocol && protocol < nextProtocol;
		}

		@Override
		public PacketType type() {
			return PacketType.Server.ENTITY_EQUIPMENT;
		}

		@Override
		public int entityId() {
			return entityId;
		}

		@Override
		public void setEntityId(int entityId) {
			this.entityId = entityId;
			markMutated();
		}

		@Override
		public List<Entry> equipment() {
			return equipment;
		}

		@Override
		public void setEquipment(List<? extends Entry> entries) {
			if (entries.isEmpty() || firstProtocol < 735 && entries.size() != 1) {
				throw new IllegalArgumentException("Invalid equipment entry count: " + entries.size());
			}
			List<Entry> copy = new ArrayList<>(entries.size());
			for (Entry entry : entries) {
				slotId(firstProtocol, entry.slot());
				ItemStack item = entry.item();
				copy.add(new EquipmentEntry(entry.slot(), item == null ? null : item.copy()));
			}
			this.equipment = Collections.unmodifiableList(copy);
			markMutated();
		}

		private static int slotId(int protocol, Slot slot) {
			int id = protocol < 107 ? Arrays.asList(LEGACY_SLOTS).indexOf(slot) : slot.ordinal();
			if (id < 0 || slot == Slot.BODY && protocol < 766 || slot == Slot.SADDLE && protocol < 770) {
				throw new IllegalArgumentException("Unsupported equipment slot " + slot + " for protocol " + protocol);
			}
			return id;
		}

		static <P extends Base> StreamCodec<ByteBuf, ByteBuf, P> codec(int protocol, Supplier<P> factory) {
			StreamCodec<ByteBuf, ByteBuf, ItemStack> items = ItemStack.codecFor(protocol);
			return StreamCodec.of((output, packet) -> {
				if (protocol == 5) output.writeInt(packet.entityId);
				else VARINT.encode(output, packet.entityId);
				for (int i = 0; i < packet.equipment.size(); i++) {
					Entry entry = packet.equipment.get(i);
					int id = slotId(protocol, entry.slot());
					if (protocol < 107) output.writeShort(id);
					else if (protocol < 735) VARINT.encode(output, id);
					else output.writeByte(i + 1 < packet.equipment.size() ? id | 128 : id);
					items.encode(output, entry.item());
				}
			}, input -> {
				P packet = factory.get();
				packet.entityId = protocol == 5 ? input.readInt() : VARINT.decode(input);
				List<Entry> entries = new ArrayList<>();
				boolean more;
				do {
					int id;
					if (protocol < 107) id = input.readShort();
					else if (protocol < 735) id = VARINT.decode(input);
					else id = input.readUnsignedByte();
					more = protocol >= 735 && (id & 128) != 0;
					if (more) id &= 127;
					Slot[] slots = protocol < 107 ? LEGACY_SLOTS : SLOTS;
					if (id < 0 || id >= slots.length) throw new IllegalArgumentException("Invalid equipment slot: " + id);
					Slot slot = slots[id];
					slotId(protocol, slot);
					entries.add(new EquipmentEntry(slot, items.decode(input)));
				} while (more);
				if (input.isReadable()) throw new IllegalArgumentException("Trailing bytes after entity equipment");
				packet.equipment = Collections.unmodifiableList(entries);
				return packet;
			});
		}
	}

	static final class Protocol5 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = codec(5, Protocol5::new);

		Protocol5() {
			super(5, 6);
		}
	}

	static final class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC = codec(47, Protocol47::new);

		Protocol47() {
			super(47, 107);
		}
	}

	static final class Protocol107 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol107> STREAM_CODEC = codec(107, Protocol107::new);

		Protocol107() {
			super(107, 210);
		}
	}

	static final class Protocol210 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol210> STREAM_CODEC = codec(210, Protocol210::new);

		Protocol210() {
			super(210, 315);
		}
	}

	static final class Protocol315 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol315> STREAM_CODEC = codec(315, Protocol315::new);

		Protocol315() {
			super(315, 316);
		}
	}

	static final class Protocol316 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol316> STREAM_CODEC = codec(316, Protocol316::new);

		Protocol316() {
			super(316, 335);
		}
	}

	static final class Protocol335 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol335> STREAM_CODEC = codec(335, Protocol335::new);

		Protocol335() {
			super(335, 393);
		}
	}

	static final class Protocol393 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol393> STREAM_CODEC = codec(393, Protocol393::new);

		Protocol393() {
			super(393, 401);
		}
	}

	static final class Protocol401 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol401> STREAM_CODEC = codec(401, Protocol401::new);

		Protocol401() {
			super(401, 404);
		}
	}

	static final class Protocol404 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol404> STREAM_CODEC = codec(404, Protocol404::new);

		Protocol404() {
			super(404, 477);
		}
	}

	static final class Protocol477 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol477> STREAM_CODEC = codec(477, Protocol477::new);

		Protocol477() {
			super(477, 573);
		}
	}

	static final class Protocol573 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol573> STREAM_CODEC = codec(573, Protocol573::new);

		Protocol573() {
			super(573, 735);
		}
	}

	static final class Protocol735 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol735> STREAM_CODEC = codec(735, Protocol735::new);

		Protocol735() {
			super(735, 751);
		}
	}

	static final class Protocol751 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol751> STREAM_CODEC = codec(751, Protocol751::new);

		Protocol751() {
			super(751, 755);
		}
	}

	static final class Protocol755 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol755> STREAM_CODEC = codec(755, Protocol755::new);

		Protocol755() {
			super(755, 756);
		}
	}

	static final class Protocol756 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol756> STREAM_CODEC = codec(756, Protocol756::new);

		Protocol756() {
			super(756, 757);
		}
	}

	static final class Protocol757 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol757> STREAM_CODEC = codec(757, Protocol757::new);

		Protocol757() {
			super(757, 759);
		}
	}

	static final class Protocol759 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC = codec(759, Protocol759::new);

		Protocol759() {
			super(759, 761);
		}
	}

	static final class Protocol761 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol761> STREAM_CODEC = codec(761, Protocol761::new);

		Protocol761() {
			super(761, 762);
		}
	}

	static final class Protocol762 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol762> STREAM_CODEC = codec(762, Protocol762::new);

		Protocol762() {
			super(762, 763);
		}
	}

	static final class Protocol763 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol763> STREAM_CODEC = codec(763, Protocol763::new);

		Protocol763() {
			super(763, 764);
		}
	}

	static final class Protocol764 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol764> STREAM_CODEC = codec(764, Protocol764::new);

		Protocol764() {
			super(764, 765);
		}
	}

	static final class Protocol765 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC = codec(765, Protocol765::new);

		Protocol765() {
			super(765, 766);
		}
	}

	static final class Protocol766 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol766> STREAM_CODEC = codec(766, Protocol766::new);

		Protocol766() {
			super(766, 767);
		}
	}

	static final class Protocol767 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol767> STREAM_CODEC = codec(767, Protocol767::new);

		Protocol767() {
			super(767, 768);
		}
	}

	static final class Protocol768 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC = codec(768, Protocol768::new);

		Protocol768() {
			super(768, 769);
		}
	}

	static final class Protocol769 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol769> STREAM_CODEC = codec(769, Protocol769::new);

		Protocol769() {
			super(769, 770);
		}
	}

	static final class Protocol770 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol770> STREAM_CODEC = codec(770, Protocol770::new);

		Protocol770() {
			super(770, 771);
		}
	}

	static final class Protocol771 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol771> STREAM_CODEC = codec(771, Protocol771::new);

		Protocol771() {
			super(771, 772);
		}
	}

	static final class Protocol772 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol772> STREAM_CODEC = codec(772, Protocol772::new);

		Protocol772() {
			super(772, 773);
		}
	}

	static final class Protocol773 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol773> STREAM_CODEC = codec(773, Protocol773::new);

		Protocol773() {
			super(773, 774);
		}
	}

	static final class Protocol774 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol774> STREAM_CODEC = codec(774, Protocol774::new);

		Protocol774() {
			super(774, 775);
		}
	}

	static final class Protocol775 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol775> STREAM_CODEC = codec(775, Protocol775::new);

		Protocol775() {
			super(775, 776);
		}
	}

	static final class Protocol776 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol776> STREAM_CODEC = codec(776, Protocol776::new);

		Protocol776() {
			super(776, 777);
		}
	}

	static final class Protocol777 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol777> STREAM_CODEC = codec(777, Protocol777::new);

		Protocol777() {
			super(777, 778);
		}
	}

	static final class Protocol778 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol778> STREAM_CODEC = codec(778, Protocol778::new);

		Protocol778() {
			super(778, 779);
		}
	}

	static final class Protocol779 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol779> STREAM_CODEC = codec(779, Protocol779::new);

		Protocol779() {
			super(779, Integer.MAX_VALUE);
		}
	}
}
