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

package de.jpx3.intave.player;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.movement.physics.environment.SimulationEnvironment;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.klass.Lookup;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.util.*;
import java.util.stream.Collectors;

import static de.jpx3.intave.player.Enchantments.tridentRiptideEnchanted;

public final class ItemProperties {
  private static final MinecraftVersion USE_EFFECTS_VERSION = new MinecraftVersion("1.21.11");
  private static final ItemUseProfile DEFAULT_USE_PROFILE = new ItemUseProfile(false, 0.2F);
  private static final ItemUseProfile SPEAR_USE_PROFILE = new ItemUseProfile(true, 1.0F);
  public static final MinecraftKey FISHING_ROD = MinecraftKey.withDefaultNamespace("fishing_rod");
  public static final Material ITEM_TRIDENT = materialByName("TRIDENT");
  public static final Material CROSSBOW = materialByName("CROSSBOW");
  private static final Set<Material> materialSwordItems = EnumSet.noneOf(Material.class);
  private static final Set<Material> materialTrapdoorItems = EnumSet.noneOf(Material.class);
  private static final Set<Material> foodLevelConstraintFoodItems = EnumSet.noneOf(Material.class);
  private static final Set<Material> nonFoodLevelConstraintFoodItems = EnumSet.noneOf(Material.class);

  public static void setup() {
    try {
      loadDefaultUseItems();
      loadFoodItems();
    } catch (Exception exception) {
      throw new IllegalStateException(exception);
    }
  }

  private static final Set<String> FOOD_NAMES = new HashSet<>(Arrays.asList(
      "apple", "bread", "porkchop", "cooked_porkchop",
      "pork", "grilled_pork", "cookie", "melon", "beef", "raw_beef",
      "cooked_beef", "chicken", "cooked_chicken", "rotten_flesh",
      "spider_eye", "baked_potato", "poisonous_potato", "golden_carrot",
      "pumpkin_pie", "rabbit", "cooked_rabbit", "mutton", "cooked_mutton",
      "mushroom_soup", "raw_fish", "cooked_fish", "raw_chicken",
      "carrot_item", "potato_item", "rabbit_stew", "beetroot", "beetroot_soup",
      "carrot", "cod", "cooked_cod", "cooked_salmon", "dried_kelp", "glow_berries",
      "melon_slice", "mushroom_stew", "potato", "pufferfish", "salmon", "sweet_berries",
      "tropical_fish", "fish", "suspicious_stew"
    ));
  private static final Set<String> ALWAYS_EDIBLE = new HashSet<>(Arrays.asList(
    "golden_apple", "enchanted_golden_apple", "chorus_fruit"));

  private static void loadFoodItems() {
    materialListConvert(FOOD_NAMES, foodLevelConstraintFoodItems);
    materialListConvert(ALWAYS_EDIBLE, nonFoodLevelConstraintFoodItems);
  }

  private static void materialListConvert(Collection<String> input, Set<? super Material> output) {
    input.stream().map(ItemProperties::materialByName).filter(Objects::nonNull).forEach(output::add);
  }

  private static void loadDefaultUseItems() {
    materialTrapdoorItems.addAll(materialsMatching("TRAP_DOOR"));
    materialTrapdoorItems.addAll(materialsMatching("TRAPDOOR"));
    materialSwordItems.addAll(materialsMatching("SWORD"));
  }

  public static boolean canItemBeUsed(User user, @Nullable ItemStack itemStack) {
    return itemUseProfile(user, itemStack) != null;
  }

  public static boolean startsUsingOnBlock(
    User user, @Nullable ItemStack itemStack
  ) {
    return itemStack != null
      && itemStack.getType().name().equals("BRUSH")
      && user.protocolVersion() >= ProtocolMetadata.VER_1_19_4;
  }

  @Nullable
  public static ItemUseProfile itemUseProfile(User user, @Nullable ItemStack stack, int inventorySlot) {
    if (stack != null && stack.getType().name().equals("SHIELD")
      && user.meta().inventory().playerInventory().shieldOnCooldown(inventorySlot)) {
      return null;
    }
    return itemUseProfile(user, stack);
  }

  @Nullable
  public static ItemUseProfile itemUseProfile(User user, @Nullable ItemStack itemStack) {
    if (!isUsableItem(user, itemStack)) {
      return null;
    }
    if (user.protocolVersion() < ProtocolMetadata.VER_1_21_11) {
      return DEFAULT_USE_PROFILE;
    }
    return componentUseProfile(itemStack);
  }

  private static boolean isUsableItem(User user, @Nullable ItemStack itemStack) {
    Material type = itemStack == null ? Material.AIR : itemStack.getType();
    int protocolVersion = user.protocolVersion();
    if (/*ITEM_TRIDENT != null && */type == ITEM_TRIDENT) {
      return protocolVersion >= ProtocolMetadata.VER_1_13 && tridentUsable(user, itemStack);
    }

    if (type == Material.BOW) {
      return projectileAvailable(user, false);
    }
    if (type == CROSSBOW) {
      return canChargeCrossbow(user, itemStack);
    }
    boolean useItem = isDefaultUseItem(type, protocolVersion);
    boolean potion = drinkablePotion(itemStack);
    boolean sword = materialSwordItems.contains(type) && swordBlockable(user.player());
    boolean kineticWeapon = itemStack != null
      && protocolVersion >= ProtocolMetadata.VER_1_21_11
      && itemMetaComponent(itemStack, "hasKineticWeapon", "getKineticWeapon") != null;
    return sword || useItem || potion || kineticWeapon || consumableItem(user, itemStack);
  }

  public static boolean canChargeCrossbow(User user, @Nullable ItemStack itemStack) {
    if (user.protocolVersion() < ProtocolMetadata.VER_1_14
      || itemStack == null || itemStack.getType() != CROSSBOW) {
      return false;
    }
    return crossbowCanStartUsing(crossbowLoaded(itemStack), projectileAvailable(user, true));
  }

  static boolean crossbowCanStartUsing(boolean charged, boolean projectileAvailable) {
    return !charged && projectileAvailable;
  }

  public static boolean crossbowLoaded(ItemStack itemStack) {
    if (itemStack == null) {
      return false;
    }
    if (itemStack.getType() != CROSSBOW) {
      return false;
    }
    ItemMeta meta = itemStack.getItemMeta();
    if (meta == null) {
      return false;
    }
    Class<?> clazz = meta.getClass();
    try {
      return (boolean) clazz.getMethod("hasChargedProjectiles").invoke(meta);
    } catch (Exception e) {
      return false;
    }
  }

  public static boolean isBow(Material type) {
    return type == Material.BOW;
  }

  public static boolean isPotion(Material type) {
    return type == Material.POTION;
  }

  public static boolean swordBlockable(Player player) {
    User user = UserRepository.userOf(player);
    ProtocolMetadata protocol = user.meta().protocol();
    return protocol.swordBlockingPossible() || protocol.viaVersionShieldBlockReplacement();
  }

  public static boolean foodConsumable(User user, Material type) {
    return isFood(type) && foodAllowed(user, alwaysEdible(type, user.protocolVersion()));
  }

  public static boolean foodConsumable(User user, @Nullable ItemStack itemStack) {
    if (itemStack == null) {
      return false;
    }
    if (!hasItemMeta(itemStack)) {
      return foodConsumable(user, itemStack.getType());
    }
    int protocolVersion = user.protocolVersion();
    Object foodComponent = protocolVersion >= ProtocolMetadata.VER_1_20_5
      ? itemMetaComponent(itemStack, "hasFood", "getFood") : null;
    if (foodComponent != null) {
      return componentUsePossible(user, itemStack, foodComponent);
    }
    return foodConsumable(user, itemStack.getType());
  }

  private static boolean foodAllowed(User user, boolean alwaysEdible) {
    AbilityMetadata abilityData = user.meta().abilities();
    boolean creative = abilityData.inGameMode(GameMode.CREATIVE);
    int protocolVersion = user.protocolVersion();
    if (creative && protocolVersion < ProtocolMetadata.VER_1_15) {
      return false;
    }
    if (alwaysEdible || creative) {
      return true;
    }
    Player player = user.player();
    return player != null && player.getFoodLevel() < 20;
  }

  static boolean alwaysEdible(Material type, int protocolVersion) {
    return nonFoodLevelConstraintFoodItems.contains(type)
      || type != null && type.name().equals("SUSPICIOUS_STEW")
      && protocolVersion >= ProtocolMetadata.VER_1_17;
  }

  public static boolean isSwordItem(@Nullable ItemStack itemStack) {
    Material type = itemStack == null ? Material.AIR : itemStack.getType();
    return materialSwordItems.contains(type);
  }

  public static boolean isTrapdoor(Material material) {
    return materialTrapdoorItems.contains(material);
  }

  private static boolean tridentUsable(User user, ItemStack itemStack) {
    return !tridentRiptideEnchanted(itemStack) || wetForRiptide(user);
  }

  private static boolean wetForRiptide(User user) {
    Player player = user.player();
    World world = player.getWorld();
    SimulationEnvironment movementData = user.meta().movement();
    return movementData.inWater() || world.isThundering() || world.hasStorm();
  }

  private static List<Material> materialsMatching(String name) {
    return Arrays.stream(Material.values())
      .filter(material -> material.name().toLowerCase().contains(name.toLowerCase()))
      .collect(Collectors.toList());
  }

  private static Material materialByName(String name) {
    Material material = Material.getMaterial(name);
    if (material != null) {
      return material;
    }
    for (Material materiall : Material.values()) {
      if (materiall.name().equalsIgnoreCase(name)) {
        return materiall;
      }
    }
    return null;
  }

  private static boolean projectileAvailable(User user, boolean crossbow) {
    if (user.meta().abilities().inGameMode(GameMode.CREATIVE)) {
      return true;
    }
    return user.meta().inventory().playerInventory().hasProjectile(user.protocolVersion(), crossbow);
  }

  static boolean isDefaultUseItem(Material type, int protocolVersion) {
    return type != null && isDefaultUseItem(type.name(), protocolVersion);
  }

  private static boolean isDefaultUseItem(String name, int protocolVersion) {
    if (name.equals("BUNDLE") || name.endsWith("_BUNDLE")) {
      return protocolVersion >= ProtocolMetadata.VER_1_21_2;
    }
    switch (name) {
      case "MILK_BUCKET":
        return protocolVersion >= ProtocolMetadata.VER_1_8;
      case "SHIELD":
        return protocolVersion >= ProtocolMetadata.VER_1_9;
      case "HONEY_BOTTLE":
        return protocolVersion >= ProtocolMetadata.VER_1_15;
      case "SPYGLASS":
        return protocolVersion >= ProtocolMetadata.VER_1_17;
      case "GOAT_HORN":
        return protocolVersion >= ProtocolMetadata.VER_1_19;
      case "BRUSH":
        return protocolVersion >= ProtocolMetadata.VER_1_19_4;
      case "OMINOUS_BOTTLE":
        return protocolVersion >= ProtocolMetadata.VER_1_21;
      default:
        return name.endsWith("_SPEAR")
          && protocolVersion >= ProtocolMetadata.VER_1_21_11;
    }
  }

  /** Evaluates the stack present in the client's inventory, including items absent from Bukkit. */
  @Nullable
  public static ItemUseProfile clientUseProfile(User user, de.jpx3.intave.item.ItemStack stack) {
    if (user.meta().inventory().playerInventory().onCooldown(stack) || !clientItemUsable(user, stack)) {
      return null;
    }
    ItemComponentValue effects = stack.useEffects();
    if (effects != null) {
      return useProfile(effects.field("can_sprint").bool(), effects.field("speed_multiplier").number().floatValue());
    }
    return stack.defaultSpearUseEffects() ? SPEAR_USE_PROFILE : DEFAULT_USE_PROFILE;
  }

  private static boolean clientItemUsable(User user, de.jpx3.intave.item.ItemStack stack) {
    int protocol = user.protocolVersion();
    String name = stack.type().path();
    boolean vanilla = "minecraft".equals(stack.type().namespace());
    if (vanilla) {
      switch (name) {
        case "bow": return projectileAvailable(user, false);
        case "crossbow": return clientCrossbowChargeable(user, stack);
        case "trident": return protocol >= ProtocolMetadata.VER_1_13 && (stack.riptideLevel() == 0 || wetForRiptide(user));
      }
    }
    boolean food = hasDefaultFood(stack);
    boolean consumable = food || hasDefaultDrink(stack);
    if (protocol >= ProtocolMetadata.VER_1_21_2 && stack.hasConsumable(consumable)) {
      return stack.takesTimeToConsume() && (!stack.hasFood(food) || clientFoodAllowed(user, stack));
    }
    if (stack.blocksAttacks() || stack.hasKineticWeapon()) return true;
    if (protocol < ProtocolMetadata.VER_1_21_2 && stack.hasFood(food)) {
      return stack.takesTimeToConsume() && clientFoodAllowed(user, stack);
    }
    if (!vanilla || consumable && protocol >= ProtocolMetadata.VER_1_21_2) return false;
    switch (name) {
      case "potion": return stack.legacyData() == null || (stack.legacyData() & 0x4000) == 0;
      case "shield": return protocol >= ProtocolMetadata.VER_1_9 && protocol < ProtocolMetadata.VER_1_21_5;
      default:
        if (name.endsWith("_spear")) return false; // Requires the kinetic weapon component.
        return isDefaultUseItem(name.toUpperCase(Locale.ROOT), protocol);
    }
  }

  public static boolean clientCrossbowChargeable(User user, de.jpx3.intave.item.ItemStack stack) {
    return user.protocolVersion() >= ProtocolMetadata.VER_1_14 && stack.type().fullKey().equals("minecraft:crossbow")
      && !stack.crossbowLoaded() && projectileAvailable(user, true);
  }

  public static boolean clientFoodConsumable(User user, de.jpx3.intave.item.ItemStack stack) {
    boolean defaultFood = hasDefaultFood(stack);
    return stack.hasFood(defaultFood) && stack.hasConsumable(defaultFood || hasDefaultDrink(stack))
      && stack.takesTimeToConsume() && clientFoodAllowed(user, stack);
  }

  private static boolean hasDefaultDrink(de.jpx3.intave.item.ItemStack stack) {
    String name = stack.type().path();
    return "minecraft".equals(stack.type().namespace())
      && (name.equals("potion") || name.equals("milk_bucket") || name.equals("ominous_bottle"));
  }

  private static boolean hasDefaultFood(de.jpx3.intave.item.ItemStack stack) {
    if (!"minecraft".equals(stack.type().namespace())) return false;
    String name = stack.type().path();
    if (name.equals("melon")) return stack.protocol() < ProtocolMetadata.VER_1_13;
    return FOOD_NAMES.contains(name) || ALWAYS_EDIBLE.contains(name) || name.equals("honey_bottle");
  }

  private static boolean clientFoodAllowed(User user, de.jpx3.intave.item.ItemStack stack) {
    String name = stack.type().path();
    boolean alwaysEdible = "minecraft".equals(stack.type().namespace()) && (ALWAYS_EDIBLE.contains(name)
      || name.equals("honey_bottle") || name.equals("suspicious_stew") && user.protocolVersion() >= ProtocolMetadata.VER_1_17);
    return foodAllowed(user, stack.canAlwaysEat(alwaysEdible));
  }

  static boolean isFood(Material type) {
    return type != null && (foodLevelConstraintFoodItems.contains(type)
      || nonFoodLevelConstraintFoodItems.contains(type));
  }

  static boolean drinkablePotion(@Nullable ItemStack itemStack) {
    if (itemStack == null || itemStack.getType() != Material.POTION) {
      return false;
    }
    return drinkablePotion(itemStack.getType(), itemStack.getDurability());
  }

  static boolean drinkablePotion(Material type, int durability) {
    return type == Material.POTION && (durability & 0x4000) == 0;
  }

  private static boolean consumableItem(User user, @Nullable ItemStack itemStack) {
    if (itemStack == null) {
      return false;
    }
    if (!hasItemMeta(itemStack)) {
      return foodConsumable(user, itemStack.getType());
    }
    int protocolVersion = user.protocolVersion();
    Object foodComponent = protocolVersion >= ProtocolMetadata.VER_1_20_5
      ? itemMetaComponent(itemStack, "hasFood", "getFood") : null;
    if (foodComponent != null) {
      return componentUsePossible(user, itemStack, foodComponent);
    }
    return foodConsumable(user, itemStack.getType())
      || protocolVersion >= ProtocolMetadata.VER_1_21_2
      && componentUsePossible(user, itemStack, null);
  }

  private static boolean componentUsePossible(
    User user, ItemStack itemStack, @Nullable Object foodComponent
  ) {
    int protocolVersion = user.protocolVersion();
    if (protocolVersion < ProtocolMetadata.VER_1_20_5) {
      return false;
    }
    Number useSeconds;
    if (protocolVersion < ProtocolMetadata.VER_1_21_2) {
      useSeconds = componentValue(
        foodComponent,
        "org.bukkit.inventory.meta.components.FoodComponent",
        "getEatSeconds",
        Number.class
      );
      if (useSeconds == null) {
        useSeconds = consumableDuration(itemStack);
      }
    } else {
      useSeconds = consumableDuration(itemStack);
      if (useSeconds == null && foodComponent != null) {
        useSeconds = componentValue(
          foodComponent,
          "org.bukkit.inventory.meta.components.FoodComponent",
          "getEatSeconds",
          Number.class
        );
      }
    }
    if (useSeconds == null || useSeconds.floatValue() <= 0.0F) {
      return false;
    }
    if (foodComponent == null) {
      return true;
    }
    Boolean alwaysEdible = componentValue(
      foodComponent,
      "org.bukkit.inventory.meta.components.FoodComponent",
      "canAlwaysEat",
      Boolean.class
    );
    return alwaysEdible != null && foodAllowed(user, alwaysEdible);
  }

  @Nullable
  private static Number consumableDuration(ItemStack itemStack) {
    Object consumable = itemMetaComponent(itemStack, "hasConsumable", "getConsumable");
    return componentValue(
      consumable,
      "org.bukkit.inventory.meta.components.consumable.ConsumableComponent",
      "getConsumeSeconds",
      Number.class
    );
  }

  private static ItemUseProfile componentUseProfile(@Nullable ItemStack itemStack) {
    if (itemStack == null) {
      return DEFAULT_USE_PROFILE;
    }
    if (USE_EFFECTS_VERSION.atOrAbove()) {
      try {
        Object nativeItem = UseEffectsAccess.AS_NATIVE_COPY.invoke(null, itemStack);
        Object component = UseEffectsAccess.GET.invoke(nativeItem, UseEffectsAccess.TYPE);
        if (component == null) {
          return DEFAULT_USE_PROFILE;
        }
        return useProfile(
          (boolean) UseEffectsAccess.CAN_SPRINT.invoke(component),
          ((Number) UseEffectsAccess.SPEED_MULTIPLIER.invoke(component)).floatValue()
        );
      } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
      }
    }
    Object useEffects = itemMetaComponent(itemStack, "hasUseEffects", "getUseEffects");
    if (useEffects == null) {
      return DEFAULT_USE_PROFILE;
    }
    Boolean canSprint = componentValue(
      useEffects,
      "org.bukkit.inventory.meta.components.UseEffectsComponent",
      "canSprint",
      Boolean.class
    );
    Number speedMultiplier = componentValue(
      useEffects,
      "org.bukkit.inventory.meta.components.UseEffectsComponent",
      "getSpeedMultiplier",
      Number.class
    );
    if (canSprint == null || speedMultiplier == null) {
      return DEFAULT_USE_PROFILE;
    }
    float multiplier = speedMultiplier.floatValue();
    return useProfile(canSprint, multiplier);
  }

  private static ItemUseProfile useProfile(boolean canSprint, float multiplier) {
    if (!Float.isFinite(multiplier) || multiplier < 0.0F || multiplier > 1.0F) {
      return DEFAULT_USE_PROFILE;
    }
    return new ItemUseProfile(canSprint, multiplier);
  }

  private static final class UseEffectsAccess {
    private static final Method AS_NATIVE_COPY;
    private static final Object TYPE;
    private static final Method GET;
    private static final Method CAN_SPRINT;
    private static final Method SPEED_MULTIPLIER;

    static {
      try {
        Class<?> craftStack = Lookup.craftBukkitClass("inventory.CraftItemStack");
        AS_NATIVE_COPY = craftStack.getMethod("asNMSCopy", ItemStack.class);
        ClassLoader loader = AS_NATIVE_COPY.getReturnType().getClassLoader();
        Class<?> componentType = Class.forName("net.minecraft.core.component.DataComponentType", true, loader);
        Class<?> components = Class.forName("net.minecraft.core.component.DataComponents", true, loader);
        Class<?> effects = Class.forName("net.minecraft.world.item.component.UseEffects", true, loader);
        TYPE = componentType(components, componentType, effects);
        Class<?> getter = Class.forName("net.minecraft.core.component.DataComponentGetter", true, loader);
        GET = Arrays.stream(getter.getMethods())
          .filter(method -> method.getReturnType() == Object.class
            && Arrays.equals(method.getParameterTypes(), new Class<?>[]{componentType}))
          .findFirst().orElseThrow(() -> new NoSuchMethodException("Item component getter"));
        CAN_SPRINT = accessor(effects, "canSprint", "a");
        SPEED_MULTIPLIER = accessor(effects, "speedMultiplier", "c");
      } catch (ReflectiveOperationException exception) {
        throw new IllegalStateException("Unable to resolve item use effects", exception);
      }
    }

    private static Object componentType(Class<?> components, Class<?> type, Class<?> value)
      throws ReflectiveOperationException {
      for (Field field : components.getFields()) {
        if (field.getGenericType() instanceof ParameterizedType) {
          ParameterizedType generic = (ParameterizedType) field.getGenericType();
          if (generic.getRawType() == type && Arrays.equals(generic.getActualTypeArguments(), new java.lang.reflect.Type[]{value})) {
            return field.get(null);
          }
        }
      }
      throw new NoSuchFieldException("Item use effects component");
    }

    private static Method accessor(Class<?> type, String name, String spigotName)
      throws NoSuchMethodException {
      try {
        return type.getMethod(name);
      } catch (NoSuchMethodException ignored) {
        return type.getMethod(spigotName);
      }
    }
  }

  @Nullable
  private static Object itemMetaComponent(ItemStack itemStack, String hasMethod, String getMethod) {
    try {
      ItemMeta meta = itemStack.getItemMeta();
      if (meta == null || !(boolean) ItemMeta.class.getMethod(hasMethod).invoke(meta)) {
        return null;
      }
      return ItemMeta.class.getMethod(getMethod).invoke(meta);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
      return null;
    }
  }

  private static boolean hasItemMeta(ItemStack itemStack) {
    try {
      return itemStack.hasItemMeta();
    } catch (RuntimeException | LinkageError ignored) {
      return false;
    }
  }

  @Nullable
  private static <T> T componentValue(
    @Nullable Object component, String componentType, String methodName, Class<T> returnType
  ) {
    if (component == null) {
      return null;
    }
    try {
      Class<?> type = Class.forName(componentType);
      Object value = type.getMethod(methodName).invoke(component);
      return returnType.isInstance(value) ? returnType.cast(value) : null;
    } catch (ReflectiveOperationException | LinkageError ignored) {
      return null;
    }
  }

  public static final class ItemUseProfile {
    private final boolean canSprint;
    private final float speedMultiplier;

    private ItemUseProfile(boolean canSprint, float speedMultiplier) {
      this.canSprint = canSprint;
      this.speedMultiplier = speedMultiplier;
    }

    public boolean canSprint() {
      return canSprint;
    }

    public float speedMultiplier() {
      return speedMultiplier;
    }

    @Override
    public boolean equals(Object object) {
      if (this == object) {
        return true;
      }
      if (!(object instanceof ItemUseProfile)) {
        return false;
      }
      ItemUseProfile that = (ItemUseProfile) object;
      return canSprint == that.canSprint
        && Float.compare(speedMultiplier, that.speedMultiplier) == 0;
    }

    @Override
    public int hashCode() {
      return Objects.hash(canSprint, speedMultiplier);
    }
  }
}
