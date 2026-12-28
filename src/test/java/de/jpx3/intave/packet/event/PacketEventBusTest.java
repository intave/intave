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

package de.jpx3.intave.packet.event;

import de.jpx3.intave.packet.CancellationPolicy;
import de.jpx3.intave.packet.ListenerPriority;
import de.jpx3.intave.packet.ListenerStage;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.BundleDelimiterPacket;
import de.jpx3.intave.share.Cancellable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

final class PacketEventBusTest {
	private static final PacketType.Server ROOT = PacketType.Server.KEEP_ALIVE_OUT;
	private static final PacketType.Server CHILD = PacketType.Server.TRANSACTION_OUT;
	private static final BundleDelimiterPacket TEST_DELIMITER = new BundleDelimiterPacket() {};
	private AtomicReference<Map<PacketType.Server, PacketSubscription[]>> subscriptions;
	private Map<PacketType.Server, PacketSubscription[]> savedSubscriptions;

	@BeforeEach
	@SuppressWarnings("unchecked")
	void isolateSubscriptions() throws ReflectiveOperationException {
		Field field = PacketEventBus.class.getDeclaredField("SERVER_SUBSCRIPTIONS");
		field.setAccessible(true);
		subscriptions = (AtomicReference<Map<PacketType.Server, PacketSubscription[]>>) field.get(null);
		savedSubscriptions = subscriptions.getAndSet(new EnumMap<>(PacketType.Server.class));
	}

	@AfterEach
	void restoreSubscriptions() {
		subscriptions.set(savedSubscriptions);
	}

	@Test
	void returnsTheOriginalPacketWithoutSubscriptions() {
		Packet root = packet(ROOT, "root");
		assertEquals(Collections.singletonList(root), PacketEventBus.dispatch(event(root)));
	}

	@Test
	void processesPrequeuedPacketsWithoutSubscriptions() {
		Packet root = packet(ROOT, "root");
		Packet before = packet(CHILD, "before");
		Packet after = packet(CHILD, "after");
		PacketSendEvent event = event(root);
		event.addSendBefore(before);
		event.addSendAfter(after);

		assertEquals(Arrays.asList(before, root, after), PacketEventBus.dispatch(event));
	}

	@Test
	void dispatchesInsertionsOnceIncludingThoseFromTheLastMutableListener() {
		Packet root = packet(ROOT, "root");
		Packet beforeFirst = packet(CHILD, "before first");
		Packet beforeLast = packet(CHILD, "before last");
		Packet afterFirst = packet(CHILD, "after first");
		Packet afterLast = packet(CHILD, "after last");
		List<Packet> observed = new ArrayList<>();
		on(CHILD, ListenerPriority.NORMAL, ListenerStage.AFTER, child -> {
			assertEquals(CHILD, child.packetType());
			assertEquals(PacketDirection.CLIENTBOUND, child.direction());
			observed.add(child.packet());
		});
		on(ROOT, ListenerPriority.FIRST, parent -> {
			parent.addSendBefore(beforeFirst);
			parent.addSendAfter(afterFirst);
		});
		on(ROOT, ListenerPriority.NORMAL, parent ->
			assertEquals(Collections.singletonList(beforeFirst), observed));
		on(ROOT, ListenerPriority.LAST, parent -> {
			parent.addSendBefore(beforeLast);
			parent.addSendAfter(afterLast);
		});
		on(ROOT, ListenerPriority.NORMAL, ListenerStage.AFTER,
			parent -> observed.add(parent.packet()));

		List<Packet> expected = Arrays.asList(beforeFirst, beforeLast, root, afterFirst, afterLast);
		assertEquals(Arrays.asList(beforeFirst, beforeLast, root,
			afterFirst, afterLast), PacketEventBus.dispatch(event(root)));
		assertEquals(expected, observed);
	}

	@Test
	void processesPacketsQueuedByTheFinalSubscription() {
		Packet root = packet(ROOT, "root");
		Packet before = packet(CHILD, "before");
		Packet after = packet(CHILD, "after");
		on(ROOT, ListenerPriority.LAST, parent -> {
			parent.addSendBefore(before);
			parent.addSendAfter(after);
		});

		assertEquals(Arrays.asList(before, root, after), PacketEventBus.dispatch(event(root)));
	}

	@Test
	void flattensNestedBeforeAndAfterPacketsInSendOrder() {
		Packet root = packet(ROOT, "root");
		Packet child = packet(CHILD, "child");
		Packet nestedBefore = packet(CHILD, "nested before");
		Packet nestedAfter = packet(CHILD, "nested after");
		Packet after = packet(CHILD, "after");
		PacketSendEvent event = event(root);
		event.addSendBefore(child);
		event.addSendAfter(after);
		on(CHILD, ListenerPriority.NORMAL, current -> {
			if (current.packet() == child) {
				current.addSendBefore(nestedBefore);
				current.addSendAfter(nestedAfter);
			}
		});

		assertEquals(Arrays.asList(nestedBefore, child, nestedAfter,
			root, after),
			PacketEventBus.dispatch(event));
	}

	@Test
	void returnsTheFinalReplacementPacket() {
		Packet root = packet(ROOT, "root");
		Packet replacement = packet(ROOT, "replacement");
		on(ROOT, ListenerPriority.FIRST, parent -> parent.setPacket(replacement));
		on(ROOT, ListenerPriority.LAST, parent -> assertSame(replacement, parent.packet()));

		assertEquals(Collections.singletonList(replacement), PacketEventBus.dispatch(event(root)));
	}

	@Test
	void rejectsAReplacementWithADifferentType() {
		Packet root = packet(ROOT, "root");
		PacketSendEvent event = event(root);
		assertThrows(IllegalArgumentException.class, () -> event.setPacket(packet(CHILD, "child")));
		assertSame(root, event.packet());
		assertFalse(event.dirty());
	}

	@Test
	void cancellationOmitsOnlyTheCancelledPacket() {
		Packet root = packet(ROOT, "root");
		Packet before = packet(CHILD, "before");
		Packet cancelledChild = packet(CHILD, "cancelled child");
		Packet after = packet(CHILD, "after");
		PacketEventBus.addListener(PacketSubscription.mutable((event, cancellation) -> {
			PacketSendEvent parent = (PacketSendEvent) event;
			parent.addSendBefore(before);
			parent.addSendBefore(cancelledChild);
			parent.addSendAfter(after);
			cancellation.setCancelled(true);
		}), ROOT);
		PacketEventBus.addListener(PacketSubscription.mutable((child, cancellation) ->
			cancellation.setCancelled(child.packet() == cancelledChild)), CHILD);

		assertEquals(Arrays.asList(before, after), PacketEventBus.dispatch(event(root)));
	}

	@Test
	void cancellationWithNoInsertionsReturnsAnEmptyList() {
		PacketSendEvent event = new PacketSendEvent(null, packet(ROOT, "root"), true);

		assertTrue(PacketEventBus.dispatch(event).isEmpty());
	}

	@Test
	void directObserversSkipCancelledPacketsAndCanBeRemoved() {
		List<PacketEvent> seen = new ArrayList<>();
		PacketSubscription observer = PacketEventBus.addListener(seen::add, ROOT);
		PacketSendEvent delivered = event(packet(ROOT, "delivered"));
		PacketEventBus.dispatch(new PacketSendEvent(null, packet(ROOT, "cancelled"), true));
		PacketEventBus.dispatch(delivered);
		PacketEventBus.removeListener(observer);
		PacketEventBus.dispatch(event(packet(ROOT, "after removal")));
		assertEquals(List.of(delivered), seen);
	}

	@Test
	void automaticObserverRunsAfterMutableListeners() {
		List<String> calls = new ArrayList<>();
		PacketEventBus.addListener(PacketSubscription.of(ListenerStage.AUTOMATIC, ListenerPriority.FIRST,
			CancellationPolicy.AUTOMATIC, event -> calls.add("observer")), ROOT);
		PacketEventBus.addListener(PacketSubscription.mutable((event, cancellation) -> calls.add("mutable")), ROOT);
		PacketEventBus.dispatch(event(packet(ROOT, "root")));
		assertEquals(List.of("mutable", "observer"), calls);
	}

	@Test
	void reusesTheCancellationHandleOnlyWithinTheSameEvent() {
		List<Cancellable> handles = new ArrayList<>();
		PacketSubscription listener = PacketSubscription.mutable((event, cancellation) -> handles.add(cancellation));
		PacketSendEvent first = event(packet(ROOT, "first"));
		listener.dispatch(first);
		assertThrows(IllegalStateException.class, () -> handles.get(0).setCancelled(true));

		listener.dispatch(first);
		listener.dispatch(event(packet(ROOT, "second")));
		assertSame(handles.get(0), handles.get(1));
		assertNotSame(handles.get(0), handles.get(2));
	}

	@Test
	void nestedCancellationCallbacksLeaveTheOuterHandleActive() {
		PacketSendEvent event = event(packet(ROOT, "root"));
		event.invokeWithCancellation((outer, cancellation) -> {
			outer.invokeWithCancellation((inner, nested) -> nested.setCancelled(true));
			assertTrue(cancellation.isCancelled());
			cancellation.setCancelled(false);
		});
		assertFalse(event.isCancelled());
	}

	@Test
	void expiresTheCancellationHandleWhenTheListenerThrows() {
		AtomicReference<Cancellable> saved = new AtomicReference<>();
		RuntimeException failure = new RuntimeException("listener failed");
		PacketEventBus.addListener(PacketSubscription.mutable((event, cancellation) -> {
			saved.set(cancellation);
			cancellation.setCancelled(true);
			throw failure;
		}), ROOT);

		PacketSendEvent event = event(packet(ROOT, "root"));
		assertSame(failure, assertThrows(RuntimeException.class, () -> PacketEventBus.dispatch(event)));
		assertThrows(IllegalStateException.class, () -> saved.get().setCancelled(false));
		assertTrue(event.isCancelled());
	}

	@Test
	void laterListenersCanUndoCancellation() {
		Packet root = packet(ROOT, "root");
		PacketEventBus.addListener(PacketSubscription.mutable((event, cancellation) -> cancellation.setCancelled(true)), ROOT);
		PacketEventBus.addListener(PacketSubscription.mutable(ListenerPriority.LAST, CancellationPolicy.RECEIVE_CANCELLED,
			(event, cancellation) -> {
				assertTrue(event.isCancelled());
				cancellation.setCancelled(false);
				assertFalse(event.isCancelled());
			}), ROOT);

		assertEquals(Collections.singletonList(root), PacketEventBus.dispatch(event(root)));
	}

	@Test
	void rejectsServerboundInsertions() {
		PacketSendEvent event = event(packet(ROOT, "root"));
		event.addSendBefore(packet(PacketType.Client.KEEP_ALIVE_IN, "invalid"));

		assertThrows(IllegalArgumentException.class, () -> PacketEventBus.dispatch(event));
	}

	@Test
	void rejectsRecursivePacketGeneration() {
		on(ROOT, ListenerPriority.NORMAL, parent ->
			parent.addSendBefore(packet(ROOT, "recursive")));

		assertThrows(IllegalStateException.class, () -> PacketEventBus.dispatch(event(packet(ROOT, "root"))));
	}

	@Test
	void lateParentRequestIncludesPreviouslyDispatchedChildrenAndLaterInsertions() {
		Packet before = packet(CHILD, "before");
		Packet after = packet(CHILD, "after");
		List<Packet> observed = new ArrayList<>();
		on(ROOT, ListenerPriority.FIRST, parent -> parent.addSendBefore(before));
		on(CHILD, ListenerPriority.NORMAL, child -> {
			observed.add(child.packet());
			child.requireInBundle();
		});
		on(ROOT, ListenerPriority.LATER, parent -> {
			assertEquals(Collections.singletonList(before), observed);
			parent.requireInBundle();
		});
		on(ROOT, ListenerPriority.LAST, parent -> parent.addSendAfter(after));

		PacketSendEvent root = event(packet(ROOT, "root"));
		Packet delimiter = TEST_DELIMITER;
		assertEquals(Arrays.asList(delimiter, before, root.packet(), after, delimiter),
			PacketEventBus.dispatchSendPlan(root).outgoingPackets(TEST_DELIMITER, false));
		assertEquals(Arrays.asList(before, after), observed);
	}

	@Test
	void childRequestCoversItsDescendantsAndLeavesSiblingsOutside() {
		Packet child = packet(CHILD, "bundled child");
		PacketSendEvent root = event(packet(ROOT, "root"));
		root.addSendAfter(child);
		root.addSendAfter(packet(CHILD, "sibling"));
		on(CHILD, ListenerPriority.NORMAL, current -> {
			if (current.packet() == child) {
				current.addSendBefore(packet(CHILD, "grandchild"));
				current.requireInBundle();
			}
		});

		assertEquals(Arrays.asList(ROOT, PacketType.Server.BUNDLE_DELIMITER, CHILD, CHILD,
			PacketType.Server.BUNDLE_DELIMITER, CHILD), framedTypes(root));
	}

	@Test
	void respectsExplicitDelimitersAndProtocolTransitionsInsideAnExpansion() {
		PacketType.Server delimiter = PacketType.Server.BUNDLE_DELIMITER;
		PacketType.Server transition = PacketType.Server.START_CONFIGURATION;
		PacketSendEvent root = event(packet(ROOT, "root"));
		root.requireInBundle();
		root.addSendBefore(packet(delimiter, "open"));
		root.addSendAfter(packet(delimiter, "close"));
		root.addSendAfter(packet(CHILD, "outside"));
		root.addSendAfter(packet(transition, "terminal"));

		assertEquals(Arrays.asList(delimiter, ROOT, delimiter, delimiter, CHILD, delimiter, transition), framedTypes(root));
	}

	@Test
	void keepsTheLoginPacketOutsideBundles() {
		PacketType.Server delimiter = PacketType.Server.BUNDLE_DELIMITER;
		PacketSendEvent login = event(packet(PacketType.Server.LOGIN, "login"));
		login.requireInBundle();
		login.addSendAfter(packet(CHILD, "feedback"));

		assertEquals(Arrays.asList(PacketType.Server.LOGIN, delimiter, CHILD, delimiter), framedTypes(login));
	}

	private static List<PacketType> framedTypes(PacketSendEvent event) {
		return PacketEventBus.dispatchSendPlan(event).outgoingPackets(TEST_DELIMITER, false).stream()
			.map(Packet::type).collect(Collectors.toList());
	}

	@Test
	void boundsTheTotalNumberOfGeneratedPackets() {
		PacketSendEvent event = event(packet(ROOT, "root"));
		for (int i = 0; i < 5000; i++) {
			event.addSendAfter(packet(CHILD, "child " + i));
		}

		assertThrows(IllegalStateException.class, () -> PacketEventBus.dispatch(event));
		assertEquals(1, PacketEventBus.dispatch(event(packet(ROOT, "next write"))).size());
	}

	private static PacketSendEvent event(Packet packet) {
		return new PacketSendEvent(null, packet);
	}

	private static Packet packet(PacketType type, String name) {
		return new Packet() {
			@Override
			public PacketType type() {
				return type;
			}

			@Override
			public String toString() {
				return name;
			}
		};
	}

	private static void on(PacketType.Server type, ListenerPriority priority, Consumer<PacketSendEvent> handler) {
		on(type, priority, ListenerStage.MUTABLE, handler);
	}

	private static void on(
		PacketType.Server type, ListenerPriority priority, ListenerStage slot, Consumer<PacketSendEvent> handler
	) {
		PacketEventBus.addListener(PacketSubscription.of(slot, priority, CancellationPolicy.AUTOMATIC,
			event -> handler.accept((PacketSendEvent) event)), type);
	}
}
