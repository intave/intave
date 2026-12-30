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

package de.jpx3.intave.item;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import de.jpx3.intave.version.ServerProtocolVersion;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

final class ItemStackTest {
	@Test
	void modernBlockItemsResolveForPlacementOnLegacyServers() throws ReflectiveOperationException {
		var version = MinecraftVersion.class.getDeclaredField("currentVersion");
		version.setAccessible(true);
		var previous = (MinecraftVersion) version.get(null);
		try {
			int client = ProtocolVersions.VER_26_2;
			var clientItems = ItemRegistry.forProtocol(client);
			for (String server : new String[]{"1.8.8", "1.9.4", "1.10.2", "1.11.2", "1.12.2"}) {
				MinecraftVersion.setCurrent(new MinecraftVersion(server));
				int protocol = ServerProtocolVersion.current();
				var blocks = Blocks.forProtocol(protocol);
				var items = ItemRegistry.forProtocol(protocol);
				for (int state = blocks.stateIdAtOrAfter(1); state >= 0; state = blocks.stateIdAtOrAfter(state + 1)) {
					String name = blocks.stateById(state).material().name();
					var key = MinecraftKey.withDefaultNamespace(name.toLowerCase(Locale.ROOT));
					if (items.keyById(state >> 4) == null || clientItems.idOf(key) < 0) {
						continue;
					}
					// The modern Bukkit API used by replays retains the individual variant names.
					var stack = new ItemStack(key, 64, client);
					assertEquals(Optional.of(Material.valueOf(name)), stack.bukkitMaterial(), server + " " + name);
					assertEquals(key, stack.type());
				}
			}
			MinecraftVersion.setCurrent(new MinecraftVersion("1.12.2"));
			var pathItem = new ItemStack(MinecraftKey.withDefaultNamespace("grass_path"), 1, ProtocolVersions.VER_1_13);
			assertEquals(Optional.of(Material.DIRT_PATH), pathItem.bukkitMaterial());
			var whiteBed = new ItemStack(MinecraftKey.withDefaultNamespace("white_bed"), 1, client);
			assertEquals(Optional.of(Material.WHITE_BED), whiteBed.bukkitMaterial());
			MinecraftVersion.setCurrent(new MinecraftVersion("1.8.8"));
			for (String path : new String[]{"red_bed", "black_banner", "player_head", "oak_sign", "oak_door", "sugar_cane", "melon_slice"}) {
				var stack = new ItemStack(MinecraftKey.withDefaultNamespace(path), 1, client);
				assertEquals(Optional.of(Material.valueOf(path.toUpperCase(Locale.ROOT))), stack.bukkitMaterial());
			}
			for (String path : new String[]{"white_concrete", "smooth_stone", "white_bed", "dragon_head", "piglin_head"}) {
				assertTrue(new ItemStack(MinecraftKey.withDefaultNamespace(path), 1, client).bukkitMaterial().isEmpty(), path);
			}
			assertTrue(new ItemStack(MinecraftKey.withDefaultNamespace("oak_planks"), 1, ProtocolVersions.VER_1_8).bukkitMaterial().isEmpty());
			assertTrue(new ItemStack(new MinecraftKey("custom", "red_wool"), 1, client).bukkitMaterial().isEmpty());
			var deepslate = new ItemStack(MinecraftKey.withDefaultNamespace("deepslate"), 1, client);
			assertTrue(deepslate.bukkitMaterial().isEmpty());
			MinecraftVersion.setCurrent(MinecraftVersions.VER26_2);
			assertEquals(Optional.of(Material.DEEPSLATE), deepslate.bukkitMaterial());
		} finally {
			MinecraftVersion.setCurrent(previous);
		}
	}

	@Test
	void stabChargeFollowsPiercingAndMinimumChargePatches() {
		var piercing = MinecraftKey.withDefaultNamespace("piercing_weapon");
		var charge = MinecraftKey.withDefaultNamespace("minimum_attack_charge");
		var spear = new ItemStack(MinecraftKey.withDefaultNamespace("iron_spear"), 1, 774);
		assertEquals(1.0F, spear.minimumStabCharge());
		spear.setComponents(ItemComponentPatch.EMPTY.without(charge));
		assertEquals(0, spear.minimumStabCharge());
		spear.setComponents(ItemComponentPatch.EMPTY.without(piercing));
		assertEquals(0, spear.minimumStabCharge());
		var patch = ItemComponentPatch.EMPTY.with(charge, ItemComponentValue.of(0.5F));
		spear.setComponents(patch);
		assertEquals(0.5F, spear.minimumStabCharge());
		var sword = new ItemStack(MinecraftKey.withDefaultNamespace("iron_sword"), 1, 779);
		sword.setComponents(patch);
		assertEquals(0, sword.minimumStabCharge());
		sword.setComponents(patch.with(piercing, ItemComponentValue.EMPTY));
		assertEquals(0.5F, sword.minimumStabCharge());
	}

	@Test
	void attackRangeUsesTheClientItemDefaultAndComponentPatch() {
		var range = MinecraftKey.withDefaultNamespace("attack_range");
		var spear = new ItemStack(MinecraftKey.withDefaultNamespace("iron_spear"), 1, 774);
		assertTrue(spear.hasAttackRange());
		spear.setComponents(ItemComponentPatch.EMPTY.without(range));
		assertFalse(spear.hasAttackRange());

		var sword = new ItemStack(MinecraftKey.withDefaultNamespace("iron_sword"), 1, 777);
		assertFalse(sword.hasAttackRange());
		sword.setComponents(ItemComponentPatch.EMPTY.with(range, ItemComponentValue.EMPTY));
		assertTrue(sword.hasAttackRange());
	}

	@Test
	void inventoryStackLimitsFollowTheClientDefaultsAndExplicitComponents() {
		var pot = MinecraftKey.withDefaultNamespace("decorated_pot");
		var max = MinecraftKey.withDefaultNamespace("max_stack_size");
		assertEquals(1, new ItemStack(pot, 1, 763).maxStackSize());
		assertEquals(64, new ItemStack(pot, 1, 765).maxStackSize());
		for (int protocol : new int[]{47, 754, 766, 777}) {
			assertEquals(16, new ItemStack(MinecraftKey.withDefaultNamespace("egg"), 1, protocol).maxStackSize());
			assertEquals(1, new ItemStack(MinecraftKey.withDefaultNamespace("iron_helmet"), 1, protocol).maxStackSize());
		}
		var stack = new ItemStack(MinecraftKey.withDefaultNamespace("stone"), 2, 777);
		var other = stack.copy();
		stack.setComponents(ItemComponentPatch.EMPTY.with(max, ItemComponentValue.of(64)));
		assertTrue(stack.mayStackWith(other));
		stack.setComponents(ItemComponentPatch.EMPTY.with(max, ItemComponentValue.of(23)));
		assertEquals(23, stack.maxStackSize());
		assertFalse(stack.mayStackWith(other));
		stack.setComponents(ItemComponentPatch.EMPTY.without(max));
		assertEquals(1, stack.maxStackSize());
	}

	@Test
	void omittedAndRemovedComponentsKeepDistinctStackingRulesInBothDirections() {
		var plain = new ItemStack(MinecraftKey.withDefaultNamespace("stone"), 1, 777);
		var patched = plain.copy();
		var data = ItemComponentValue.of(new CompoundTag());
		patched.setComponents(ItemComponentPatch.EMPTY.with(MinecraftKey.withDefaultNamespace("custom_data"), data));
		assertFalse(plain.mayStackWith(patched));
		assertFalse(patched.mayStackWith(plain));

		var customKey = new MinecraftKey("example", "custom_data");
		patched.setComponents(ItemComponentPatch.EMPTY.with(customKey, data));
		assertTrue(plain.mayStackWith(patched));
		assertTrue(patched.mayStackWith(plain));

		plain.setComponents(ItemComponentPatch.EMPTY.without(customKey));
		assertFalse(plain.mayStackWith(patched));
		assertFalse(patched.mayStackWith(plain));
	}

	@Test
	void stackIdentityIncludesLegacyVariantsAndNestedComponentStacks() {
		var stone = MinecraftKey.withDefaultNamespace("stone");
		var item = new ItemStack(stone, 1, 47);
		var variant = new ItemStack(stone, 2, 47);
		variant.setLegacyData((short) 0);
		assertTrue(item.sameItemAndComponents(variant));
		variant.setLegacyData((short) 1);
		assertFalse(item.mayStackWith(variant));
		var contents = MinecraftKey.withDefaultNamespace("bundle_contents");
		var first = new ItemStack(stone, 1, 777);
		var second = first.copy();
		var nested = new ItemStack(stone, 3, 777);
		first.setComponents(ItemComponentPatch.EMPTY.with(contents, ItemComponentValue.of(nested)));
		second.setComponents(ItemComponentPatch.EMPTY.with(contents, ItemComponentValue.of(nested.copy())));
		assertTrue(first.sameItemAndComponents(second));
		assertEquals(first.components().hashCode(), second.components().hashCode());
		nested.setAmount(2);
		second.setComponents(ItemComponentPatch.EMPTY.with(contents, ItemComponentValue.of(nested)));
		assertFalse(first.mayStackWith(second));
	}

	@Test
	void remainingDurabilityDistinguishesWornToolsFromLegacyVariantData() {
		var sword = new ItemStack(MinecraftKey.withDefaultNamespace("iron_sword"), 1, 47);
		assertEquals(1.0F, sword.durabilityFraction());
		sword.setLegacyData((short) 249);
		assertEquals(1.0F / 250, sword.durabilityFraction());
		assertEquals(0, sword.durabilityBarWidth().getAsInt());
		sword.setLegacyData((short) 250);
		assertEquals(0.0F, sword.durabilityFraction());

		var wool = new ItemStack(MinecraftKey.withDefaultNamespace("wool"), 1, 47);
		wool.setLegacyData((short) 14);
		assertNull(wool.durabilityFraction());
	}

	@Test
	void durabilityBarUsesTrackedDamageAndTheEffectiveMaximum() {
		var damage = MinecraftKey.withDefaultNamespace("damage");
		var max = MinecraftKey.withDefaultNamespace("max_damage");
		var unbreakable = MinecraftKey.withDefaultNamespace("unbreakable");
		for (int protocol : new int[]{762, 765, 766, 777}) {
			var bow = new ItemStack(MinecraftKey.withDefaultNamespace("bow"), 1, protocol);
			assertFalse(bow.durabilityBarWidth().isPresent());
			assertEquals(1.0F, bow.durabilityFraction());
			if (protocol < 766) {
				var tag = new CompoundTag();
				tag.putInt("Damage", 192);
				bow.setTag(tag);
				assertEquals(7, bow.durabilityBarWidth().getAsInt());
				assertEquals(0.5F, bow.durabilityFraction());
				tag.putBoolean("Unbreakable", true);
				bow.setTag(tag);
			} else {
				var worn = ItemComponentPatch.EMPTY.with(damage, ItemComponentValue.of(192));
				bow.setComponents(worn);
				assertEquals(7, bow.durabilityBarWidth().getAsInt());
				assertEquals(0.5F, bow.durabilityFraction());
				bow.setComponents(worn.without(max));
				assertFalse(bow.durabilityBarWidth().isPresent());
				assertNull(bow.durabilityFraction());
				bow.setComponents(worn.without(damage));
				assertFalse(bow.durabilityBarWidth().isPresent());
				assertNull(bow.durabilityFraction());
				bow.setComponents(worn.with(unbreakable, ItemComponentValue.EMPTY));
			}
			assertFalse(bow.durabilityBarWidth().isPresent());
			assertNull(bow.durabilityFraction());
		}
		var custom = new ItemStack(MinecraftKey.withDefaultNamespace("paper"), 1, 777);
		var worn = ItemComponentPatch.EMPTY.with(damage, ItemComponentValue.of(15));
		custom.setComponents(worn);
		assertFalse(custom.durabilityBarWidth().isPresent());
		assertNull(custom.durabilityFraction());
		custom.setComponents(worn.with(max, ItemComponentValue.of(60)));
		assertEquals(10, custom.durabilityBarWidth().getAsInt());
		assertEquals(0.75F, custom.durabilityFraction());
		custom.setComponents(worn.with(max, ItemComponentValue.of(10)));
		assertEquals(0, custom.durabilityBarWidth().getAsInt());
		assertEquals(0.0F, custom.durabilityFraction());
		custom.setComponents(custom.components().with(damage, ItemComponentValue.of(-1)));
		assertEquals(1.0F, custom.durabilityFraction());
		custom.setComponents(worn.with(max, ItemComponentValue.of(0)));
		assertNull(custom.durabilityFraction());
	}

	@Test
	void elytraStopsWorkingAtOneRemainingDurabilityAcrossItemFormats() {
		for (int protocol : new int[]{107, 393, 573, 765, 766, 767, 768, 777}) {
			var stack = new ItemStack(MinecraftKey.withDefaultNamespace("elytra"), 1, protocol);
			for (int damage : new int[]{430, 431, 432}) {
				if (protocol < 393) {
					stack.setLegacyData((short) damage);
				} else if (protocol < 766) {
					var tag = new CompoundTag();
					tag.putInt("Damage", damage);
					stack.setTag(tag);
				} else {
					stack.setComponents(ItemComponentPatch.EMPTY.with(MinecraftKey.withDefaultNamespace("damage"), ItemComponentValue.of(damage)));
				}
				assertEquals(damage == 430 ? EquipmentSlot.CHEST : null, stack.usableGliderSlot(), "protocol " + protocol);
			}
		}
	}

	@Test
	void componentGlidersRespectBaseDurabilityOverridesSlotAndRemovals() {
		var glider = MinecraftKey.withDefaultNamespace("glider");
		var equip = MinecraftKey.withDefaultNamespace("equippable");
		var damage = MinecraftKey.withDefaultNamespace("damage");
		var max = MinecraftKey.withDefaultNamespace("max_damage");
		var unbreakable = MinecraftKey.withDefaultNamespace("unbreakable");
		var helmet = new ItemStack(MinecraftKey.withDefaultNamespace("diamond_helmet"), 1, 777);
		var worn = ItemComponentPatch.EMPTY.with(glider, ItemComponentValue.EMPTY).with(damage, ItemComponentValue.of(362));
		helmet.setComponents(worn);
		assertNull(helmet.usableGliderSlot());
		helmet.setComponents(worn.with(max, ItemComponentValue.of(400)));
		assertEquals(EquipmentSlot.HEAD, helmet.usableGliderSlot());
		helmet.setComponents(worn.with(unbreakable, ItemComponentValue.EMPTY));
		assertEquals(EquipmentSlot.HEAD, helmet.usableGliderSlot());
		helmet.setComponents(worn.without(damage).with(equip, ItemComponentValue.fields(Map.of("slot", ItemComponentValue.of(5)))));
		assertEquals(EquipmentSlot.OFF_HAND, helmet.usableGliderSlot());
		var elytra = new ItemStack(MinecraftKey.withDefaultNamespace("elytra"), 1, 777);
		elytra.setComponents(ItemComponentPatch.EMPTY.without(glider));
		assertNull(elytra.usableGliderSlot());
		elytra.setComponents(ItemComponentPatch.EMPTY.without(equip));
		assertNull(elytra.usableGliderSlot());
	}

	@Test
	void enchantmentsKeepZeroLevelsAndSnapshotTheInput() {
		MinecraftKey sharpness = MinecraftKey.withDefaultNamespace("sharpness");
		MinecraftKey custom = new MinecraftKey("example", "sharpness");
		Map<MinecraftKey, Integer> levels = new HashMap<>();
		levels.put(sharpness, 0);
		levels.put(custom, 3);
		ItemEnchantments enchantments = ItemEnchantments.of(levels);
		levels.clear();

		assertTrue(enchantments.hasEnchantments());
		assertTrue(enchantments.hasEnchantment(sharpness));
		assertEquals(0, enchantments.enchantmentLevel(sharpness));
		assertEquals(3, enchantments.enchantmentLevel(custom));
		assertFalse(ItemEnchantments.EMPTY.hasEnchantment(sharpness));
		assertEquals(0, ItemEnchantments.EMPTY.enchantmentLevel(sharpness));
		assertThrows(UnsupportedOperationException.class, () -> enchantments.levels().clear());
	}

	@Test
	void copyingAStackPreservesOptionalDataAndIsolatesEdits() {
		MinecraftKey head = MinecraftKey.withDefaultNamespace("skull");
		MinecraftKey enchantment = MinecraftKey.withDefaultNamespace("protection");
		ItemStack stack = new ItemStack(head, 2, 47);
		assertFalse(stack.hasLegacyData());
		assertFalse(stack.hasSkullOwnerName());
		assertEquals(Optional.empty(), stack.skullOwnerName());
		stack.setSkullOwnerName(null);
		assertNull(stack.nbt());
		stack.setLegacyData((short) 0);
		stack.setSkullOwnerName("Alex");
		assertEquals("Alex", stack.nbt().getString("SkullOwner"));
		stack.nbt().putString("SkullOwner", "detached");
		assertEquals(Optional.of("Alex"), stack.skullOwnerName());
		stack.setEnchantments(ItemEnchantments.of(Collections.singletonMap(enchantment, 2)));

		ItemStack copy = stack.copy();
		assertTrue(copy.hasLegacyData());
		assertEquals((short) 0, copy.legacyData().shortValue());
		assertEquals(Optional.of("Alex"), copy.skullOwnerName());
		assertEquals(2, copy.enchantments().enchantmentLevel(enchantment));
		copy.setLegacyData(null);
		copy.setSkullOwnerName(null);
		assertEquals(Optional.empty(), copy.skullOwnerName());
		assertNull(copy.nbt().get("SkullOwner"));
		copy.setEnchantments(ItemEnchantments.EMPTY);
		copy.setType(MinecraftKey.withDefaultNamespace("stone"));
		copy.setAmount(1);

		assertEquals(head, stack.type());
		assertEquals(2, stack.amount());
		assertTrue(stack.hasLegacyData());
		assertEquals(Optional.of("Alex"), stack.skullOwnerName());
		assertTrue(stack.enchantments().hasEnchantment(enchantment));
	}

	@Test
	void enchantmentEditsUpdateTheOwnedTagImmediatelyAndPreserveItOnFailure() {
		MinecraftKey sharpness = MinecraftKey.withDefaultNamespace("sharpness");
		for (int protocol : new int[]{47, 393, 404, 754}) {
			for (String type : new String[]{"diamond_sword", "enchanted_book"}) {
				ItemStack stack = new ItemStack(MinecraftKey.withDefaultNamespace(type), 1, protocol);
				stack.setEnchantments(ItemEnchantments.EMPTY);
				assertNull(stack.nbt());
				stack.setSkullOwnerName("Alex");
				stack.setEnchantments(ItemEnchantments.of(Collections.singletonMap(sharpness, 2)));
				String name = type.equals("enchanted_book") ? "StoredEnchantments" : protocol < 393 ? "ench" : "Enchantments";
				CompoundTag entry = stack.nbt().getListTag(name, CompoundTag.class).get(0);
				assertEquals(2, entry.getShort("lvl"));
				if (protocol < 393) assertEquals(16, entry.getShort("id"));
				else assertEquals("minecraft:sharpness", entry.getString("id"));
				assertEquals(2, stack.enchantments().enchantmentLevel(sharpness));
				if (protocol < 393) {
					CompoundTag before = stack.nbt();
					assertThrows(IllegalArgumentException.class, () -> stack.setEnchantments(
						ItemEnchantments.of(Collections.singletonMap(sharpness, 32768))
					));
					assertEquals(before, stack.nbt());
				}
				ItemStack copy = stack.copy();
				copy.setEnchantments(ItemEnchantments.EMPTY);
				assertNull(copy.nbt().get(name));
				assertFalse(copy.enchantments().hasEnchantments());
				assertEquals(Optional.of("Alex"), copy.skullOwnerName());
				assertEquals(2, stack.enchantments().enchantmentLevel(sharpness));
			}
		}
	}

	@Test
	void replacingTheTagAndChangingItemTypeImmediatelyChangesEnchantmentReads() {
		MinecraftKey sharpness = MinecraftKey.withDefaultNamespace("sharpness");
		for (int protocol : new int[]{47, 393, 404, 754}) {
			ItemStack stack = new ItemStack(MinecraftKey.withDefaultNamespace("diamond_sword"), 1, protocol);
			stack.setEnchantments(ItemEnchantments.of(Collections.singletonMap(sharpness, 1)));
			ItemEnchantments previous = stack.enchantments();
			CompoundTag tag = new CompoundTag();
			CompoundTag entry = new CompoundTag();
			if (protocol < 393) entry.putShort("id", (short) 16);
			else entry.putString("id", "minecraft:sharpness");
			entry.putShort("lvl", (short) 3);
			ListTag<CompoundTag> applied = new ListTag<>(CompoundTag.class);
			applied.add(entry);
			tag.put(protocol < 393 ? "ench" : "Enchantments", applied);
			CompoundTag storedEntry = entry.copy();
			storedEntry.putShort("lvl", (short) 7);
			ListTag<CompoundTag> stored = new ListTag<>(CompoundTag.class);
			stored.add(storedEntry);
			tag.put("StoredEnchantments", stored);
			stack.setTag(tag);
			tag.clear();
			assertEquals(1, previous.enchantmentLevel(sharpness));
			assertEquals(3, stack.enchantments().enchantmentLevel(sharpness));
			stack.setType(MinecraftKey.withDefaultNamespace("enchanted_book"));
			assertEquals(7, stack.enchantments().enchantmentLevel(sharpness));
			stack.setEnchantments(ItemEnchantments.EMPTY);
			assertNull(stack.nbt().get("StoredEnchantments"));
			stack.setType(MinecraftKey.withDefaultNamespace("diamond_sword"));
			assertEquals(3, stack.enchantments().enchantmentLevel(sharpness));
			stack.setTag(null);
			assertNull(stack.nbt());
			assertFalse(stack.enchantments().hasEnchantments());
		}
	}

	@Test
	void mutationCannotTurnAPresentStackIntoAnEmptySlot() {
		MinecraftKey stone = MinecraftKey.withDefaultNamespace("stone");
		MinecraftKey air = MinecraftKey.withDefaultNamespace("air");
		ItemStack stack = new ItemStack(stone, 1, 754);
		assertThrows(IllegalArgumentException.class, () -> new ItemStack(air, 1, 754));
		assertThrows(IllegalArgumentException.class, () -> new ItemStack(stone, -1, 754));
		assertThrows(IllegalArgumentException.class, () -> stack.setType(air));
		assertThrows(IllegalArgumentException.class, () -> stack.setAmount(0));
		assertEquals(stone, stack.type());
		assertEquals(1, stack.amount());
	}
}
