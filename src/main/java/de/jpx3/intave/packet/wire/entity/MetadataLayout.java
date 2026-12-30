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

import de.jpx3.intave.entity.type.EntityMetadataRegistry;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.entity.type.MetadataValueType;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.BlockPosition;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.StringJoiner;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;

/** The metadata fields and serializer registry used by one client protocol range. */
enum MetadataLayout {
	V1_7(5, 5),
	V1_8(47, 106),
	V1_9(107, 209),
	V1_10(210, 314),
	V1_11(315, 315),
	V1_11_1(316, 334),
	V1_12(335, 392),
	V1_13(393, 400),
	V1_13_1(401, 403),
	V1_13_2(404, 476),
	V1_14(477, 572),
	V1_15(573, 734),
	V1_16(735, 750),
	V1_16_2(751, 754),
	V1_17(755, 755),
	V1_17_1(756, 756),
	V1_18(757, 758),
	V1_19(759, 760),
	V1_19_3(761, 761),
	V1_19_4(762, 762),
	V1_20(763, 763),
	V1_20_2(764, 764),
	V1_20_3(765, 765),
	V1_20_5(766, 766),
	V1_21(767, 767),
	V1_21_2(768, 768),
	V1_21_4(769, 769),
	V1_21_5(770, 770),
	V1_21_6(771, 771),
	V1_21_7(772, 772),
	V1_21_9(773, 773),
	V1_21_11(774, 774),
	V26_1(775, 775),
	V26_2(776, 776),
	V26_3(777, 777),
	V26_4(778, Integer.MAX_VALUE);

	static final int MAX_INSPECTION_BYTES = 1024;
	private final int protocol;
	private final int lastProtocol;
	private final MetadataParticleCodec particles;
	private volatile EntityMetadataRegistry fields;

	MetadataLayout(int protocol, int lastProtocol) {
		this.protocol = protocol;
		this.lastProtocol = lastProtocol;
		this.particles = new MetadataParticleCodec(protocol);
	}

	int protocol() {
		return protocol;
	}

	boolean appliesTo(int protocol) {
		return protocol >= this.protocol && protocol <= lastProtocol;
	}

	boolean usesPackedHeaders() {
		return protocol < 107;
	}

	int terminator() {
		return usesPackedHeaders() ? 127 : 255;
	}

	int fieldIndex(int header) {
		return usesPackedHeaders() ? header & 31 : header;
	}

	int readSerializerId(ByteBuf in, int header) {
		return usesPackedHeaders() ? header >> 5 : VARINT.decode(in);
	}

	void writeHeader(ByteBuf out, int index, int serializer) {
		if (usesPackedHeaders()) {
			out.writeByte(serializer << 5 | index);
		} else {
			out.writeByte(index);
			VARINT.encode(out, serializer);
		}
	}

	// Load the table only when a packet for this layout needs a field.
	EntityMetadataRegistry fields() {
		EntityMetadataRegistry result = fields;
		if (result == null) fields = result = EntityMetadataRegistry.forProtocol(protocol);
		return result;
	}

	int entityFlagsIndex() {
		return fields().indexOf("base_entity", "entity_flags");
	}

	int livingFlagsIndex() {
		return fields().indexOf("living_entity", "living_flags");
	}

	int healthIndex() {
		return fields().indexOf("living_entity", "health");
	}

	int shulkerPeekIndex() {
		return fields().indexOf("shulker", "peek");
	}

	int poseIndex() {
		return fields().indexOf("base_entity", "pose");
	}

	int bedIndex() {
		return fields().indexOf("living_entity", "bed");
	}

	int attachmentIndex() {
		return fields().indexOf("firework_rocket", "attached_entity");
	}

	MetadataValueType attachmentType() {
		return protocol < 477 ? MetadataValueType.VAR_INT : MetadataValueType.OPTIONAL_INT;
	}

	OptionalInt decodeAttachment(int encoded) {
		if (encoded == 0) return OptionalInt.empty();
		return OptionalInt.of(protocol < 477 ? encoded : encoded - 1);
	}

	int encodeAttachment(OptionalInt entityId) {
		if (!entityId.isPresent()) return 0;
		int id = entityId.getAsInt();
		if (id < 0 || id == Integer.MAX_VALUE || (protocol < 477 && id == 0)) {
			throw new IllegalArgumentException("Unrepresentable attached entity ID");
		}
		return protocol < 477 ? id : id + 1;
	}

	MetadataValueType babyType(EntityTypeData type) {
		if (protocol == 5) {
			int serializer = fields().serializerId(type.name(), babyIndex(type));
			if (serializer >= 0) return valueType(serializer);
		}
		return type.isArmorStand() || protocol < 107 ? MetadataValueType.BYTE : MetadataValueType.BOOLEAN;
	}

	int babyIndex(EntityTypeData type) {
		return type.isLivingEntity() ? fields().indexOf(type.name(), "baby") : -1;
	}

	MetadataValueType valueType(int serializer) {
		return fields().serializer(serializer).type;
	}

	int serializerId(MetadataValueType type) {
		return fields().serializerId(type);
	}

	String describe(int inspectionProtocol, EntityTypeData entity, int index, int serializer, Object value, byte[] bytes) {
		EntityMetadataRegistry.Serializer wire = fields().serializer(serializer);
		String name = wire.name;
		EntityMetadataRegistry.Field field = EntityMetadataRegistry.forProtocol(inspectionProtocol).fieldAt(entity, index);
		if (field != null && field.serializer != null && !name.equals(field.serializer)) field = null;
		String label = field == null || field.label.equals(name) ? name : field.label + " (" + name + ")";
		String text = describeValue(field, wire.type, value, bytes);
		if (text.length() > 64) text = text.substring(0, Character.isHighSurrogate(text.charAt(63)) ? 63 : 64) + "…";
		return label + " = " + text.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').replace('§', '¶');
	}

	private String describeValue(EntityMetadataRegistry.Field field, MetadataValueType type, Object value, byte[] bytes) {
		if (field != null && (value instanceof Integer || value instanceof Byte)) {
			int number = ((Number) value).intValue();
			if (!field.flags.isEmpty()) {
				int bits = type == MetadataValueType.BYTE ? Byte.toUnsignedInt((byte) value) : number;
				StringJoiner active = new StringJoiner(", ");
				field.flags.forEach((mask, label) -> {
					if ((bits & mask) == mask) active.add(label);
				});
				return bits + (active.length() == 0 ? "" : " [" + active + "]");
			}
			String meaning = field.values.get(number);
			if (meaning != null) return number + " (" + meaning + ")";
		}
		if (type == MetadataValueType.OPTIONAL_INT) {
			int id = (int) value;
			return id == 0 ? "empty" : Integer.toString(id - 1);
		}
		if (type == MetadataValueType.OPTIONAL_POSITION) {
			return ((Optional<?>) value).map(Object::toString).orElse("empty");
		}
		if (value != null) return String.valueOf(value);
		ByteBuf in = Unpooled.wrappedBuffer(bytes);
		try {
			if (type == MetadataValueType.PROFILE) {
				return profileIdentity(in) + " (" + bytes.length + " bytes)";
			}
			if (bytes.length > MAX_INSPECTION_BYTES) {
				if (type == MetadataValueType.STRING) {
					int length = VARINT.decode(in);
					return in.toString(in.readerIndex(), Math.min(256, length), StandardCharsets.UTF_8);
				}
				return bytes.length + " bytes, 0x" + ByteBufUtil.hexDump(in, 0, 16) + "…";
			}
			return inspectionValue(in, type);
		} finally {
			in.release();
		}
	}

	private String inspectionValue(ByteBuf in, MetadataValueType type) {
		switch (type) {
			case SHORT: return Short.toString(in.readShort());
			case INT: return Integer.toString(in.readInt());
			case VAR_LONG: return VARLONG.decode(in).toString();
			case STRING: return VARINT_STRING.decode(in);
			case LEGACY_POSITION: return new BlockPosition(in.readInt(), in.readInt(), in.readInt()).toString();
			case POSITION: return (protocol < 477 ? BlockPosition.LEGACY_STREAM_CODEC : BlockPosition.WIRE_STREAM_CODEC).decode(in).toString();
			case ROTATIONS:
			case VECTOR: return in.readFloat() + ", " + in.readFloat() + ", " + in.readFloat();
			case QUATERNION: return in.readFloat() + ", " + in.readFloat() + ", " + in.readFloat() + ", " + in.readFloat();
			case OPTIONAL_UUID: return in.readBoolean() ? UUID.decode(in).toString() : "empty";
			case COMPONENT: return String.valueOf(readComponent(in));
			case OPTIONAL_COMPONENT: return in.readBoolean() ? String.valueOf(readComponent(in)) : "empty";
			case NBT: return String.valueOf((protocol < 764 ? NAMED_COMPOUND_TAG : COMPOUND_TAG).decode(in));
			case ITEM:
				ItemStack item = ItemStack.codecFor(protocol).decode(in);
				return item == null ? "empty" : item.describeForInventoryDebug();
			case VILLAGER: return "type " + VARINT.decode(in) + ", profession " + VARINT.decode(in) + ", level " + VARINT.decode(in);
			case GLOBAL_POSITION: return in.readBoolean() ? VARINT_STRING.decode(in) + " " + BlockPosition.WIRE_STREAM_CODEC.decode(in) : "empty";
			case PAINTING:
				int holder = VARINT.decode(in);
				return holder == 0 ? VARINT.decode(in) + " × " + VARINT.decode(in) + " " + VARINT_STRING.decode(in) : "registry #" + (holder - 1);
			case PARTICLE:
			case PARTICLES:
				int count = type == MetadataValueType.PARTICLE ? 1 : readCount(in);
				StringJoiner values = new StringJoiner(", ", "[", "]");
				for (int i = 0; i < count; i++) {
					int start = in.readerIndex();
					int id = VARINT.decode(in);
					int payload = in.readerIndex();
					in.readerIndex(start);
					particles.read(in);
					values.add("#" + id + (payload == in.readerIndex() ? "" : " 0x" + ByteBufUtil.hexDump(in, payload, in.readerIndex() - payload)));
				}
				return values.toString();
			default: throw new IllegalStateException("Missing metadata display for " + type);
		}
	}

	/**
	 * Reads fields exposed by the packet contract and consumes the other fields.
	 * The packet retains every original value's bytes for lossless re-encoding.
	 */
	Object readValue(ByteBuf in, MetadataValueType type) {
		switch (type) {
			case BYTE: return in.readByte();
			case FLOAT: return in.readFloat();
			case BOOLEAN: return in.readBoolean();
			case VAR_INT:
			case BLOCK_STATE:
			case OPTIONAL_INT:
			case POSE: return VARINT.decode(in);
			case OPTIONAL_POSITION: return readOptionalPosition(in);
			case SHORT: in.skipBytes(2); break;
			case INT: return in.readInt();
			case STRING:
				String string = VARINT_STRING.decode(in);
				return string.length() <= 16 ? string : null;
			case VAR_LONG: return VARLONG.decode(in);
			case ITEM: ItemStack.codecFor(protocol).decode(in); break;
			case LEGACY_POSITION:
			case ROTATIONS:
			case VECTOR: in.skipBytes(12); break;
			case QUATERNION: in.skipBytes(16); break;
			case POSITION: in.skipBytes(8); break;
			case OPTIONAL_UUID:
				if (in.readBoolean()) in.skipBytes(16);
				break;
			case COMPONENT: readComponent(in); break;
			case OPTIONAL_COMPONENT: readOptionalComponent(in); break;
			case NBT:
				(protocol < 764 ? NAMED_COMPOUND_TAG : COMPOUND_TAG).decode(in);
				break;
			case PARTICLE: particles.read(in); break;
			case PARTICLES: readParticles(in); break;
			case VILLAGER:
				VARINT.decode(in); // Type.
				VARINT.decode(in); // Profession.
				VARINT.decode(in); // Level.
				break;
			case GLOBAL_POSITION: readOptionalGlobalPosition(in); break;
			case PAINTING: readPainting(in); break;
			case PROFILE: readProfile(in); break;
			default: throw new IllegalArgumentException("Unsupported metadata kind " + type);
		}
		return null;
	}

	private Optional<BlockPosition> readOptionalPosition(ByteBuf in) {
		if (!in.readBoolean()) return Optional.empty();
		return Optional.of((protocol < 477 ? BlockPosition.LEGACY_STREAM_CODEC
			: BlockPosition.WIRE_STREAM_CODEC).decode(in));
	}

	private Object readComponent(ByteBuf in) {
		return protocol < 765 ? stringCodec(262144).decode(in) : TRUSTED_TAG.decode(in);
	}

	private void readOptionalComponent(ByteBuf in) {
		if (in.readBoolean()) readComponent(in);
	}

	private int readCount(ByteBuf in) {
		int count = VARINT.decode(in);
		if (count < 0 || count > in.readableBytes()) {
			throw new IllegalArgumentException("Invalid metadata list length " + count + " (remaining bytes=" + in.readableBytes() + ")");
		}
		return count;
	}

	private void readParticles(ByteBuf in) {
		int count = readCount(in);
		for (int i = 0; i < count; i++) particles.read(in);
	}

	private void readOptionalGlobalPosition(ByteBuf in) {
		if (in.readBoolean()) {
			VARINT_STRING.decode(in); // Dimension key.
			in.skipBytes(8); // Block position.
		}
	}

	private void readPainting(ByteBuf in) {
		if (VARINT.decode(in) != 0) return; // Registry reference; zero introduces an inline variant.
		VARINT.decode(in); // Width.
		VARINT.decode(in); // Height.
		VARINT_STRING.decode(in); // Asset key.
		if (protocol >= 768) {
			readOptionalComponent(in); // Title.
			readOptionalComponent(in); // Author.
		}
	}

	private void readProfile(ByteBuf in) {
		profileIdentity(in);
		readProfileProperties(in);
		readSkinPatch(in);
	}

	private String profileIdentity(ByteBuf in) {
		boolean complete = in.readBoolean();
		if (complete) {
			java.util.UUID uuid = UUID.decode(in);
			return stringCodec(16).decode(in) + " " + uuid;
		}
		String name = in.readBoolean() ? stringCodec(16).decode(in) : "unnamed";
		return in.readBoolean() ? name + " " + UUID.decode(in) : name;
	}

	private void readProfileProperties(ByteBuf in) {
		int count = readCount(in);
		for (int i = 0; i < count; i++) {
			stringCodec(64).decode(in); // Name.
			VARINT_STRING.decode(in); // Value.
			if (in.readBoolean()) stringCodec(1024).decode(in); // Signature.
		}
	}

	private void readSkinPatch(ByteBuf in) {
		// Optional body, cape and elytra textures, followed by an optional player model.
		for (int i = 0; i < 3; i++) {
			if (in.readBoolean()) VARINT_STRING.decode(in);
		}
		if (in.readBoolean()) in.skipBytes(1);
	}

}
