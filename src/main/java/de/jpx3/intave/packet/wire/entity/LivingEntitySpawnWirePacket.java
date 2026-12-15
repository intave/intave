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
import de.jpx3.intave.packet.contract.immutable.LivingEntitySpawnPacket;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.UNSIGNED_BYTE;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;

public final class LivingEntitySpawnWirePacket {
  private LivingEntitySpawnWirePacket() {}

  public static List<Class<?>> registeredClasses() {
    return Collections.unmodifiableList(Arrays.<Class<?>>asList(
      Protocol5.class, Protocol47.class, Protocol107.class, Protocol210.class, Protocol315.class, Protocol335.class, Protocol393.class,
      Protocol477.class, Protocol573.class, Protocol735.class, Protocol751.class, Protocol755.class,
      Protocol757.class
    ));
  }

  static final class Protocol5 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol5::new);

    Protocol5() { super("1.7.10", UNSIGNED_BYTE, 5); }
    private Protocol5(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol == 5; }
  }

  static final class Protocol47 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol47::new);

    Protocol47() { super("1.8.9", UNSIGNED_BYTE, 47); }
    private Protocol47(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 47 && protocol < 107; }
  }

  static final class Protocol107 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol107> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol107::new);

    Protocol107() { super("1.9.4", UNSIGNED_BYTE, 107); }
    private Protocol107(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 107 && protocol < 210; }
  }

  static final class Protocol210 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol210> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol210::new);

    Protocol210() { super("1.10.2", UNSIGNED_BYTE, 210); }
    private Protocol210(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 210 && protocol < 315; }
  }

  static final class Protocol315 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol315> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol315::new);

    Protocol315() { super("1.11.2", VARINT, 315); }
    private Protocol315(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 315 && protocol < 335; }
  }

  static final class Protocol335 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol335> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol335::new);

    Protocol335() { super("1.12.2", VARINT, 335); }
    private Protocol335(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 335 && protocol < 393; }
  }

  static final class Protocol393 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol393> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol393::new);

    Protocol393() { super("1.13.2", VARINT, 393); }
    private Protocol393(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 393 && protocol < 477; }
  }

  static final class Protocol477 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol477> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol477::new);

    Protocol477() { super("1.14.4", VARINT, 477); }
    private Protocol477(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 477 && protocol < 573; }
  }

  static final class Protocol573 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol573> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol573::new);

    Protocol573() { super("1.15.2", VARINT, 573); }
    private Protocol573(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 573 && protocol < 735; }
  }

  static final class Protocol735 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol735> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol735::new);

    Protocol735() { super("1.16.1", VARINT, 735); }
    private Protocol735(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 735 && protocol < 751; }
  }

  static final class Protocol751 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol751> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol751::new);

    Protocol751() { super("1.16.5", VARINT, 751); }
    private Protocol751(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 751 && protocol < 755; }
  }

  static final class Protocol755 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol755> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol755::new);

    Protocol755() { super("1.17.1", VARINT, 755); }
    private Protocol755(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 755 && protocol < 757; }
  }

  static final class Protocol757 extends EntitySpawnWirePacket.Base implements LivingEntitySpawnPacket {
    static final StreamCodec<ByteBuf, ByteBuf, Protocol757> STREAM_CODEC =
      StreamCodec.of((out, packet) -> packet.write(out), Protocol757::new);

    Protocol757() { super("1.18.2", VARINT, 757); }
    private Protocol757(ByteBuf input) { this(); read(input); }
    @Override public boolean appliesTo(int protocol) { return protocol >= 757 && protocol < 759; }
  }
}
