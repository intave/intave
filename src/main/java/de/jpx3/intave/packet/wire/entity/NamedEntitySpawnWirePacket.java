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

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.EntitySpawnPacket;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class NamedEntitySpawnWirePacket {
  private NamedEntitySpawnWirePacket() {}

  public interface WithLivingFlags extends EntitySpawnPacket {
    byte initialLivingFlags(int protocol);
  }

  public static List<Class<?>> registeredClasses() {
    return Collections.unmodifiableList(Arrays.<Class<?>>asList(
      Protocol47.class, Protocol107.class, Protocol573.class
    ));
  }

  static final class Protocol47 extends EntitySpawnWirePacket.Base {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol47::new);

    Protocol47() { super(Server.NAMED_ENTITY_SPAWN, null, null, 47); }
    private Protocol47(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 47 && protocol < 107; }
  }

  static final class Protocol107 extends EntitySpawnWirePacket.Base implements WithLivingFlags {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol107> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol107::new);

    Protocol107() { super(Server.NAMED_ENTITY_SPAWN, null, null, 107); }
    private Protocol107(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 107 && protocol < 573; }

    @Override
    public byte initialLivingFlags(int protocol) {
      EntityMetadataWirePacket.Base metadata = inlineMetadata(protocol);
      Byte flags = metadata == null ? null : metadata.livingFlags();
      return flags == null ? 0 : flags;
    }
  }

  static final class Protocol573 extends EntitySpawnWirePacket.Base {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol573> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol573::new);

    Protocol573() { super(Server.NAMED_ENTITY_SPAWN, null, null, 573); }
    private Protocol573(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 573 && protocol < 764; }
  }
}
