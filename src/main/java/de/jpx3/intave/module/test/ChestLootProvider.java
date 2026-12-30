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

package de.jpx3.intave.module.test;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableSingleBlockChangePacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

public class ChestLootProvider extends Module {
  private final Map<Player, LootChest> lootChests = new ConcurrentHashMap<>();

  @Override
  public void disable() {
    lootChests.forEach((player, chest) -> chest.restore(UserRepository.userOf(player)));
    lootChests.clear();
  }

  @BukkitEventSubscription
  public void on(PlayerQuitEvent quit) {
    lootChests.remove(quit.getPlayer());
  }

  @BukkitEventSubscription
  public void on(PlayerChangedWorldEvent change) {
    lootChests.remove(change.getPlayer());
  }

  @BukkitEventSubscription
  public void on(PlayerInteractEvent interact) {
    Player player = interact.getPlayer();
    LootChest chest = lootChests.get(player);
    if (chest == null || interact.getAction() != Action.RIGHT_CLICK_BLOCK || interact.getClickedBlock() == null
      || !chest.position.equals(new BlockPosition(interact.getClickedBlock().getLocation()))) {
      return;
    }
    User user = UserRepository.userOf(player);
    if (chest.epoch != user.world().epoch()) {
      lootChests.remove(player, chest);
      return;
    }
    interact.setCancelled(true);
    user.world().runOnEventLoopIfEpochMatches(chest.epoch, () -> {
      if (user.world().stateAt(chest.position).material() != Material.CHEST) {
        lootChests.remove(player, chest);
        return;
      }
      Synchronizer.synchronize(user, () -> {
        if (player.isOnline() && lootChests.get(player) == chest && chest.epoch == user.world().epoch()) {
          chest.refill();
          player.openInventory(chest.inventory);
        }
      });
    });
  }

  @BukkitEventSubscription
  public void on(InventoryCloseEvent close) {
    if (!(close.getPlayer() instanceof Player)) {
      return;
    }
    Player player = (Player) close.getPlayer();
    LootChest chest = lootChests.get(player);
    if (chest != null && chest.inventory.equals(close.getInventory())) {
      User user = UserRepository.userOf(player);
      Synchronizer.synchronizeDelayed(user, () -> {
        if (lootChests.get(player) == chest) {
          player.getInventory().clear();
          player.getInventory().setArmorContents(new ItemStack[4]);
        }
      }, 20);
    }
  }

  public void openLootChestCommand(Player player) {
    User user = UserRepository.userOf(player);
    LootChest existing = lootChests.remove(player);
    if (existing != null) {
      existing.restore(user);
      return;
    }
    BlockPosition position = new BlockPosition(player.getLocation()).down();
    LootChest chest = new LootChest(position, user.world().epoch());
    lootChests.put(player, chest);
    user.world().runOnEventLoop(() -> {
      if (lootChests.get(player) != chest) {
        return;
      }
      if (chest.epoch != user.world().epoch() || user.world().confirmedBlockStateIdAt(position.getX(), position.getY(), position.getZ()) < 0) {
        lootChests.remove(player, chest);
        return;
      }
      int protocol = user.protocolVersion();
      int chestId = Blocks.forProtocol(protocol).defaultStateId(Material.CHEST);
      MutableSingleBlockChangePacket packet = WirePackets.createPlayPacket(PacketType.Server.BLOCK_CHANGE, protocol);
      packet.setBlockUpdate(new BlockUpdate(position, chestId));
      user.predictBlock(position, Blocks.forProtocol(protocol).stateById(chestId), -1);
      PacketSender.sendSilently(user, packet);
    });
  }

  private static final class LootChest {
    private static final List<String> LOOT_NAMES = Arrays.asList(
      "HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS", "SWORD", "AXE", "SHOVEL", "HOE", "DIRT", "STONE", "WOOD", "LOG"
    );
    private static final List<Material> LOOT = Arrays.stream(Material.values())
      .filter(type -> LOOT_NAMES.stream().anyMatch(type.name()::contains))
      .collect(Collectors.toList());

    private final BlockPosition position;
    private final long epoch;
    private final Inventory inventory = Bukkit.createInventory(null, 27);

    private LootChest(BlockPosition position, long epoch) {
      this.position = position;
      this.epoch = epoch;
    }

    private void restore(User user) {
      user.world().runOnEventLoopIfEpochMatches(epoch, () -> {
        if (user.world().stateAt(position).material() == Material.CHEST) {
          user.discardBlockPrediction(position);
          user.sendBlockUpdate(position);
        }
      });
    }

    private void refill() {
      inventory.clear();
      List<Material> items = new ArrayList<>(LOOT);
      Collections.shuffle(items);
      List<Integer> slots = new ArrayList<>();
      for (int i = 0; i < inventory.getSize(); i++) {
        slots.add(i);
      }
      Collections.shuffle(slots);
      int filled = 0;
      for (Material type : items) {
        org.bukkit.Material item = org.bukkit.Material.getMaterial(type.name());
        if (item == null || item.getMaxStackSize() <= 0) {
          continue;
        }
        int amount = ThreadLocalRandom.current().nextInt(1, item.getMaxStackSize() + 1);
        inventory.setItem(slots.get(filled++), new ItemStack(item, amount));
        if (filled == 18) {
          break;
        }
      }
    }
  }
}
