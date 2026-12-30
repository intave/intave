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

package de.jpx3.intave.module.tracker.player;

import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemRegistry;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.dispatch.AttackDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.contract.mutable.MutableHeldItemSlotOutPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityStatusWirePacket;
import de.jpx3.intave.packet.wire.item.HeldItemSlotWirePacket;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setOffhandItem;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerHandTrackerPacketPerfectTest {
	private NativeFeedbackTestSupport feedback;
	private final List<Player> players = new ArrayList<>();

	@BeforeEach
	void linkTracker() throws Exception {
		feedback = new NativeFeedbackTestSupport();
		ItemProperties.setup();
		feedback.linker.linkSubscriptionsIn(new PlayerHandTracker());
	}

	@AfterEach
	void unlinkTracker() throws Exception {
		players.forEach(UserRepository::unregisterUser);
		feedback.close();
	}

	@Test
	void nativeUsePacketsRespectLegacyAirUseModernHandsAndCancellation() {
		for (int protocol : new int[]{47, 107, 477, 759, 767, 777}) {
			User user = user(protocol);
			held(user, Material.GOLDEN_APPLE);
			PacketType.Client type = protocol < 107 ? USE_ITEM_ON : USE_ITEM;
			Packet use = use(protocol, PlayerHand.MAIN_HAND);
			receive(user, type, use, true);
			assertFalse(user.meta().inventory().handActive());
			if (protocol == 47) {
				Packet placement = roundTrip(SERVERBOUND, USE_ITEM_ON, 47,
					out -> out.writeLong(0).writeByte(1).writeShort(-1).writeByte(0).writeByte(0).writeByte(0));
				receive(user, USE_ITEM_ON, placement, false);
				assertFalse(user.meta().inventory().handActive());
			}
			receive(user, type, use, false);
			assertTrue(user.meta().inventory().handActive(), "protocol " + protocol);
			assertEquals(PlayerHand.MAIN_HAND, user.meta().inventory().activeHand());
			if (protocol >= 107) {
				user.meta().inventory().deactivateHand();
				setOffhandItem(user, "shield");
				receive(user, USE_ITEM, use(protocol, PlayerHand.OFF_HAND), false);
				assertEquals(PlayerHand.OFF_HAND, user.meta().inventory().activeHand());
			}
		}
	}

	@Test
	void useOnBlockOnlyStartsBrushAndRecentSwordPunishmentCancelsUse() {
		User modern = user(777);
		held(modern, Material.BOW);
		setHotbarItem(modern, 1, "arrow");
		Packet onBlock = WirePackets.createPlayPacket(USE_ITEM_ON, 777);
		receive(modern, USE_ITEM_ON, onBlock, false);
		assertFalse(modern.meta().inventory().handActive());
		held(modern, Material.BRUSH);
		receive(modern, USE_ITEM_ON, onBlock, false);
		assertTrue(modern.meta().inventory().handActive());

		User legacy = user(47);
		held(legacy, Material.DIAMOND_SWORD);
		legacy.meta().punishment().timeLastBlockCancel = System.currentTimeMillis();
		assertTrue(receive(legacy, USE_ITEM_ON, use(47, PlayerHand.MAIN_HAND), false).isCancelled());
		assertFalse(legacy.meta().inventory().handActive());
	}

	@Test
	void canonicalReleaseAndDropsPreserveSlowdownGuards() {
		for (int protocol : new int[]{47, 107, 477, 759, 777}) {
			User user = user(protocol);
			held(user, Material.GOLDEN_APPLE);
			user.meta().inventory().activateHand(PlayerHand.MAIN_HAND);
			user.meta().inventory().clearItemUseTickTransitions();
			MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, protocol);
			dig.setAction(PlayerDigAction.RELEASE_USE_ITEM);
			dig.setBlockPosition(new BlockPosition(1, 0, 0));
			dig.setDirection(Direction.DOWN);
			receive(user, BLOCK_DIG, dig, false);
			assertTrue(user.meta().inventory().handActive());
			assertTrue(user.meta().inventory().suspiciousNoSlowdownPacketPatternThisTick());
			dig.setBlockPosition(BlockPosition.ORIGIN);
			dig.setDirection(Direction.UP);
			receive(user, BLOCK_DIG, dig, false);
			assertTrue(user.meta().inventory().handActive());
			dig.setDirection(Direction.DOWN);
			receive(user, BLOCK_DIG, dig, true);
			assertTrue(user.meta().inventory().handActive());
			receive(user, BLOCK_DIG, dig, false);
			assertFalse(user.meta().inventory().handActive());
			for (PlayerDigAction action : new PlayerDigAction[]{PlayerDigAction.DROP_ITEM, PlayerDigAction.DROP_ALL_ITEMS}) {
				user.meta().inventory().activateHand(PlayerHand.MAIN_HAND);
				dig.setAction(action);
				receive(user, BLOCK_DIG, dig, false);
				assertFalse(user.meta().inventory().handActive());
			}
		}
	}

	@Test
	void slotSwitchesAndTickEndKeepTheirStateBoundaries() {
		User user = user(777);
		held(user, Material.GOLDEN_APPLE);
		setHotbarItem(user, 1, null);
		user.meta().inventory().activateHand(PlayerHand.MAIN_HAND);
		receive(user, HELD_ITEM_SLOT_IN, new HeldItemSlotWirePacket(1), true);
		assertEquals(0, user.meta().inventory().handSlot());
		receive(user, HELD_ITEM_SLOT_IN, new HeldItemSlotWirePacket(-1), false);
		receive(user, HELD_ITEM_SLOT_IN, new HeldItemSlotWirePacket(36), false);
		assertEquals(0, user.meta().inventory().handSlot());
		receive(user, HELD_ITEM_SLOT_IN, new HeldItemSlotWirePacket(1), false);
		assertEquals(1, user.meta().inventory().handSlot());
		assertFalse(user.meta().inventory().handActive());

		setHotbarItem(user, 1, "iron_spear");
		receive(user, HELD_ITEM_SLOT_IN, new HeldItemSlotWirePacket(0), false);
		Packet end = roundTrip(SERVERBOUND, CLIENT_TICK_END, 777, out -> {});
		receive(user, CLIENT_TICK_END, end, true);
		assertNotNull(user.meta().inventory().previousSpearThisTick());
		receive(user, CLIENT_TICK_END, end, false);
		assertNull(user.meta().inventory().previousSpearThisTick());
	}

	@Test
	void displacedPacketSpearSurvivesUntilTheServerSlotSwitchIsAcknowledged() {
		feedback.linker.linkSubscriptionsIn(new InventoryTracker());
		User user = user(777);
		var inventory = user.meta().inventory();
		var spear = new ItemStack(MinecraftKey.withDefaultNamespace("iron_spear"), 1, 777);
		acknowledge(user, send(user, SET_SLOT, inventoryPacket(777, SET_SLOT, 0, 36, spear), false));

		receive(user, HELD_ITEM_SLOT_IN, new HeldItemSlotWirePacket(1), false);
		var previous = inventory.previousSpearThisTick();
		assertNotNull(previous);
		assertEquals(4.625, previous.maximumReach(3, false));
		receive(user, HELD_ITEM_SLOT_IN, new HeldItemSlotWirePacket(1), false);
		receive(user, HELD_ITEM_SLOT_IN, new HeldItemSlotWirePacket(2), true);
		assertSame(previous, inventory.previousSpearThisTick());

		var correction = send(user, HELD_ITEM_SLOT_OUT, carriedItemSlot(777, 2), false);
		assertEquals(1, inventory.handSlot());
		assertSame(previous, inventory.previousSpearThisTick());
		acknowledge(user, correction);
		assertEquals(2, inventory.handSlot());
		assertNull(inventory.previousSpearThisTick());
	}

	@Test
	void droppingASpearLeavesThePickAvailableUntilTickEnd() {
		feedback.linker.linkSubscriptionsIn(new InventoryTracker());
		User user = user(777);
		var inventory = user.meta().inventory();
		for (PlayerDigAction action : new PlayerDigAction[]{PlayerDigAction.DROP_ITEM, PlayerDigAction.DROP_ALL_ITEMS}) {
			setHotbarItem(user, 0, "iron_spear");
			MutableBlockDigPacket drop = WirePackets.createPlayPacket(BLOCK_DIG, 777);
			drop.setAction(action);
			receive(user, BLOCK_DIG, drop, true);
			assertNull(inventory.previousSpearThisTick());
			receive(user, BLOCK_DIG, drop, false);
			assertEquals(4.625, inventory.previousSpearThisTick().maximumReach(3, false));
			assertTrue(inventory.playerInventory().hasStandardAttackRange());
			receive(user, CLIENT_TICK_END, roundTrip(SERVERBOUND, CLIENT_TICK_END, 777, out -> {}), false);
			assertNull(inventory.previousSpearThisTick());
		}
	}

	@Test
	void pendingDurabilityChangeKeepsReachButRangeRemovalWaitsForAcknowledgement() {
		feedback.linker.linkSubscriptionsIn(new InventoryTracker());
		User user = user(777);
		var inventory = user.meta().inventory().playerInventory();
		setHotbarItem(user, 0, "iron_spear");
		var spear = new ItemStack(MinecraftKey.withDefaultNamespace("iron_spear"), 1, 777);
		var damage = MinecraftKey.withDefaultNamespace("damage");
		spear.setComponents(spear.components().with(damage, ItemComponentValue.of(1)));
		var damageUpdate = send(user, SET_SLOT, inventoryPacket(777, SET_SLOT, 0, 36, spear), false);
		assertFalse(inventory.hasCertainMainHand());
		assertNotNull(inventory.mainHandAttackRange());
		assertEquals(4.625, inventory.mainHandAttackRange().maximumReach(3, false));

		spear.setComponents(spear.components().without(MinecraftKey.withDefaultNamespace("attack_range")));
		var removal = send(user, SET_SLOT, inventoryPacket(777, SET_SLOT, 0, 36, spear), false);
		assertNull(inventory.mainHandAttackRange());
		acknowledge(user, damageUpdate);
		assertNull(inventory.mainHandAttackRange());
		acknowledge(user, removal);
		assertEquals(3, inventory.mainHandAttackRange().maximumReach(3, false));
	}

	@Test
	void serverSlotSwitchWaitsForNativeAcknowledgement() {
		for (int protocol : new int[]{47, 107, 777, 778}) {
			User user = user(protocol);
			held(user, Material.GOLDEN_APPLE);
			Packet slot = carriedItemSlot(protocol, 2);
			assertTrue(send(user, HELD_ITEM_SLOT_OUT, slot, true).isEmpty());
			List<Packet> sent = send(user, HELD_ITEM_SLOT_OUT, slot, false);
			assertEquals(0, user.meta().inventory().handSlot());
			acknowledge(user, sent);
			assertEquals(2, user.meta().inventory().handSlot());
		}
	}

	@Test
	void serverSlotSwitchPreservesChargeUntilTheTickObservesADifferentItem() {
		feedback.linker.linkSubscriptionsIn(new AttackDispatcher());
		User user = user(777);
		setHotbarItem(user, 0, "diamond_sword");
		setHotbarItem(user, 1, "diamond_sword");
		setHotbarItem(user, 2, null);
		var cooldown = user.meta().attack().attackCooldown();
		Packet tick = WirePackets.createPlayPacket(CLIENT_TICK_END, 777);
		receive(user, CLIENT_TICK_END, tick, false); // Equip the first sword.
		for (int i = 0; i < 11; i++) receive(user, CLIENT_TICK_END, tick, false);
		assertTrue(cooldown.definitelyCharged(1.6));

		acknowledge(user, send(user, HELD_ITEM_SLOT_OUT, carriedItemSlot(777, 1), false));
		assertTrue(cooldown.definitelyCharged(1.6));
		receive(user, CLIENT_TICK_END, tick, false);
		assertEquals(12, cooldown.minimumTicksSinceLastAttack());

		receive(user, HELD_ITEM_SLOT_IN, new HeldItemSlotWirePacket(0), false);
		acknowledge(user, send(user, HELD_ITEM_SLOT_OUT, carriedItemSlot(777, 2), false));
		user.meta().inventory().updateSlotSwitch(); // Finish the earlier client switch.
		assertEquals(2, user.meta().inventory().handSlot());
		assertTrue(cooldown.definitelyCharged(1.6));
		receive(user, CLIENT_TICK_END, tick, false); // Empty hand.
		assertEquals(0, cooldown.minimumTicksSinceLastAttack());
		assertFalse(cooldown.possiblyCharged(1.6));
	}

	@Test
	void activeItemReplacementWaitsForDeliveryAndPreservesVersionRules() {
		for (int protocol : new int[]{47, 107, 393, 477, 766, 777}) {
			for (PacketType.Server type : new PacketType.Server[]{SET_SLOT, WINDOW_ITEMS}) {
				User user = user(protocol);
				held(user, Material.GOLDEN_APPLE);
				user.meta().inventory().activateHand(PlayerHand.MAIN_HAND);
				ItemStack replacement = new ItemStack(MinecraftKey.withDefaultNamespace("golden_apple"), 1, protocol);
				Packet packet = inventoryPacket(protocol, type, 0, 36, replacement);
				assertTrue(send(user, type, packet, true).isEmpty());
				List<Packet> sent = send(user, type, packet, false);
				assertTrue(user.meta().inventory().handActive());
				acknowledge(user, sent);
				assertEquals(protocol >= 477, user.meta().inventory().handActive(), "protocol " + protocol);
				if (protocol >= 477) {
					sent = send(user, type, inventoryPacket(protocol, type, 0, 36, null), false);
					assertTrue(user.meta().inventory().handActive());
					acknowledge(user, sent);
					assertFalse(user.meta().inventory().handActive());
				}
			}
		}
	}

	@Test
	void unrelatedAndStaleInventoryUpdatesCannotStopANewerUse() {
		User user = user(777);
		setOffhandItem(user, "shield");
		user.meta().inventory().activateHand(PlayerHand.OFF_HAND);
		assertEquals(1, send(user, SET_SLOT, inventoryPacket(777, SET_SLOT, 1, 45, null), false).size());
		assertEquals(1, send(user, SET_SLOT, inventoryPacket(777, SET_SLOT, 0, 36, null), false).size());
		List<Packet> sent = send(user, SET_SLOT, inventoryPacket(777, SET_SLOT, 0, 45, null), false);
		user.meta().inventory().deactivateHand();
		user.meta().inventory().activateHand(PlayerHand.OFF_HAND);
		acknowledge(user, sent);
		assertTrue(user.meta().inventory().handActive());
		acknowledge(user, send(user, SET_SLOT, inventoryPacket(777, SET_SLOT, 0, 45, null), false));
		assertFalse(user.meta().inventory().handActive());
	}

	@Test
	void axeDisableStopsBlockingOnMetadataAndPreventsRetriesUntilExpiry() {
		feedback.linker.linkSubscriptionsIn(new MetadataTracker());
		MinecraftKey shield = MinecraftKey.withDefaultNamespace("shield");
		for (int protocol : new int[]{107, 767, 768, 777}) {
			for (PlayerHand hand : PlayerHand.values()) {
				User user = user(protocol);
				if (hand == PlayerHand.MAIN_HAND) held(user, Material.SHIELD);
				else setOffhandItem(user, "shield");
				Packet use = use(protocol, hand);
				receive(user, USE_ITEM, use, false);
				Packet disable = cooldown(protocol, shield, 2);
				var delivery = send(user, SET_COOLDOWN, disable, false);
				assertTrue(user.meta().inventory().handActive());
				acknowledge(user, delivery);
				assertTrue(user.meta().inventory().handActive(), "Cooldown alone leaves existing use active");

				MutableEntityMetadataPacket stop = WirePackets.createPlayPacket(ENTITY_METADATA, protocol);
				stop.setEntityId(user.entityId());
				stop.setLivingFlags((byte) 0);
				acknowledge(user, send(user, ENTITY_METADATA, stop, false));
				assertFalse(user.meta().inventory().handActive());
				for (int i = 0; i < 2; i++) {
					assertFalse(receive(user, USE_ITEM, use, false).isCancelled());
					assertFalse(user.meta().inventory().handActive(), "Retry during cooldown, protocol " + protocol);
					assertFalse(user.meta().inventory().suspiciousNoSlowdownPacketPatternThisTick());
					user.meta().inventory().tickComplete();
				}
				assertFalse(user.meta().inventory().handActive());
				receive(user, USE_ITEM, use, false);
				assertTrue(user.meta().inventory().handActive(), "First use after expiry");
			}
		}
	}

	private static Packet carriedItemSlot(int protocol, int slot) {
		MutableHeldItemSlotOutPacket packet = WirePackets.createPlayPacket(HELD_ITEM_SLOT_OUT, protocol);
		packet.setSlot(slot);
		return packet;
	}

	private static Packet cooldown(int protocol, MinecraftKey group, int ticks) {
		return roundTrip(CLIENTBOUND, SET_COOLDOWN, protocol, out -> {
			if (protocol < 768) VARINT.encode(out, ItemRegistry.forProtocol(protocol).idOf(group));
			else MinecraftKey.STREAM_CODEC.encode(out, group);
			VARINT.encode(out, ticks);
		});
	}

	@Test
	void offhandRetryBeforeFeedbackAppliesCustomNutritionExactlyOnce() {
		int protocol = 774;
		User user = user(protocol);
		var abilities = user.meta().abilities();
		abilities.synchronizeVitals(20, 17, 0);
		int serverFood = abilities.unsynchronizedFoodLevel;
		var inventory = user.meta().inventory();
		var carrots = new ItemStack(MinecraftKey.withDefaultNamespace("golden_carrot"), 3, protocol);
		carrots.setComponents(carrots.components().with(MinecraftKey.withDefaultNamespace("food"),
			ItemComponentValue.fields(Map.of("nutrition", ItemComponentValue.of(2),
				"saturation", ItemComponentValue.of(1.0F), "can_always_eat", ItemComponentValue.of(false)))));
		inventory.playerInventory().update(protocol, 0, false, Map.of(45, carrots), false, null).run();
		Packet use = use(protocol, PlayerHand.OFF_HAND);
		receive(user, USE_ITEM, use, false);
		assertTrue(inventory.handActive());
		var finish = new EntityStatusWirePacket(user.entityId(), (byte) 9);
		var pending = send(user, ENTITY_STATUS, finish, false);
		assertEquals(17, abilities.foodLevel);

		receive(user, USE_ITEM, use, false);
		assertEquals(19, abilities.foodLevel);
		assertTrue(inventory.handActive());
		acknowledge(user, pending);
		assertEquals(19, abilities.foodLevel);
		assertTrue(inventory.handActive());

		acknowledge(user, send(user, ENTITY_STATUS, finish, false));
		assertEquals(20, abilities.foodLevel);
		assertEquals(serverFood, abilities.unsynchronizedFoodLevel);
		receive(user, USE_ITEM, use, false);
		assertFalse(inventory.handActive());

		abilities.synchronizeVitals(20, 18, 0);
		receive(user, USE_ITEM, use, false);
		assertTrue(inventory.handActive());
	}

	@Test
	void onlyDeliveredUpdatesForTheShieldsGroupPreventUse() {
		int protocol = 768;
		User user = user(protocol);
		MinecraftKey shield = MinecraftKey.withDefaultNamespace("shield");
		MinecraftKey group = MinecraftKey.from("test:guard");
		held(user, Material.SHIELD);
		setOffhandItem(user, "shield");
		ItemStack offhand = new ItemStack(shield, 1, protocol);
		offhand.setComponents(offhand.components().with(MinecraftKey.withDefaultNamespace("use_cooldown"),
			ItemComponentValue.fields(Map.of("seconds", ItemComponentValue.of(1.0F),
				"cooldown_group", ItemComponentValue.of(group.fullKey())))));
		var inventory = user.meta().inventory();
		inventory.playerInventory().update(protocol, 0, false, Map.of(45, offhand), false, null).run();
		var packet = cooldown(protocol, group, 2);
		assertTrue(send(user, SET_COOLDOWN, packet, true).isEmpty());
		var delivery = send(user, SET_COOLDOWN, packet, false);
		receive(user, USE_ITEM, use(protocol, PlayerHand.OFF_HAND), false);
		assertTrue(inventory.handActive());
		inventory.deactivateHand();
		acknowledge(user, delivery);
		receive(user, USE_ITEM, use(protocol, PlayerHand.OFF_HAND), false);
		assertFalse(inventory.handActive());
		receive(user, USE_ITEM, use(protocol, PlayerHand.MAIN_HAND), false);
		assertTrue(inventory.handActive());
		inventory.deactivateHand();

		inventory.tickComplete();
		acknowledge(user, send(user, SET_COOLDOWN, cooldown(protocol, group, 10), false));
		inventory.tickComplete();
		var removal = send(user, SET_COOLDOWN, cooldown(protocol, group, 0), false);
		receive(user, USE_ITEM, use(protocol, PlayerHand.OFF_HAND), false);
		assertFalse(inventory.handActive());
		acknowledge(user, removal);
		receive(user, USE_ITEM, use(protocol, PlayerHand.OFF_HAND), false);
		assertTrue(inventory.handActive());
	}

	private User user(int protocol) {
		var world = FakeWorldFactory.createWorld((name, args) -> null);
		UUID id = UUID.randomUUID();
		Player player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
			case "getWorld" -> world;
			case "getLocation" -> new Location(world, 0, 64, 0);
			case "getUniqueId" -> id;
			default -> null;
		});
		User user = UserFactory.createTestUserFor(player, protocol);
		UserRepository.manuallyRegisterUser(player, user);
		players.add(player);
		return user;
	}

	private static void held(User user, Material type) {
		setHotbarItem(user, 0, type.name().toLowerCase(java.util.Locale.ROOT));
		user.meta().inventory().setHeldItemSlot(0);
	}

	private static PacketReceiveEvent receive(User user, PacketType.Client type, Packet packet, boolean cancelled) {
		assertSame(type, packet.type());
		PacketReceiveEvent event = new PacketReceiveEvent(user, packet, cancelled);
		PacketEventBus.dispatch(event);
		return event;
	}

	private static List<Packet> send(User user, PacketType.Server type, Packet packet, boolean cancelled) {
		assertSame(type, packet.type());
		PacketSendEvent event = new PacketSendEvent(user, packet, cancelled);
		return PacketEventBus.dispatch(event);
	}

	private static void acknowledge(User user, List<Packet> sent) {
		assertEquals(2, sent.size(), "Item update followed by exactly one acknowledgement request");
		PacketReceiveEvent reply = NativeFeedbackTestSupport.acknowledgement(user, sent.get(1));
		PacketEventBus.dispatch(reply);
		assertTrue(reply.isCancelled());
	}

	private static Packet use(int protocol, PlayerHand hand) {
		return roundTrip(SERVERBOUND, protocol < 107 ? USE_ITEM_ON : USE_ITEM, protocol, out -> {
			if (protocol < 107) {
				out.writeLong(-1).writeByte(255).writeShort(-1).writeByte(0).writeByte(0).writeByte(0);
			} else {
				VARINT.encode(out, hand.ordinal());
				if (protocol >= 759) VARINT.encode(out, 12);
				if (protocol >= 767) out.writeFloat(0).writeFloat(0);
			}
		});
	}

	@Test
	void selfEquipmentUpdatesReachBothHandsAtAcknowledgement() {
		for (int protocol : new int[]{47, 107, 578, 735, 766, 769, 777}) {
			User user = user(protocol);
			int self = user.entityId();
			var inventory = user.meta().inventory();
			var hand = protocol == 47 ? PlayerHand.MAIN_HAND : PlayerHand.OFF_HAND;
			var item = new ItemStack(MinecraftKey.withDefaultNamespace(protocol == 47 ? "diamond_sword" : "shield"), 1, protocol);
			Packet other = equipment(protocol, self + 1, hand, item);
			assertEquals(1, send(user, ENTITY_EQUIPMENT, other, false).size());
			Packet equip = equipment(protocol, self, hand, item);
			assertTrue(send(user, ENTITY_EQUIPMENT, equip, true).isEmpty());
			var delivery = send(user, ENTITY_EQUIPMENT, equip, false);
			assertNull(inventory.handUseProfile(hand));
			acknowledge(user, delivery);
			assertTrue(inventory.activateHandIfUsable(hand));
			assertEquals(hand, inventory.activeHand());
			if (protocol >= 735) {
				assertTrue(inventory.playerInventory().hasEquipped(PlayerHand.MAIN_HAND.equipmentSlot(), MinecraftKey.withDefaultNamespace("diamond_sword")));
				assertNull(inventory.handUseProfile(PlayerHand.MAIN_HAND));
			}
			var clear = send(user, ENTITY_EQUIPMENT, equipment(protocol, self, hand, null), false);
			assertTrue(inventory.handActive());
			acknowledge(user, clear);
			assertFalse(inventory.handActive());
			assertTrue(inventory.playerInventory().isKnownEmpty(hand.equipmentSlot()));
		}
	}

	@Test
	void equipmentDeliveryReconcilesAUseStartedInFlight() {
		int protocol = 107;
		User user = user(protocol);
		int self = user.entityId();
		var inventory = user.meta().inventory();
		var shield = new ItemStack(MinecraftKey.withDefaultNamespace("shield"), 1, protocol);
		setOffhandItem(user, "shield");

		var sameItem = send(user, ENTITY_EQUIPMENT, equipment(protocol, self, PlayerHand.OFF_HAND, shield), false);
		receive(user, USE_ITEM, use(protocol, PlayerHand.OFF_HAND), false);
		acknowledge(user, sameItem);
		assertTrue(inventory.handActive());
		inventory.deactivateHand();

		var clear = send(user, ENTITY_EQUIPMENT, equipment(protocol, self, PlayerHand.OFF_HAND, null), false);
		receive(user, USE_ITEM, use(protocol, PlayerHand.OFF_HAND), false);
		assertTrue(inventory.handActive());
		acknowledge(user, clear);
		assertFalse(inventory.handActive());
	}

	private static Packet equipment(int protocol, int entity, PlayerHand hand, ItemStack item) {
		return roundTrip(CLIENTBOUND, ENTITY_EQUIPMENT, protocol, out -> {
			VARINT.encode(out, entity);
			var items = ItemStack.codecFor(protocol);
			if (protocol == 47) {
				out.writeShort(0);
			} else if (protocol < 735) {
				VARINT.encode(out, hand.ordinal());
			} else {
				out.writeByte(0x80);
				items.encode(out, new ItemStack(MinecraftKey.withDefaultNamespace("diamond_sword"), 1, protocol));
				out.writeByte(hand.ordinal());
			}
			items.encode(out, item);
		});
	}

	private static Packet inventoryPacket(int protocol, PacketType.Server type, int container, int slot, ItemStack item) {
		return roundTrip(CLIENTBOUND, type, protocol, out -> {
			if (protocol < 768) out.writeByte(container);
			else VARINT.encode(out, container);
			if (protocol >= 756) VARINT.encode(out, 7);
			if (type == SET_SLOT) {
				out.writeShort(slot);
				ItemStack.codecFor(protocol).encode(out, item);
			} else {
				if (protocol < 756) out.writeShort(46);
				else VARINT.encode(out, 46);
				for (int i = 0; i < 46; i++) ItemStack.codecFor(protocol).encode(out, i == slot ? item : null);
				if (protocol >= 756) ItemStack.codecFor(protocol).encode(out, null);
			}
		});
	}
}
