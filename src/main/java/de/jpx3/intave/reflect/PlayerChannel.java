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

package de.jpx3.intave.reflect;

import de.jpx3.intave.klass.Lookup;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Objects;
import java.util.function.Predicate;

public final class PlayerChannel {
  private PlayerChannel() {
  }

  private static final class Server {
    static final Access ACCESS = new Access(Lookup.craftBukkitClass("entity.CraftPlayer"));
  }

  public static @Nullable Player playerOf(Channel channel) {
    return Server.ACCESS.playerOf(channel);
  }

  public static Channel channelOf(Player player) {
    Channel channel = findChannel(Objects.requireNonNull(player, "player"));
    if (channel == null) {
      throw new IllegalStateException("Could not find the Netty channel of " + player.getName());
    }
    return channel;
  }

  public static @Nullable Channel findChannel(Player player) {
    return Server.ACCESS.findChannel(player);
  }

  static final class Access {
    private final Method getHandle;
    private final Method getBukkitEntity;
    private final Field playListener;
    private final Field serverPlayer;
    private final Field connection;
    private final Field channel;
    private final Class<? extends ChannelHandler> connectionType;
    private final Method getActiveListener;

    Access(Class<?> craftPlayer) {
      try {
        getHandle = craftPlayer.getMethod("getHandle");
        Class<?> playerType = getHandle.getReturnType();
        getBukkitEntity = playerType.getMethod("getBukkitEntity");
        playListener = fieldOfType(playerType, type -> type.getSimpleName().equals("PlayerConnection")
          || type.getSimpleName().equals("ServerGamePacketListenerImpl"));
        Class<?> playType = playListener.getType();
        serverPlayer = fieldOfType(playType, playerType::equals);
        connection = fieldOfType(playType, ChannelHandler.class::isAssignableFrom);
        connectionType = connection.getType().asSubclass(ChannelHandler.class);
        channel = fieldOfType(connectionType, Channel.class::isAssignableFrom);
        getActiveListener = activeListenerGetter(connectionType);
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException("Could not resolve player connection members for " + craftPlayer.getName(), e);
      }
    }

    private static Field fieldOfType(Class<?> owner, Predicate<Class<?>> matches) throws NoSuchFieldException {
      for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
        for (Field field : type.getDeclaredFields()) {
          if (!Modifier.isStatic(field.getModifiers()) && matches.test(field.getType())) {
            field.setAccessible(true);
            return field;
          }
        }
      }
      throw new NoSuchFieldException("No matching instance field on " + owner.getName());
    }

    private static Method activeListenerGetter(Class<?> connection) throws NoSuchMethodException {
      // The zero-argument getter selects the active listener even when a disconnect listener is set.
      for (Method method : connection.getMethods()) {
        if (!Modifier.isStatic(method.getModifiers()) && method.getParameterCount() == 0
          && method.getReturnType().getSimpleName().equals("PacketListener")) {
          return method;
        }
      }
      throw new NoSuchMethodException("No active packet listener getter on " + connection.getName());
    }

    @Nullable Player playerOf(Channel source) {
      ChannelHandler manager = source.pipeline().get(connectionType);
      if (manager == null) return null;
      try {
        Object listener = getActiveListener.invoke(manager);
        if (!playListener.getType().isInstance(listener)) return null;
        Object player = serverPlayer.get(listener);
        return player == null ? null : (Player) getBukkitEntity.invoke(player);
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException("Could not read the player for " + source, e);
      }
    }

    @Nullable Channel findChannel(Player player) {
      if (!getHandle.getDeclaringClass().isInstance(player)) return null;
      try {
        Object handle = getHandle.invoke(player);
        Object listener = handle == null ? null : playListener.get(handle);
        Object manager = listener == null ? null : connection.get(listener);
        return manager == null ? null : (Channel) channel.get(manager);
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException("Could not read the channel for " + player.getName(), e);
      }
    }
  }
}
