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
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.nbt.tag.Tag;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.Block;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.item.codec.ComponentItemStackCodec;
import de.jpx3.intave.item.codec.NbtItemStackProtocol393Codec;
import de.jpx3.intave.item.codec.NbtItemStackProtocol404Codec;
import de.jpx3.intave.item.codec.NbtItemStackProtocol47Codec;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import de.jpx3.intave.version.ServerProtocolVersion;
import io.netty.buffer.ByteBuf;

import java.util.*;

import static de.jpx3.intave.codec.JsonStreamCodecs.*;

public final class ItemStack implements Itemlike {
	public static final int DURABILITY_BAR_PIXELS = 13;
	private static final int FIRST_COMPONENT_PROTOCOL = 766;
	private static final MinecraftKey AIR = MinecraftKey.withDefaultNamespace("air");
	private static final MinecraftKey ENCHANTED_BOOK = MinecraftKey.withDefaultNamespace("enchanted_book");
	private static final MinecraftKey ENCHANTMENTS = MinecraftKey.withDefaultNamespace("enchantments");
	private static final MinecraftKey STORED_ENCHANTMENTS = MinecraftKey.withDefaultNamespace("stored_enchantments");
	private static final MinecraftKey PROFILE = MinecraftKey.withDefaultNamespace("profile");
	private static final MinecraftKey ELYTRA = MinecraftKey.withDefaultNamespace("elytra");
	private static final MinecraftKey GLIDER = MinecraftKey.withDefaultNamespace("glider");
	private static final MinecraftKey ATTACK_RANGE = MinecraftKey.withDefaultNamespace("attack_range");
	private static final MinecraftKey USE_COOLDOWN = MinecraftKey.withDefaultNamespace("use_cooldown");
	private static final MinecraftKey GOAT_HORN = MinecraftKey.withDefaultNamespace("goat_horn");
	private static final MinecraftKey INSTRUMENT = MinecraftKey.withDefaultNamespace("instrument");
	private static final int DEFAULT_HORN_TICKS = 140;
	private static final MinecraftKey FOOD = MinecraftKey.withDefaultNamespace("food");
	private static final MinecraftKey CONSUMABLE = MinecraftKey.withDefaultNamespace("consumable");
	private static final MinecraftKey USE_EFFECTS = MinecraftKey.withDefaultNamespace("use_effects");
	private static final MinecraftKey BLOCKS_ATTACKS = MinecraftKey.withDefaultNamespace("blocks_attacks");
	private static final MinecraftKey KINETIC_WEAPON = MinecraftKey.withDefaultNamespace("kinetic_weapon");
	private static final MinecraftKey PIERCING_WEAPON = MinecraftKey.withDefaultNamespace("piercing_weapon");
	private static final MinecraftKey MINIMUM_ATTACK_CHARGE = MinecraftKey.withDefaultNamespace("minimum_attack_charge");
	private static final MinecraftKey CHARGED_PROJECTILES = MinecraftKey.withDefaultNamespace("charged_projectiles");
	private static final MinecraftKey RIPTIDE = MinecraftKey.withDefaultNamespace("riptide");
	private static final MinecraftKey EQUIPPABLE = MinecraftKey.withDefaultNamespace("equippable");
	private static final MinecraftKey MAX_DAMAGE = MinecraftKey.withDefaultNamespace("max_damage");
	private static final MinecraftKey MAX_STACK_SIZE = MinecraftKey.withDefaultNamespace("max_stack_size");
	private static final MinecraftKey DAMAGE = MinecraftKey.withDefaultNamespace("damage");
	private static final MinecraftKey UNBREAKABLE = MinecraftKey.withDefaultNamespace("unbreakable");
	private static final MinecraftKey FIREWORK_ROCKET = MinecraftKey.withDefaultNamespace("firework_rocket");
	private static final MinecraftKey FIREWORKS = MinecraftKey.withDefaultNamespace("fireworks");

	private final int protocol;
	private MinecraftKey type;
	private int amount;
	private @Nullable Short legacyData;
	private @Nullable CompoundTag tag;
	private ItemComponentPatch components = ItemComponentPatch.EMPTY;

	/** The protocol determines the NBT or component format used by metadata getters and setters. */
	public ItemStack(MinecraftKey type, int amount, int protocol) {
		this.protocol = protocol;
		setType(type);
		setAmount(amount);
	}

	public static StreamCodec<ByteBuf, ByteBuf, ItemStack> codecFor(int protocol) {
		if (protocol < 393) {
			return new NbtItemStackProtocol47Codec(protocol);
		}
		if (protocol < 404) {
			return new NbtItemStackProtocol393Codec(protocol);
		}
		if (protocol < FIRST_COMPONENT_PROTOCOL) {
			return new NbtItemStackProtocol404Codec(protocol);
		}
		return new ComponentItemStackCodec(protocol);
	}

	public int protocol() {
		return protocol;
	}

	private boolean usesComponents() {
		return protocol >= FIRST_COMPONENT_PROTOCOL;
	}

	public MinecraftKey type() {
		return type;
	}

	public boolean hasAttackRange() {
		return protocol >= 774 && hasComponent(ATTACK_RANGE, vanillaSpear());
	}

	/** A durability or count update can leave the client's reach unchanged. */
	public boolean keepsAttackRange(@Nullable ItemStack next) {
		return protocol >= 774 && next != null && protocol == next.protocol && type.equals(next.type)
			&& components.removed().contains(ATTACK_RANGE) == next.components.removed().contains(ATTACK_RANGE)
			&& Objects.equals(components.get(ATTACK_RANGE), next.components.get(ATTACK_RANGE));
	}

	/** An absent component uses the player attribute. A malformed override has no reliable reach. */
	public @Nullable AttackRange attackRange() {
		if (!hasAttackRange()) {
			return AttackRange.STANDARD;
		}
		ItemComponentValue component = components.get(ATTACK_RANGE);
		return component == null ? AttackRange.SPEAR : AttackRange.fromComponent(component);
	}

	public static final class AttackRange {
		public static final AttackRange STANDARD = new AttackRange(0, 0, 0, 0, 0);
		// The wire patch omits unchanged defaults from Item.Properties.spear.
		private static final AttackRange SPEAR = new AttackRange(2, 4.5F, 2, 6.5F, 0.125F);

		private final float minimum;
		private final float maximum;
		private final float creativeMinimum;
		private final float creativeMaximum;
		private final float margin;

		private AttackRange(float minimum, float maximum, float creativeMinimum, float creativeMaximum, float margin) {
			this.minimum = minimum;
			this.maximum = maximum;
			this.creativeMinimum = creativeMinimum;
			this.creativeMaximum = creativeMaximum;
			this.margin = margin;
		}

		private static @Nullable AttackRange fromComponent(ItemComponentValue component) {
			try {
				return new AttackRange(
					field(component, "min_reach", 64), field(component, "max_reach", 64),
					field(component, "min_creative_reach", 64), field(component, "max_creative_reach", 64),
					field(component, "hitbox_margin", 1)
				);
			} catch (ClassCastException | IllegalArgumentException malformed) {
				return null;
			}
		}

		private static float field(ItemComponentValue component, String name, float upperBound) {
			ItemComponentValue field = component.field(name);
			float value = field == null ? Float.NaN : field.number().floatValue();
			if (!Float.isFinite(value)) {
				throw new IllegalArgumentException(name);
			}
			return Math.max(0, Math.min(upperBound, value));
		}

		public float minimum(boolean creative) {
			return creative ? creativeMinimum : minimum;
		}

		public float maximum(boolean creative) {
			return creative ? creativeMaximum : maximum;
		}

		public double maximumReach(double attributeReach, boolean creative) {
			return this == STANDARD ? attributeReach : maximum(creative) + margin;
		}

		public boolean allowsHit(double distance, boolean creative) {
			return this == STANDARD || (distance >= minimum(creative) - margin && distance <= maximum(creative) + margin);
		}

		public double hitboxMargin() {
			return margin;
		}
	}

	public MinecraftKey cooldownGroup() {
		ItemComponentValue component = components.get(USE_COOLDOWN);
		ItemComponentValue group = component == null ? null : component.field("cooldown_group");
		return group == null ? type : MinecraftKey.parse(group.string());
	}

	public boolean playableGoatHorn() {
		// Before 1.21.5 a missing instrument falls back to the first horn in the instrument tag.
		return GOAT_HORN.equals(type) && (protocol < 770 || hasComponent(INSTRUMENT, true));
	}

	public int goatHornCooldownTicks() {
		if (!playableGoatHorn()) return 0;
		ItemComponentValue instrument = components.get(INSTRUMENT);
		if (instrument == null) return DEFAULT_HORN_TICKS;
		// 1.21.5 through 1.21.11 wrap the holder in a holder-or-key component.
		ItemComponentValue holder = protocol >= 770 && protocol < 775 ? instrument.field("holder") : instrument;
		ItemComponentValue value = holder == null ? null : holder.field("value");
		// Registry references carry no duration. Predict the vanilla value until server feedback.
		if (value == null) return DEFAULT_HORN_TICKS;
		Number duration = value.field("use_duration").number();
		return protocol < 768 ? duration.intValue() : (int) (duration.floatValue() * 20.0F);
	}

	public String describeForInventoryDebug() {
		String name = "minecraft".equals(type.namespace()) ? type.path().replace('_', ' ') : type.fullKey();
		String stack = amount == 1 ? name : name + " ×" + amount;
		if (legacyData != null && legacyData != 0) return stack + " (data " + legacyData + ")";
		int damage = tagOrComponentDamage();
		return damage == 0 ? stack : stack + " (damage " + damage + ")";
	}

	private int tagOrComponentDamage() {
		if (usesComponents()) return componentInt(DAMAGE, 0);
		return tag == null ? 0 : tag.getInt("Damage", 0);
	}

	public int damage() {
		return protocol < 393 ? legacyDataOrZero() : tagOrComponentDamage();
	}

	private int maxDamage() {
		int base = EquipmentDefaults.value("max_damage", type, 0);
		if (!damageable(base)) return 0;
		return usesComponents() ? componentInt(MAX_DAMAGE, base) : base;
	}

	/** Remaining durability before display rounding, or null if the stack cannot take damage. */
	public @Nullable Float durabilityFraction() {
		int maximum = maxDamage();
		if (maximum <= 0) return null;
		int used = Math.max(0, Math.min(damage(), maximum));
		return (maximum - used) / (float) maximum;
	}

	/** Filled pixels in the inventory durability bar. A pristine or unbreakable stack has no bar. */
	public OptionalInt durabilityBarWidth() {
		int damage = damage();
		if (damage <= 0) return OptionalInt.empty();
		int maximum = maxDamage();
		if (maximum <= 0) return OptionalInt.empty();
		float pixelsUsed = Math.min(damage, maximum) * (float) DURABILITY_BAR_PIXELS / maximum;
		return OptionalInt.of(Math.round(DURABILITY_BAR_PIXELS - pixelsUsed));
	}

	/** ElytraItem.use before 1.21.2, then Item.use and Equippable.swapWithEquipmentSlot. */
	public @Nullable EquipmentSlot elytraEquipSlotOnUse(int clientProtocol) {
		if (clientProtocol < 107 || !ELYTRA.equals(type)) return null;
		if (clientProtocol < 768) return EquipmentSlot.CHEST;
		if (hasComponent(CONSUMABLE, false) || components.removed().contains(EQUIPPABLE)) return null;
		ItemComponentValue component = components.get(EQUIPPABLE);
		if (component == null) return EquipmentSlot.CHEST;
		ItemComponentValue swappable = component.field("swappable");
		if (swappable != null && !swappable.bool()) return null;
		EquipmentSlot slot = equipmentSlot();
		// Before 1.21.5 Player.canUseSlot rejects BODY and use ignores allowed_entities.
		if (clientProtocol < 770) return slot == EquipmentSlot.BODY || slot == EquipmentSlot.SADDLE ? null : slot;
		ItemComponentValue allowed = component.field("allowed_entities");
		return allowed == null || allowsPlayer(allowed, clientProtocol) ? slot : null;
	}

	private boolean allowsPlayer(ItemComponentValue allowed, int clientProtocol) {
		ItemComponentValue tag = allowed.field("tag");
		if (tag != null) {
			// The only vanilla entity type tag containing players, introduced in 1.21.9.
			return clientProtocol >= 773 && MinecraftKey.parse(tag.string()).fullKey().equals("minecraft:cannot_be_pushed_onto_boats");
		}
		// Entity IDs on the item wire, from registry/entity_ids for 1.21.5 through 26.4.1.
		int index = protocol - 770;
		if (index < 0 || index >= EquipmentDefaults.PLAYER_IDS.length) return false;
		for (ItemComponentValue id : allowed.field("ids").elements()) {
			if (id.number().intValue() == EquipmentDefaults.PLAYER_IDS[index]) return true;
		}
		return false;
	}

	public @Nullable EquipmentSlot usableGliderSlot() {
		boolean elytra = ELYTRA.equals(type);
		if (protocol < 768) {
			if (protocol < 107 || !elytra) return null;
			return damage() < componentInt(MAX_DAMAGE, 432) - 1 ? EquipmentSlot.CHEST : null;
		}

		if (!hasComponent(GLIDER, elytra)) return null;
		return nextDamageWillBreak() ? null : equipmentSlot();
	}

	public boolean nextDamageWillBreak() {
		int baseDurability = EquipmentDefaults.value("max_damage", type, 0);
		int maxDamage = usesComponents() ? componentInt(MAX_DAMAGE, baseDurability) : baseDurability;
		return damageable(baseDurability) && tagOrComponentDamage() >= maxDamage - 1;
	}

	private boolean damageable(int baseDurability) {
		if (!usesComponents()) return baseDurability > 0 && (tag == null || !tag.getBoolean("Unbreakable", false));
		return hasComponent(MAX_DAMAGE, baseDurability > 0)
			&& hasComponent(DAMAGE, baseDurability > 0) && !hasComponent(UNBREAKABLE, false);
	}

	public boolean isDamaged() {
		return damage() > 0 && damageable(EquipmentDefaults.value("max_damage", type, 0));
	}

	/** The flight power used for rocket tracking, or zero when this stack is not a rocket. */
	public int fireworkPower() {
		if (!type.equals(protocol < 393 ? FIREWORKS : FIREWORK_ROCKET)) return 0;
		if (usesComponents()) {
			ItemComponentValue fireworks = components.get(FIREWORKS);
			return fireworks == null ? 1 : Math.max(1, fireworks.field("flight_duration").number().intValue());
		}
		CompoundTag fireworks = tag == null ? null : tag.getCompoundTag("Fireworks");
		return fireworks == null ? 1 : Math.max(1, fireworks.getByte("Flight", (byte) 0));
	}

	/** Preferred equipment slot, if the client recognizes one for this item. */
	public @Nullable EquipmentSlot equipmentSlot() {
		if (protocol < 768 && "minecraft".equals(type.namespace())) {
			if (protocol >= 107 && type.path().equals("shield")) return EquipmentSlot.OFF_HAND;
			if (protocol < 393 && (type.path().equals("skull") || type.path().equals("pumpkin"))) return EquipmentSlot.HEAD;
		}
		if (components.removed().contains(EQUIPPABLE)) return null;
		ItemComponentValue equippable = components.get(EQUIPPABLE);
		int id = equippable == null
			? EquipmentDefaults.value("equippable", type, -1)
			: equippable.field("slot").number().intValue();
		EquipmentSlot slot = EquipmentSlot.fromComponentId(id);
		if (slot == EquipmentSlot.SADDLE && protocol < 770 || slot == EquipmentSlot.BODY && protocol < 768) return null;
		return slot;
	}

	private boolean hasComponent(MinecraftKey key, boolean presentByDefault) {
		return components.get(key) != null || presentByDefault && !components.removed().contains(key);
	}

	public boolean hasFood(boolean defaultFood) {
		return hasComponent(FOOD, defaultFood);
	}

	public boolean hasConsumable(boolean defaultConsumable) {
		return protocol < 768 || hasComponent(CONSUMABLE, defaultConsumable);
	}

	public boolean takesTimeToConsume() {
		ItemComponentValue component = components.get(protocol < 768 ? FOOD : CONSUMABLE);
		if (component == null) return true;
		float seconds = component.field(protocol < 768 ? "eat_seconds" : "consume_seconds").number().floatValue();
		return (int) (seconds * 20.0F) > 0;
	}

	public boolean canAlwaysEat(boolean defaultValue) {
		ItemComponentValue food = components.get(FOOD);
		return food == null ? defaultValue : food.field("can_always_eat").bool();
	}

	public int foodNutrition(int defaultValue) {
		ItemComponentValue food = components.get(FOOD);
		if (food == null) {
			return components.removed().contains(FOOD) ? 0 : defaultValue;
		}
		return food.field("nutrition").number().intValue();
	}

	public boolean blocksAttacks() {
		return protocol >= 770 && hasComponent(BLOCKS_ATTACKS, type.fullKey().equals("minecraft:shield"));
	}

	public boolean vanillaSword() {
		return type.namespace().equals("minecraft") && type.path().endsWith("_sword");
	}

	public boolean vanillaSpear() {
		return protocol >= 774 && type.namespace().equals("minecraft") && type.path().endsWith("_spear");
	}

	public boolean hasKineticWeapon() {
		return hasComponent(KINETIC_WEAPON, vanillaSpear());
	}

	/** Only piercing attacks send STAB. A component patch can remove either requirement. */
	public float minimumStabCharge() {
		if (protocol < 774 || !hasComponent(PIERCING_WEAPON, vanillaSpear())
			|| components.removed().contains(MINIMUM_ATTACK_CHARGE)) return 0;
		ItemComponentValue charge = components.get(MINIMUM_ATTACK_CHARGE);
		if (charge != null) return charge.number().floatValue();
		return vanillaSpear() ? 1.0F : 0;
	}

	public @Nullable ItemComponentValue useEffects() {
		return components.get(USE_EFFECTS);
	}

	public boolean defaultSpearUseEffects() {
		return vanillaSpear() && !components.removed().contains(USE_EFFECTS);
	}

	public boolean crossbowLoaded() {
		if (!usesComponents()) return tag != null && tag.getBoolean("Charged", false);
		ItemComponentValue charged = components.get(CHARGED_PROJECTILES);
		return charged != null && !charged.elements().isEmpty();
	}

	public int riptideLevel() {
		return "minecraft:trident".equals(type.fullKey()) ? appliedEnchantments().enchantmentLevel(RIPTIDE) : 0;
	}

	private int componentInt(MinecraftKey key, int defaultValue) {
		ItemComponentValue value = components.get(key);
		if (value != null) return value.number().intValue();
		return components.removed().contains(key) ? 0 : defaultValue;
	}

	private static final class EquipmentDefaults {
		private static final int[] PLAYER_IDS = {148, 149, 149, 151, 155, 155, 156, 159, 161, 161};
		// Extracted from the vanilla item component exports for 1.21.2 through 26.3.
		// Saddle gained an equippable default in protocol 770, when its slot ID was introduced.
		private static final Map<String, Map<String, Integer>> VALUES = decodeFromString(
			stringMapCodec(stringMapCodec(INTEGER)), Resources.resourceFromJarOrBuild("registry/item_equipment_defaults.json").readAsString()
		);

		static int value(String component, MinecraftKey item, int fallback) {
			return VALUES.get(component).getOrDefault(item.fullKey(), fallback);
		}
	}

	public Material material() {
		if (!type.namespace().equals("minecraft")) {
			return Material.AIR;
		}
		if (protocol < ProtocolVersions.VER_1_13 && ItemRegistry.supportedProtocolVersions().contains(protocol)) {
			int id = ItemRegistry.forProtocol(protocol).idOf(type);
			if (id >= 0 && id < 256) {
				BlockRegistry registry = Blocks.forProtocol(protocol);
				int state = id << 4 | (legacyDataOrZero() & 15);
				if (registry.hasStateId(state)) {
					return registry.stateById(state).material();
				}
			}
			// These legacy items used separate IDs from the blocks they place.
			switch (type.path()) {
				case "bed": return Material.RED_BED;
				case "banner": return Material.WHITE_BANNER;
				case "wooden_door": return Material.OAK_DOOR;
				case "reeds": return Material.SUGAR_CANE;
				case "melon": return Material.MELON_SLICE;
				case "netherbrick": return Material.NETHER_BRICK;
			}
		}
		switch (type.path()) {
			case "grass": return Material.SHORT_GRASS;
			case "grass_path": return Material.DIRT_PATH;
			case "chain": return Material.IRON_CHAIN;
			case "sign": return Material.OAK_SIGN;
		}
		Material material = Material.getMaterial(type.path().toUpperCase(Locale.ROOT));
		return material == null ? Material.AIR : material;
	}

	/** @deprecated Use {@link #material()} unless calling Bukkit. */
	@Deprecated
	public Optional<org.bukkit.Material> bukkitMaterial() {
		String name = type.path().toUpperCase(Locale.ROOT);
		if (MinecraftVersions.VER1_13_0.below()) {
			int server = ServerProtocolVersion.current();
			int id;
			if (protocol >= ProtocolVersions.VER_1_13 && ItemRegistry.supportedProtocolVersions().contains(protocol)
				&& ItemRegistry.forProtocol(protocol).idOf(type) >= 0) {
				if (name.equals("GRASS")) {
					name = "SHORT_GRASS";
				} else if (name.equals("GRASS_PATH")) {
					name = "DIRT_PATH";
				} else if (name.equals("SIGN")) {
					name = "OAK_SIGN";
				}
				id = LegacyBukkitMaterials.itemId(server, name, type);
			} else {
				id = ItemRegistry.forProtocol(server).idOf(type);
			}
			if (id < 0) {
				return Optional.empty();
			}
			if (LegacyBukkitMaterials.HAS_NUMERIC_IDS) {
				return Optional.ofNullable(org.bukkit.Material.getMaterial(id));
			}
		}
		return Optional.ofNullable(org.bukkit.Material.getMaterial(name));
	}

	// Recordings can emulate a legacy server while running against a modern Bukkit API.
	private static final class LegacyBukkitMaterials {
		static final boolean HAS_NUMERIC_IDS = hasNumericIds();

		private static int itemId(int server, String name, MinecraftKey type) {
			ItemRegistry items = ItemRegistry.forProtocol(server);
			// Some block items had their own item ID, or shared a name with a different block.
			switch (name) {
				case "DEAD_BUSH": return items.idOf(MinecraftKey.withDefaultNamespace("deadbush"));
				case "NETHER_BRICK": return items.idOf(MinecraftKey.withDefaultNamespace("netherbrick"));
				case "MELON_SLICE": return items.idOf(MinecraftKey.withDefaultNamespace("melon"));
				case "OAK_SIGN": return items.idOf(MinecraftKey.withDefaultNamespace("sign"));
				case "OAK_DOOR": return items.idOf(MinecraftKey.withDefaultNamespace("wooden_door"));
				case "SUGAR_CANE": return items.idOf(MinecraftKey.withDefaultNamespace("reeds"));
			}
			// Restrict variants to those present at flattening, excluding later additions like piglin heads.
			if (name.endsWith("_BANNER") || name.endsWith("_BED") || name.endsWith("_HEAD") || name.endsWith("_SKULL")) {
				if (ItemRegistry.forProtocol(ProtocolVersions.VER_1_13).idOf(type) < 0) {
					return -1;
				}
				if (name.endsWith("_BANNER")) {
					return items.idOf(MinecraftKey.withDefaultNamespace("banner"));
				}
				if (name.endsWith("_BED")) {
					return server >= ProtocolVersions.VER_1_12 || name.equals("RED_BED") ? items.idOf(MinecraftKey.withDefaultNamespace("bed")) : -1;
				}
				return server >= ProtocolVersions.VER_1_9 || !name.equals("DRAGON_HEAD") ? items.idOf(MinecraftKey.withDefaultNamespace("skull")) : -1;
			}
			// Use the default state so a slab resolves to its single, placeable block ID.
			BlockRegistry blocks = Blocks.forProtocol(server);
			Block block = blocks.get(name);
			if (block != null) {
				int blockId = blocks.defaultStateId(block.material()) >> 4;
				if (items.keyById(blockId) != null) {
					return blockId;
				}
			}
			return items.idOf(type);
		}

		private static boolean hasNumericIds() {
			try {
				org.bukkit.Material.class.getMethod("getMaterial", int.class);
				return true;
			} catch (NoSuchMethodException ignored) {
				return false;
			}
		}
	}

	public void setType(MinecraftKey type) {
		Objects.requireNonNull(type, "type");
		if (AIR.equals(type)) {
			throw new IllegalArgumentException("An item stack must contain an item");
		}
		this.type = type;
	}

	public int amount() {
		return amount;
	}

	public int maxStackSize() {
		if (components.removed().contains(MAX_STACK_SIZE)) return 1;
		ItemComponentValue override = components.get(MAX_STACK_SIZE);
		if (override != null) return override.number().intValue();
		String key = type.fullKey();
		if (protocol < 765 && key.equals("minecraft:decorated_pot")) return 1;
		return StackLimits.VANILLA.getOrDefault(key, 64);
	}

	private static final class StackLimits {
		// Vanilla item registrations and component defaults. The usual stack limit is 64.
		private static final Map<String, Integer> VANILLA = decodeFromString(stringMapCodec(INTEGER),
			Resources.resourceFromJarOrBuild("registry/item_stack_limits.json").readAsString());
	}

	/** Vanilla stack identity excludes the count. Legacy stacks carry damage and NBT on the wire. */
	public boolean sameItemAndComponents(ItemStack other) {
		return type.equals(other.type) && legacyDataOrZero() == other.legacyDataOrZero() && Objects.equals(tag, other.tag)
			&& components.equals(other.components);
	}

	/** Legacy clients compare variant data when the previously held stack is not damageable. */
	public boolean keepsAttackCooldown(ItemStack next) {
		if (!type.equals(next.type)) return false;
		if (protocol >= 393 || legacyDataOrZero() == next.legacyDataOrZero()) return true;
		return EquipmentDefaults.value("max_damage", type, 0) > 0 && (tag == null || !tag.getBoolean("Unbreakable", false));
	}

	public int itemAndComponentsHash() {
		int hash = 31 * type.hashCode() + legacyDataOrZero();
		return 31 * (31 * hash + Objects.hashCode(tag)) + components.hashCode();
	}

	private int legacyDataOrZero() {
		return legacyData == null ? 0 : legacyData;
	}

	/** Compares complete stacks, including their counts. Two empty slots match. */
	public static boolean matches(@Nullable ItemStack first, @Nullable ItemStack second) {
		return first == second || first != null && second != null
			&& first.amount == second.amount && first.sameItemAndComponents(second);
	}

	public boolean mayStackWith(ItemStack other) {
		if (!usesComponents() || !other.usesComponents() || components.equals(other.components)) {
			return sameItemAndComponents(other);
		}
		return type.equals(other.type) && maxStackSize() == other.maxStackSize() && components.mayMatch(other.components);
	}

	public void setAmount(int amount) {
		if (amount <= 0) {
			throw new IllegalArgumentException("Item amount must be positive");
		}
		this.amount = amount;
	}

	public ItemEnchantments enchantments() {
		return usesComponents() ? enchantments(EnchantmentRegistry.forProtocol(protocol)) : nbtEnchantments();
	}

	/** Enchantments applied to this stack, independent of any enchantments stored in a book. */
	public ItemEnchantments appliedEnchantments() {
		if (!ENCHANTED_BOOK.equals(type)) return enchantments();
		if (usesComponents()) return ItemEnchantments.fromComponent(components.get(ENCHANTMENTS), EnchantmentRegistry.forProtocol(protocol));
		return ItemEnchantments.fromNbt(tag == null ? null : tag.getListTag(protocol < 393 ? "ench" : "Enchantments", CompoundTag.class), protocol);
	}

	public ItemEnchantments enchantments(EnchantmentRegistry registry) {
		return usesComponents()
			? ItemEnchantments.fromComponent(components.get(enchantmentComponent()), registry)
			: nbtEnchantments();
	}

	private ItemEnchantments nbtEnchantments() {
		ListTag<CompoundTag> list = tag == null ? null : tag.getListTag(enchantmentTag(), CompoundTag.class);
		return ItemEnchantments.fromNbt(list, protocol);
	}

	public void setEnchantments(ItemEnchantments enchantments) {
		Objects.requireNonNull(enchantments, "enchantments");
		if (usesComponents()) {
			setEnchantments(enchantments, EnchantmentRegistry.forProtocol(protocol));
		} else {
			setNbtEnchantments(enchantments);
		}
	}

	/** Encodes enchantment references using the connection's registry order. */
	public void setEnchantments(ItemEnchantments enchantments, EnchantmentRegistry registry) {
		Objects.requireNonNull(enchantments, "enchantments");
		Objects.requireNonNull(registry, "registry");
		if (usesComponents()) {
			MinecraftKey key = enchantmentComponent();
			ItemComponentValue previous = components.get(key);
			Boolean showInTooltip = null;
			if (protocol < 770) {
				showInTooltip = previous == null || previous.field("show_in_tooltip").bool();
			}
			components = components.with(key, enchantments.toComponent(registry, showInTooltip));
		} else {
			setNbtEnchantments(enchantments);
		}
	}

	private void setNbtEnchantments(ItemEnchantments enchantments) {
		String name = enchantmentTag();
		if (enchantments.hasEnchantments()) {
			ListTag<CompoundTag> list = enchantments.toNbt(protocol);
			getOrCreateTag().put(name, list);
		} else if (tag != null) {
			tag.remove(name);
		}
	}

	private MinecraftKey enchantmentComponent() {
		return ENCHANTED_BOOK.equals(type) ? STORED_ENCHANTMENTS : ENCHANTMENTS;
	}

	private String enchantmentTag() {
		if (ENCHANTED_BOOK.equals(type)) {
			return "StoredEnchantments";
		}
		return protocol < 393 ? "ench" : "Enchantments";
	}

	public boolean hasSkullOwnerName() {
		return skullOwnerName().isPresent();
	}

	public Optional<String> skullOwnerName() {
		if (usesComponents()) {
			return Optional.ofNullable(components.get(PROFILE))
				.map(profile -> profile.field("name"))
				.map(ItemComponentValue::string);
		}
		Tag owner = tag == null ? null : tag.get("SkullOwner");
		if (owner instanceof StringTag) {
			return Optional.of(((StringTag) owner).getValue());
		}
		if (owner instanceof CompoundTag) {
			return Optional.ofNullable(((CompoundTag) owner).getString("Name", null));
		}
		return Optional.empty();
	}

	public void setSkullOwnerName(@Nullable String name) {
		if (usesComponents()) {
			setProfileComponentName(name);
			return;
		}
		CompoundTag profile = tag == null ? null : tag.getCompoundTag("SkullOwner");
		if (name != null) {
			if (profile == null) {
				getOrCreateTag().putString("SkullOwner", name);
			} else {
				profile.putString("Name", name);
			}
		} else if (profile != null) {
			profile.remove("Name");
			if (profile.isEmpty()) {
				tag.remove("SkullOwner");
			}
		} else if (tag != null) {
			tag.remove("SkullOwner");
		}
	}

	private void setProfileComponentName(@Nullable String name) {
		ItemComponentValue profile = components.get(PROFILE);
		if (profile == null && name == null) {
			return;
		}
		Map<String, ItemComponentValue> fields = new LinkedHashMap<>();
		if (profile == null) {
			fields.put("properties", ItemComponentValue.list(Collections.emptyList()));
		} else {
			fields.putAll(profile.fields());
		}
		if (name == null) {
			fields.remove("name");
			if (fields.containsKey("complete")) {
				fields.put("complete", ItemComponentValue.of(false));
			}
		} else {
			fields.put("name", ItemComponentValue.of(name));
		}
		components = components.with(PROFILE, ItemComponentValue.fields(fields));
	}

	private CompoundTag getOrCreateTag() {
		if (tag == null) {
			tag = new CompoundTag();
		}
		return tag;
	}

	/** Returns a detached copy of the stack's NBT. */
	public @Nullable CompoundTag nbt() {
		return tag == null ? null : tag.copy();
	}

	/** Replaces the stack's NBT with an independent copy. */
	public void setTag(@Nullable CompoundTag tag) {
		if (usesComponents()) {
			throw new IllegalStateException("Component stacks carry a component patch, not legacy NBT");
		}
		this.tag = tag == null ? null : tag.copy();
	}

	/** Returns the explicit changes to the item's default components. */
	public ItemComponentPatch components() {
		return components;
	}

	public void setComponents(ItemComponentPatch components) {
		if (!usesComponents()) {
			throw new IllegalStateException("NBT stacks do not carry data components");
		}
		this.components = Objects.requireNonNull(components, "components");
	}

	public boolean hasLegacyData() {
		return legacyData != null;
	}

	public @Nullable Short legacyData() {
		return legacyData;
	}

	public void setLegacyData(@Nullable Short legacyData) {
		this.legacyData = legacyData;
	}

	/**
	 * Returns an independent copy, including all data outside the exposed fields.
	 */
	public ItemStack copy() {
		return copyWithAmount(amount);
	}

	public ItemStack copyWithAmount(int amount) {
		ItemStack copy = new ItemStack(type, amount, protocol);
		copy.legacyData = legacyData;
		copy.tag = nbt();
		copy.components = components;
		return copy;
	}
}
