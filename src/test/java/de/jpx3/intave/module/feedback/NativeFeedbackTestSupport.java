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

package de.jpx3.intave.module.feedback;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.accessbackend.AccessEventDispatcher;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckService;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.CorrectionProcessor;
import de.jpx3.intave.module.feedback.analysis.FeedbackEvent;
import de.jpx3.intave.module.feedback.analysis.FeedbackPosition;
import de.jpx3.intave.module.feedback.analysis.FeedbackStatus;
import de.jpx3.intave.module.feedback.analysis.FeedbackTransport;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.test.PhysicsTestRecorder;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.CookieRequestPacket;
import de.jpx3.intave.packet.contract.immutable.KeepAliveOutPacket;
import de.jpx3.intave.packet.contract.immutable.PingPacket;
import de.jpx3.intave.packet.contract.immutable.ResourcePackPushPacket;
import de.jpx3.intave.packet.contract.immutable.ResourcePackStatusPacket;
import de.jpx3.intave.packet.contract.immutable.WindowTransaction;
import de.jpx3.intave.packet.contract.mutable.MutableKeepAliveInPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.PongWirePacket;
import de.jpx3.intave.packet.wire.connection.ResourcePackStatusWirePacket;
import de.jpx3.intave.packet.wire.cookie.CookieResponseWirePacket;
import de.jpx3.intave.packet.wire.window.TransactionAckWirePacket;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class NativeFeedbackTestSupport implements AutoCloseable {
	public final AccessEventDispatcher events = new AccessEventDispatcher();
	public final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
	final FeedbackSender sender;
	private final Field version;
	private final MinecraftVersion previousVersion;
	private final Map<Class<? extends Module>, Module> modules;
	private final Map<Class<? extends Module>, Module> savedModules;
	private Field pluginSingleton;
	private IntavePlugin previousPlugin;
	private Field server;
	private Server previousServer;

	@SuppressWarnings("unchecked")
	public NativeFeedbackTestSupport() throws ReflectiveOperationException {
		version = MinecraftVersion.class.getDeclaredField("currentVersion");
		version.setAccessible(true);
		previousVersion = (MinecraftVersion) version.get(null);
		MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
		Field poolField = Modules.class.getDeclaredField("pool");
		poolField.setAccessible(true);
		Object pool = poolField.get(null);
		Field mappings = pool.getClass().getDeclaredField("moduleClassMappings");
		mappings.setAccessible(true);
		modules = (Map<Class<? extends Module>, Module>) mappings.get(pool);
		savedModules = new HashMap<>(modules);
		register(events);
		modules.put(PhysicsTestRecorder.class, new PhysicsTestRecorder());
		register(new CorrectionProcessor(message -> {}));
		FeedbackReceiver receiver = (FeedbackReceiver) ReflectionFactory.getReflectionFactory()
			.newConstructorForSerialization(FeedbackReceiver.class, Object.class.getConstructor()).newInstance();
		linker.linkSubscriptionsIn(receiver);
		sender = new FeedbackSender();
		modules.put(FeedbackSender.class, sender);
	}

	public static void assertFeedbackType(int protocol, PacketType actual, boolean inBundle) {
		if (protocol >= 766) {
			assertTrue(actual == PacketType.Server.PING || actual == PacketType.Server.COOKIE_REQUEST
					|| actual == PacketType.Server.RESOURCE_PACK_PUSH,
				() -> "Expected PING, COOKIE_REQUEST, or RESOURCE_PACK_PUSH for protocol " + protocol + ", got " + actual);
		} else if (protocol >= 765) {
			assertTrue(actual == PacketType.Server.PING || actual == PacketType.Server.RESOURCE_PACK_PUSH,
				() -> "Expected PING or RESOURCE_PACK_PUSH for protocol " + protocol + ", got " + actual);
		} else {
			assertEquals(protocol >= 755 ? PacketType.Server.PING : PacketType.Server.TRANSACTION_OUT, actual);
		}
	}

	public static PacketReceiveEvent acknowledgement(User user, Packet packet) {
		if (packet.type() == PacketType.Server.PING) {
			return new PacketReceiveEvent(user, new PongWirePacket(((PingPacket) packet).id()));
		}
		if (packet.type() == PacketType.Server.COOKIE_REQUEST) {
			return new PacketReceiveEvent(user, new CookieResponseWirePacket(((CookieRequestPacket) packet).key(), null));
		}
		if (packet.type() == PacketType.Server.RESOURCE_PACK_PUSH) {
			return new PacketReceiveEvent(user, ResourcePackStatusWirePacket.of(
				((ResourcePackPushPacket) packet).id(), ResourcePackStatusPacket.INVALID_URL));
		}
		if (packet.type() == PacketType.Server.KEEP_ALIVE_OUT) {
			MutableKeepAliveInPacket keepAlive = WirePackets.createPlayPacket(PacketType.Client.KEEP_ALIVE_IN, user.protocolVersion());
			keepAlive.setId(((KeepAliveOutPacket) packet).id());
			return new PacketReceiveEvent(user, keepAlive);
		}
		assertEquals(PacketType.Server.TRANSACTION_OUT, packet.type());
		return new PacketReceiveEvent(user,
			new TransactionAckWirePacket(0, ((WindowTransaction) packet).actionNumber(), true));
	}

	public static void recordLatency(User user, long millis) {
		var connection = user.meta().connection();
		long sequence = connection.transactionNumCounter++;
		var context = new FeedbackEvent(sequence, sequence, 0, FeedbackTransport.PING, FeedbackPosition.STANDALONE, null, 0);
		connection.feedback().resolved(context, FeedbackStatus.ACKNOWLEDGED, millis * 1_000_000L, 0);
	}

	public static void acknowledgeNextFeedback(User user) {
		var reply = queueAcknowledgement(user, () -> {});
		PacketEventBus.dispatch(reply);
		assertTrue(reply.isCancelled());
	}

	public static PacketReceiveEvent queueAcknowledgement(User user, Runnable acknowledged) {
		var event = new PacketSendEvent(user,
			WirePackets.createPlayPacket(PacketType.Server.UPDATE_HEALTH, user.protocolVersion()));
		Modules.feedback().synchronize(user, event, acknowledged::run);
		return acknowledgement(user, event.sendAfter().get(0));
	}

	public void register(Module module) {
		modules.put(module.getClass(), module);
	}

	public void registerCheck(Check check) throws ReflectiveOperationException {
		if (pluginSingleton == null) {
			var plugin = (IntavePlugin) ReflectionFactory.getReflectionFactory()
				.newConstructorForSerialization(IntavePlugin.class, Object.class.getConstructor()).newInstance();
			var service = IntavePlugin.class.getDeclaredField("checkService");
			service.setAccessible(true);
			service.set(plugin, new CheckService(plugin));
			previousPlugin = IntavePlugin.singletonInstance();
			pluginSingleton = IntavePlugin.class.getDeclaredField("singletonInstance");
			pluginSingleton.setAccessible(true);
			pluginSingleton.set(null, plugin);
		}
		IntavePlugin.singletonInstance().checks().checks().add(check);
	}

	public List<UUID> captureReports() throws ReflectiveOperationException {
		register(new ViolationProcessor());
		var reports = new ArrayList<UUID>();
		// The real violation processor looks up each reported player once before its offline exit.
		previousServer = Bukkit.getServer();
		server = Bukkit.class.getDeclaredField("server");
		server.setAccessible(true);
		server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
			(proxy, method, args) -> {
				if (method.getName().equals("getWorlds")) {
					return List.of(FakeWorldFactory.createWorld((m, a) -> null));
				}
				if (method.getName().equals("getPlayer") && args[0] instanceof UUID id) {
					reports.add(id);
				}
				return null;
			}));
		return reports;
	}

	@Override
	public void close() throws IllegalAccessException {
		if (server != null) server.set(null, previousServer);
		if (pluginSingleton != null) pluginSingleton.set(null, previousPlugin);
		linker.disable();
		events.disable();
		modules.clear();
		modules.putAll(savedModules);
		version.set(null, previousVersion);
	}
}
