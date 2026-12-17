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

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntaveLogger;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

final class IntegrationTester {
  private final Class<? extends IntegrationTests> testClass;

  private Method beforeMethod;
  private Method afterMethod;

  private final List<Method> testMethods = new ArrayList<>();

  public IntegrationTester(Class<? extends IntegrationTests> testClass) {
    this.testClass = testClass;
    prepare();
  }

  private void prepare() {
    Method[] methods = testClass.getMethods();
    for (Method method : methods) {
      if (method.getAnnotation(Test.class) != null) {
        if (method.getReturnType() != void.class && !CompletionStage.class.isAssignableFrom(method.getReturnType())) {
          throw new IllegalArgumentException("Expected void or CompletionStage from " + method);
        }
        testMethods.add(method);
      }
      if (method.getAnnotation(Before.class) != null) {
        if (beforeMethod != null) {
          throw new RuntimeException("Only one @Before method allowed");
        }
        beforeMethod = method;
      }
      if (method.getAnnotation(After.class) != null) {
        if (afterMethod != null) {
          throw new RuntimeException("Only one @After method allowed");
        }
        afterMethod = method;
      }
    }
  }

  public List<IntegrationTestRunner.TestCase> createTests() {
    List<IntegrationTestRunner.TestCase> tests = new ArrayList<>();
    for (Method method : testMethods) {
      String parameters = method.getAnnotation(Test.class).parameters();
      if (parameters.isEmpty()) {
        if (method.getParameterCount() != 0) {
          throw new IllegalArgumentException("Missing parameter source for " + method);
        }
        tests.add(new TestInvocation(method));
        continue;
      }
      if (method.getParameterCount() != 1) {
        throw new IllegalArgumentException("Parameterized test must take one argument: " + method);
      }
      try {
        Method source = testClass.getMethod(parameters);
        if (!Modifier.isStatic(source.getModifiers()) || !Iterable.class.isAssignableFrom(source.getReturnType())) {
          throw new IllegalArgumentException("Parameter source must be static and return Iterable: " + source);
        }
        int count = 0;
        for (Object parameter : (Iterable<?>) source.invoke(null)) {
          tests.add(new TestInvocation(method, parameter));
          count++;
        }
        if (count == 0) {
          throw new IllegalArgumentException("Empty parameter source for " + method);
        }
      } catch (ReflectiveOperationException exception) {
        throw new IllegalStateException("Failed to load parameters for " + method, exception);
      }
    }
    return tests;
  }

  private final class TestInvocation implements IntegrationTestRunner.TestCase {
    private final Method method;
    private final Object[] parameters;
    private IntegrationTests fixture;
    private String name;
    private CompletableFuture<?> pending;

    TestInvocation(Method method, Object... parameters) {
      this.method = method;
      this.parameters = parameters;
    }

    @Override
    public boolean runTick() {
      if (fixture == null) {
        try {
          fixture = testClass.getDeclaredConstructor().newInstance();
          name = fixture.testCode() + "::" + method.getAnnotation(Test.class).testCode();
          if (parameters.length != 0) name += Arrays.toString(parameters);
          invokeHook(beforeMethod);
        } catch (ReflectiveOperationException failure) {
          throw new IllegalStateException("Could not prepare " + method, failure);
        }
      }

      Throwable failure = null;
      try {
        if (pending == null) {
          long start = System.currentTimeMillis();
          Object result = method.invoke(fixture, parameters);
          logDuration(method, start, 250);
          if (method.getReturnType() != void.class) {
            CompletionStage<?> stage = (CompletionStage<?>) Objects.requireNonNull(result, "Missing completion for " + name);
            pending = stage.toCompletableFuture();
          }
        }
        if (pending != null) {
          if (!pending.isDone()) return false;
          pending.join();
        }
      } catch (Throwable throwable) {
        failure = throwable;
      }

      try {
        if (failure != null) {
          String message = "Self-test " + name + " failed";
          if (method.getAnnotation(Test.class).severity().mustInterrupt()) {
            throw new RuntimeException(message, failure);
          }
          IntaveLogger.logger().info(message);
        }
      } finally {
        try {
          invokeHook(afterMethod);
        } catch (ReflectiveOperationException exception) {
          IntaveLogger.report("Failed to run the integration test cleanup hook", exception);
        }
      }
      return true;
    }

    private void invokeHook(Method hook) throws ReflectiveOperationException {
      if (hook == null) return;
      long start = System.currentTimeMillis();
      hook.invoke(fixture);
      logDuration(hook, start, 100);
    }

    private void logDuration(Method invoked, long start, int thresholdMillis) {
      long duration = System.currentTimeMillis() - start;
      if (duration > thresholdMillis && IntaveControl.DEBUG_OUTPUT_FOR_TESTS) {
        IntaveLogger.logger().warn("[debug] " + name + " method " + invoked.getName() + " took " + duration + "ms!");
      }
    }
  }
}
