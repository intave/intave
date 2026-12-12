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

import com.google.common.collect.ForwardingList;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.Consumer;

public final class ServerConnection {
  public interface Watch extends AutoCloseable {
    @Override
    void close();
  }

  private final Object handle;

  private ServerConnection(Object handle) {
    this.handle = handle;
  }

  public static ServerConnection find() {
    try {
      Class<?> bukkit = Class.forName("org.bukkit.Bukkit");
      Object craftServer = bukkit.getMethod("getServer").invoke(null);
      if (craftServer == null) {
        throw new IllegalStateException("Bukkit has not initialized its server");
      }
      Object minecraftServer = readMemberByTypeName(craftServer, "MinecraftServer");
      if (minecraftServer == null) {
        throw new IllegalStateException("Could not find MinecraftServer from " + craftServer.getClass().getName());
      }
      Object serverConnection = readMemberByTypeName(
        minecraftServer,
        "ServerConnection",
        "ServerConnectionListener"
      );
      if (serverConnection == null) {
        throw new IllegalStateException("Could not find ServerConnection from " + minecraftServer.getClass().getName());
      }
      return new ServerConnection(serverConnection);
    } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException failure) {
      throw new IllegalStateException("Could not access the Bukkit server", failure);
    } catch (InvocationTargetException failure) {
      throw new IllegalStateException("Bukkit failed to return its server", failure.getCause());
    }
  }

  public List<Channel> listeningChannels() {
    List<Channel> channels = new ArrayList<>();
    for (Field field : listeningChannelListFields()) {
      try {
        field.setAccessible(true);
        Object value = field.get(this.handle);
        if (value instanceof List<?>) {
          forEachChannel((List<?>) value, channels::add);
        }
      } catch (IllegalAccessException failure) {
        throw new IllegalStateException("Could not read Minecraft listening channels", failure);
      }
    }
    return channels;
  }

  public Watch watchListeningChannels(Consumer<Channel> onChannelAdded) {
    Objects.requireNonNull(onChannelAdded, "onChannelAdded");
    List<WatchedField> watched = new ArrayList<>();
    for (Field field : listeningChannelListFields()) {
      if (!field.getType().isAssignableFrom(WatchedChannelFutureList.class)) {
        continue;
      }
      try {
        field.setAccessible(true);
        Object value = field.get(this.handle);
        if (!(value instanceof List<?>)) {
          continue;
        }
        @SuppressWarnings("unchecked")
        List<Object> delegate = (List<Object>) value;
        WatchedChannelFutureList wrapper = new WatchedChannelFutureList(delegate, onChannelAdded);
        field.set(this.handle, wrapper);
        watched.add(new WatchedField(field, delegate, wrapper));
        forEachChannel(delegate, onChannelAdded);
      } catch (IllegalAccessException | RuntimeException failure) {
        restoreAll(watched);
        throw new IllegalStateException("Could not watch listening channel field " + field.getName(), failure);
      }
    }
    return watched.isEmpty() ? null : () -> restoreAll(watched);
  }

  public String describeListeningChannelState() {
    StringJoiner fields = new StringJoiner(", ");
    for (Field field : fieldsInHierarchy(this.handle.getClass())) {
      if (Modifier.isStatic(field.getModifiers())) {
        continue;
      }
      String value;
      try {
        field.setAccessible(true);
        value = describeFieldValue(field.get(this.handle));
      } catch (IllegalAccessException | RuntimeException failure) {
        value = "<inaccessible: " + failure.getClass().getSimpleName() + ">";
      }
      fields.add(field.getName() + ":" + field.getGenericType().getTypeName() + "=" + value);
    }
    return "serverConnection=" + this.handle.getClass().getName()
      + ", lateBind=" + readSpigotLateBind()
      + ", fields=[" + fields + "]";
  }

  private void restoreAll(List<WatchedField> watched) {
    for (WatchedField entry : watched) {
      entry.restore(this.handle);
    }
  }

  private static void forEachChannel(List<?> futures, Consumer<Channel> action) {
    synchronized (futures) {
      for (Object element : futures) {
        if (element instanceof ChannelFuture) {
          action.accept(((ChannelFuture) element).channel());
        }
      }
    }
  }

  private static String readSpigotLateBind() {
    try {
      return String.valueOf(Class.forName("org.spigotmc.SpigotConfig").getField("lateBind").getBoolean(null));
    } catch (ClassNotFoundException absent) {
      return "unknown";
    } catch (ReflectiveOperationException | RuntimeException failure) {
      return "error(" + failure.getClass().getSimpleName() + ")";
    }
  }

  private static String describeFieldValue(Object value) {
    if (value == null) return "null";
    if (value instanceof Collection<?>) return describeCollection((Collection<?>) value);
    if (value instanceof Map<?, ?>) return value.getClass().getName() + "(size=" + ((Map<?, ?>) value).size() + ")";
    if (value.getClass().isArray()) return value.getClass().getName() + "(length=" + Array.getLength(value) + ")";
    return value.getClass().getName();
  }

  private static String describeCollection(Collection<?> collection) {
    String name = collection.getClass().getName();
    try {
      List<String> elementTypes = new ArrayList<>(3);
      int size;
      if (collection instanceof List<?>) {
        synchronized (collection) {
          size = collection.size();
          collectSampleElementTypes(collection, elementTypes);
        }
      } else {
        size = collection.size();
        collectSampleElementTypes(collection, elementTypes);
      }
      return name + "(size=" + size + ", elements=" + elementTypes + ")";
    } catch (RuntimeException failure) {
      return name + "(unreadable: " + failure.getClass().getSimpleName() + ")";
    }
  }

  private static void collectSampleElementTypes(Collection<?> collection, List<String> elementTypes) {
    for (Object element : collection) {
      elementTypes.add(element == null ? "null" : element.getClass().getName());
      if (elementTypes.size() >= 3) break;
    }
  }

  private List<Field> listeningChannelListFields() {
    List<Field> declaredChannelFutureLists = new ArrayList<>();
    List<Field> populatedChannelFutureLists = new ArrayList<>();
    for (Field field : fieldsInHierarchy(this.handle.getClass())) {
      if (Modifier.isStatic(field.getModifiers()) || !List.class.isAssignableFrom(field.getType())) {
        continue;
      }
      if (declaresChannelFutures(field.getGenericType())) {
        declaredChannelFutureLists.add(field);
        continue;
      }
      try {
        field.setAccessible(true);
        Object value = field.get(this.handle);
        if (value instanceof List && containsChannelFuture((List<?>) value)) {
          populatedChannelFutureLists.add(field);
        }
      } catch (IllegalAccessException | RuntimeException ignored) {
      }
    }
    return declaredChannelFutureLists.isEmpty() ? populatedChannelFutureLists : declaredChannelFutureLists;
  }

  private static Object readMemberByTypeName(Object target, String... expectedNames) {
    for (Method method : methodsInHierarchy(target.getClass())) {
      if (method.getParameterTypes().length != 0
        || Modifier.isStatic(method.getModifiers())
        || !hasTypeName(method.getReturnType(), expectedNames)) {
        continue;
      }
      try {
        method.setAccessible(true);
        Object value = method.invoke(target);
        if (value != null) {
          return value;
        }
      } catch (ReflectiveOperationException | RuntimeException ignored) {
      }
    }
    for (Field field : fieldsInHierarchy(target.getClass())) {
      if (Modifier.isStatic(field.getModifiers()) || !hasTypeName(field.getType(), expectedNames)) {
        continue;
      }
      try {
        field.setAccessible(true);
        Object value = field.get(target);
        if (value != null) {
          return value;
        }
      } catch (IllegalAccessException | RuntimeException ignored) {
      }
    }
    return null;
  }

  private static boolean hasTypeName(Class<?> type, String... expectedNames) {
    for (Class<?> current = type; current != null; current = current.getSuperclass()) {
      for (String expectedName : expectedNames) {
        if (current.getSimpleName().equals(expectedName)) {
          return true;
        }
      }
      for (Class<?> implementedInterface : current.getInterfaces()) {
        if (hasTypeName(implementedInterface, expectedNames)) {
          return true;
        }
      }
    }
    return false;
  }

  private static boolean declaresChannelFutures(Type genericType) {
    if (!(genericType instanceof ParameterizedType)) {
      return false;
    }
    for (Type type : ((ParameterizedType) genericType).getActualTypeArguments()) {
      if (isChannelFuture(type)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isChannelFuture(Type type) {
    if (type instanceof Class<?>) {
      return ChannelFuture.class.isAssignableFrom((Class<?>) type);
    }
    if (type instanceof ParameterizedType) {
      return isChannelFuture(((ParameterizedType) type).getRawType());
    }
    Type[] bounds;
    if (type instanceof WildcardType) {
      bounds = ((WildcardType) type).getUpperBounds();
    } else if (type instanceof TypeVariable<?>) {
      bounds = ((TypeVariable<?>) type).getBounds();
    } else {
      return false;
    }
    for (Type bound : bounds) {
      if (isChannelFuture(bound)) {
        return true;
      }
    }
    return false;
  }

  private static boolean containsChannelFuture(List<?> list) {
    synchronized (list) {
      for (Object element : list) {
        if (element instanceof ChannelFuture) {
          return true;
        }
      }
    }
    return false;
  }

  private static List<Field> fieldsInHierarchy(Class<?> type) {
    List<Field> fields = new ArrayList<>();
    for (Class<?> current = type; current != null; current = current.getSuperclass()) {
      Collections.addAll(fields, current.getDeclaredFields());
    }
    return fields;
  }

  private static List<Method> methodsInHierarchy(Class<?> type) {
    List<Method> methods = new ArrayList<>();
    for (Class<?> current = type; current != null; current = current.getSuperclass()) {
      Collections.addAll(methods, current.getDeclaredMethods());
    }
    return methods;
  }

  private static final class WatchedField {
    private final Field field;
    private final List<Object> original;
    private final WatchedChannelFutureList wrapper;

    private WatchedField(Field field, List<Object> original, WatchedChannelFutureList wrapper) {
      this.field = field;
      this.original = original;
      this.wrapper = wrapper;
    }

    private void restore(Object handle) {
      this.wrapper.deactivate();
      try {
        if (this.field.get(handle) == this.wrapper) {
          this.field.set(handle, this.original);
        }
      } catch (IllegalAccessException | RuntimeException ignored) {
      }
    }
  }

  private static final class WatchedChannelFutureList extends ForwardingList<Object> {
    private final List<Object> delegate;
    private final Consumer<Channel> onChannelAdded;
    private volatile boolean active = true;

    private WatchedChannelFutureList(List<Object> delegate, Consumer<Channel> onChannelAdded) {
      this.delegate = delegate;
      this.onChannelAdded = onChannelAdded;
    }

    @Override
    protected List<Object> delegate() {
      return this.delegate;
    }

    private void deactivate() {
      this.active = false;
    }

    private void notifyIfChannelFuture(Object element) {
      if (this.active && element instanceof ChannelFuture) {
        this.onChannelAdded.accept(((ChannelFuture) element).channel());
      }
    }

    private void notifyAll(Collection<?> elements) {
      for (Object element : elements) {
        notifyIfChannelFuture(element);
      }
    }

    @Override
    public Object set(int index, Object element) {
      Object previous = super.set(index, element);
      notifyIfChannelFuture(element);
      return previous;
    }

    @Override
    public boolean add(Object element) {
      if (!super.add(element)) {
        return false;
      }
      notifyIfChannelFuture(element);
      return true;
    }

    @Override
    public void add(int index, Object element) {
      super.add(index, element);
      notifyIfChannelFuture(element);
    }

    @Override
    public boolean addAll(Collection<?> elements) {
      List<Object> snapshot = new ArrayList<>(elements);
      if (!super.addAll(snapshot)) {
        return false;
      }
      notifyAll(snapshot);
      return true;
    }

    @Override
    public boolean addAll(int index, Collection<?> elements) {
      List<Object> snapshot = new ArrayList<>(elements);
      if (!super.addAll(index, snapshot)) {
        return false;
      }
      notifyAll(snapshot);
      return true;
    }
  }
}
