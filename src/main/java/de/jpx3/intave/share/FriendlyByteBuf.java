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

package de.jpx3.intave.share;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.klass.locate.Locate;
import de.jpx3.intave.klass.locate.MethodSearchBySignature;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;

public final class FriendlyByteBuf {
  public static ByteBuf from256Unpooled() {
    return wrapping(Unpooled.buffer(256, 2048));
  }

  public static ByteBuf wrapping(ByteBuf byteBuf) {
    try {
      return (ByteBuf) friendlyBufConstructor.newInstance(byteBuf);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Could not wrap the packet buffer", e);
    }
  }

  private static final Constructor<?> friendlyBufConstructor;
  private static final MethodHandle readUtfMethod;

  static {
    Class<?> serializer = Locate.classByKey("PacketDataSerializer");
    try {
      friendlyBufConstructor = serializer.getConstructor(ByteBuf.class);
      readUtfMethod = readUtfMethod(serializer);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Could not access the server packet serializer " + serializer.getName(), e);
    }
  }

  private static MethodHandle readUtfMethod(Class<?> serializer) throws IllegalAccessException {
    try {
      return MethodHandles.lookup().unreflect(serializer.getDeclaredMethod("readUtf", int.class));
    } catch (NoSuchMethodException ignored) {
      return MethodSearchBySignature.search(serializer, new Class<?>[]{int.class}, String.class).findFirstOrThrow();
    }
  }

  public static String readUtf(ByteBuf friendly, int maxLength) {
    try {
      return (String) readUtfMethod.invoke(friendly, maxLength);
    } catch (Throwable e) {
      IntaveLogger.report("Failed to read a UTF string from a buffer", e);
      return "something went wrong";
    }
  }

  public static void setup() {
  }
}
