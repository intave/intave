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

package de.jpx3.intave.module.player;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.adapter.ViaVersionAdapter;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.interaction.Inventory;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.gc.GarbageCollector;
import de.jpx3.intave.klass.trace.Caller;
import de.jpx3.intave.klass.trace.PluginInvocation;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.DurationTranslator;
import de.jpx3.intave.user.meta.InventoryMetadata;
import de.jpx3.intave.version.IntaveVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.VersionStatus;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.ItemStack;

import static de.jpx3.intave.IntaveControl.DISALLOW_ALL_BLOCK_PLACEMENTS_WITH_EVENT;
import static de.jpx3.intave.user.permission.IntavePermissions.ADMIN;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_NOUPDATE;
import static de.jpx3.intave.user.permission.IntavePermissions.NOTICES_SYSTEM;
import static org.bukkit.event.EventPriority.LOWEST;
import static org.bukkit.event.EventPriority.MONITOR;

public final class MiscBukkitEvents extends Module {
  private static final Correction PREVENT_SHOT = Correction.builderFor(Inventory.class)
    .withType(CorrectionType.ITEM_USE_PREVENTION)
    .withReason("bow_reset")
    .build();

  private static final Correction PREVENT_CONSUMPTION = Correction.builderFor(Inventory.class)
    .withType(CorrectionType.ITEM_USE_PREVENTION)
    .withReason("consumption_reset")
    .build();


  @BukkitEventSubscription
  public void on(PlayerJoinEvent join) {
    Player player = join.getPlayer();
    if (!player.hasPermission(NOTICES_SYSTEM)) {
      return;
    }
    User user = UserRepository.userOf(player);
    // Older clients first report their settings after joining the world.
    if (!MinecraftVersions.VER1_20_2.atOrAbove()) {
      Synchronizer.synchronizeDelayed(user, () -> sendSystemNotices(player, user), 20);
    } else {
      sendSystemNotices(player, user);
    }
  }

  private void sendSystemNotices(Player player, User user) {
    if (player.hasPermission(ADMIN) && Bukkit.getPluginManager().isPluginEnabled("GrimAC")) {
      user.sendTranslatedMessage("notice.grim");
    }
    String invalidConfigurationFile = plugin.invalidConfigurationFile();
    if (invalidConfigurationFile != null) {
      user.sendTranslatedMessage("notice.config", invalidConfigurationFile);
      user.sendTranslatedMessage("notice.fix");
      return;
    }
    if (player.hasPermission(COMMAND_NOUPDATE)) {
      return;
    }
    String currentVersion = IntavePlugin.fullVersion();
    IntaveVersion version = plugin.versions().versionInformation(currentVersion);
    if (version == null) {
      user.sendTranslatedMessage("notice.unlisted", currentVersion);
      user.sendTranslatedMessage("notice.bugs");
    } else {
      if (version.typeClassifier() == VersionStatus.OUTDATED) {
        long duration = System.currentTimeMillis() - version.release();
        String durationAsString = DurationTranslator.translateHours(duration, user.language());

        user.sendTranslatedMessage("notice.outdated", durationAsString);
        if (!Bukkit.getPluginManager().isPluginEnabled("IntaveBootstrap")) {
          user.sendTranslatedMessage("notice.bootstrap");
        }
        user.sendTranslatedMessage("notice.update");
      }
    }
  }

  @BukkitEventSubscription(priority = LOWEST)
  public void on(PlayerTeleportEvent teleport) {
    logTeleportEvent(teleport, "BEGIN", true);
    if (IntaveControl.DEBUG_TELEPORT_CAUSE_AND_CAUSER) {
      PluginInvocation pluginInvocation = Caller.pluginInfo(false);
      String pluginClass = pluginInvocation == null ? "no other plugin" : pluginInvocation.className();
      User user = UserRepository.userOf(teleport.getPlayer());
      user.sendMessage("Teleport " + teleport.getCause() + " " + teleport.getTo() + " by " + pluginClass);
    }
  }

  @BukkitEventSubscription(priority = MONITOR)
  public void after(PlayerTeleportEvent teleport) {
    logTeleportEvent(teleport, "END", false);
  }

  private void logTeleportEvent(PlayerTeleportEvent event, String phase, boolean includeCaller) {
    Player player = event.getPlayer();
    if (!UserRepository.hasUser(player)) {
      return;
    }
    User user = UserRepository.userOf(player);
    PluginInvocation invocation = includeCaller ? Caller.pluginInfo(false) : null;
    String caller = invocation == null ? "unknown" : invocation.toString();
    String id = Integer.toHexString(System.identityHashCode(event));
    PacketLogging logging = Modules.tracker().packetLogging();
    logging.logSystemMessage(user, () ->
      "TELEPORT EVENT " + phase + " id=" + id +
        " cause=" + event.getCause() +
        (includeCaller ? " caller=" + caller : "") +
        " cancelled=" + event.isCancelled() +
        " from=" + teleportLocation(event.getFrom()) +
        " to=" + teleportLocation(event.getTo())
    );
  }

  private String teleportLocation(Location location) {
    if (location == null) {
      return "null";
    }
    World world = location.getWorld();
    return (world == null ? "null" : world.getName()) + "[" +
      location.getX() + ", " + location.getY() + ", " + location.getZ() +
      "; " + location.getYaw() + ", " + location.getPitch() + "]";
  }

  @BukkitEventSubscription
  public void on(BlockPlaceEvent place) {
    if (DISALLOW_ALL_BLOCK_PLACEMENTS_WITH_EVENT) {
      place.setCancelled(true);
    }
  }

  @BukkitEventSubscription
  public void on(WorldUnloadEvent unloadEvent) {
    World world = unloadEvent.getWorld();
    GarbageCollector.clear(world);
    GarbageCollector.clearIf(o -> o instanceof Location && ((Location) o).getWorld().equals(world));
  }

  @BukkitEventSubscription(priority = MONITOR)
  public void on(PlayerQuitEvent quit) {
    Player player = quit.getPlayer();
    GarbageCollector.clear(player);
    GarbageCollector.clear(player.getUniqueId());
    GarbageCollector.clearIf(o -> o.equals(player) || o.equals(player.getUniqueId()));
  }

  /*
   * fixes a bug where players drop their sword whilst blocking, tricking the server into letting them constantly block - even whilst attacking
   */
  @BukkitEventSubscription(ignoreCancelled = true)
  public void on(PlayerDropItemEvent event) {
    Player player = event.getPlayer();
    User user = UserRepository.userOf(player);
    ItemStack item = player.getItemOnCursor();
    Material type = Material.fromBukkit(item.getType());
    boolean problematic = false;
    if (ItemProperties.isSwordItem(item) && !ViaVersionAdapter.ignoreBlocking(user.player())) {
      problematic = true;
    } else if (ItemProperties.isBow(type) || ItemProperties.foodConsumable(user, item)) {
      problematic = true;
    }
    if (problematic) {
      user.meta().inventory().releaseItemNextTick();
    }
  }

  @BukkitEventSubscription
  public void on(EntityShootBowEvent event) {
    if (!(event.getEntity() instanceof Player)) {
      return;
    }
    User user = UserRepository.userOf((Player) event.getEntity());
    InventoryMetadata inventory = user.meta().inventory();
    if (inventory.blockNextArrow) {
      boolean applyArrowBlock = System.currentTimeMillis() - inventory.lastBlockArrowRequest < 800L;
      if (applyArrowBlock && !event.isCancelled()
        && Modules.correctionProcessor().apply(user, PREVENT_SHOT, () -> event.setCancelled(true))
        && user.receives(MessageChannel.DEBUG_ITEM_USE)) {
        user.sendMessage(IntavePlugin.prefix() + " Cancelled your arrow shot to sync with the server");
      }
      inventory.blockNextArrow = false;
    }
  }

//  @BukkitEventSubscription
//  public void on(EntityDamageByEntityEvent event) {
//    if (!(event.getDamager() instanceof Player)) {
//      return;
//    }
//    double predAttackDamage = DamageModify.attackDamageOf((Player) event.getDamager());
//    ItemStack heldItem = UserRepository.userOf((Player) event.getDamager()).meta().inventory().heldItem();
//    predAttackDamage += DamageModify.sharpnessDamageOf(heldItem);
//    double actualAttackDamage = event.getDamage(EntityDamageEvent.DamageModifier.BASE);
//    System.out.println("ATTACK " + event.getDamager() + " -> " + event.getEntity() + " " + predAttackDamage +"/"+actualAttackDamage);
//  }

//  @BukkitEventSubscription
//  public void on(PlayerAttackEntityCooldownResetEvent event) {
//    System.out.println("RESET " + event.getPlayer() + " " + event.getCooledAttackStrength());
////    Thread.dumpStack();
//  }

  @BukkitEventSubscription
  public void on(PlayerItemConsumeEvent consumption) {
    User user = UserRepository.userOf(consumption.getPlayer());
    InventoryMetadata inventory = user.meta().inventory();
    if (!consumption.isCancelled() && System.currentTimeMillis() - inventory.lastFoodConsumptionBlockRequest < 800L) {
      Modules.correctionProcessor().apply(user, PREVENT_CONSUMPTION, () -> consumption.setCancelled(true));
    }
  }
}
