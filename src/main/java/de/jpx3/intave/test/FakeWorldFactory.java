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
import org.bukkit.World;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.function.BiFunction;

public final class FakeWorldFactory {
	private static final Constructor<? extends FakeWorld> WORLD_CONSTRUCTOR;

	public static World createWorld(int minimumY, int maximumExclusiveY) {
		return createWorld((method, arguments) -> {
			switch (method) {
				case "getMinHeight": return minimumY;
				case "getMaxHeight": return maximumExclusiveY;
				default: return null;
			}
		});
	}

	public static World createWorld(BiFunction<String, Object[], Object> methodReturn) {
		try {
			return (World) WORLD_CONSTRUCTOR.newInstance(methodReturn);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	static {
		MethodDelegation implementation = MethodDelegation.to(new Object() {
			@RuntimeType
			public Object delegate(@FieldValue("handler") BiFunction<String, Object[], Object> handler,
			                       @Origin Method method, @AllArguments Object[] args) {
				String methodName = method.getName();
				Object result = handler.apply(methodName, args);
				if (result != null) {
					return result;
				}
				throw new UnsupportedOperationException("Method " + methodName + " is not supported for this mock world");
			}
		});
		ElementMatcher.Junction<ByteCodeElement> callbackFilter = ElementMatchers.not(ElementMatchers.isDeclaredBy(Object.class)
			.or(ElementMatchers.isDeclaredBy(FakeWorld.class)));
		try {
			WORLD_CONSTRUCTOR = new ByteBuddy().subclass(FakeWorld.class, ConstructorStrategy.Default.NO_CONSTRUCTORS)
				.implement(World.class)
				.defineField("handler", BiFunction.class, Visibility.PRIVATE, FieldManifestation.FINAL)
				.defineConstructor(Visibility.PUBLIC)
				.withParameters(BiFunction.class)
				.intercept(MethodCall.invoke(FakeWorld.class.getDeclaredConstructor()).andThen(FieldAccessor.ofField("handler").setsArgumentAt(0)))
				.method(callbackFilter)
				.intercept(implementation)
				.make()
				.load(FakeWorldFactory.class.getClassLoader(), ClassLoadingStrategy.UsingLookup.withFallback(MethodHandles::lookup))
				.getLoaded()
				.getDeclaredConstructor(BiFunction.class);
		} catch (NoSuchMethodException e) {
			throw new ExceptionInInitializerError(e);
		}
	}
}
