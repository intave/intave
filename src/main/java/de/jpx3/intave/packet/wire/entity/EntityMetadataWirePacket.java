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

package de.jpx3.intave.packet.wire.entity;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.entity.type.EntityMetadataRegistry;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.entity.type.MetadataValueType;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.RawVector3d;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;

public final class EntityMetadataWirePacket {
	private EntityMetadataWirePacket() {}

	// In 1.21.2 through 1.21.4 the client sends tick ends but still reads the saddle from horse flags.
	public interface WithHorseSaddleFlag {
		@Nullable Boolean horseSaddled();
	}

	public static Packet playerSkinParts(int protocol, int entityId, byte parts) {
		Base packet = WirePackets.createPlayPacket(Server.ENTITY_METADATA, protocol);
		packet.setEntityId(entityId);
		int index = packet.layout.fields().indexOf("player", "player_mode_customisation");
		packet.set(index, MetadataValueType.BYTE, out -> out.writeByte(parts));
		return packet;
	}

	public static Packet displayTeleportDuration(int protocol, int id, int ticks) {
		Base packet = WirePackets.createPlayPacket(Server.ENTITY_METADATA, protocol);
		packet.setEntityId(id);
		packet.setDisplayTeleportDuration(ticks);
		return packet;
	}

	private static Base billboard(int protocol, int id, float x, float y, float z, float sx, float sy, float sz) {
		Base packet = WirePackets.createPlayPacket(Server.ENTITY_METADATA, protocol);
		packet.setEntityId(id);
		packet.setDisplayVector("translation", x, y, z);
		packet.setDisplayVector("scale", sx, sy, sz);
		packet.set("display", "billboard_render_constraints", out -> out.writeByte(3));
		packet.set("display", "brightness_override", out -> VARINT.encode(out, 15 << 4 | 15 << 20));
		return packet;
	}

	private static Base followingBillboard(int protocol, int id, float x, float y, float z, float sx, float sy, float sz) {
		Base packet = billboard(protocol, id, x, y, z, sx, sy, sz);
		// 1.20.2 added position interpolation to displays. Camera-following overlays move once per client tick.
		if (protocol >= 764) packet.setDisplayTeleportDuration(1);
		return packet;
	}

	public static Packet billboardBlock(int protocol, int id, int stateId, float x, float y, float z, float width, float height, float depth) {
		Base packet = billboard(protocol, id, x, y, z, width, height, depth);
		packet.set("block_display", "block_state", out -> VARINT.encode(out, stateId));
		return packet;
	}

	public static Packet billboardItem(int protocol, int id, ItemStack stack, float x, float y, float z, float scale) {
		Base packet = followingBillboard(protocol, id, x, y, z, scale, scale, scale);
		// ItemDisplayRenderer turns the model 180 degrees around Y before drawing it.
		packet.set("display", "right_rotation", out -> out.writeFloat(0).writeFloat(1).writeFloat(0).writeFloat(0));
		packet.set("item_display", "item_stack", out -> ItemStack.codecFor(protocol).encode(out, stack));
		packet.set("item_display", "item_display", out -> out.writeByte(6)); // GUI item transform
		return packet;
	}

	public static Packet billboardLabel(int protocol, int id, String text, float x, float y, float z, float scale) {
		return billboardLabel(protocol, id, ChatComponent.legacy(text), x, y, z, scale, true);
	}

	public static Packet billboardLabel(int protocol, int id, ChatComponent text, float x, float y, float z, float scale, boolean shadow) {
		Base packet = followingBillboard(protocol, id, x, y, z, scale, scale, scale);
		packet.setDisplayText(text);
		packet.set("text_display", "background_color", out -> VARINT.encode(out, 0)); // Transparent background
		packet.set("text_display", "style_flags", out -> out.writeByte(shadow ? 1 : 0));
		return packet;
	}

	/** Camera-facing panel that writes depth before the client renders clouds. */
	public static Packet billboardPanel(int protocol, int id, ChatComponent text, float x, float y, float z, float scale) {
		return billboardPanel(protocol, id, text, x, y, z, scale, false);
	}

	public static Packet billboardPanel(int protocol, int id, ChatComponent text, float x, float y, float z, float scale, boolean alignLeft) {
		int defaultBackgroundColor = 0xE019222C;
		return billboardPanel(protocol, id, text, x, y, z, scale, alignLeft, defaultBackgroundColor);
	}

	public static Packet billboardPanel(int protocol, int id, ChatComponent text, float x, float y, float z, float scale, boolean alignLeft, int backgroundColor) {
		return billboardPanel(protocol, id, text, x, y, z, scale, alignLeft ? Base.TEXT_ALIGN_LEFT : 0, backgroundColor);
	}

	public static Packet seeThroughPanel(int protocol, int id, ChatComponent text, float x, float y, float z, float scale, int backgroundColor) {
		return billboardPanel(protocol, id, text, x, y, z, scale, Base.TEXT_SEE_THROUGH, backgroundColor);
	}

	private static Packet billboardPanel(int protocol, int id, ChatComponent text, float x, float y, float z, float scale, int styleFlags, int backgroundColor) {
		Base packet = followingBillboard(protocol, id, x, y, z, scale, scale, scale);
		packet.setDisplayText(text);
		packet.set("text_display", "line_width", out -> VARINT.encode(out, 512));
		packet.setBackgroundColor(backgroundColor);
		packet.set("text_display", "style_flags", out -> out.writeByte(styleFlags));
		return packet;
	}

	/** Flat GUI rectangle, positioned by its lower left corner in billboard space. */
	public static Packet billboardRectangle(int protocol, int id, int argb, float left, float bottom, float z, float width, float height) {
		return billboardRectangle(protocol, id, argb, left, bottom, z, width, height, false);
	}

	public static Packet billboardRectangle(int protocol, int id, int argb, float left, float bottom, float z,
	                                        float width, float height, boolean seeThrough) {
		// In TextDisplayRenderer one space is four font pixels plus one background pixel.
		// Its quad starts two pixels left of the origin. 1.21.2 removed the last line's extra pixel.
		float pixel = width / 5f;
		int lineHeight = protocol >= 768 ? 10 : 11;
		Base packet = followingBillboard(protocol, id, left + 2 * pixel, bottom, z, pixel / 0.025f, height / (lineHeight * 0.025f), 1f);
		packet.setDisplayText(" ");
		packet.set("text_display", "background_color", out -> VARINT.encode(out, argb));
		if (seeThrough) {
			packet.set("text_display", "style_flags", out -> out.writeByte(Base.TEXT_SEE_THROUGH));
		}
		return packet;
	}

	public static Packet textDisplay(int protocol, int entityId, String text) {
		return textDisplay(protocol, entityId, ChatComponent.legacy(text));
	}

	public static Packet textDisplay(int protocol, int entityId, ChatComponent text) {
		Base packet = WirePackets.createPlayPacket(Server.ENTITY_METADATA, protocol);
		packet.setEntityId(entityId);
		packet.setDisplayVector("scale", 0.55f, 0.55f, 0.55f);
		packet.set("display", "billboard_render_constraints", out -> out.writeByte(3)); // Center billboard
		packet.set("display", "brightness_override", out -> VARINT.encode(out, 15 << 4 | 15 << 20));
		packet.setDisplayText(text);
		packet.set("text_display", "line_width", out -> VARINT.encode(out, 240));
		packet.set("text_display", "style_flags", out -> out.writeByte(Base.TEXT_ALIGN_LEFT));
		return packet;
	}

	public static Packet textDisplayContent(int protocol, int entityId, String text) {
		return textDisplayContent(protocol, entityId, ChatComponent.legacy(text));
	}

	public static Packet textDisplayContent(int protocol, int entityId, ChatComponent text) {
		Base packet = WirePackets.createPlayPacket(Server.ENTITY_METADATA, protocol);
		packet.setEntityId(entityId);
		packet.setDisplayText(text);
		return packet;
	}

	public static Packet textDisplayBackgroundColor(int protocol, int entityId, int color) {
		Base packet = WirePackets.createPlayPacket(Server.ENTITY_METADATA, protocol);
		packet.setEntityId(entityId);
		packet.setBackgroundColor(color);
		return packet;
	}

	public static Packet blockDisplay(int protocol, int entityId, int blockStateId,
	                                              float scaleX, float scaleY, float scaleZ) {
		return scaledBlockDisplay(protocol, entityId, blockStateId, scaleX, scaleY, scaleZ);
	}

	/** Draws a nonempty line between two points relative to the block display's position. */
	public static Packet blockDisplayLine(int protocol, int entityId, int blockStateId, RawVector3d from, RawVector3d to, float width) {
		RawVector3d delta = to.subtract(from);
		double length = delta.length();
		// Either end can be the base. Rotating +Y toward the higher end also handles straight-down lines.
		RawVector3d base = delta.y() < 0 ? to : from;
		RawVector3d axis = delta.scale((delta.y() < 0 ? -1 : 1) / length);
		double divisor = Math.sqrt(2 * (1 + axis.y()));
		RawVector3d q = RawVector3d.Y_AXIS.crossProduct(axis).scale(1 / divisor);
		double qw = divisor / 2;
		// The block model starts at a corner. Center its rotated cross-section on the line.
		RawVector3d half = new RawVector3d(width / 2, 0, width / 2);
		RawVector3d twiceCross = q.crossProduct(half).scale(2);
		RawVector3d translation = base.subtract(half.add(twiceCross.scale(qw)).add(q.crossProduct(twiceCross)));
		return orientedBlockDisplay(protocol, entityId, blockStateId, translation, width, (float) length, width,
			(float) q.x(), (float) q.y(), (float) q.z(), (float) qw);
	}

	public static Packet orientedBlockDisplay(int protocol, int entityId, int blockStateId, RawVector3d translation,
	                                                      float scaleX, float scaleY, float scaleZ,
	                                                      float qx, float qy, float qz, float qw) {
		Base packet = scaledBlockDisplay(protocol, entityId, blockStateId, scaleX, scaleY, scaleZ);
		packet.setDisplayVector("translation", (float) translation.x(), (float) translation.y(), (float) translation.z());
		packet.set("display", "left_rotation",
			out -> out.writeFloat(qx).writeFloat(qy).writeFloat(qz).writeFloat(qw));
		return packet;
	}

	private static Base scaledBlockDisplay(int protocol, int entityId, int blockStateId, float scaleX, float scaleY, float scaleZ) {
		Base packet = WirePackets.createPlayPacket(Server.ENTITY_METADATA, protocol);
		packet.setEntityId(entityId);
		packet.setDisplayVector("scale", scaleX, scaleY, scaleZ);
		packet.set("display", "brightness_override", out -> VARINT.encode(out, 15 << 4 | 15 << 20));
		packet.set("block_display", "block_state", out -> VARINT.encode(out, blockStateId));
		return packet;
	}

	public static Packet blockDisplayTransform(int protocol, int entityId,
	                                                       float x, float y, float z, float scaleX, float scaleY, float scaleZ) {
		Base packet = WirePackets.createPlayPacket(Server.ENTITY_METADATA, protocol);
		packet.setEntityId(entityId);
		packet.setDisplayVector("translation", x, y, z);
		packet.setDisplayVector("scale", scaleX, scaleY, scaleZ);
		return packet;
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(
			Protocol5.class, Protocol47.class, Protocol107.class, Protocol210.class, Protocol315.class,
			Protocol316.class, Protocol335.class, Protocol393.class, Protocol401.class,
			Protocol404.class, Protocol477.class, Protocol573.class, Protocol735.class,
			Protocol751.class, Protocol755.class, Protocol756.class, Protocol757.class,
			Protocol759.class, Protocol761.class, Protocol762.class, Protocol763.class,
			Protocol764.class, Protocol765.class, Protocol766.class, Protocol767.class,
			Protocol768.class, Protocol769.class, Protocol770.class, Protocol771.class,
			Protocol772.class, Protocol773.class, Protocol774.class, Protocol775.class,
			Protocol776.class, Protocol777.class, Protocol778.class
		));
	}

	static abstract class Base extends AbstractMutable implements MutableEntityMetadataPacket, EntityMetadataEntries {
		private static final int TEXT_SEE_THROUGH = 0x02;
		private static final int TEXT_ALIGN_LEFT = 0x08;

		private int entityId;
		private final MetadataLayout layout;
		// The client applies a list, including repeated indexes, in wire order.
		// Preserve every value's encoding even when an earlier update is superseded.
		private final List<Entry> entries = new ArrayList<>();

		Base(MetadataLayout layout) {
			this.layout = layout;
		}

		@Override
		public void collectMetadata(int protocol, EntityTypeData type, MetadataConsumer fields) {
			EntityMetadataRegistry registry = EntityMetadataRegistry.forProtocol(protocol);
			for (Entry entry : entries) {
				EntityMetadataRegistry.Field field = registry.fieldAt(type, entry.index);
				if (field != null && field.serializer != null && !field.serializer.equals(layout.fields().serializer(entry.serializer).name)) field = null;
				fields.accept(entry.index, field, entry.value, entry.inspectionValue(layout, protocol, type));
			}
		}

		private void setDisplayTeleportDuration(int ticks) {
			set("display", "pos_rot_interpolation_duration", out -> VARINT.encode(out, ticks));
		}

		private void setDisplayVector(String field, float x, float y, float z) {
			set("display", field, out -> out.writeFloat(x).writeFloat(y).writeFloat(z));
		}

		private void setDisplayText(String text) {
			setDisplayText(ChatComponent.legacy(text));
		}

		private void setBackgroundColor(int color) {
			set("text_display", "background_color", out -> VARINT.encode(out, color));
		}

		private void setDisplayText(ChatComponent text) {
			set("text_display", "text", out ->
				(layout.protocol() < 765 ? ChatComponent.JSON_CODEC : ChatComponent.NBT_CODEC).encode(out, text));
		}

		@Override
		public final boolean appliesTo(int protocol) {
			return layout.appliesTo(protocol);
		}

		@Override
		public int entityId() {
			return entityId;
		}

		@Override
		public void setEntityId(int entityId) {
			markMutated();
			this.entityId = entityId;
		}

		@Override
		public Byte shulkerPeek() {
			return (Byte) value(layout.shulkerPeekIndex(), MetadataValueType.BYTE);
		}

		private Byte horseFlags() {
			return (Byte) value(layout.fields().indexOf("horse", "flags"), MetadataValueType.BYTE);
		}

		public Boolean horseSaddled() {
			Byte flags = horseFlags();
			return flags == null ? null : (flags & 0x04) != 0;
		}

		@Override
		public Boolean horseRearing() {
			int flagsIndex = layout.fields().indexOf("horse", "flags");
			int index = flagsIndex < 0 ? layout.fields().indexOf("horse", "status") : flagsIndex;
			Byte flags = (Byte) value(index, MetadataValueType.BYTE);
			// Until 1.11 the 0x20 bit describes eating.
			return flags == null ? null : (flags & (layout.protocol() < 315 ? 0x40 : 0x20)) != 0;
		}

		@Override
		public Byte mobFlags() {
			return (Byte) value(layout.fields().indexOf("base_mob", "mob_flags"), MetadataValueType.BYTE);
		}

		private Object value(int index, MetadataValueType type) {
			int last = lastEntryIndex(index);
			if (last < 0) return null;
			Entry entry = entries.get(last);
			return layout.valueType(entry.serializer) == type ? entry.value : null;
		}

		private int lastEntryIndex(int index) {
			for (int i = entries.size() - 1; i >= 0; i--) {
				if (entries.get(i).index == index) return i;
			}
			return -1;
		}

		@Override
		public Byte entityFlags() {
			return (Byte) value(layout.entityFlagsIndex(), MetadataValueType.BYTE);
		}

		@Override
		public Byte livingFlags() {
			return (Byte) value(layout.livingFlagsIndex(), MetadataValueType.BYTE);
		}

		@Override
		public Float health() {
			return (Float) value(layout.healthIndex(), MetadataValueType.FLOAT);
		}

		@Override
		public Pose pose() {
			Integer id = (Integer) value(layout.poseIndex(), MetadataValueType.POSE);
			if (id == null) return null;
			// Pose's simulation enum order differs from Minecraft's wire order.
			switch (id) {
				case 0: return Pose.STANDING;
				case 1: return Pose.FALL_FLYING;
				case 2: return Pose.SLEEPING;
				case 3: return Pose.SWIMMING;
				case 4: return Pose.SPIN_ATTACK;
				case 5: return Pose.CROUCHING;
				default: return null;
			}
		}

		@Override
		@SuppressWarnings("unchecked")
		public Optional<BlockPosition> bedPosition() {
			Optional<BlockPosition> position = (Optional<BlockPosition>) value(layout.bedIndex(), MetadataValueType.OPTIONAL_POSITION);
			return position == null ? null : position.map(p -> new BlockPosition(p.x(), p.y(), p.z()));
		}

		@Override
		public OptionalInt attachedEntityId() {
			int index = layout.attachmentIndex();
			Integer id = (Integer) value(index, layout.attachmentType());
			if (id == null) return null;
			return layout.decodeAttachment(id);
		}

		@Override
		public Boolean baby(EntityTypeData entityType) {
			int index = layout.babyIndex(entityType);
			if (index < 0) return null;
			if (layout.babyType(entityType) == MetadataValueType.INT) {
				Integer age = (Integer) value(index, MetadataValueType.INT);
				return age == null ? null : age < 0;
			}
			if (layout.babyType(entityType) == MetadataValueType.BYTE) {
				Byte flags = (Byte) value(index, MetadataValueType.BYTE);
				if (flags == null) return null;
				if (entityType.isArmorStand()) return (flags & 1) != 0;
				return isZombie(entityType) ? flags == 1 : flags < 0;
			}
			return (Boolean) value(index, MetadataValueType.BOOLEAN);
		}

		@Override
		public void setEntityFlags(byte flags) {
			set(layout.entityFlagsIndex(), MetadataValueType.BYTE, out -> out.writeByte(flags));
		}

		@Override
		public void setLivingFlags(byte flags) {
			set(layout.livingFlagsIndex(), MetadataValueType.BYTE, out -> out.writeByte(flags));
		}

		@Override
		public void setHealth(float health) {
			set(layout.healthIndex(), MetadataValueType.FLOAT, out -> out.writeFloat(health));
		}

		@Override
		public void maskNonZeroHealth(float replacement) {
			for (int i = 0; i < entries.size(); i++) {
				Entry entry = entries.get(i);
				if (entry.index == layout.healthIndex() && entry.value instanceof Float && (float) entry.value != 0.0F) {
					byte[] bytes = ByteBuffer.allocate(Float.BYTES).putFloat(replacement).array();
					entries.set(i, new Entry(entry.index, entry.serializer, replacement, bytes));
					markMutated();
				}
			}
		}

		@Override
		public void setPose(Pose pose) {
			Objects.requireNonNull(pose);
			int id;
			switch (pose) {
				case STANDING: id = 0; break;
				case FALL_FLYING: id = 1; break;
				case SLEEPING: id = 2; break;
				case SWIMMING: id = 3; break;
				case SPIN_ATTACK: id = 4; break;
				case CROUCHING: id = 5; break;
				default: throw new IllegalArgumentException("Unsupported pose " + pose);
			}
			set(layout.poseIndex(), MetadataValueType.POSE, out -> VARINT.encode(out, id));
		}

		@Override
		public void setBedPosition(Optional<BlockPosition> position) {
			Objects.requireNonNull(position);
			set(layout.bedIndex(), MetadataValueType.OPTIONAL_POSITION, out -> {
				out.writeBoolean(position.isPresent());
				position.ifPresent(p -> BlockPosition.WIRE_STREAM_CODEC.encode(out, p));
			});
		}

		@Override
		public void setAttachedEntityId(OptionalInt entityId) {
			Objects.requireNonNull(entityId);
			int encoded = layout.encodeAttachment(entityId);
			set(layout.attachmentIndex(), layout.attachmentType(), out -> VARINT.encode(out, encoded));
		}

		@Override
		public void setBaby(EntityTypeData entityType, boolean baby) {
			int index = layout.babyIndex(entityType);
			if (entityType.isArmorStand()) {
				Byte previous = (Byte) value(index, MetadataValueType.BYTE);
				int flags = previous == null ? 0 : previous;
				set(index, MetadataValueType.BYTE, out -> out.writeByte(baby ? flags | 1 : flags & ~1));
			} else if (layout.babyType(entityType) == MetadataValueType.INT) {
				set(index, MetadataValueType.INT, out -> out.writeInt(baby ? -1 : 0));
			} else if (layout.babyType(entityType) == MetadataValueType.BYTE) {
				int age = baby ? (isZombie(entityType) ? 1 : -1) : 0;
				set(index, MetadataValueType.BYTE, out -> out.writeByte(age));
			} else {
				set(index, MetadataValueType.BOOLEAN, out -> out.writeBoolean(baby));
			}
		}

		private boolean isZombie(EntityTypeData entityType) {
			return entityType.name().toLowerCase(Locale.ROOT).contains("zombie");
		}

		private void set(String entity, String field, Consumer<ByteBuf> write) {
			EntityMetadataRegistry registry = layout.fields();
			int index = registry.indexOf(entity, field);
			int serializer = registry.serializerId(entity, index);
			if (serializer < 0) throw new UnsupportedOperationException("Missing " + entity + "." + field + " serializer in protocol " + layout.protocol());
			set(index, serializer, write);
		}

		private void set(int index, MetadataValueType type, Consumer<ByteBuf> write) {
			set(index, layout.serializerId(type), write);
		}

		private void set(int index, int serializer, Consumer<ByteBuf> write) {
			if (index < 0 || serializer < 0) {
				throw new UnsupportedOperationException("Metadata field unavailable in protocol " + layout.protocol());
			}
			ByteBuf buffer = Unpooled.buffer();
			try {
				write.accept(buffer);
				Object value = layout.readValue(buffer, layout.valueType(serializer));
				byte[] bytes = new byte[buffer.writerIndex()];
				buffer.getBytes(0, bytes);
				Entry replacement = new Entry(index, serializer, value, bytes);
				int last = lastEntryIndex(index);
				// Replace the effective update without reordering or discarding earlier entries.
				if (last < 0) entries.add(replacement);
				else entries.set(last, replacement);
				markMutated();
			} finally {
				buffer.release();
			}
		}

		final void write(ByteBuf out) {
			if (layout == MetadataLayout.V1_7) out.writeInt(entityId);
			else VARINT.encode(out, entityId);
			for (Entry entry : entries) {
				layout.writeHeader(out, entry.index, entry.serializer);
				out.writeBytes(entry.bytes);
			}
			out.writeByte(layout.terminator());
		}

		final void read(ByteBuf in) {
			entityId = layout == MetadataLayout.V1_7 ? in.readInt() : VARINT.decode(in);
			readEntries(in);
		}

		final void readEntries(ByteBuf in) {
			int header;
			while ((header = in.readUnsignedByte()) != layout.terminator()) {
				int index = layout.fieldIndex(header);
				int serializer = layout.readSerializerId(in, header);
				entries.add(Entry.read(in, layout, index, serializer));
			}
			if (in.isReadable()) {
				throw new IllegalArgumentException("Trailing entity metadata bytes after terminator (entries="
					+ entries.size() + ", remaining=" + in.readableBytes() + ")");
			}
		}

		protected static <P extends Base> StreamCodec<ByteBuf, ByteBuf, P> codec(Supplier<P> factory) {
			return StreamCodec.of((out, packet) -> packet.write(out), in -> {
				P packet = factory.get();
				packet.read(in);
				return packet;
			});
		}
	}

	private static final class Entry {
		final int index;
		final int serializer;
		final Object value;
		final byte[] bytes;

		private Entry(int index, int serializer, Object value, byte[] bytes) {
			this.index = index;
			this.serializer = serializer;
			this.value = value;
			this.bytes = bytes;
		}

		Supplier<String> inspectionValue(MetadataLayout layout, int protocol, EntityTypeData type) {
			// A tracked entity can outlive the packet by hours. Keep large payloads out of its snapshot.
			if (bytes.length > MetadataLayout.MAX_INSPECTION_BYTES) {
				String preview = layout.describe(protocol, type, index, serializer, value, bytes);
				return () -> preview;
			}
			return () -> layout.describe(protocol, type, index, serializer, value, bytes);
		}

		static Entry read(ByteBuf in, MetadataLayout layout, int index, int serializer) {
			int start = in.readerIndex();
			Object value = layout.readValue(in, layout.valueType(serializer));
			byte[] bytes = new byte[in.readerIndex() - start];
			in.getBytes(start, bytes);
			return new Entry(index, serializer, value, bytes);
		}
	}

	static final class Protocol5 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = codec(Protocol5::new);

		Protocol5() {
			super(MetadataLayout.V1_7);
		}
	}

	static final class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC = codec(Protocol47::new);

		Protocol47() {
			super(MetadataLayout.V1_8);
		}
	}

	static final class Protocol107 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol107> STREAM_CODEC = codec(Protocol107::new);

		Protocol107() {
			super(MetadataLayout.V1_9);
		}
	}

	static final class Protocol210 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol210> STREAM_CODEC = codec(Protocol210::new);

		Protocol210() {
			super(MetadataLayout.V1_10);
		}
	}

	static final class Protocol315 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol315> STREAM_CODEC = codec(Protocol315::new);

		Protocol315() {
			super(MetadataLayout.V1_11);
		}
	}

	static final class Protocol316 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol316> STREAM_CODEC = codec(Protocol316::new);

		Protocol316() {
			super(MetadataLayout.V1_11_1);
		}
	}

	static final class Protocol335 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol335> STREAM_CODEC = codec(Protocol335::new);

		Protocol335() {
			super(MetadataLayout.V1_12);
		}
	}

	static final class Protocol393 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol393> STREAM_CODEC = codec(Protocol393::new);

		Protocol393() {
			super(MetadataLayout.V1_13);
		}
	}

	static final class Protocol401 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol401> STREAM_CODEC = codec(Protocol401::new);

		Protocol401() {
			super(MetadataLayout.V1_13_1);
		}
	}

	static final class Protocol404 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol404> STREAM_CODEC = codec(Protocol404::new);

		Protocol404() {
			super(MetadataLayout.V1_13_2);
		}
	}

	static final class Protocol477 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol477> STREAM_CODEC = codec(Protocol477::new);

		Protocol477() {
			super(MetadataLayout.V1_14);
		}
	}

	static final class Protocol573 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol573> STREAM_CODEC = codec(Protocol573::new);

		Protocol573() {
			super(MetadataLayout.V1_15);
		}
	}

	static final class Protocol735 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol735> STREAM_CODEC = codec(Protocol735::new);

		Protocol735() {
			super(MetadataLayout.V1_16);
		}
	}

	static final class Protocol751 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol751> STREAM_CODEC = codec(Protocol751::new);

		Protocol751() {
			super(MetadataLayout.V1_16_2);
		}
	}

	static final class Protocol755 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol755> STREAM_CODEC = codec(Protocol755::new);

		Protocol755() {
			super(MetadataLayout.V1_17);
		}
	}

	static final class Protocol756 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol756> STREAM_CODEC = codec(Protocol756::new);

		Protocol756() {
			super(MetadataLayout.V1_17_1);
		}
	}

	static final class Protocol757 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol757> STREAM_CODEC = codec(Protocol757::new);

		Protocol757() {
			super(MetadataLayout.V1_18);
		}
	}

	static final class Protocol759 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC = codec(Protocol759::new);

		Protocol759() {
			super(MetadataLayout.V1_19);
		}
	}

	static final class Protocol761 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol761> STREAM_CODEC = codec(Protocol761::new);

		Protocol761() {
			super(MetadataLayout.V1_19_3);
		}
	}

	static final class Protocol762 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol762> STREAM_CODEC = codec(Protocol762::new);

		Protocol762() {
			super(MetadataLayout.V1_19_4);
		}
	}

	static final class Protocol763 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol763> STREAM_CODEC = codec(Protocol763::new);

		Protocol763() {
			super(MetadataLayout.V1_20);
		}
	}

	static final class Protocol764 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol764> STREAM_CODEC = codec(Protocol764::new);

		Protocol764() {
			super(MetadataLayout.V1_20_2);
		}
	}

	static final class Protocol765 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC = codec(Protocol765::new);

		Protocol765() {
			super(MetadataLayout.V1_20_3);
		}
	}

	static final class Protocol766 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol766> STREAM_CODEC = codec(Protocol766::new);

		Protocol766() {
			super(MetadataLayout.V1_20_5);
		}
	}

	static final class Protocol767 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol767> STREAM_CODEC = codec(Protocol767::new);

		Protocol767() {
			super(MetadataLayout.V1_21);
		}
	}

	static final class Protocol768 extends Base implements WithHorseSaddleFlag {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC = codec(Protocol768::new);

		Protocol768() {
			super(MetadataLayout.V1_21_2);
		}
	}

	static final class Protocol769 extends Base implements WithHorseSaddleFlag {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol769> STREAM_CODEC = codec(Protocol769::new);

		Protocol769() {
			super(MetadataLayout.V1_21_4);
		}
	}

	static final class Protocol770 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol770> STREAM_CODEC = codec(Protocol770::new);

		Protocol770() {
			super(MetadataLayout.V1_21_5);
		}
	}

	static final class Protocol771 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol771> STREAM_CODEC = codec(Protocol771::new);

		Protocol771() {
			super(MetadataLayout.V1_21_6);
		}
	}

	static final class Protocol772 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol772> STREAM_CODEC = codec(Protocol772::new);

		Protocol772() {
			super(MetadataLayout.V1_21_7);
		}
	}

	static final class Protocol773 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol773> STREAM_CODEC = codec(Protocol773::new);

		Protocol773() {
			super(MetadataLayout.V1_21_9);
		}
	}

	static final class Protocol774 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol774> STREAM_CODEC = codec(Protocol774::new);

		Protocol774() {
			super(MetadataLayout.V1_21_11);
		}
	}

	static final class Protocol775 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol775> STREAM_CODEC = codec(Protocol775::new);

		Protocol775() {
			super(MetadataLayout.V26_1);
		}
	}

	static final class Protocol776 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol776> STREAM_CODEC = codec(Protocol776::new);

		Protocol776() {
			super(MetadataLayout.V26_2);
		}
	}

	static final class Protocol777 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol777> STREAM_CODEC = codec(Protocol777::new);

		Protocol777() {
			super(MetadataLayout.V26_3);
		}
	}

	static final class Protocol778 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol778> STREAM_CODEC = codec(Protocol778::new);

		Protocol778() {
			super(MetadataLayout.V26_4);
		}
	}
}

