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

package de.jpx3.intave.test;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.description.ByteCodeElement;
import net.bytebuddy.description.modifier.FieldManifestation;
import net.bytebuddy.description.modifier.Visibility;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.bytebuddy.dynamic.scaffold.subclass.ConstructorStrategy;
import net.bytebuddy.implementation.FieldAccessor;
import net.bytebuddy.implementation.MethodCall;
import net.bytebuddy.implementation.MethodDelegation;
import net.bytebuddy.implementation.bind.annotation.*;
import net.bytebuddy.matcher.ElementMatcher;
import net.bytebuddy.matcher.ElementMatchers;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.metadata.MetadataValue;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.*;
import java.util.function.BiFunction;

import static org.bukkit.GameMode.SURVIVAL;

// this class was inspired by protocollib
// big <3 to them
public final class FakePlayerFactory {
  private static final Constructor<? extends FakePlayer> PLAYER_CONSTRUCTOR;

  public static Player createPlayer() {
    return createPlayer(Collections.singletonList(FakePlayerFactory::identity));
  }

  public static Player createPlayer(BiFunction<String, Object[], Object> methodReturn) {
    List<BiFunction<String, Object[], Object>> methods = new ArrayList<>();
    methods.add(FakePlayerFactory::identity);
    methods.add(methodReturn);

    Map<String, List<MetadataValue>> fakeMetadata = new HashMap<>();
    methods.add((methodName, arguments) -> {
      switch (methodName) {
        case "setMetadata":
          String key = (String) arguments[0];
          MetadataValue metadataValue = (MetadataValue) arguments[1];
          fakeMetadata.computeIfAbsent(key, k -> new ArrayList<>()).add(metadataValue);
          return new Object();
        case "getMetadata":
          String getKey = (String) arguments[0];
          return fakeMetadata.getOrDefault(getKey, Collections.emptyList());
        case "hasMetadata":
          String getKey2 = (String) arguments[0];
          return fakeMetadata.containsKey(getKey2);
      }
      return null;
    });

    PlayerInventory inventory = new MockEmptyInventory();

    // default fallbacks
    methods.add((methodName, args) -> {
      switch (methodName) {
        case "getLocation":
          return Bukkit.getWorlds().isEmpty()
            ? new Location(null, 0, 0, 0)
            : new Location(Bukkit.getWorlds().get(0), 0, 0, 0);
        case "getHealth":
          return 20.0;
        case "getFoodLevel":
          return 20;
        case "getSaturation":
          return 5.0f;
        case "getExp":
          return 0.0f;
        case "getLevel":
        case "getTotalExperience":
          return 0;
        case "isFlying":
        case "getAllowFlight":
        case "isSprinting":
        case "isSneaking":
        case "isSleeping":
          return false;
        case "getFallDistance":
          return 0.0f;
        case "getGameMode":
          return SURVIVAL;
        case "getFlySpeed":
        case "getWalkSpeed":
          return 0.2f;
        case "getEntityId":
          return 100000;
        case "getInventory":
          return inventory;
        case "getActivePotionEffects":
          return Collections.emptyList();
      }
      return null;
    });

    return createPlayer(methods);
  }

  private static Player createPlayer(List<BiFunction<String, Object[], Object>> methods) {
    try {
      return (Player) PLAYER_CONSTRUCTOR.newInstance(methods);
    } catch (ReflectiveOperationException e) {
      throw new RuntimeException(e);
    }
  }

  static {
    MethodDelegation implementation = MethodDelegation.to(new Object() {
      @RuntimeType
      public Object delegate(@FieldValue("methods") List<BiFunction<String, Object[], Object>> methods,
                             @Origin Method method, @AllArguments Object[] args) {
        String methodName = method.getName();
        for (BiFunction<String, Object[], Object> handler : methods) {
          Object result = handler.apply(methodName, args);
          if (result != null) {
            return result;
          }
        }
        throw new UnsupportedOperationException("Method " + methodName + " is not supported for this testplayer");
      }
    });
    ElementMatcher.Junction<ByteCodeElement> callbackFilter = ElementMatchers.not(ElementMatchers.isDeclaredBy(Object.class)
      .or(ElementMatchers.isDeclaredBy(FakePlayer.class)));
    try {
      PLAYER_CONSTRUCTOR = new ByteBuddy().subclass(FakePlayer.class, ConstructorStrategy.Default.NO_CONSTRUCTORS)
        .implement(Player.class)
        .defineField("methods", List.class, Visibility.PRIVATE, FieldManifestation.FINAL)
        .defineConstructor(Visibility.PUBLIC)
        .withParameters(List.class)
        .intercept(MethodCall.invoke(FakePlayer.class.getDeclaredConstructor()).andThen(FieldAccessor.ofField("methods").setsArgumentAt(0)))
        .defineMethod("getHealth", double.class, Visibility.PUBLIC)
        .intercept(implementation)
        .method(callbackFilter)
        .intercept(implementation)
        .make()
        .load(FakePlayerFactory.class.getClassLoader(), ClassLoadingStrategy.UsingLookup.withFallback(MethodHandles::lookup))
        .getLoaded()
        .getDeclaredConstructor(List.class);
    } catch (NoSuchMethodException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  private static final UUID FAKE_TEST_UUID = UUID.fromString("00000000-0000-0000-0000-000000000000");

  private static Object identity(String name, Object[] args) {
    if (name.equals("getName")) {
      return "TESTPLAYER";
    } else if (name.equals("getUniqueId")) {
      return FAKE_TEST_UUID;
    } else {
      return null;
    }
  }
}
