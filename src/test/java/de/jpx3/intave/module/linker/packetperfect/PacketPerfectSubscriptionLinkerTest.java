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

import de.jpx3.intave.check.EventProcessor;
import de.jpx3.intave.diagnostic.timings.Timing;
import de.jpx3.intave.diagnostic.timings.Timings;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.linker.packet.PacketEventSubscriber;
import de.jpx3.intave.module.tracker.player.InventoryTracker;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.ListenerPriority;
import de.jpx3.intave.packet.ListenerStage;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.KeepAlive;
import de.jpx3.intave.packet.contract.immutable.PlayerInputPacket;
import de.jpx3.intave.packet.contract.immutable.WindowClickPacket;
import de.jpx3.intave.packet.contract.mutable.MutableKeepAlive;
import de.jpx3.intave.packet.event.*;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.PingWirePacket;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MetadataBundle;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static de.jpx3.intave.packet.CancellationPolicy.DONT_RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ConnectionState.CONFIGURATION;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.keepAlive;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.keepAliveResponse;
import static org.junit.jupiter.api.Assertions.*;

public final class PacketPerfectSubscriptionLinkerTest {
	private AtomicReference<Map<PacketType.Client, PacketSubscription[]>> subscriptions;
	private Map<PacketType.Client, PacketSubscription[]> savedSubscriptions;
	private AtomicReference<Map<PacketType.Server, PacketSubscription[]>> sendSubscriptions;
	private Map<PacketType.Server, PacketSubscription[]> savedSendSubscriptions;

	@BeforeEach
	@SuppressWarnings("unchecked")
	void isolateSubscriptions() throws ReflectiveOperationException {
		Field field = PacketEventBus.class.getDeclaredField("CLIENT_SUBSCRIPTIONS");
		field.setAccessible(true);
		subscriptions = (AtomicReference<Map<PacketType.Client, PacketSubscription[]>>) field.get(null);
		savedSubscriptions = subscriptions.getAndSet(new EnumMap<>(PacketType.Client.class));
		Field sendField = PacketEventBus.class.getDeclaredField("SERVER_SUBSCRIPTIONS");
		sendField.setAccessible(true);
		sendSubscriptions = (AtomicReference<Map<PacketType.Server, PacketSubscription[]>>) sendField.get(null);
		savedSendSubscriptions = sendSubscriptions.getAndSet(new EnumMap<>(PacketType.Server.class));
	}

	@AfterEach
	void restoreSubscriptions() {
		subscriptions.set(savedSubscriptions);
		sendSubscriptions.set(savedSendSubscriptions);
	}

	@Test
	void dispatchesInputOncePerPacketAcrossProtocolVersions() {
		InputSubscriber subscriber = new InputSubscriber();
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(subscriber);
		List<PlayerInputPacket> expected = new ArrayList<>();

		for (int protocolVersion : new int[] {47, 767, 768, 776}) {
			PlayerInputPacket packet = WirePackets.createPlayPacket(PacketType.Client.PLAYER_INPUT, protocolVersion);
			expected.add(packet);
			PacketEventBus.dispatch(new PacketReceiveEvent(user(true), packet));
			assertEquals(expected, subscriber.received, "Input delivery for protocol " + protocolVersion);
		}
	}

	@Test
	void inventoryClickObserverReceivesCancelledAndUncancelledPacketsOnce() {
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(new InventoryTracker());
		PacketSubscription[] clickSubscriptions = subscriptions.get().get(PacketType.Client.WINDOW_CLICK);
		assertNotNull(clickSubscriptions);
		assertEquals(1, clickSubscriptions.length);
		assertEquals(ListenerStage.MUTABLE, clickSubscriptions[0].stage());
		assertEquals(ListenerPriority.LAST, clickSubscriptions[0].priority());
		List<MessageChannel> debugChecks = new ArrayList<>();
		var metadata = new MetadataBundle(null, null);
		int expectedCalls = 0;
		for (int protocol : new int[]{47, 107, 755, 756, 768, 770, 777}) {
			User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
				(proxy, method, arguments) -> {
					if (method.getName().equals("protocolVersion")) return protocol;
					if (method.getName().equals("meta")) return metadata;
					if (method.getName().equals("hasPlayer")) return true;
					if (method.getName().equals("receives")) {
						debugChecks.add((MessageChannel) arguments[0]);
						return false;
					}
					throw new AssertionError("Debug-disabled clicks must not access " + method.getName());
				});
			for (boolean cancelled : new boolean[]{false, true}) {
				Packet packet = WirePackets.createPlayPacket(PacketType.Client.WINDOW_CLICK, protocol);
				PacketReceiveEvent event = new PacketReceiveEvent(user, packet, cancelled);
				PacketEventBus.dispatch(event);
				assertEquals(++expectedCalls, debugChecks.size());
				assertEquals(MessageChannel.DEBUG_INVENTORY, debugChecks.get(expectedCalls - 1));
				assertEquals(cancelled, event.isCancelled());
				assertFalse(event.dirty());
			}
		}
	}

	@Test
	void fullStackClickSubscriptionsIncludeModernStacksAndExcludeHashedStacks() {
		FullStackClickSubscriber subscriber = new FullStackClickSubscriber();
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(subscriber);
		for (int protocol : new int[]{47, 107, 393, 401, 404, 754, 755, 756, 766, 769, 770, 777}) {
			Packet packet = WirePackets.createPlayPacket(PacketType.Client.WINDOW_CLICK, protocol);
			PacketEventBus.dispatch(new PacketReceiveEvent(user(true), packet));
		}
		assertEquals(10, subscriber.calls);
	}

	public static final class FullStackClickSubscriber implements PacketEventSubscriber {
		private int calls;

		@OnReceive
		public void onClick(WindowClickPacket packet) {
			assertTrue(packet.hasClickedItem() || packet.hasSlotPredictions());
			calls++;
		}
	}

	@Test
	void retainsEveryDistinctPacketTypeMatchedByAContract() {
		ContractSubscriber subscriber = new ContractSubscriber();
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(subscriber);
		Packet input = WirePackets.createPlayPacket(PacketType.Client.PLAYER_INPUT, 768);
		Packet abilities = WirePackets.createPlayPacket(PacketType.Client.ABILITIES_IN, 768);

		PacketEventBus.dispatch(new PacketReceiveEvent(user(true), input));
		PacketEventBus.dispatch(new PacketReceiveEvent(user(true), abilities));
		PacketEventBus.dispatch(new PacketReceiveEvent(user(true), input));

		assertEquals(Arrays.asList(input, abilities, input), subscriber.received);
	}

	@Test
	void dispatchesSendSubscriptionsOncePerPacketAcrossVersionsAndOnlyOutbound() {
		KeepAliveSubscriber subscriber = new KeepAliveSubscriber();
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(subscriber);
		List<Packet> expected = new ArrayList<>();

		for (int protocolVersion : new int[]{47, 340, 768, 776}) {
			Packet outbound = WirePackets.createPlayPacket(PacketType.Server.KEEP_ALIVE_OUT, protocolVersion);
			expected.add(outbound);
			assertEquals(Collections.singletonList(outbound),
				PacketEventBus.dispatch(new PacketSendEvent(user(true), outbound)));
			Packet inbound = WirePackets.createPlayPacket(PacketType.Client.KEEP_ALIVE_IN, protocolVersion);
			PacketEventBus.dispatch(new PacketReceiveEvent(user(true), inbound));
			assertEquals(expected, subscriber.received, "Send delivery for protocol " + protocolVersion);
		}
	}

	@Test
	void retainsEveryDistinctOutgoingPacketTypeMatchedByAContract() {
		SendContractSubscriber subscriber = new SendContractSubscriber();
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(subscriber);
		List<Packet> expected = new ArrayList<>();
		for (PacketType.Server type : new PacketType.Server[]{
			PacketType.Server.KEEP_ALIVE_OUT, PacketType.Server.TRANSACTION_OUT, PacketType.Server.CLOSE_WINDOW
		}) {
			Packet packet = WirePackets.createPlayPacket(type, 47);
			expected.add(packet);
			PacketEventBus.dispatch(new PacketSendEvent(user(true), packet));
		}
		assertEquals(expected, subscriber.received);
	}

	@Test
	void ordersOutgoingObserversAndMutatorsByStageAndPriority() {
		OrderedSendSubscriber subscriber = new OrderedSendSubscriber();
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(subscriber);
		var packet = keepAlive(0);

		List<Packet> result = PacketEventBus.dispatch(new PacketSendEvent(user(true), packet));

		assertEquals(Arrays.asList("before:0", "first:0", "last:1", "after:2"), subscriber.calls);
		assertEquals(2, packet.id());
		assertEquals(Collections.singletonList(packet), result);
	}

	@Test
	void injectsSendArgumentsAndAllowsCancellationWithExtraPackets() {
		SendArgumentsSubscriber subscriber = new SendArgumentsSubscriber();
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(subscriber);
		Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
			(proxy, method, arguments) -> null);
		User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
			(proxy, method, arguments) -> {
				if (method.getName().equals("hasPlayer")) return true;
				return method.getName().equals("player") ? player : null;
			});
		Packet packet = keepAlive(42);
		PacketSendEvent event = new PacketSendEvent(user, packet);

		List<Packet> result = PacketEventBus.dispatch(event);

		assertSame(event, subscriber.event);
		assertNotSame(event, subscriber.cancellable);
		assertThrows(IllegalStateException.class, () -> subscriber.cancellable.setCancelled(false));
		assertSame(user, subscriber.user);
		assertSame(player, subscriber.player);
		assertSame(packet, subscriber.packet);
		assertTrue(event.isCancelled());
		assertEquals(Arrays.asList(subscriber.before, subscriber.after), result);
	}

	@Test
	void allowsOutgoingPacketReplacementInMutableStage() {
		ReplacementSubscriber subscriber = new ReplacementSubscriber();
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(subscriber);
		PacketSendEvent event = new PacketSendEvent(user(true), keepAlive(0));

		List<Packet> result = PacketEventBus.dispatch(event);

		assertSame(subscriber.replacement, event.packet());
		assertEquals(Collections.singletonList(subscriber.replacement), result);
	}

	@Test
	void checksLiveCancellationBeforeEachListenerInBothDirections() {
		CancellationSubscriber subscriber = new CancellationSubscriber();
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(subscriber);
		for (boolean restore : new boolean[]{false, true}) {
			subscriber.restore = restore;
			List<String> expected = restore ? List.of("before", "edit", "cancel", "restore", "after")
				: List.of("before", "edit", "cancel", "restore");
			PacketReceiveEvent receive = new PacketReceiveEvent(user(true), keepAliveResponse(0));
			PacketEventBus.dispatch(receive);
			assertEquals(!restore, receive.isCancelled());
			assertEquals(expected, subscriber.calls);
			subscriber.calls.clear();

			PacketSendEvent send = new PacketSendEvent(user(true), keepAlive(0));
			assertEquals(restore ? List.of(send.packet()) : List.of(), PacketEventBus.dispatch(send));
			assertEquals(expected, subscriber.calls);
			subscriber.calls.clear();
		}
	}

	@Test
	void rejectsAnExplicitObserverStageForCancellableParameters() throws ReflectiveOperationException {
		PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
		var subscriber = new ConflictingStagesSubscriber();
		assertThrows(IllegalStateException.class, () -> linker.linkSubscriptionsIn(subscriber));
		for (String name : List.of("before", "after")) {
			var method = subscriber.getClass().getMethod(name, Cancellable.class, KeepAlive.class);
			IllegalStateException failure = assertThrows(IllegalStateException.class,
				() -> linker.linkSubscription(new OneForAll<>(subscriber), method));
			assertTrue(failure.getMessage().contains(method.getName()));
			assertTrue(failure.getMessage().contains("MUTABLE"));
			assertTrue(subscriptions.get().isEmpty());
			assertTrue(sendSubscriptions.get().isEmpty());
		}
	}

	@Test
	void rejectsIntersectionBoundsOnPacketParameters() throws NoSuchMethodException {
		var linker = new PacketPerfectSubscriptionLinker();
		var subscriber = new IntersectionSubscriber();
		for (var method : List.of(
			IntersectionSubscriber.class.getMethod("receive", KeepAlive.class),
			IntersectionSubscriber.class.getMethod("send", Packet.class)
		)) {
			var failure = assertThrows(IllegalStateException.class,
				() -> linker.linkSubscription(new OneForAll<>(subscriber), method));
			assertTrue(failure.getMessage().contains(method.getName()));
			assertTrue(failure.getMessage().contains("PacketEvent.packet()"));
		}
	}

	public static final class IntersectionSubscriber implements PacketEventSubscriber {
		@OnReceive
		public <P extends KeepAlive & Packet> void receive(P packet) {}

		@OnSend
		public <P extends Packet & KeepAlive> void send(P packet) {}
	}

	@Test
	void rejectsEventsFromTheWrongDirection() {
		PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
		IllegalStateException sendFailure = assertThrows(IllegalStateException.class,
			() -> linker.linkSubscriptionsIn(new WrongSendEventSubscriber()));
		assertTrue(sendFailure.getMessage().contains("PacketReceiveEvent"));
		assertTrue(sendFailure.getMessage().contains("@OnSend"));
		assertThrows(IllegalStateException.class, () -> linker.linkSubscriptionsIn(new WrongReceiveEventSubscriber()));
	}

	@Test
	void rejectsOutgoingContractAndStageMismatches() {
		PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
		assertThrows(IllegalStateException.class, () -> linker.linkSubscriptionsIn(new MutableObserverSubscriber()));
		assertThrows(IllegalStateException.class, () -> linker.linkSubscriptionsIn(new ImmutableProcessorSubscriber()));
	}

	@Test
	void rejectsMutationByAnOutgoingImmutableObserver() {
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(new MutatingObserverSubscriber());
		PacketSendEvent event = new PacketSendEvent(user(true), keepAlive(0));
		assertThrows(UnsupportedOperationException.class, () -> PacketEventBus.dispatch(event));
	}

	@Test
	void unregistersOnlyTheExactSubscriberAndAllowsRelinkingWithoutDuplicates() {
		PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
		LifecycleSubscriber first = new LifecycleSubscriber();
		LifecycleSubscriber second = new LifecycleSubscriber();
		assertEquals(first, second);
		linker.linkSubscriptionsIn(first);
		linker.linkSubscriptionsIn(first);
		linker.linkSubscriptionsIn(second);
		dispatchBothDirections();
		assertEquals(2, first.calls);
		assertEquals(2, second.calls);

		linker.removeSubscriptionsOf(first);
		linker.removeSubscriptionsOf(first);
		dispatchBothDirections();
		assertEquals(2, first.calls);
		assertEquals(4, second.calls);

		linker.linkSubscriptionsIn(first);
		linker.linkSubscriptionsIn(first);
		dispatchBothDirections();
		assertEquals(4, first.calls);
		assertEquals(6, second.calls);
		linker.removeSubscriptionsOf(first);
		linker.removeSubscriptionsOf(second);
		assertTrue(subscriptions.get().isEmpty());
		assertTrue(sendSubscriptions.get().isEmpty());
	}

	@Test
	void disablesOnlySubscriptionsOwnedByThatLinker() {
		PacketPerfectSubscriptionLinker firstLinker = new PacketPerfectSubscriptionLinker();
		PacketPerfectSubscriptionLinker secondLinker = new PacketPerfectSubscriptionLinker();
		LifecycleSubscriber first = new LifecycleSubscriber();
		LifecycleSubscriber second = new LifecycleSubscriber();
		firstLinker.linkSubscriptionsIn(first);
		secondLinker.linkSubscriptionsIn(second);
		firstLinker.disable();
		firstLinker.disable();
		dispatchBothDirections();
		assertEquals(0, first.calls);
		assertEquals(2, second.calls);

		firstLinker.linkSubscriptionsIn(first);
		dispatchBothDirections();
		assertEquals(2, first.calls);
		assertEquals(4, second.calls);
		firstLinker.disable();
		secondLinker.disable();
		assertTrue(subscriptions.get().isEmpty());
		assertTrue(sendSubscriptions.get().isEmpty());
	}

	@Test
	void respectsRuntimeProcessorEnablement() {
		LifecycleSubscriber subscriber = new LifecycleSubscriber();
		PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
		linker.linkSubscriptionsIn(subscriber);
		dispatchBothDirections();
		subscriber.enabled = false;
		dispatchBothDirections();
		assertEquals(2, subscriber.calls);
		subscriber.enabled = true;
		linker.linkSubscriptionsIn(subscriber);
		dispatchBothDirections();
		assertEquals(4, subscriber.calls);
	}

	@Test
	void rollsBackPartialRegistrationWhenAMethodIsInvalid() {
		PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
		PartiallyInvalidSubscriber subscriber = new PartiallyInvalidSubscriber();
		for (int attempt = 0; attempt < 2; attempt++) {
			assertThrows(IllegalStateException.class, () -> linker.linkSubscriptionsIn(subscriber));
			assertTrue(subscriptions.get().isEmpty());
			assertTrue(sendSubscriptions.get().isEmpty());
		}
	}

	@Test
	void skipsSubscriptionsWithoutAPlayer() {
		LifecycleSubscriber subscriber = new LifecycleSubscriber();
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(subscriber);
		for (User user : new User[]{null, user(false)}) {
			PacketEventBus.dispatch(new PacketReceiveEvent(user, keepAliveResponse(0)));
			PacketEventBus.dispatch(new PacketSendEvent(user, keepAlive(0)));
		}
		assertEquals(0, subscriber.calls);
		dispatchBothDirections();
		assertEquals(2, subscriber.calls);
	}

	private static User user(boolean hasPlayer) {
		return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
			(proxy, method, arguments) -> method.getName().equals("hasPlayer") ? hasPlayer : null);
	}

	private static void dispatchBothDirections() {
		PacketEventBus.dispatch(new PacketReceiveEvent(user(true), keepAliveResponse(0)));
		PacketEventBus.dispatch(new PacketSendEvent(user(true), keepAlive(0)));
	}

	@Test
	void filtersAndInjectsTheCurrentStateInBothDirections() throws ReflectiveOperationException {
		var subscriber = new ConnectionStateSubscriber();
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(subscriber);
		var channel = new EmbeddedChannel();
		channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
		channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
		try (Binding binding = Binding.bind(channel)) {
			User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "hasPlayer" -> true;
					case "binding" -> binding;
					default -> null;
				});
			Field state = Binding.class.getDeclaredField("connectionState");
			state.setAccessible(true);
			for (ConnectionState current : List.of(CONFIGURATION, PLAY)) {
				state.set(binding, current);
				PacketEventBus.dispatch(new PacketReceiveEvent(user, keepAliveResponse(1)));
				PacketEventBus.dispatch(new PacketSendEvent(user, keepAlive(1)));
			}
			assertEquals(List.of(CONFIGURATION, PLAY), subscriber.received);
			assertEquals(List.of(CONFIGURATION), subscriber.sent);
		} finally {
			channel.finishAndReleaseAll();
		}
	}

	public static final class ConnectionStateSubscriber implements PacketEventSubscriber {
		private final List<ConnectionState> received = new ArrayList<>();
		private final List<ConnectionState> sent = new ArrayList<>();

		@OnReceive(state = {CONFIGURATION, PLAY})
		@OnSend(state = CONFIGURATION)
		public void onKeepAlive(KeepAlive packet, ConnectionState state, User user,
		                        Cancellable cancellation, PacketEvent event, Player player) {
			assertSame(packet, event.packet());
			assertSame(user, event.user());
			assertSame(user.player(), player);
			assertFalse(cancellation.isCancelled());
			(event instanceof PacketReceiveEvent ? received : sent).add(state);
		}
	}

	@Test
	void recordsInvokedPacketHandlersInTheCommandTimingRegistry() {
		LifecycleSubscriber subscriber = new LifecycleSubscriber();
		new PacketPerfectSubscriptionLinker().linkSubscriptionsIn(subscriber);
		Timing received = Timings.packetTimingOf(PacketType.Client.KEEP_ALIVE_IN);
		Timing sent = Timings.packetTimingOf(PacketType.Server.KEEP_ALIVE_OUT);
		Timing netty = Timings.lookupTimingByName("Exe/Netty");
		long nettyBefore = netty.recordedCalls();
		long receivedBefore = received.recordedCalls();
		long sentBefore = sent.recordedCalls();

		dispatchBothDirections();
		PacketEventBus.dispatch(new PacketReceiveEvent(user(false), keepAliveResponse(0)));
		subscriber.enabled = false;
		dispatchBothDirections();

		assertSame(received, Timings.lookupTimingByName("Packet/KeepAlive"));
		assertSame(sent, Timings.lookupTimingByName("Packet/Send/KeepAlive"));
		assertEquals(Timing.Type.PACKET, received.type());
		assertEquals(Timing.Type.PACKET, sent.type());
		assertEquals(receivedBefore + 1, received.recordedCalls());
		assertEquals(sentBefore + 1, sent.recordedCalls());
		assertEquals(nettyBefore + 2, netty.recordedCalls());
		assertTrue(received.totalDurationNanos() > 0 && sent.totalDurationNanos() > 0);
	}

	public static final class LifecycleSubscriber implements EventProcessor {
		private boolean enabled = true;
		private int calls;

		@OnReceive
		@OnSend
		public void onPacket(Packet packet) {
			calls++;
		}

		@Override
		public boolean shouldProcessEvents() {
			return enabled;
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof LifecycleSubscriber;
		}

		@Override
		public int hashCode() {
			return 0;
		}
	}

	public static final class PartiallyInvalidSubscriber implements PacketEventSubscriber {
		@OnReceive
		@OnSend
		public void onPacket(KeepAlive packet, PacketReceiveEvent event) {
		}
	}

	public static final class KeepAliveSubscriber implements PacketEventSubscriber {
		private final List<KeepAlive> received = new ArrayList<>();

		@OnSend
		public void onKeepAlive(KeepAlive packet) {
			received.add(packet);
		}
	}

	public static final class SendContractSubscriber implements PacketEventSubscriber {
		private final List<Packet> received = new ArrayList<>();

		@OnSend
		public void onPacket(Packet packet) {
			received.add(packet);
		}
	}

	public static final class OrderedSendSubscriber implements PacketEventSubscriber {
		private final List<String> calls = new ArrayList<>();

		@OnSend(stage = ListenerStage.BEFORE, priority = ListenerPriority.LAST)
		public void before(KeepAlive packet) {
			calls.add("before:" + packet.id());
		}

		@OnSend(priority = ListenerPriority.FIRST)
		public void first(MutableKeepAlive packet) {
			calls.add("first:" + packet.id());
			packet.setId(1);
		}

		@OnSend(priority = ListenerPriority.LAST)
		public void last(MutableKeepAlive packet) {
			calls.add("last:" + packet.id());
			packet.setId(2);
		}

		@OnSend(priority = ListenerPriority.FIRST)
		public void after(KeepAlive packet) {
			calls.add("after:" + packet.id());
		}
	}

	public static final class SendArgumentsSubscriber implements PacketEventSubscriber {
		private PacketSendEvent event;
		private Cancellable cancellable;
		private User user;
		private Player player;
		private KeepAlive packet;
		private final PingWirePacket before = new PingWirePacket(1);
		private final PingWirePacket after = new PingWirePacket(2);

		@OnSend
		public void onKeepAlive(PacketSendEvent event, Cancellable cancellable, User user, Player player, KeepAlive packet) {
			this.event = event;
			this.cancellable = cancellable;
			this.user = user;
			this.player = player;
			this.packet = packet;
			cancellable.setCancelled(true);
			event.addSendBefore(before);
			event.addSendAfter(after);
		}
	}

	public static final class ReplacementSubscriber implements PacketEventSubscriber {
		private final Packet replacement = keepAlive(42);

		@OnSend
		public void onKeepAlive(MutableKeepAlive packet, PacketSendEvent event) {
			event.setPacket(replacement);
		}
	}

	public static final class ConflictingStagesSubscriber implements PacketEventSubscriber {
		@OnReceive(stage = ListenerStage.BEFORE)
		public void before(Cancellable cancellation, KeepAlive packet) {}

		@OnReceive
		@OnSend(stage = ListenerStage.AFTER)
		public void after(Cancellable cancellation, KeepAlive packet) {}
	}

	public static final class CancellationSubscriber implements PacketEventSubscriber {
		private final List<String> calls = new ArrayList<>();
		private boolean restore;

		@OnReceive(stage = ListenerStage.BEFORE)
		@OnSend(stage = ListenerStage.BEFORE)
		public void before(KeepAlive packet, PacketEvent event) {
			assertFalse(event instanceof Cancellable);
			calls.add("before");
		}

		@OnReceive(priority = ListenerPriority.FIRST)
		@OnSend(priority = ListenerPriority.FIRST)
		public void edit(MutableKeepAlive packet, PacketEvent event) {
			assertFalse(event instanceof Cancellable);
			calls.add("edit");
		}

		@OnReceive(priority = ListenerPriority.EARLY)
		@OnSend(priority = ListenerPriority.EARLY)
		public void cancel(KeepAlive packet, Cancellable cancellation) {
			cancellation.setCancelled(true);
			calls.add("cancel");
		}

		@OnReceive
		@OnSend
		public void automatic(MutableKeepAlive packet) {
			fail("AUTOMATIC delivered a cancelled packet");
		}

		@OnReceive(cancellationPolicy = DONT_RECEIVE_CANCELLED)
		@OnSend(cancellationPolicy = DONT_RECEIVE_CANCELLED)
		public void skip(KeepAlive packet, Cancellable cancellation) {
			fail("DONT_RECEIVE_CANCELLED delivered a cancelled packet");
		}

		@OnReceive(stage = ListenerStage.MUTABLE, priority = ListenerPriority.LAST, cancellationPolicy = RECEIVE_CANCELLED)
		@OnSend(stage = ListenerStage.MUTABLE, priority = ListenerPriority.LAST, cancellationPolicy = RECEIVE_CANCELLED)
		public void restore(KeepAlive packet, Cancellable cancellation) {
			assertTrue(cancellation.isCancelled());
			if (restore) cancellation.setCancelled(false);
			calls.add("restore");
		}

		@OnReceive(stage = ListenerStage.AFTER, cancellationPolicy = RECEIVE_CANCELLED)
		@OnSend(stage = ListenerStage.AFTER, cancellationPolicy = RECEIVE_CANCELLED)
		public void after(KeepAlive packet, PacketEvent event) {
			assertFalse(event.isCancelled());
			assertFalse(event instanceof Cancellable);
			calls.add("after");
		}
	}

	public static final class WrongSendEventSubscriber implements PacketEventSubscriber {
		@OnSend
		public void onPacket(KeepAlive packet, PacketReceiveEvent event) {
		}
	}

	public static final class WrongReceiveEventSubscriber implements PacketEventSubscriber {
		@OnReceive
		public void onPacket(KeepAlive packet, PacketSendEvent event) {
		}
	}

	public static final class MutableObserverSubscriber implements PacketEventSubscriber {
		@OnSend(stage = ListenerStage.AFTER)
		public void onPacket(MutableKeepAlive packet) {
		}
	}

	public static final class ImmutableProcessorSubscriber implements PacketEventSubscriber {
		@OnSend(stage = ListenerStage.MUTABLE)
		public void onPacket(KeepAlive packet) {
		}
	}

	public static final class MutatingObserverSubscriber implements PacketEventSubscriber {
		@OnSend
		public void onPacket(KeepAlive packet) {
			((MutableKeepAlive) packet).setId(42);
		}
	}

	public static final class InputSubscriber implements PacketEventSubscriber {
		private final List<PlayerInputPacket> received = new ArrayList<>();

		@OnReceive
		public void onInput(User user, PlayerInputPacket input) {
			received.add(input);
		}
	}

	public static final class ContractSubscriber implements PacketEventSubscriber {
		private final List<Packet> received = new ArrayList<>();

		@OnReceive
		public void onPacket(Packet packet) {
			received.add(packet);
		}
	}
}
