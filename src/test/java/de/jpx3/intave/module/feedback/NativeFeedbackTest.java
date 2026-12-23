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

import com.viaversion.nbt.tag.StringTag;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.command.stages.BaseStage;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.debug.DebugBoxRenderer;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.InventoryTracker;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.contract.mutable.MutableClientCommandPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableExplosionPacket;
import de.jpx3.intave.packet.contract.mutable.MutableKeepAliveInPacket;
import de.jpx3.intave.packet.contract.mutable.MutableWindowCloseInPacket;
import de.jpx3.intave.packet.contract.mutable.MutableWindowCloseOutPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.event.PacketSubscription;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.HandshakeWirePacket;
import de.jpx3.intave.packet.wire.connection.PongWirePacket;
import de.jpx3.intave.packet.wire.connection.ResourcePackStatusWirePacket;
import de.jpx3.intave.packet.wire.cookie.CookieResponseWirePacket;
import de.jpx3.intave.packet.wire.window.TransactionWirePacket;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.ClientCommand;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.InventoryMetadata;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static de.jpx3.intave.module.feedback.NativeFeedbackTestSupport.acknowledgement;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.*;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_16_4;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_17;
import static org.junit.jupiter.api.Assertions.*;

class NativeFeedbackTest {

	@Test
	void simulatedLossAppliesToOneConnectionForStandaloneAndBundledFeedback() throws Exception {
		try (NativeFeedbackTestSupport feedback = new NativeFeedbackTestSupport()) {
			feedback.linker.linkSubscriptionsIn(feedback.sender);
			for (int protocol : new int[]{5, 47, 762, 766}) {
				EmbeddedChannel channel = new EmbeddedChannel();
				channel.pipeline().addLast("via-decoder", new ChannelInboundHandlerAdapter());
				channel.pipeline().addLast("via-encoder", new ChannelOutboundHandlerAdapter());
				try (Binding binding = Binding.bind(channel)) {
					User fallback = UserFactory.createFallback();
					List<String> messages = new ArrayList<>();
					User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
						(proxy, method, args) -> {
							switch (method.getName()) {
								case "hasPlayer": return true;
								case "binding": return binding;
								case "protocolVersion": return protocol;
								case "sendTranslatedMessage", "translation", "language": return InvocationHandler.invokeDefault(proxy, method, args);
								case "sendMessage": messages.add((String) args[0]); return null;
								default: return method.invoke(fallback, args);
							}
						});
					for (Map.Entry<String, Object> entry : Map.<String, Object>of(
						"user", user, "protocolVersion", protocol, "connectionState", ConnectionState.PLAY).entrySet()) {
						Field field = Binding.class.getDeclaredField(entry.getKey());
						field.setAccessible(true);
						field.set(binding, entry.getValue());
					}

					feedback.sender.simulateNoFeedback(user);
					feedback.sender.synchronize(user, () -> fail("Suppressed feedback was acknowledged"));
					assertNull(channel.readOutbound());
					assertEquals(1, user.meta().connection().feedbackQueue().size());

					PacketSendEvent parent = new PacketSendEvent(user, keepAlive(42));
					feedback.sender.doubleSynchronize(user, parent, () -> {}, () -> {});
					List<Packet> sent = PacketEventBus.dispatch(parent);
					assertEquals(1, sent.size());
					assertEquals(PacketType.Server.KEEP_ALIVE_OUT, sent.get(0).type());
					Packet request = parent.sendBefore().get(0);
					assertFeedbackType(protocol, request.type(), true);
					Packet unrelated = protocol <= 47 ? TransactionWirePacket.responsePrompting(Short.MAX_VALUE)
						: WirePackets.createPlayPacket((PacketType.Server) request.type(), protocol);
					assertEquals(1, PacketEventBus.dispatch(new PacketSendEvent(user, unrelated)).size());
					User otherFallback = UserFactory.createFallback();
					User other = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
						(proxy, method, args) -> switch (method.getName()) {
							case "hasPlayer" -> true;
							case "binding" -> binding;
							case "protocolVersion" -> protocol;
							default -> method.invoke(otherFallback, args);
						});
					assertEquals(1, PacketEventBus.dispatch(new PacketSendEvent(other, request)).size());

					user.meta().connection().simulatedFeedbackLossUntilNanos = System.nanoTime() - 1;
					feedback.sender.synchronize(user, () -> {});
					ByteBuf resumed = channel.readOutbound();
					assertNotNull(resumed);
					resumed.release();
					assertEquals(0, user.meta().connection().simulatedFeedbackLossUntilNanos);
					assertEquals(2, messages.size());
				} finally {
					channel.finishAndReleaseAll();
				}
			}
		}
	}

	@Test
	void nativeFeedbackSynchronizesPacketsAndConsumesOnlyItsOwnAcknowledgements() throws Exception {
		try (NativeFeedbackTestSupport feedback = new NativeFeedbackTestSupport()) {
			feedback.register(new DebugBoxRenderer());
			PacketPerfectSubscriptionLinker linker = feedback.linker;
			FeedbackSender sender = feedback.sender;
			for (int protocol : new int[]{5, 47, 755, 761, 762, 764, 765, 766, 767, 768, 773, 776, 777}) {
				UUID uuid = UUID.randomUUID();
				Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class}, (proxy, method, args) -> {
					if (method.getName().equals("getUniqueId")) return uuid;
					if (method.getName().equals("getEntityId")) return 1;
					if (method.getName().equals("getName")) return "Native feedback test";
					return null;
				});
				User fallback = UserFactory.createFallback();
				Set<MessageChannel> channels = EnumSet.noneOf(MessageChannel.class);
				List<String> messages = new ArrayList<>();
				AtomicReference<BlockCacheEntry> occupiedBlock = new AtomicReference<>(BlockCacheEntry.empty());
				AtomicReference<Binding> connection = new AtomicReference<>();
				BlockCache cache = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(), new Class<?>[]{BlockCache.class},
					(proxy, method, args) -> method.getName().equals("peekStateAt") ? occupiedBlock.get() : method.invoke(fallback.blockCache(), args));
				User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class}, (proxy, method, args) -> {
					switch (method.getName()) {
						case "player": return player;
						case "hasPlayer": return true;
						case "protocolVersion": return protocol;
						case "binding":
							if (connection.get() == null) throw new IllegalStateException("No wire connection");
							return connection.get();
						case "blockCache": return cache;
						case "receives": return channels.contains(args[0]);
						case "toggleReceive":
							MessageChannel channel = (MessageChannel) args[0];
							if (!channels.remove(channel)) channels.add(channel);
							return null;
						case "sendTranslatedMessage", "translation", "language": return InvocationHandler.invokeDefault(proxy, method, args);
						case "sendMessage": messages.add((String) args[0]); return null;
						default: return method.invoke(fallback, args);
					}
				});
				UserRepository.manuallyRegisterUser(player, user);
				try {
					if (protocol == 762) {
						verifyFeedbackInServerBundle(sender, user, false);
						verifyFeedbackInServerBundle(sender, user, true);
					}
					verifyInventoryPackets(user, linker, occupiedBlock);
					assertTrue(messages.isEmpty());
					if (protocol == 777) {
						BaseStage.singletonInstance().debug(user, BaseStage.DebugType.INVENTORY);
						assertTrue(user.receives(MessageChannel.DEBUG_INVENTORY));
						assertEquals(1, messages.size(), "Enabling inventory debug sends only the toggle confirmation");
						messages.clear();
						verifyInventoryDebugSlotUpdate(user, linker, messages, true);
						verifyInventoryPackets(user, linker, occupiedBlock);
						var plain = messages.stream().map(ChatColor::stripColor).toList();
						assertTrue(plain.stream().anyMatch(s -> s.contains("Open pending | window 0 | tracked closed")));
						assertTrue(plain.stream().anyMatch(s -> s.contains("Open confirmed | window 0 | tracked open")));
						assertTrue(plain.stream().anyMatch(s -> s.contains("ignored in nether portal | tracked closed")));
						assertTrue(plain.stream().anyMatch(s -> s.contains("Beacon window 1 | open tracking skipped | tracked open | click check paused")));
						assertTrue(plain.stream().anyMatch(s -> s.contains("Close confirmed | window 1")));
						assertEquals(1, plain.stream().filter(s -> s.contains("Inventory › Respawn confirmed | window closed")).count());
						BaseStage.singletonInstance().debug(user, BaseStage.DebugType.INVENTORY);
						assertFalse(user.receives(MessageChannel.DEBUG_INVENTORY));
						messages.clear();
						verifyInventoryDebugSlotUpdate(user, linker, messages, false);
						verifyInventoryPackets(user, linker, occupiedBlock);
						assertTrue(messages.isEmpty());
					}
					List<String> callbacks = new ArrayList<>();
					PacketSendEvent event = new PacketSendEvent(user, entityVelocity(1, new Motion()));
					sender.doubleSynchronize(user, event, () -> callbacks.add("before"), () -> callbacks.add("after"));
					List<Packet> batch = dispatchFeedbackGroup(event);
					assertEquals(3, batch.size());
					assertEquals(PacketType.Server.ENTITY_VELOCITY, batch.get(1).type());
					assertEquals(2, user.meta().connection().feedbackQueue().size());
					assertTrue(callbacks.isEmpty());
					for (int index : new int[]{0, 2}) {
						PacketReceiveEvent acknowledgement = acknowledgement(user, batch.get(index));
						PacketEventBus.dispatch(acknowledgement);
						assertTrue(acknowledgement.isCancelled(), "Native acknowledgement must not reach ViaVersion/server");
						assertEquals(index == 0 ? List.of("before") : List.of("before", "after"), callbacks);
					}
					assertEquals(0, user.meta().connection().feedbackQueue().size());
					MovementDispatcher dispatcher = new MovementDispatcher();
					linker.linkSubscriptionsIn(dispatcher);
					try {
						MutableEntityVelocityPacket velocity = WirePackets.createPlayPacket(PacketType.Server.ENTITY_VELOCITY, protocol);
						velocity.setEntityId(1);
						velocity.setMotion(new Motion(0.125, 0.25, -0.5));
						verifyMotionFeedback(user, velocity);
						MutableExplosionPacket explosion = WirePackets.createPlayPacket(PacketType.Server.EXPLOSION, protocol);
						explosion.setDefaultEffects(protocol);
						explosion.setMotion(new Motion(0, -1, 0));
						verifyMotionFeedback(user, explosion);
						for (boolean nativeSend : new boolean[]{false, true}) {
							verifyWireMotion(user, velocity, nativeSend, connection);
							verifyWireMotion(user, explosion, nativeSend, connection);
						}
						if (protocol >= 768) {
							explosion.setMotion(null);
							assertEquals(1, PacketEventBus.dispatch(new PacketSendEvent(user,
								explosion)).size());
							assertEquals(0, user.meta().movement().pendingVelocityPackets.get());
						}
					} finally {
						linker.removeSubscriptionsOf(dispatcher);
					}
					PacketReceiveEvent unrelated = new PacketReceiveEvent(user, new PongWirePacket(0x10000 | 1234));
					PacketEventBus.dispatch(unrelated);
					assertFalse(unrelated.isCancelled());
					assertEquals(0, user.meta().connection().feedbackQueue().size());
				} finally {
					UserRepository.unregisterUser(player);
				}
			}
		}
	}

	private static void verifyInventoryDebugSlotUpdate(User user, PacketPerfectSubscriptionLinker linker, List<String> messages, boolean enabled) {
		InventoryTracker tracker = new InventoryTracker();
		linker.linkSubscriptionsIn(tracker);
		try {
			int protocol = user.protocolVersion();
			var type = PacketType.Server.SET_PLAYER_INVENTORY;
			Packet packet = roundTrip(PacketDirection.CLIENTBOUND, type, protocol, out -> {
				ByteBufStreamCodecs.VARINT.encode(out, 38);
				ItemStack.codecFor(protocol).encode(out, new ItemStack(MinecraftKey.withDefaultNamespace("elytra"), 1, protocol));
			});
			var sent = PacketEventBus.dispatch(new PacketSendEvent(user, packet));
			assertTrue(messages.isEmpty());
			PacketEventBus.dispatch(acknowledgement(user, sent.get(1)));
			assertTrue(user.meta().inventory().hasUsableGlider());
			assertEquals(enabled ? 1 : 0, messages.size());
			if (enabled) {
				assertTrue(ChatColor.stripColor(messages.get(0)).endsWith("Inventory › Player slot sync | Chest #38 → elytra"));
			}
			InventoryMetadata hotbar = new InventoryMetadata(null, user);
			hotbar.setHeldItemSlot(1);
			assertEquals(enabled ? 2 : 0, messages.size());
			if (enabled) assertTrue(ChatColor.stripColor(messages.get(1)).endsWith("Inventory › Selected hotbar #1"));
		} finally {
			linker.removeSubscriptionsOf(tracker);
		}
	}

	private static void verifyInventoryPackets(User user, PacketPerfectSubscriptionLinker linker, AtomicReference<BlockCacheEntry> occupiedBlock) {
		InventoryTracker tracker = new InventoryTracker();
		linker.linkSubscriptionsIn(tracker);
		try {
			verifyClientCommands(user, occupiedBlock);
			verifyInventoryOpenPackets(user, occupiedBlock);
			RespawnPacket respawn = WirePackets.createPlayPacket(PacketType.Server.RESPAWN, user.protocolVersion());
			user.meta().inventory().updateInventoryOpenState(true);
			PacketSendEvent cancelledRespawn = new PacketSendEvent(user, respawn, true);
			assertTrue(PacketEventBus.dispatch(cancelledRespawn).isEmpty());
			assertTrue(user.meta().inventory().inventoryOpen());
			assertEquals(0, user.meta().connection().feedbackQueue().size());

			OpenScreenPacket open = WirePackets.createPlayPacket(PacketType.Server.OPEN_WINDOW, user.protocolVersion());
			List<Packet> sentOpen = PacketEventBus.dispatch(new PacketSendEvent(user, open));
			List<Packet> sentRespawn = PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
			assertEquals(2, sentRespawn.size());
			assertSame(respawn, sentRespawn.get(0));
			assertFeedbackType(user.protocolVersion(), sentRespawn.get(1).type(), true);
			assertTrue(user.meta().inventory().inventoryOpen(), "Sending respawn must leave the inventory open");
			PacketEventBus.dispatch(acknowledgement(user, sentOpen.get(1)));
			assertTrue(user.meta().inventory().inventoryOpen(), "Acknowledging the earlier open must leave the inventory open");
			PacketEventBus.dispatch(acknowledgement(user, sentRespawn.get(1)));
			assertFalse(user.meta().inventory().inventoryOpen(), "Respawn feedback must close the inventory");
			assertEquals(0, user.meta().connection().feedbackQueue().size());

			MutableWindowCloseInPacket receivedClose = WirePackets.createPlayPacket(PacketType.Client.CLOSE_WINDOW, user.protocolVersion());
			var pendingOpen = PacketEventBus.dispatch(new PacketSendEvent(user, open));
			receivedClose.setContainerId(open.containerId());
			PacketEventBus.dispatch(new PacketReceiveEvent(user, receivedClose));
			PacketEventBus.dispatch(acknowledgement(user, pendingOpen.get(1)));
			assertFalse(user.meta().inventory().inventoryOpen(), "Late open feedback must respect the client's close");

			receivedClose.setContainerId(1);
			for (boolean cancelled : new boolean[]{false, true}) {
				user.meta().inventory().updateInventoryOpenState(true);
				PacketReceiveEvent received = new PacketReceiveEvent(user, receivedClose, cancelled);
				PacketEventBus.dispatch(received);
				assertFalse(user.meta().inventory().inventoryOpen(), "Client close must update inventory immediately, even when cancelled");
				assertEquals(cancelled, received.isCancelled());
				assertEquals(0, user.meta().connection().feedbackQueue().size(), "Client close must not request feedback");
			}

			MutableWindowCloseOutPacket close = WirePackets.createPlayPacket(PacketType.Server.CLOSE_WINDOW, user.protocolVersion());
			close.setContainerId(1);
			user.meta().inventory().updateInventoryOpenState(true);
			PacketSendEvent cancelled = new PacketSendEvent(user, close, true);
			assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
			assertEquals(0, user.meta().connection().feedbackQueue().size());
			assertTrue(user.meta().inventory().inventoryOpen());

			List<Packet> sent = PacketEventBus.dispatch(new PacketSendEvent(user, close));
			assertEquals(2, sent.size());
			assertEquals(PacketType.Server.CLOSE_WINDOW, sent.get(0).type());
			assertSame(close, sent.get(0));
			assertFeedbackType(user.protocolVersion(), sent.get(1).type(), true);
			assertEquals(1, user.meta().connection().feedbackQueue().size());
			assertTrue(user.meta().inventory().inventoryOpen(), "Inventory must stay open until feedback is acknowledged");
			PacketReceiveEvent acknowledgement = acknowledgement(user, sent.get(1));
			PacketEventBus.dispatch(acknowledgement);
			assertTrue(acknowledgement.isCancelled());
			assertFalse(user.meta().inventory().inventoryOpen());
			assertEquals(0, user.meta().connection().feedbackQueue().size());
		} finally {
			linker.removeSubscriptionsOf(tracker);
		}
	}

	private static void verifyClientCommands(User user, AtomicReference<BlockCacheEntry> occupiedBlock) {
		int protocol = user.protocolVersion();
		MutableClientCommandPacket packet = WirePackets.createPlayPacket(PacketType.Client.CLIENT_COMMAND, protocol);
		InventoryMetadata inventory = user.meta().inventory();
		inventory.updateInventoryOpenState(false);
		for (ClientCommand command : ClientCommand.values()) {
			if (command == ClientCommand.OPEN_INVENTORY || (command == ClientCommand.REQUEST_GAMERULE_VALUES && protocol < 775)) continue;
			packet.setCommand(command);
			PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
			assertFalse(inventory.inventoryOpen(), command + " in " + protocol);
		}
		if (protocol < 335) {
			packet.setCommand(ClientCommand.OPEN_INVENTORY);
			occupiedBlock.set(new BlockCacheEntry(BlockShapes.emptyShape(), BlockShapes.emptyShape(), BlockTypeAccess.NETHER_PORTAL, 0));
			PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
			assertFalse(inventory.inventoryOpen(), "Opening inside a nether portal is ignored");
			if (protocol == 47) {
				// 1.8.9 BlockPortal ignores passengers. E still sends OPEN_INVENTORY in a minecart.
				var cart = new Entity(10, new EntityTypeData("Minecart", HitboxSize.of(0.98F, 0.7F), 1, false, 0), false);
				user.meta().movement().restoreRecordedVehicle(cart);
				try {
					assertFalse(inventory.inventoryOpen());
					PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
					assertTrue(inventory.inventoryOpen(), "Minecart passenger can open inventory inside portal blocks");
					assertTrue(inventory.forceInventoryOnClickOpen);
				} finally {
					user.meta().movement().restoreRecordedVehicle(null);
				}
			}
			occupiedBlock.set(BlockCacheEntry.empty());
			for (boolean cancelled : new boolean[]{false, true}) {
				inventory.updateInventoryOpenState(false);
				PacketReceiveEvent event = new PacketReceiveEvent(user, packet, cancelled);
				PacketEventBus.dispatch(event);
				assertTrue(inventory.inventoryOpen(), "Client open must take effect immediately, even when cancelled");
				assertEquals(cancelled, event.isCancelled());
			}
		}
		assertEquals(0, user.meta().connection().feedbackQueue().size());
	}

	private static void verifyInventoryOpenPackets(User user, AtomicReference<BlockCacheEntry> occupiedBlock) {
		int protocol = user.protocolVersion();
		OpenScreenPacket ordinary = WirePackets.createPlayPacket(PacketType.Server.OPEN_WINDOW, protocol);
		OpenScreenPacket beacon = roundTrip(PacketDirection.CLIENTBOUND, PacketType.Server.OPEN_WINDOW, protocol, output -> {
			if (protocol == 5) {
				output.writeByte(1).writeByte(7);
				ByteBufStreamCodecs.VARINT_STRING.encode(output, "Custom");
				output.writeByte(1).writeBoolean(true);
			} else if (protocol < 477) {
				output.writeByte(1);
				ByteBufStreamCodecs.VARINT_STRING.encode(output, "minecraft:beacon");
				ByteBufStreamCodecs.VARINT_STRING.encode(output, "\"Custom\"");
				output.writeByte(1);
			} else {
				ByteBufStreamCodecs.VARINT.encode(output, 1);
				ByteBufStreamCodecs.VARINT.encode(output, protocol < 765 ? 8 : 9);
				if (protocol < 765) ByteBufStreamCodecs.VARINT_STRING.encode(output, "\"Custom\"");
				else ByteBufStreamCodecs.TRUSTED_TAG.encode(output, new StringTag("Custom"));
			}
		});
		InventoryMetadata inventory = user.meta().inventory();
		for (OpenScreenPacket packet : new OpenScreenPacket[]{ordinary, beacon}) {
			inventory.updateInventoryOpenState(false);
			inventory.forceInventoryOnClickOpen = packet.isBeaconMenu();
			PacketSendEvent cancelled = new PacketSendEvent(user, packet, true);
			assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
			assertEquals(packet.isBeaconMenu(), inventory.forceInventoryOnClickOpen);
			assertFalse(inventory.inventoryOpen());
			assertEquals(0, user.meta().connection().feedbackQueue().size());
		}
		inventory.updateInventoryOpenState(true);
		inventory.forceInventoryOnClickOpen = true;
		List<Packet> sentBeacon = PacketEventBus.dispatch(new PacketSendEvent(user, beacon));
		assertEquals(1, sentBeacon.size());
		assertSame(beacon, sentBeacon.get(0));
		assertEquals(0, user.meta().connection().feedbackQueue().size());
		assertFalse(inventory.forceInventoryOnClickOpen);
		assertTrue(inventory.inventoryOpen());

		BlockCacheEntry portal = new BlockCacheEntry(BlockShapes.emptyShape(), BlockShapes.emptyShape(), BlockTypeAccess.NETHER_PORTAL, 0);
		for (boolean inPortalAtAck : new boolean[]{true, false}) {
			inventory.updateInventoryOpenState(false);
			inventory.forceInventoryOnClickOpen = false;
			occupiedBlock.set(inPortalAtAck ? BlockCacheEntry.empty() : portal);
			List<Packet> sent = dispatchFeedbackGroup(new PacketSendEvent(user, ordinary));
			assertEquals(2, sent.size());
			assertSame(ordinary, sent.get(0));
			assertFeedbackType(protocol, sent.get(1).type(), true);
			assertEquals(1, user.meta().connection().feedbackQueue().size());
			assertTrue(inventory.forceInventoryOnClickOpen);
			assertFalse(inventory.inventoryOpen());
			occupiedBlock.set(inPortalAtAck ? portal : BlockCacheEntry.empty());
			PacketReceiveEvent ack = acknowledgement(user, sent.get(1));
			PacketEventBus.dispatch(ack);
			assertTrue(ack.isCancelled());
			assertEquals(0, user.meta().connection().feedbackQueue().size());
			assertEquals(!inPortalAtAck, inventory.inventoryOpen());
		}
	}

	private static void verifyFeedbackInServerBundle(FeedbackSender sender, User user, boolean doubleSync) throws Exception {
		int protocol = user.protocolVersion();
		PacketType.Server delimiter = PacketType.Server.BUNDLE_DELIMITER;
		PacketType.Server target = PacketType.Server.KEEP_ALIVE_OUT;
		PacketType.Server ping = PacketType.Server.PING;
		List<String> callbacks = new ArrayList<>();
		PacketSubscription listener = PacketSubscription.of(event -> {
			PacketSendEvent send = (PacketSendEvent) event;
			if (((KeepAlive) send.packet()).id() != 123456L) {
				return;
			}
			if (doubleSync) {
				sender.doubleSynchronize(send.user(), send, () -> callbacks.add("before"), () -> callbacks.add("after"));
			} else {
				sender.synchronize(send.user(), send, () -> callbacks.add("after"));
			}
		});
		EmbeddedChannel channel = new EmbeddedChannel();
		channel.pipeline().addLast("via-decoder", new ChannelInboundHandlerAdapter());
		channel.pipeline().addLast("via-encoder", new ChannelOutboundHandlerAdapter());
		PacketEventBus.addListener(listener, target);
		try (Binding binding = Binding.bind(channel)) {
			Field boundUser = Binding.class.getDeclaredField("user");
			boundUser.setAccessible(true);
			boundUser.set(binding, user);
			HandshakeWirePacket handshake = new HandshakeWirePacket(protocol, "localhost", 25565, ConnectionState.LOGIN);
			assertTrue(channel.writeInbound(encode(ConnectionState.HANDSHAKING, handshake, protocol)));
			channel.<ByteBuf>readInbound().release();
			ByteBuf loginSuccess = Unpooled.buffer();
			ByteBufStreamCodecs.VARINT.encode(loginSuccess, PacketTypeRegistries.clientbound().idOf(ConnectionState.LOGIN, PacketType.Server.SUCCESS, protocol));
			assertTrue(channel.writeOutbound(loginSuccess));
			channel.<ByteBuf>readOutbound().release();
			assertEquals(ConnectionState.PLAY, binding.connectionState());

			Packet boundary = WirePackets.createPlayPacket(delimiter, protocol);
			Packet payload = keepAlive(123456L);
			List<PacketType.Server> expectedPackets = doubleSync
				? List.of(delimiter, ping, target, ping, delimiter)
				: List.of(delimiter, target, ping, delimiter);
			List<String> expectedCallbacks = doubleSync ? List.of("before", "after") : List.of("after");
			for (boolean serverBundle : new boolean[]{true, false}) {
				if (serverBundle) {
					assertTrue(channel.writeOutbound(encode(ConnectionState.PLAY, boundary, protocol)));
				}
				assertTrue(channel.writeOutbound(encode(ConnectionState.PLAY, payload, protocol)));
				if (serverBundle) {
					assertTrue(channel.writeOutbound(encode(ConnectionState.PLAY, boundary, protocol)));
				}
				assertTrue(callbacks.isEmpty());
				assertEquals(expectedPackets, readAndAcknowledgeFeedback(channel, protocol),
					serverBundle ? "Within the server's bundle" : "After the server closed its bundle");
				assertEquals(expectedCallbacks, callbacks);
				callbacks.clear();
			}
		} finally {
			PacketEventBus.removeListener(listener);
			channel.finishAndReleaseAll();
		}
	}

	private static ByteBuf encode(ConnectionState state, Packet packet, int protocol) {
		ByteBuf bytes = Unpooled.buffer();
		WirePackets.encodePacket(state, packet, protocol, bytes);
		return bytes;
	}

	private static List<PacketType.Server> readAndAcknowledgeFeedback(EmbeddedChannel channel, int protocol) {
		List<PacketType.Server> types = new ArrayList<>();
		ByteBuf bytes;
		while ((bytes = channel.readOutbound()) != null) {
			try {
				int id = ByteBufStreamCodecs.VARINT.decode(bytes);
				PacketType.Server type = PacketTypeRegistries.clientbound().typeOf(ConnectionState.PLAY, id, protocol);
				types.add(type);
				if (type == PacketType.Server.PING) {
					Packet pong = new PongWirePacket(bytes.readInt());
					assertFalse(channel.writeInbound(encode(ConnectionState.PLAY, pong, protocol)));
				} else if (type == PacketType.Server.COOKIE_REQUEST) {
					Packet response = new CookieResponseWirePacket(MinecraftKey.STREAM_CODEC.decode(bytes), null);
					assertFalse(channel.writeInbound(encode(ConnectionState.PLAY, response, protocol)));
					types.set(types.size() - 1, PacketType.Server.PING);
				} else if (type == PacketType.Server.RESOURCE_PACK_PUSH) {
					Packet response = new ResourcePackStatusWirePacket(ByteBufStreamCodecs.UUID.decode(bytes), ResourcePackStatusPacket.INVALID_URL);
					assertFalse(channel.writeInbound(encode(ConnectionState.PLAY, response, protocol)));
					types.set(types.size() - 1, PacketType.Server.PING);
				} else if (type == PacketType.Server.KEEP_ALIVE_OUT) {
					long keepAliveId = bytes.readLong();
					if (keepAliveId != 123456L) {
						MutableKeepAliveInPacket response = WirePackets.createPlayPacket(PacketType.Client.KEEP_ALIVE_IN, protocol);
						response.setId(keepAliveId);
						assertFalse(channel.writeInbound(encode(ConnectionState.PLAY, response, protocol)));
						types.set(types.size() - 1, PacketType.Server.PING);
					}
				}
			} finally {
				bytes.release();
			}
		}
		return types;
	}

	private static List<Packet> dispatchFeedbackGroup(PacketSendEvent event) {
		int protocol = event.user().protocolVersion();
		BundleDelimiterPacket delimiter = protocol >= 762 ? WirePackets.createPlayPacket(PacketType.Server.BUNDLE_DELIMITER, protocol) : null;
		List<Packet> sent = PacketEventBus.dispatchSendPlan(event).outgoingPackets(delimiter, false);
		if (delimiter == null) {
			return sent;
		}
		assertEquals(PacketType.Server.BUNDLE_DELIMITER, sent.get(0).type());
		assertEquals(PacketType.Server.BUNDLE_DELIMITER, sent.get(sent.size() - 1).type());
		return sent.subList(1, sent.size() - 1);
	}

	private static void verifyMotionFeedback(User user, Packet packet) {
		PacketSendEvent cancelled = new PacketSendEvent(user, packet, true);
		assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
		assertEquals(0, user.meta().movement().pendingVelocityPackets.get());
		List<Packet> sent = PacketEventBus.dispatch(new PacketSendEvent(user, packet));
		assertEquals(3, sent.size());
		assertEquals(1, user.meta().movement().pendingVelocityPackets.get());
		assertEquals(2, user.meta().connection().feedbackQueue().size());
		PacketEventBus.dispatch(acknowledgement(user, sent.get(0)));
		assertEquals(1, user.meta().movement().pendingVelocityPackets.get());
		PacketEventBus.dispatch(acknowledgement(user, sent.get(2)));
		assertEquals(0, user.meta().movement().pendingVelocityPackets.get());
		assertEquals(0, user.meta().connection().feedbackQueue().size());
	}


	private static void verifyWireMotion(User user, Packet packet, boolean nativeSend, AtomicReference<Binding> connection) throws Exception {
		EmbeddedChannel channel = new EmbeddedChannel();
		channel.pipeline().addLast("via-decoder", new ChannelInboundHandlerAdapter());
		channel.pipeline().addLast("via-encoder", new ChannelOutboundHandlerAdapter());
		try (Binding binding = Binding.bind(channel)) {
			connection.set(binding);
			int protocol = user.protocolVersion();
			boolean bundled = protocol >= 762;
			boolean compare = bundled && packet.type() == PacketType.Server.ENTITY_VELOCITY;
			Map<String, Object> fields = new HashMap<>(Map.of("user", user,
				"protocolVersion", protocol, "connectionState", ConnectionState.PLAY));
			if (bundled) {
				var delimiter = PacketType.Server.BUNDLE_DELIMITER;
				fields.put("bundleDelimiterId", PacketTypeRegistries.clientbound().idOf(ConnectionState.PLAY, delimiter, protocol));
				fields.put("bundleDelimiter", WirePackets.createPlayPacket(delimiter, protocol));
			}
			for (Map.Entry<String, Object> entry : fields.entrySet()) {
				Field field = Binding.class.getDeclaredField(entry.getKey());
				field.setAccessible(true);
				field.set(binding, entry.getValue());
			}
			ByteBuf original = null;
			if (nativeSend) {
				assertTrue(binding.send(packet).isSuccess());
			} else {
				original = Unpooled.buffer();
				WirePackets.encodePacket(ConnectionState.PLAY, packet, user.protocolVersion(), original);
				assertTrue(channel.writeOutbound(original));
			}
			assertEquals(1, user.meta().movement().pendingVelocityPackets.get());
			assertEquals(compare ? 3 : 2, user.meta().connection().feedbackQueue().size());
			for (int index = compare ? -1 : 0; index < 3; index++) {
				if (bundled && index == 0) assertDelimiter(channel, protocol);
				ByteBuf output = channel.readOutbound();
				assertNotNull(output);
				try {
					Packet decoded = WirePackets.decodePacket(
						PacketDirection.CLIENTBOUND, ConnectionState.PLAY, user.protocolVersion(), output);
					if (index == 1) {
						if (original != null && packet.type() == PacketType.Server.ENTITY_VELOCITY) {
							assertEquals(original, output);
						}
						assertEquals(((MotionUpdate) packet).motion().motionY(), ((MotionUpdate) decoded).motion().motionY(), 0.001);
						continue;
					}
					if (compare) assertEquals(PacketType.Server.PING, decoded.type());
					else assertFeedbackType(protocol, decoded.type(), true);
					PacketReceiveEvent ack = acknowledgement(user, decoded);
					ByteBuf response = Unpooled.buffer();
					WirePackets.encodePacket(ConnectionState.PLAY, ack.packet(), user.protocolVersion(), response);
					assertFalse(channel.writeInbound(response));
					assertEquals(0, response.refCnt());
				} finally {
					output.release();
				}
			}
			if (bundled) assertDelimiter(channel, protocol);
			if (original != null) assertEquals(0, original.refCnt());
			assertNull(channel.readOutbound());
			assertEquals(0, user.meta().movement().pendingVelocityPackets.get());
			assertEquals(0, user.meta().connection().feedbackQueue().size());
		} finally {
			connection.set(null);
			channel.finishAndReleaseAll();
		}
	}

	private static void assertDelimiter(EmbeddedChannel channel, int protocol) {
		ByteBuf bytes = channel.readOutbound();
		assertNotNull(bytes);
		try {
			int id = ByteBufStreamCodecs.VARINT.decode(bytes);
			assertEquals(PacketType.Server.BUNDLE_DELIMITER, PacketTypeRegistries.clientbound().typeOf(ConnectionState.PLAY, id, protocol));
			assertFalse(bytes.isReadable());
		} finally {
			bytes.release();
		}
	}

	private static void assertFeedbackType(int protocol, PacketType actual, boolean inBundle) {
		NativeFeedbackTestSupport.assertFeedbackType(protocol, actual, inBundle);
	}
}
