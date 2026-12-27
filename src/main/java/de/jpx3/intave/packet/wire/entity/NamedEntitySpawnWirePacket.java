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
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.item.ItemRegistry;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.packet.contract.immutable.EntitySpawnData;
import de.jpx3.intave.packet.contract.immutable.NamedEntitySpawnPacket;
import de.jpx3.intave.share.MinecraftKey;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class NamedEntitySpawnWirePacket {
  private NamedEntitySpawnWirePacket() {}

  public interface WithHeldItem extends EntitySpawnData {
    @Nullable ItemStack initialHeldItem(int protocol);
  }

  public interface WithLivingFlags extends EntitySpawnData {
    byte initialLivingFlags(int protocol);
  }

  public static List<Class<?>> registeredClasses() {
    return Collections.unmodifiableList(Arrays.<Class<?>>asList(
      Protocol5.class, Protocol47.class, Protocol107.class, Protocol573.class
    ));
  }

  abstract static class Legacy extends EntitySpawnWirePacket.Base implements NamedEntitySpawnPacket, WithHeldItem {
    private int heldItemId;

    Legacy(int protocol) {
      super(null, null, protocol);
    }

    @Override
    void readSpawnTail(ByteBuf tail) {
      super.readSpawnTail(tail);
      heldItemId = tail.readShort();
    }

    @Override
    public ItemStack initialHeldItem(int protocol) {
      if (heldItemId <= 0) {
        return null;
      }
      MinecraftKey item = ItemRegistry.forProtocol(protocol).keyById(heldItemId);
      return item == null ? null : new ItemStack(item, 1, protocol);
    }
  }

  static final class Protocol5 extends Legacy {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol5::new);

    String name;
    private byte[] profile;

    Protocol5() { super(5); }
    private Protocol5(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol == 5; }
    @Override public String profileName() { return name; }

    @Override
    UUID readUuid(ByteBuf input) {
      int start = input.readerIndex();
      String id = ByteBufStreamCodecs.stringCodec(36).decode(input);
      if (id.length() == 32) {
        id = id.substring(0, 8) + "-" + id.substring(8, 12) + "-" + id.substring(12, 16)
          + "-" + id.substring(16, 20) + "-" + id.substring(20);
      }
      name = ByteBufStreamCodecs.stringCodec(16).decode(input);
      int properties = ByteBufStreamCodecs.count(input, input.readableBytes() / 3);
      for (int i = 0; i < properties; i++) {
        // Name, value and signature are always present in this layout.
        for (int part = 0; part < 3; part++) {
          input.skipBytes(ByteBufStreamCodecs.count(input, input.readableBytes()));
        }
      }
      profile = new byte[input.readerIndex() - start];
      input.getBytes(start, profile);
      return id.isEmpty() ? new UUID(0, 0) : UUID.fromString(id);
    }

    @Override
    void writeUuid(ByteBuf output, UUID uuid) {
      if (profile != null) {
        output.writeBytes(profile);
        return;
      }
      ByteBufStreamCodecs.VARINT_STRING.encode(output, uuid.toString());
      ByteBufStreamCodecs.VARINT_STRING.encode(output, name == null ? uuid.toString().substring(0, 16) : name);
      ByteBufStreamCodecs.VARINT.encode(output, 0);
    }
  }

  static final class Protocol47 extends Legacy {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol47::new);

    Protocol47() { super(47); }
    private Protocol47(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 47 && protocol < 107; }
  }

  static final class Protocol107 extends EntitySpawnWirePacket.Base implements NamedEntitySpawnPacket, WithLivingFlags {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol107> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol107::new);

    Protocol107() { super(null, null, 107); }
    private Protocol107(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 107 && protocol < 573; }

    @Override
    public byte initialLivingFlags(int protocol) {
      EntityMetadataWirePacket.Base metadata = inlineMetadata(protocol);
      Byte flags = metadata == null ? null : metadata.livingFlags();
      return flags == null ? 0 : flags;
    }
  }

  static final class Protocol573 extends EntitySpawnWirePacket.Base implements NamedEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol573> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol573::new);

    Protocol573() { super(null, null, 573); }
    private Protocol573(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 573 && protocol < 764; }
  }
}
