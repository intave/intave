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

package de.jpx3.intave.connect.customclient;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;

import java.nio.charset.StandardCharsets;

public class LabyModChannelHelper {

  static boolean isInfo(byte[] payload) {
    ByteBuf buffer = Unpooled.wrappedBuffer(payload);
    try {
      if (!"INFO".equals(readString(buffer, 4))) {
        return false;
      }
      // Check the message framing without decoding the client's mod and addon lists.
      int length = readVarIntFromBuffer(buffer);
      return length > 0 && length == buffer.readableBytes();
    } catch (RuntimeException invalidPayload) {
      return false;
    } finally {
      buffer.release();
    }
  }

  /**
   * Gets the bytes that are required to send the given message
   *
   * @param messageKey      the message's key
   * @param messageContents the message's contents
   * @return the byte array that should be the payload
   */
  public static byte[] getBytesToSend(String messageKey, String messageContents) {
    ByteBuf byteBuf = Unpooled.buffer();
    try {
      writeString(byteBuf, messageKey);
      if (messageContents != null) {
        writeString(byteBuf, messageContents);
      }
      byte[] bytes = new byte[byteBuf.readableBytes()];
      byteBuf.readBytes(bytes);
      return bytes;
    } finally {
      byteBuf.release();
    }
  }

  /**
   * Writes a varint to the given byte buffer
   *
   * @param buf   the byte buffer the int should be written to
   * @param input the int that should be written to the buffer
   */
  private static void writeVarIntToBuffer(ByteBuf buf, int input) {
    while ((input & -128) != 0) {
      buf.writeByte(input & 127 | 128);
      input >>>= 7;
    }

    buf.writeByte(input);
  }

  /**
   * Writes a string to the given byte buffer
   *
   * @param buf    the byte buffer the string should be written to
   * @param string the string that should be written to the buffer
   */
  private static void writeString(ByteBuf buf, String string) {
    byte[] abyte = string.getBytes(StandardCharsets.UTF_8);

    if (abyte.length > Short.MAX_VALUE) {
      throw new EncoderException("String too big (was " + string.length() + " bytes encoded, max " + Short.MAX_VALUE + ")");
    } else {
      writeVarIntToBuffer(buf, abyte.length);
      buf.writeBytes(abyte);
    }
  }

  /**
   * Reads a varint from the given byte buffer
   *
   * @param buf the byte buffer the varint should be read from
   * @return the int read
   */
  public static int readVarIntFromBuffer(ByteBuf buf) {
    int i = 0;
    int j = 0;

    byte b0;
    do {
      b0 = buf.readByte();
      i |= (b0 & 127) << j++ * 7;
      if (j > 5) {
        throw new RuntimeException("VarInt too big");
      }
    } while ((b0 & 128) == 128);

    return i;
  }

  /**
   * Reads a string from the given byte buffer
   *
   * @param buf       the byte buffer the string should be read from
   * @param maxLength the string's max-length
   * @return the string read
   */
  public static String readString(ByteBuf buf, int maxLength) {
    int i = readVarIntFromBuffer(buf);

    if (i > maxLength * 4) {
      throw new DecoderException("The received encoded string buffer length is longer than maximum allowed (" + i + " > " + maxLength * 4 + ")");
    } else if (i < 0) {
      throw new DecoderException("The received encoded string buffer length is less than zero! Weird string!");
    } else {
      byte[] bytes = new byte[i];
      buf.readBytes(bytes);

      String s = new String(bytes, StandardCharsets.UTF_8);
      if (s.length() > maxLength) {
        throw new DecoderException("The received string length is longer than maximum allowed (" + i + " > " + maxLength + ")");
      } else {
        return s;
      }
    }
  }
}
