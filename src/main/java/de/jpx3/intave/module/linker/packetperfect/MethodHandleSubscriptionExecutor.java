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

package de.jpx3.intave.module.linker.packetperfect;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.diagnostic.timings.Timing;
import de.jpx3.intave.diagnostic.timings.Timings;
import de.jpx3.intave.module.linker.packet.PacketEventSubscriber;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.event.PacketEvent;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.user.User;
import org.bukkit.entity.Player;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.function.BiFunction;

public final class MethodHandleSubscriptionExecutor {
	private final Method calledMethod;
	private final MethodHandle handle;
	private final BiFunction<PacketEvent, Cancellable, Object>[] argumentResolvers;
	private final int argumentCount;
	private final int cancellableIndex;
	private final Class<?> nativeTargetType;
	private final EnumSet<ConnectionState> states = EnumSet.noneOf(ConnectionState.class);

	public MethodHandleSubscriptionExecutor(Method calledMethod) {
		this(calledMethod, new ConnectionState[0]);
	}

	MethodHandleSubscriptionExecutor(Method calledMethod, ConnectionState[] states) {
		Collections.addAll(this.states, states);
		this.calledMethod = calledMethod;
		Class<?>[] parameterTypes = calledMethod.getParameterTypes();
		this.handle = handleOf(calledMethod);
		int targetIndex = findTargetPosition(parameterTypes);
		this.cancellableIndex = Arrays.asList(parameterTypes).indexOf(Cancellable.class);
		this.nativeTargetType = targetIndex == -1 ? null : parameterTypes[targetIndex];
		this.argumentResolvers = argumentResolversFor(parameterTypes, targetIndex);
		this.argumentCount = calledMethod.getParameterCount();
	}

	public void invoke(PacketEventSubscriber subscriber, PacketEvent event, @Nullable Cancellable cancellation) {
		User user = event.user();
		if (user == null || !user.hasPlayer()) {
			return;
		}
		if (!states.isEmpty() && !states.contains(connectionStateOf(user))) {
			return;
		}
		if (!IntaveControl.USE_TIMINGS) {
			invokeHandler(subscriber, event, cancellation);
			return;
		}
		Timing timing = Timings.packetTimingOf(event instanceof PacketReceiveEvent
			? ((PacketReceiveEvent) event).packetId() : ((PacketSendEvent) event).packetType());
		long start = System.nanoTime();
		try {
			invokeHandler(subscriber, event, cancellation);
		} finally {
			// A handler can synchronously dispatch another packet on the same thread.
			long elapsed = System.nanoTime() - start;
			Check.recordExecution(subscriber, elapsed);
			timing.recordDuration(elapsed);
			Timings.EXE_NETTY.recordDuration(elapsed);
		}
	}

	private static ConnectionState connectionStateOf(User user) {
		if (Proxy.isProxyClass(user.getClass())) {
			return user.binding().connectionState();
		}
		return user.connectionState();
	}

	private void invokeHandler(PacketEventSubscriber subscriber, PacketEvent event, @Nullable Cancellable cancellation) {
		switch (argumentCount) {
			case 0:
				try {
					handle.invoke(subscriber);
				} catch (Throwable e) {
					throw new RuntimeException(e);
				}
				break;
			case 1:
				try {
					handle.invoke(subscriber, argumentResolvers[0].apply(event, cancellation));
				} catch (Throwable e) {
					throw new RuntimeException(e);
				}
				break;
			case 2:
				try {
					handle.invoke(
						subscriber,
						argumentResolvers[0].apply(event, cancellation),
						argumentResolvers[1].apply(event, cancellation)
					);
				} catch (Throwable e) {
					throw new RuntimeException(e);
				}
				break;
			case 3:
				try {
					handle.invoke(
						subscriber,
						argumentResolvers[0].apply(event, cancellation),
						argumentResolvers[1].apply(event, cancellation),
						argumentResolvers[2].apply(event, cancellation)
					);
				} catch (Throwable e) {
					throw new RuntimeException(e);
				}
				break;
			case 4:
				try {
					handle.invoke(
						subscriber,
						argumentResolvers[0].apply(event, cancellation),
						argumentResolvers[1].apply(event, cancellation),
						argumentResolvers[2].apply(event, cancellation),
						argumentResolvers[3].apply(event, cancellation)
					);
				} catch (Throwable e) {
					throw new RuntimeException(e);
				}
				break;
			case 5:
				try {
					handle.invoke(
						subscriber,
						argumentResolvers[0].apply(event, cancellation),
						argumentResolvers[1].apply(event, cancellation),
						argumentResolvers[2].apply(event, cancellation),
						argumentResolvers[3].apply(event, cancellation),
						argumentResolvers[4].apply(event, cancellation)
					);
				} catch (Throwable e) {
					throw new RuntimeException(e);
				}
				break;
			default:
				Object[] arguments = new Object[argumentCount + 1];
				arguments[0] = subscriber;
				for (int i = 0; i < argumentCount; i++) {
					arguments[i + 1] = argumentResolvers[i].apply(event, cancellation);
				}
				try {
					handle.invokeWithArguments(arguments);
				} catch (Throwable e) {
					throw new RuntimeException(e);
				}
				break;
		}
	}

	public Method calledMethod() {
		return calledMethod;
	}

	public @Nullable Class<?> nativeTargetType() {
		return nativeTargetType;
	}

	boolean requestsCancellation() {
		return cancellableIndex >= 0;
	}

	private BiFunction<PacketEvent, Cancellable, Object>[] argumentResolversFor(Class<?>[] parameterTypes, int targetIndex) {
		int userIndex = findParameterPosition(parameterTypes, User.class);
		int playerIndex = findParameterPosition(parameterTypes, Player.class);
		int packetEventIndex = findParameterPosition(parameterTypes, PacketEvent.class);
		int stateIndex = findParameterPosition(parameterTypes, ConnectionState.class);

		//noinspection unchecked
		BiFunction<PacketEvent, Cancellable, Object>[] resolvers = new BiFunction[parameterTypes.length];
		Arrays.fill(resolvers, (BiFunction<PacketEvent, Cancellable, Object>) (event, cancellation) -> null);

		set(userIndex, resolvers, (event, cancellation) -> event.user());
		set(playerIndex, resolvers, (event, cancellation) -> event.user().player());
		set(cancellableIndex, resolvers, (event, cancellation) -> cancellation);
		set(packetEventIndex, resolvers, (event, cancellation) -> event);
		set(stateIndex, resolvers, (event, cancellation) -> event.user().binding().connectionState());
		set(targetIndex, resolvers, (event, cancellation) -> nativeTargetType.cast(event.packet()));

		return resolvers;
	}

	private static void set(int index, BiFunction<PacketEvent, Cancellable, Object>[] args, BiFunction<PacketEvent, Cancellable, Object> value) {
		if (index >= 0) {
			args[index] = value;
		}
	}

	private int findTargetPosition(Class<?>[] parameterTypes) {
		int target = -1;
		for (int i = 0; i < parameterTypes.length; i++) {
			if (isTarget(parameterTypes[i])) {
				Type type = calledMethod.getGenericParameterTypes()[i];
				if (type instanceof TypeVariable<?> && ((TypeVariable<?>) type).getBounds().length > 1) {
					throw new IllegalStateException("Declare a single packet contract on " + calledMethod
						+ " and use PacketEvent.packet() to access the wire packet");
				}
				if (target != -1) {
					throw new IllegalStateException("Multiple target parameters found");
				}
				target = i;
			}
		}
		return target;
	}

	private static boolean isTarget(Class<?> clazz) {
		return clazz.isInterface() &&
			clazz != User.class &&
			clazz != Player.class &&
			clazz != Cancellable.class;
	}

	private static MethodHandle handleOf(Method method) {
		try {
			return MethodHandles.lookup().unreflect(method);
		} catch (IllegalAccessException e) {
			throw new RuntimeException(e);
		}
	}

	private static int findParameterPosition(Class<?>[] parameterTypes, Class<?> parameterType) {
		for (int i = 0; i < parameterTypes.length; i++) {
			if (parameterTypes[i] == parameterType) {
				return i;
			}
		}
		for (int i = 0; i < parameterTypes.length; i++) {
			if (parameterType.isAssignableFrom(parameterTypes[i])) {
				return i;
			}
		}
		return -1;
	}
}
