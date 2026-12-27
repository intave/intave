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

package de.jpx3.intave.user.meta;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.player.attribute.AttributeModifier;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.function.Predicate;

import static de.jpx3.intave.share.GameMode.NOT_SET;

public final class AbilityMetadata extends LivingAttributes {
  private static final UUID SPEED_MODIFIER_SPRINTING_UUID = UUID.fromString("662A6B8D-DA3E-4C1C-8813-96EA6097278D");
  public static final Predicate<AttributeModifier> EXCLUDE_SPRINT_MODIFIER = modifier -> !isSprintModifier(modifier);

  public static boolean isSprintModifier(AttributeModifier modifier) {
    if (SPEED_MODIFIER_SPRINTING_UUID.equals(modifier.id())) {
      return true;
    }
    if (modifier.key() == null) {
      return false;
    }
    return "662A6B8D-DA3E-4C1C-8813-96EA6097278D".equalsIgnoreCase(modifier.key().path())
      || "minecraft:sprinting".equalsIgnoreCase(modifier.key().fullKey());
  }

  public static boolean hasSprintModifier(Collection<AttributeModifier> modifiers) {
    return modifiers.stream().anyMatch(AbilityMetadata::isSprintModifier);
  }


  private final Player player;
  private boolean flying;
  private boolean acknowledgedFlying;
  private boolean allowFlying;
  private boolean startedFlying;
  public boolean disabledFlying;

  private GameMode gameMode = NOT_SET;
  private GameMode pendingGameMode = NOT_SET;
  // A client already online at enable may have received custom abilities.
  private boolean mayHaveInfiniteMaterials = true;
  // Game mode also changes the client's mayfly bit, independently of the
  // server's explicit flight permission used for movement simulation.
  private boolean clientMayFly = true;
  private long permissionOrder;
  private long pendingGameModeGrant;
  private long pendingNonCreativeMode;
  private long pendingMaterialsGrant;
  private long pendingFlightGrant;
  private long pendingSpectatorGrant;

  private float flySpeed = 0.05f;

  public volatile float unsynchronizedHealth;
  public int unsynchronizedFoodLevel;
  public float unsynchronizedSaturation;
  public volatile float health;
  public int foodLevel;
  public float saturation;
  public float experienceProgress;
  public int experienceLevel;
  public int totalExperience;
  public int ticksToLastHealthUpdate;
  public boolean hasViewEntity;

  public AbilityMetadata(Player player, int clientProtocol) {
    super(clientProtocol);
    this.player = player;
    boolean hasPlayer = (player != null);
    if (hasPlayer) {
      this.allowFlying = player.getAllowFlight();
      this.flying = player.isFlying();
      this.acknowledgedFlying = this.flying;
      this.health = (float) player.getHealth();
      this.foodLevel = player.getFoodLevel();
      this.saturation = player.getSaturation();
      this.experienceProgress = player.getExp();
      this.experienceLevel = player.getLevel();
      this.totalExperience = player.getTotalExperience();
      setupDefaultGameMode(player.getGameMode());
      this.clientMayFly = allowFlying || gameMode == NOT_SET;

	    this.flySpeed = player.getFlySpeed() / 2.0f;

      setupAttributes();
    } else {
      this.allowFlying = this.flying = false;
      this.acknowledgedFlying = false;
      this.health = 20.0f;
      this.foodLevel = 20;
      this.saturation = 5.0f;
    }
    this.unsynchronizedHealth = this.health;
    this.unsynchronizedFoodLevel = this.foodLevel;
    this.unsynchronizedSaturation = this.saturation;
  }

  public synchronized void synchronizeVitals(
    float health, int foodLevel, float saturation
  ) {
    this.health = health;
    this.foodLevel = foodLevel;
    this.saturation = saturation;
  }

  public synchronized void synchronizeExperience(
    float progress, int level, int totalExperience
  ) {
    this.experienceProgress = progress;
    this.experienceLevel = level;
    this.totalExperience = totalExperience;
  }

  private void setupDefaultGameMode(org.bukkit.GameMode gameMode) {
    if (gameMode == null) {
      IntaveLogger.logger().warn("Player " + player.getName() + " has no game mode set, this is quite dangerous and may lead to unexpected behaviour.");
    }
    int gameModeValue = gameMode == null ? -1 : gameMode.getValue();
    this.gameMode = GameMode.byId(gameModeValue);
    this.pendingGameMode = this.gameMode;
  }

  public double movementSpeedWithoutSprinting() {
    return clampMovementSpeed(attributeValue(AttributeType.MOVEMENT_SPEED, EXCLUDE_SPRINT_MODIFIER));
  }

  public double maxHealth() {
    return attributeValue(AttributeType.MAX_HEALTH);
  }

  public double knockbackResistance() {
    return attributeValue(AttributeType.KNOCKBACK_RESISTANCE);
  }

  public double attackDamage() {
    return attributeValue(AttributeType.ATTACK_DAMAGE);
  }

  public double attackKnockback() {
    return boundedAttributeValue(AttributeType.ATTACK_KNOCKBACK, 0.0, 0.0, 5.0);
  }

  public double attackSpeed() {
    return attributeValue(AttributeType.ATTACK_SPEED);
  }

  public double armor() {
    return attributeValue(AttributeType.ARMOR);
  }

  public double armorToughness() {
    return attributeValue(AttributeType.ARMOR_TOUGHNESS);
  }

  public double entityInteractionRange() {
    if (!hasAttribute(AttributeType.ENTITY_INTERACTION_RANGE)) {
      return inGameMode(GameMode.CREATIVE) ? 5.0D : 3.0D;
    }

    double value = attributeValue(AttributeType.ENTITY_INTERACTION_RANGE);
    return Double.isNaN(value) ? 0.0D : Math.max(0.0D, Math.min(64.0D, value));
  }

  public double blockInteractionRange() {
    if (!hasAttribute(AttributeType.BLOCK_INTERACTION_RANGE)) {
      return inGameMode(GameMode.CREATIVE) ? 5.0D : 4.5D;
    }

    double value = attributeValue(AttributeType.BLOCK_INTERACTION_RANGE);
    return Double.isNaN(value) ? 0.0D : Math.max(0.0D, Math.min(64.0D, value));
  }

  public float blockBreakSpeed() {
    return (float) boundedAttributeValue(AttributeType.BLOCK_BREAK_SPEED, 1.0, 0.0, 1024.0);
  }

  public float miningEfficiency() {
    return (float) boundedAttributeValue(AttributeType.MINING_EFFICIENCY, 0.0, 0.0, 1024.0);
  }

  public float submergedMiningSpeed() {
    return (float) boundedAttributeValue(AttributeType.SUBMERGED_MINING_SPEED, 0.2, 0.0, 20.0);
  }

  public double sneakingSpeedAttribute() {
    return attributeValue(AttributeType.SNEAKING_SPEED);
  }

  public float sneakingSpeed(PlayerInventory inventory) {
    if (clientProtocol >= ProtocolVersions.VER_1_21) {
      return (float) boundedAttributeValue(AttributeType.SNEAKING_SPEED, 0.3D, 0.0D, 1.0D);
    }
    if (clientProtocol >= ProtocolVersions.VER_1_19) {
      float speed = 0.3F + inventory.swiftSneakLevel() * 0.15F;
      return Math.max(0.0F, Math.min(1.0F, speed));
    }
    return 0.3F;
  }

  public boolean inGameModeIncludePending(GameMode gameMode) {
    return this.gameMode == gameMode || this.pendingGameMode == gameMode;
  }

  public boolean ignoringMovementPackets() {
    return inGameModeIncludePending(GameMode.SPECTATOR) || hasViewEntity;
  }

  public boolean inGameMode(GameMode gameMode) {
    return this.gameMode == gameMode;
  }

  public synchronized boolean hasPendingAttackRangeChange() {
    return gameMode == GameMode.CREATIVE ? pendingNonCreativeMode != 0 : pendingGameModeGrant != 0;
  }

  public synchronized boolean canOpenCreativeInventory() {
    return clientProtocol >= ProtocolVersions.VER_1_21_5 ? mayHaveInfiniteMaterials
      : gameMode == GameMode.CREATIVE || gameMode == NOT_SET;
  }

  public synchronized boolean maySendCreativeSlotEdit() {
    return clientProtocol >= ProtocolVersions.VER_1_21_5 ? mayHaveInfiniteMaterials()
      : pendingGameModeGrant != 0 || canOpenCreativeInventory();
  }

  public synchronized boolean mayHaveInfiniteMaterials() {
    return pendingMaterialsGrant != 0 || mayHaveInfiniteMaterials;
  }

  public synchronized boolean hasInfiniteMaterials() {
    return mayHaveInfiniteMaterials;
  }

  public synchronized boolean mayRequestFlight() {
    return clientMayFly || pendingFlightGrant != 0;
  }

  public synchronized boolean maySendSpectatorAction() {
    return gameMode == NOT_SET || inGameModeIncludePending(GameMode.SPECTATOR) || pendingSpectatorGrant != 0;
  }

  public synchronized Runnable recordAbilities(boolean instantBuild, boolean flightAllowed) {
    long order = ++permissionOrder;
    if (instantBuild) {
      pendingMaterialsGrant = order;
    }
    if (flightAllowed) {
      pendingFlightGrant = order;
    }
    return confirmPermissions(order, () -> {
      mayHaveInfiniteMaterials = instantBuild;
      setAllowFlying(flightAllowed);
    });
  }

  public synchronized Runnable recordGameMode(GameMode mode) {
    pendingGameMode = mode;
    long order = ++permissionOrder;
    if (mode == GameMode.CREATIVE || mode == NOT_SET) {
      pendingGameModeGrant = order;
      pendingMaterialsGrant = order;
    }
    if (mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE) {
      pendingNonCreativeMode = order;
    }
    if (mode == GameMode.SPECTATOR || mode == NOT_SET) {
      pendingSpectatorGrant = order;
    }
    if (grantsFlight(mode)) {
      pendingFlightGrant = order;
    }
    return confirmPermissions(order, () -> setGameMode(mode));
  }

  private boolean grantsFlight(GameMode mode) {
    return mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR || mode == NOT_SET;
  }

  private Runnable confirmPermissions(long order, Runnable apply) {
    return () -> {
      synchronized (this) {
        apply.run();
        // Receipt of this packet confirms all preceding grants. Later grants may already be visible.
        if (order >= pendingGameModeGrant) {
          pendingGameModeGrant = 0;
        }
        if (order >= pendingNonCreativeMode) {
          pendingNonCreativeMode = 0;
        }
        if (order >= pendingMaterialsGrant) {
          pendingMaterialsGrant = 0;
        }
        if (order >= pendingFlightGrant) {
          pendingFlightGrant = 0;
        }
        if (order >= pendingSpectatorGrant) {
          pendingSpectatorGrant = 0;
        }
      }
    };
  }

  public boolean probablyFlying() {
    return flying || player.getAllowFlight();
  }

  public boolean flying() {
    return flying;
  }

  public synchronized boolean acknowledgedFlying() {
    return acknowledgedFlying;
  }

  public synchronized boolean acknowledgeFlying(boolean flying) {
    this.flying = flying;
    return recordFlying(flying);
  }

  public synchronized boolean acknowledgeClientFlying(boolean flying) {
    if (!allowFlying) {
      return false;
    }
    boolean changed = recordFlying(flying);
    if (changed && flying) {
      startedFlying = true;
    }
    return changed;
  }

  private boolean recordFlying(boolean flying) {
    if (acknowledgedFlying == flying) {
      return false;
    }
    acknowledgedFlying = flying;
    return true;
  }

  public boolean allowFlying() {
    return allowFlying;
  }

  public synchronized boolean startedFlying() {
    return startedFlying;
  }

  public synchronized void setStartedFlying(boolean startedFlying) {
    this.startedFlying = startedFlying;
  }

  public float flySpeed() {
    return flySpeed;
  }

  public void setFlying(boolean flying) {
    this.flying = flying;
  }

  public void setAllowFlying(boolean allowFlying) {
    this.allowFlying = allowFlying;
    this.clientMayFly = allowFlying;
  }

  public void setWalkSpeed(float walkSpeed) {
// "walkspeed" is just baseline value for fov, not actual speed
//    modifyBaseValue(PlayerAttributeType.MOVEMENT_SPEED, walkSpeed);
  }

  public void setFlySpeed(float flySpeed) {
    this.flySpeed = flySpeed;
  }

  public synchronized void setGameMode(GameMode gameMode) {
    if (this.gameMode == GameMode.SPECTATOR && gameMode == GameMode.CREATIVE) {
      setAllowFlying(true);
      setFlying(true);
    }
    this.gameMode = gameMode;
    this.clientMayFly = grantsFlight(gameMode);
    this.mayHaveInfiniteMaterials = gameMode == GameMode.CREATIVE || gameMode == NOT_SET;
  }

  public void tickComplete() {
    ticksToLastHealthUpdate++;

    if (disabledFlying || !allowFlying()) {
      setFlying(false);
      disabledFlying = false;
    }
    setStartedFlying(false);
  }

  public void setPendingGameMode(GameMode pendingGameMode) {
    this.pendingGameMode = pendingGameMode;
  }
}
