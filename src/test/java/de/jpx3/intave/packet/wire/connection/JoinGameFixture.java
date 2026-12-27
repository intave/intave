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
import com.viaversion.nbt.tag.ListTag;
import io.netty.buffer.ByteBuf;

import java.util.List;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;

public final class JoinGameFixture {
  private JoinGameFixture() {
  }

  public static void write(ByteBuf out, int protocol, int entityId) {
    write(out, protocol, entityId, true);
  }

  static void write(ByteBuf out, int protocol, int entityId, boolean withHistory) {
    out.writeInt(entityId);
    if (protocol < 751) {
      out.writeByte(withHistory ? 2 | 8 : 2);
    } else {
      out.writeBoolean(withHistory);
      if (protocol < 764) {
        out.writeByte(2);
      }
    }
    if (protocol < 735) {
      if (protocol < 108) {
        out.writeByte(-1);
      } else {
        out.writeInt(-1);
      }
      if (protocol < 477) {
        out.writeByte(3);
      }
      if (protocol >= 573) {
        out.writeLong(0x1122334455667788L);
      }
      out.writeByte(240);
      VARINT_STRING.encode(out, "flat");
      if (protocol >= 477) {
        VARINT.encode(out, 12);
      }
      if (protocol >= 47) {
        out.writeBoolean(true);
      }
      if (protocol >= 573) {
        out.writeBoolean(false);
      }
      return;
    }

    if (protocol < 764) {
      out.writeByte(withHistory ? 3 : -1);
    }
    VARINT.encode(out, 2);
    VARINT_STRING.encode(out, "overworld");
    VARINT_STRING.encode(out, "custom:world");
    if (protocol < 764) {
      NAMED_COMPOUND_TAG.encode(out, registryData());
    } else {
      VARINT.encode(out, 300);
      VARINT.encode(out, 12);
      VARINT.encode(out, 8);
      out.writeBoolean(true).writeBoolean(false).writeBoolean(true);
    }
    if (protocol >= 766) {
      VARINT.encode(out, 2);
    } else if (protocol >= 751 && protocol < 759) {
      NAMED_COMPOUND_TAG.encode(out, dimension(-128));
    } else {
      VARINT_STRING.encode(out, "custom:deep");
    }
    VARINT_STRING.encode(out, "custom:world");
    if (protocol < 778) {
      out.writeLong(0x1122334455667788L);
    }
    if (protocol < 764) {
      if (protocol < 751) {
        out.writeByte(240);
      } else {
        VARINT.encode(out, 300);
      }
      VARINT.encode(out, 12);
      if (protocol >= 757) {
        VARINT.encode(out, 8);
      }
      out.writeBoolean(true).writeBoolean(false);
    } else if (protocol < 777) {
      out.writeByte(2).writeByte(withHistory ? 3 : -1);
    } else {
      VARINT.encode(out, 2);
      VARINT.encode(out, withHistory ? 4 : 0);
    }
    if (protocol < 778) {
      out.writeBoolean(false);
    }
    out.writeBoolean(true);
    if (protocol >= 759) {
      out.writeBoolean(withHistory);
      if (withHistory) {
        VARINT_STRING.encode(out, "the_end");
        out.writeLong(0xFFFA000000070444L);
      }
    }
    if (protocol >= 763) {
      VARINT.encode(out, 280);
    }
    if (protocol >= 768) {
      VARINT.encode(out, -32);
    }
    if (protocol >= 776) {
      out.writeBoolean(false);
    }
    if (protocol >= 766) {
      out.writeBoolean(true);
    }
  }

  public static CompoundTag dimension(int minimum) {
    CompoundTag type = new CompoundTag();
    type.putInt("min_y", minimum);
    type.putInt("height", 384);
    return type;
  }

  public static CompoundTag registryData() {
    CompoundTag deep = new CompoundTag();
    deep.putString("name", "custom:deep");
    deep.put("element", dimension(-128));
    CompoundTag high = new CompoundTag();
    high.putString("name", "custom:high");
    high.put("element", dimension(32));
    CompoundTag types = new CompoundTag();
    types.put("value", new ListTag<>(List.of(deep, high)));
    CompoundTag root = new CompoundTag();
    root.put("minecraft:dimension_type", types);
    return root;
  }
}
