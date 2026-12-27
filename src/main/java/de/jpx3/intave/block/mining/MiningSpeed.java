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

package de.jpx3.intave.block.mining;

import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AbilityMetadata;

import static de.jpx3.intave.version.ProtocolVersions.*;

public final class MiningSpeed {
  private static final float[] LEGACY_FATIGUE = {0.3f, 0.09f, 0.0027f, 0.00081f};
  private static final MinecraftKey HASTE = MinecraftKey.withDefaultNamespace("haste");
  private static final MinecraftKey FATIGUE = MinecraftKey.withDefaultNamespace("mining_fatigue");
  private static final MinecraftKey CONDUIT = MinecraftKey.withDefaultNamespace("conduit_power");
  private static final MinecraftKey EFFICIENCY = MinecraftKey.withDefaultNamespace("efficiency");

  private MiningSpeed() {}

  /** Fraction of the target broken in one client tick, or NaN when the inputs are uncertain. */
  public static float damage(User user, BlockPosition position) {
    return damage(user, position, user.meta().movement().onGround());
  }

  public static float damage(User user, BlockPosition position, boolean onGround) {
    return damage(user, position, onGround, false);
  }

  // Keybinds run before the client reports movement. Allow landing, either side of
  // the water surface, and expiration of mining fatigue before inferring a slow break.
  public static float damageBeforeMovement(User user, BlockPosition position) {
    return damage(user, position, true, true);
  }

  private static float damage(User user, BlockPosition position, boolean onGround, boolean beforeMovement) {
    if (position == null) {
	    return Float.NaN;
    }
    PlayerInventory inventory = user.meta().inventory().playerInventory();
    ItemStack held;
    synchronized (inventory) {
      if (!inventory.hasCertainMainHand()) {
	      return Float.NaN;
      }
      held = inventory.equipped(EquipmentSlot.MAIN_HAND);
    }
    int protocol = user.protocolVersion();
    int x = position.getX(), y = position.getY(), z = position.getZ();
    BlockCacheEntry state = user.blockCache().peekStateAt(x, y, z);
    if (state == null) {
      if (!VolatileBlockAccess.isInLoadedChunk(user.player().getWorld(), x, z)) {
	      return Float.NaN;
      }
      state = user.blockCache().stateAt(x, y, z);
    }
    String name = MiningBlock.name(state);
    if (name == null || name.equals("air") || name.endsWith("_air")) {
	    return Float.NaN;
    }
    MiningBlock block = MiningBlock.get(protocol, name);
    if (block == null) {
	    return Float.NaN;
    }
    if (block.hardness < 0) {
	    return 0;
    }
    if (protocol >= VER_1_14 && protocol < VER_1_21_5 && (name.equals("bamboo") || name.equals("bamboo_sapling"))
      && held != null && held.type().path().endsWith("_sword")) {
	    return 1f;
    }
    MiningBlock.Tool tool = block.tool(protocol, name, held);
    if (tool == null) {
	    return Float.NaN;
    }
    AbilityMetadata abilities = user.meta().abilities();
    float efficiency = 0;
    if (tool.speed > 1) {
      if (protocol >= VER_1_21) {
	      efficiency = abilities.miningEfficiency();
      } else if (held != null) {
        int level = held.appliedEnchantments().enchantmentLevel(EFFICIENCY);
        if (level > 0) {
	        efficiency = level * level + 1;
        }
      }
    }
    int haste = abilities.potions().get(HASTE).level();
    if (protocol >= VER_1_13) {
	    haste = Math.max(haste, abilities.potions().get(CONDUIT).level());
    }
    float water = 1f;
    if (beforeMovement && protocol >= VER_1_21) {
      water = Math.max(1f, abilities.submergedMiningSpeed());
    } else if (!beforeMovement && user.meta().movement().areEyesInWater()) {
      if (protocol >= VER_1_21) {
	      water = abilities.submergedMiningSpeed();
      } else if (!inventory.mayHaveAquaAffinity()) {
	      water = 0.2f;
      }
    }
    int fatigue = beforeMovement ? 0 : abilities.potions().get(FATIGUE).level();
    return damage(protocol, block.hardness, !block.requiresTool || tool.correct, tool.speed, efficiency, haste,
      fatigue, protocol >= VER_1_20_5 ? abilities.blockBreakSpeed() : 1f, water, onGround);
  }

  static float damage(int protocol, float hardness, boolean harvest, float speed, float efficiency, int haste,
                      int fatigue, float breakSpeed, float waterSpeed, boolean onGround) {
    if (hardness < 0) {
	    return 0;
    }
    if (speed > 1) {
	    speed += efficiency;
    }
    if (haste > 0) {
	    speed *= 1f + haste * 0.2f;
    }
    if (fatigue > 0) {
      if (protocol < VER_1_8) {
	      speed *= Math.max(0, 1f - fatigue * 0.2f);
      } else if (protocol >= VER_26_3) {
	      speed *= (float) Math.pow(0.3, fatigue);
      } else {
	      speed *= LEGACY_FATIGUE[Math.min(fatigue, 4) - 1];
      }
    }
    speed *= breakSpeed;
    if (protocol < VER_1_21 && waterSpeed == 0.2f) {
	    speed /= 5f;
    } else {
	    speed *= waterSpeed;
    }
    if (!onGround) {
	    speed /= 5f;
    }
    return speed / hardness / (harvest ? 30f : 100f);
  }
}
