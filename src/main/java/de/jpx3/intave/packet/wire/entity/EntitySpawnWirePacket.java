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

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.EntitySpawnData;
import de.jpx3.intave.packet.contract.immutable.EntitySpawnPacket;
import de.jpx3.intave.packet.contract.immutable.Rotated;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.payload.EntityHeadRotationWirePacket;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.share.Rotation;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.UNSIGNED_BYTE;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;

public final class EntitySpawnWirePacket {
  private EntitySpawnWirePacket() {}

  /** Older player spawns carry body rotation only, so the head needs its own update. */
  public static List<Packet> player(int protocol, int entityId, UUID uuid, Position position, byte yaw, byte pitch) {
    return player(protocol, entityId, uuid, null, position, yaw, pitch);
  }

  public static List<Packet> player(int protocol, int entityId, UUID uuid, String name, Position position, byte yaw, byte pitch) {
    Server type = protocol < 764 ? Server.NAMED_ENTITY_SPAWN : Server.SPAWN_ENTITY;
    Base packet = WirePackets.createPlayPacket(type, protocol);
    if (packet instanceof NamedEntitySpawnWirePacket.Protocol5) {
      ((NamedEntitySpawnWirePacket.Protocol5) packet).name = name;
    }
    packet.entityId = entityId;
    packet.uuid = uuid;
    packet.position = position.immutable();
    packet.yaw = yaw;
    packet.pitch = pitch;
    if (type == Server.NAMED_ENTITY_SPAWN) {
      return Arrays.asList(packet, EntityHeadRotationWirePacket.of(protocol, entityId, packet.yaw));
    }
    packet.typeId = SpawnEntityTypes.forVersion(packet.typeTable).objectId(SpawnEntityTypes.PLAYER.key);
    return Collections.singletonList(packet);
  }

  public static Packet blockDisplay(int protocol, int entityId, UUID uuid, Position origin) {
    return display(protocol, entityId, uuid, origin, Base.BLOCK_DISPLAY);
  }

  public static Packet textDisplay(int protocol, int entityId, UUID uuid, Position origin) {
    return display(protocol, entityId, uuid, origin, Base.TEXT_DISPLAY);
  }

  public static Packet itemDisplay(int protocol, int entityId, UUID uuid, Position origin) {
    return display(protocol, entityId, uuid, origin, Base.ITEM_DISPLAY);
  }

  private static Packet display(int protocol, int entityId, UUID uuid, Position origin, MinecraftKey type) {
    if (protocol < 762) throw new IllegalArgumentException("Display entities require protocol 762 or later");
    Base packet = WirePackets.createPlayPacket(Server.SPAWN_ENTITY, protocol);
    packet.entityId = entityId;
    packet.uuid = uuid;
    packet.typeId = SpawnEntityTypes.forVersion(packet.typeTable).objectId(type);
    packet.position = origin.immutable();
    return packet;
  }

  public static EntityTypeData typeByName(int protocol, String name, boolean living) {
    Base packet = WirePackets.createPlayPacket(Server.SPAWN_ENTITY, protocol);
    return SpawnEntityTypes.forVersion(packet.typeTable).byName(name, living);
  }

  public static List<Class<?>> registeredClasses() {
    return Collections.unmodifiableList(Arrays.<Class<?>>asList(
      Protocol5.class, Protocol47.class, Protocol107.class, Protocol210.class, Protocol315.class, Protocol335.class, Protocol393.class,
      Protocol477.class, Protocol573.class, Protocol735.class, Protocol751.class, Protocol755.class,
      Protocol757.class, Protocol759.class, Protocol761.class, Protocol762.class, Protocol763.class,
      Protocol765.class, Protocol766.class, Protocol768.class, Protocol769.class, Protocol770.class,
      Protocol771.class, Protocol773.class, Protocol774.class, Protocol775.class, Protocol776.class, Protocol777.class, Protocol778.class
    ));
  }

  static abstract class Base implements Packet, EntitySpawnData, EntityMetadataEntries, Rotated {
    private static final MinecraftKey BLOCK_DISPLAY = MinecraftKey.withDefaultNamespace("block_display");
    private static final MinecraftKey TEXT_DISPLAY = MinecraftKey.withDefaultNamespace("text_display");
    private static final MinecraftKey ITEM_DISPLAY = MinecraftKey.withDefaultNamespace("item_display");
    private final String typeTable;
    private final StreamCodec<ByteBuf, ByteBuf, Integer> typeCodec;
    private final StreamCodec<ByteBuf, ByteBuf, Position> positionCodec;
    private static final UUID ZERO_UUID = new UUID(0, 0);
    private final boolean hasUuid;
    final int firstProtocol;
    private int entityId;
    private UUID uuid = ZERO_UUID;
    private int typeId;
    private Position position = new Position();
    byte yaw, pitch;
    // Rotation, velocity, spawn data and inline metadata stay in their original wire format.
    private byte[] remaining;
    private volatile EntityMetadataWirePacket.Base inlineMetadata;

    Base(String typeTable, StreamCodec<ByteBuf, ByteBuf, Integer> typeCodec, int firstProtocol) {
      this.firstProtocol = firstProtocol;
      boolean fixedPoint = firstProtocol <= 47;
      this.typeTable = typeTable;
      this.typeCodec = typeCodec;
      positionCodec = fixedPoint ? Position.FIXED_POINT_STREAM_CODEC : Position.STREAM_CODEC;
      hasUuid = !fixedPoint || type() == Server.NAMED_ENTITY_SPAWN;
    }

    final void read(ByteBuf input) {
      entityId = VARINT.decode(input);
      if (hasUuid) uuid = readUuid(input);
      if (typeCodec != null) typeId = typeCodec.decode(input);
      position = positionCodec.decode(input);
      readSpawnTail(input.duplicate());
      remaining = ByteBufStreamCodecs.bytes(input, input.readableBytes());
    }

    UUID readUuid(ByteBuf input) { return ByteBufStreamCodecs.UUID.decode(input); }

    void writeUuid(ByteBuf output, UUID uuid) { ByteBufStreamCodecs.UUID.encode(output, uuid); }

    void readSpawnTail(ByteBuf tail) {
      if (type() == Server.SPAWN_ENTITY) {
        pitch = tail.readByte();
        yaw = tail.readByte();
      } else {
        yaw = tail.readByte();
        pitch = tail.readByte();
      }
    }

    final void write(ByteBuf output) {
      VARINT.encode(output, entityId);
      if (hasUuid) writeUuid(output, uuid);
      if (typeCodec != null) typeCodec.encode(output, typeId);
      positionCodec.encode(output, position);
      if (remaining != null) {
        output.writeBytes(remaining);
      } else if (type() == Server.NAMED_ENTITY_SPAWN) {
        output.writeByte(yaw).writeByte(pitch);
        if (firstProtocol <= 47) output.writeShort(0);
        if (firstProtocol < 573) output.writeByte(firstProtocol <= 47 ? 127 : 255);
      } else if (type() == Server.SPAWN_ENTITY_LIVING) {
        output.writeZero(9);
        if (firstProtocol < 573) output.writeByte(firstProtocol <= 47 ? 127 : 255);
      } else if (firstProtocol <= 47) {
        output.writeZero(6);
      } else if (firstProtocol < 759) {
        output.writeZero(12);
      } else {
        if (firstProtocol >= 773) output.writeByte(0); // Zero low-precision velocity
        output.writeByte(pitch).writeByte(yaw).writeByte(yaw).writeByte(0); // Pitch, yaw, head yaw, data
        if (firstProtocol < 773) output.writeZero(6);
      }
    }

    private SpawnEntityTypes.Type spawnType() {
      if (type() == Server.NAMED_ENTITY_SPAWN) return SpawnEntityTypes.PLAYER;
      return SpawnEntityTypes.forVersion(typeTable).get(typeId, type() == Server.SPAWN_ENTITY_LIVING);
    }

    @Override public int entityId() { return entityId; }
    @Override public UUID entityUuid() { return hasUuid ? uuid : null; }
    @Override public Position position() { return position; }
    @Override public Rotation rotation() { return EntityPositionPath.unpackRotation(yaw, pitch); }

    @Override
    public MinecraftKey entityType() {
      SpawnEntityTypes.Type type = spawnType();
      return type == null ? null : type.key;
    }

    @Override
    public EntityTypeData typeData() {
      SpawnEntityTypes.Type type = spawnType();
      return type == null ? null : type.data;
    }

    @Override
    public boolean initiallySmall(int protocol) {
      if (type() != Server.SPAWN_ENTITY_LIVING) return false;
      EntityTypeData type = typeData();
      if (type == null) return false;
      EntityMetadataWirePacket.Base metadata = inlineMetadata(protocol);
      return metadata != null && Boolean.TRUE.equals(metadata.baby(type));
    }

    @Override
    public void collectMetadata(int protocol, EntityTypeData type, MetadataConsumer fields) {
      EntityMetadataWirePacket.Base metadata = inlineMetadata(protocol);
      if (metadata != null) metadata.collectMetadata(protocol, type, fields);
    }

    final EntityMetadataWirePacket.Base inlineMetadata(int protocol) {
      if (protocol >= 573 || remaining == null || type() == Server.SPAWN_ENTITY) return null;
      EntityMetadataWirePacket.Base cached = inlineMetadata;
      if (cached != null && cached.appliesTo(protocol)) return cached;
      ByteBuf input = Unpooled.wrappedBuffer(remaining);
      try {
        // Mobs have three angles and velocity. Players have two angles and, through 1.8, a held item ID.
        input.skipBytes(type() == Server.SPAWN_ENTITY_LIVING ? 9 : protocol <= 47 ? 4 : 2);
        EntityMetadataWirePacket.Base metadata = WirePackets.createPlayPacket(Server.ENTITY_METADATA, protocol);
        metadata.readEntries(input);
        inlineMetadata = metadata;
        return metadata;
      } finally {
        input.release();
      }
    }

  }

  public interface WithLaunchVelocity extends EntitySpawnData {
    RawVector3d launchVelocity();
  }

  abstract static class Legacy extends Base implements EntitySpawnPacket, WithLaunchVelocity {
    private RawVector3d velocity = RawVector3d.ZERO;

    Legacy(String version, int protocol) {
      super(version, UNSIGNED_BYTE, protocol);
    }

    @Override
    void readSpawnTail(ByteBuf tail) {
      super.readSpawnTail(tail);
      if (tail.readableBytes() >= 10 && tail.readInt() > 0) {
        velocity = new RawVector3d(tail.readShort() / 8000.0, tail.readShort() / 8000.0, tail.readShort() / 8000.0);
      }
    }

    @Override
    public RawVector3d launchVelocity() {
      return velocity;
    }
  }

  static final class Protocol5 extends Legacy {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol5::new);

    Protocol5() { super("1.7.10", 5); }
    private Protocol5(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol == 5; }
  }

  static final class Protocol47 extends Legacy {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol47::new);

    Protocol47() { super("1.8.9", 47); }
    private Protocol47(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 47 && protocol < 107; }
  }

  static final class Protocol107 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol107> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol107::new);

    Protocol107() { super("1.9.4", UNSIGNED_BYTE, 107); }
    private Protocol107(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 107 && protocol < 210; }
  }

  static final class Protocol210 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol210> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol210::new);

    Protocol210() { super("1.10.2", UNSIGNED_BYTE, 210); }
    private Protocol210(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 210 && protocol < 315; }
  }

  static final class Protocol315 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol315> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol315::new);

    Protocol315() { super("1.11.2", UNSIGNED_BYTE, 315); }
    private Protocol315(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 315 && protocol < 335; }
  }

  static final class Protocol335 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol335> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol335::new);

    Protocol335() { super("1.12.2", UNSIGNED_BYTE, 335); }
    private Protocol335(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 335 && protocol < 393; }
  }

  static final class Protocol393 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol393> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol393::new);

    Protocol393() { super("1.13.2", UNSIGNED_BYTE, 393); }
    private Protocol393(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 393 && protocol < 477; }
  }

  static final class Protocol477 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol477> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol477::new);

    Protocol477() { super("1.14.4", VARINT, 477); }
    private Protocol477(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 477 && protocol < 573; }
  }

  static final class Protocol573 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol573> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol573::new);

    Protocol573() { super("1.15.2", VARINT, 573); }
    private Protocol573(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 573 && protocol < 735; }
  }

  static final class Protocol735 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol735> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol735::new);

    Protocol735() { super("1.16.1", VARINT, 735); }
    private Protocol735(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 735 && protocol < 751; }
  }

  static final class Protocol751 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol751> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol751::new);

    Protocol751() { super("1.16.5", VARINT, 751); }
    private Protocol751(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 751 && protocol < 755; }
  }

  static final class Protocol755 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol755> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol755::new);

    Protocol755() { super("1.17.1", VARINT, 755); }
    private Protocol755(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 755 && protocol < 757; }
  }

  static final class Protocol757 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol757> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol757::new);

    Protocol757() { super("1.18.2", VARINT, 757); }
    private Protocol757(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 757 && protocol < 759; }
  }

  static final class Protocol759 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol759::new);

    Protocol759() { super("1.19", VARINT, 759); }
    private Protocol759(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 759 && protocol < 761; }
  }

  static final class Protocol761 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol761> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol761::new);

    Protocol761() { super("1.19.3", VARINT, 761); }
    private Protocol761(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 761 && protocol < 762; }
  }

  static final class Protocol762 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol762> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol762::new);

    Protocol762() { super("1.19.4", VARINT, 762); }
    private Protocol762(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 762 && protocol < 763; }
  }

  static final class Protocol763 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol763> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol763::new);

    Protocol763() { super("1.20.1", VARINT, 763); }
    private Protocol763(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 763 && protocol < 765; }
  }

  static final class Protocol765 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol765::new);

    Protocol765() { super("1.20.4", VARINT, 765); }
    private Protocol765(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 765 && protocol < 766; }
  }

  static final class Protocol766 extends Base implements EntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol766> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol766::new);

    Protocol766() { super("1.20.6", VARINT, 766); }
    private Protocol766(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 766 && protocol < 768; }
  }

  public interface WithSpawnMotion extends EntitySpawnData {
    RawVector3d spawnMotion();
  }

  abstract static class Modern extends Base implements EntitySpawnPacket, WithSpawnMotion {
    private RawVector3d motion = RawVector3d.ZERO;

    Modern(String typeTable, int firstProtocol) {
      super(typeTable, VARINT, firstProtocol);
    }

    @Override
    void readSpawnTail(ByteBuf tail) {
      if (firstProtocol >= 773) {
        motion = RawVector3d.LOW_PRECISION_STREAM_CODEC.decode(tail);
      }
      super.readSpawnTail(tail);
      if (firstProtocol < 773) {
        tail.skipBytes(1); // Head rotation
        VARINT.decode(tail); // Entity data
        motion = new RawVector3d(tail.readShort() / 8000.0, tail.readShort() / 8000.0, tail.readShort() / 8000.0);
      }
    }

    @Override
    public RawVector3d spawnMotion() {
      return motion;
    }
  }

  static final class Protocol768 extends Modern {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol768::new);

    Protocol768() { super("1.21.3", 768); }
    private Protocol768(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 768 && protocol < 769; }
  }

  static final class Protocol769 extends Modern {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol769> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol769::new);

    Protocol769() { super("1.21.4", 769); }
    private Protocol769(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 769 && protocol < 770; }
  }

  static final class Protocol770 extends Modern {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol770> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol770::new);

    Protocol770() { super("1.21.5", 770); }
    private Protocol770(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 770 && protocol < 771; }
  }

  static final class Protocol771 extends Modern {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol771> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol771::new);

    Protocol771() { super("1.21.6", 771); }
    private Protocol771(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 771 && protocol < 773; }
  }

  static final class Protocol773 extends Modern {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol773> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol773::new);

    Protocol773() { super("1.21.10", 773); }
    private Protocol773(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 773 && protocol < 774; }
  }

  static final class Protocol774 extends Modern {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol774> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol774::new);

    Protocol774() { super("1.21.11", 774); }
    private Protocol774(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 774 && protocol < 775; }
  }

  static final class Protocol775 extends Modern {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol775> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol775::new);

    Protocol775() { super("26.1.2", 775); }
    private Protocol775(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol == 775; }
  }

  static final class Protocol776 extends Modern {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol776> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol776::new);

    Protocol776() { super("26.2", 776); }
    private Protocol776(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol == 776; }
  }

  static final class Protocol777 extends Modern {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol777> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol777::new);

    Protocol777() { super("26.3", 777); }
    private Protocol777(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol == 777; }
  }

  static final class Protocol778 extends Modern {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol778> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol778::new);

    Protocol778() { super("26.4", 778); }
    private Protocol778(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 778; }
  }
}
