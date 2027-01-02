/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.command.stages;

import ac.intave.samples.event.AttackEvent;
import ac.intave.samples.event.BlockPlaceEvent;
import ac.intave.samples.event.EventSink;
import ac.intave.samples.share.Classifier;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckStatistics;
import de.jpx3.intave.gc.GarbageCollector;
import de.jpx3.intave.cloud.Cloud;
import de.jpx3.intave.cloud.exception.ExceptionContext;
import de.jpx3.intave.command.CommandStage;
import de.jpx3.intave.command.Optional;
import de.jpx3.intave.command.SubCommand;
import de.jpx3.intave.diagnostic.PacketSynchronizations;
import de.jpx3.intave.diagnostic.timings.Timing;
import de.jpx3.intave.diagnostic.timings.Timings;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Task;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.user.i18n.MessageRecipient;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscriber;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.nayoro.OperationalMode;
import de.jpx3.intave.module.test.ChestLootProvider;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.player.DamageModify;
import de.jpx3.intave.reflect.PlayerChannel;
import de.jpx3.intave.resource.Resource;
import de.jpx3.intave.resource.ResourceRegistry;
import de.jpx3.intave.security.HashAccess;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.PunishmentMetadata;
import de.jpx3.intave.user.storage.PlaytimeStorage;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelPipeline;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Turtle;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_CRYSTALITEMS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_FLAGS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_INVENTORY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_LOGS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_LOOTCHEST;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_MODIFY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_RECORD;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_STATS;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_DIAGNOSTICS_VIEW;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_6;
import static org.bukkit.attribute.Attribute.GENERIC_MOVEMENT_SPEED;

public final class DiagnosticsStage extends CommandStage implements BukkitEventSubscriber {
  private static final int CRYSTAL_STACKS = 4;
  private static final String BLOCK_CHECK_USAGE = "[<startId>] [<ticks>]";
  private static final DateTimeFormatter MESSAGE_DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy HH.mm.ss.SSS");
  private static final DateTimeFormatter FILE_MESSAGE_DATE_FORMATTER = DateTimeFormatter.ofPattern("dd-MM-yyyy-HH-mm-ss");
  private static DiagnosticsStage singletonInstance;
  private final IntavePlugin plugin;

  private final Set<UUID> cancelBlockYPlayers = GarbageCollector.watch(ConcurrentHashMap.newKeySet());
  private final Set<UUID> cancelBlockBreakPlayers = GarbageCollector.watch(ConcurrentHashMap.newKeySet());

  //  private final Set<UUID> damageDebug = GarbageCollector.watch(new HashSet<>());

  private DiagnosticsStage() {
    this(BaseStage.singletonInstance(), IntavePlugin.singletonInstance());
    Modules.linker().bukkitEvents().registerEventsIn(this);
  }

  DiagnosticsStage(CommandStage parent, IntavePlugin plugin) {
    super(parent, "diagnostics");
    this.plugin = plugin;
  }

  private static String threadDumpFileName() {
    return "intave-threaddump-" + LocalDateTime.now().format(FILE_MESSAGE_DATE_FORMATTER).toLowerCase(Locale.ROOT) + ".txt";
  }

  public static DiagnosticsStage singletonInstance() {
    if (singletonInstance == null) {
      singletonInstance = new DiagnosticsStage();
    }
    return singletonInstance;
  }

  @SubCommand(selectors = "environment", usage = "", description = "help.environment", permission = COMMAND_DIAGNOSTICS_VIEW)
  public void environment(MessageRecipient sender) {
    BaseStage.singletonInstance().dump(sender);
  }

  @SubCommand(selectors = "memory", usage = "", description = "help.memory", permission = COMMAND_DIAGNOSTICS_VIEW)
  public void memory(MessageRecipient sender) {
    new MemoryReport(sender).send();
  }

  @SubCommand(selectors = "flags", usage = "", description = "help.flags", permission = COMMAND_DIAGNOSTICS_FLAGS)
  public void flagsCommand(User user) {
    user.toggleReceive(MessageChannel.DIAGNOSTIC_FLAGS);
    user.sendTranslatedMessage(user.receives(MessageChannel.DIAGNOSTIC_FLAGS) ? "flags.on" : "flags.off");
  }

  @SubCommand(
    selectors = "nerfers",
    usage = "",
    description = "help.nerfers",
    permission = COMMAND_DIAGNOSTICS_VIEW
  )
  public void nerfers(User user) {
    List<PunishmentMetadata.AttackNerfer> attackNerfers = user.meta().punishment().activeNerfers();
    if (attackNerfers.isEmpty()) {
      user.sendTranslatedMessage("nerf.none");
    } else {
      user.sendTranslatedMessage("nerf.active", attackNerfers.stream().map(nerfer -> nerfer.strategy().typeName()).collect(Collectors.joining(", ")));
    }
  }

  private enum Mode {
    PHYSICS_EVAL("pxeval");

    private String name;

    private Mode(String name) {
      this.name = name;
    }

    public String typeName() {
      return this.name;
    }
  }

  @SubCommand(
    selectors = "trustmap",
    usage = "",
    permission = "sibyl"
  )
  public void trustfactorMap(User user) {
    sendTrustFactorDistribution(user);
  }

  static void sendTrustFactorDistribution(User user) {
    Map<TrustFactor, Integer> counts = new EnumMap<>(TrustFactor.class);
    UserRepository.applyOnOnlineUsers(online -> counts.merge(online.trustFactor(), 1, Integer::sum));
    user.sendMessage(ChatColor.GRAY + "Trustfactor distribution:");
    for (TrustFactor value : TrustFactor.values()) {
      int count = counts.getOrDefault(value, 0);
      user.sendMessage((count > 0 ? ChatColor.RED + "" + count : ChatColor.GRAY + "0") + ChatColor.GRAY + "x " + value.chatColor() + value.name());
    }
  }

  @SubCommand(
    selectors = "nerf",
    usage = "",
    description = "help.nerf",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void nerf(User user, String type) {
    try {
      AttackNerfStrategy strategy = AttackNerfStrategy.byName(type);
      if (strategy == null) {
        user.sendTranslatedMessage("nerf.invalid");
        return;
      }
      user.nerfPermanently(strategy, "command");
      user.sendTranslatedMessage("nerf.applied", strategy.typeName());
    } catch (Exception exception) {
      user.sendTranslatedMessage("nerf.invalid");
    }
  }

  @SubCommand(
    selectors = "entities",
    usage = "",
    description = "help.entities",
    permission = COMMAND_DIAGNOSTICS_VIEW
  )
  public void entityCommand(User user) {

    ConnectionMetadata connection = user.meta().connection();
    int totalEntities = connection.clientEntities().size();
    int tracedEntities = connection.tracedEntities().size();
    user.sendTranslatedMessage("entities.summary", totalEntities, tracedEntities);
    user.sendMessage(IntavePlugin.prefix() + connection.tracedEntities().stream().map(entity -> entity.entityName() + "/" + entity.entityId()).collect(Collectors.toList()));
  }

  @SubCommand(
    selectors = "shieldbot",
    usage = "",
    description = "help.shieldbot",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void shieldBotCommand(User user) {
    Modules.debugBoxes().toggleShieldBot(user);
  }

  @SubCommand(
    selectors = "attackbot",
    usage = "",
    description = "help.attackbot",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void attackBotCommand(User user) {
    Modules.debugBoxes().toggleAttackBot(user);
  }

  @SubCommand(
    selectors = "blockcheck",
    usage = BLOCK_CHECK_USAGE,
    description = "help.blockcheck",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void blockCheckCommand(User user, @Optional Integer startId, @Optional Integer ticks) {
    int interval = ticks == null ? 10 : ticks;
    if (interval < 1 || (startId != null && !Blocks.forProtocol(user.protocolVersion()).hasStateId(startId))) {
      user.sendTranslatedMessage("command.usage", commandPath() + "blockcheck ", BLOCK_CHECK_USAGE);
      return;
    }
    Modules.debugBoxes().toggleBlockCheck(user, startId, interval);
  }

  @SubCommand(
    selectors = "fakeghostblock",
    usage = "",
    description = "help.fakeghostblock",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void fakeGhostBlockCommand(User user) {
    Modules.debugBoxes().showFakeGhostBlock(user);
  }

  @SubCommand(
    selectors = "turtle",
    usage = "",
    description = "help.turtle",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void turtleCommand(User user) {
    Player player = user.player();
    if (MinecraftVersions.VER1_20.atOrAbove()) {
      Synchronizer.synchronize(user, () -> {
        Turtle turtle = player.getWorld().spawn(player.getLocation(), Turtle.class);
        turtle.setPassenger(player);
      });
      user.sendTranslatedMessage("turtle.spawned");
    } else {
      user.sendTranslatedMessage("turtle.failed");
    }
  }

  @SubCommand(
    selectors = "happyghast",
    usage = "",
    description = "help.happyghast",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void happyGhastCommand(User user) {
    if (!user.hasPlayer()) {
      return;
    }
    Material harness = Material.getMaterial("RED_HARNESS");
    if (harness == null || user.protocolVersion() < VER_1_21_6) {
      user.sendTranslatedMessage("happyghast.version");
      return;
    }
    Player player = user.player();
    Synchronizer.synchronize(user, () -> {
      if (!player.isOnline()) {
        return;
      }
      Ageable ghast = (Ageable) player.getWorld().spawnEntity(player.getLocation(), EntityType.valueOf("HAPPY_GHAST"));
      if (!ghast.isValid()) {
        user.sendTranslatedMessage("happyghast.failed");
        return;
      }
      ghast.setAdult();
      try {
        // The compile-time Bukkit API predates body equipment.
        EntityEquipment.class.getMethod("setItem", EquipmentSlot.class, ItemStack.class)
          .invoke(ghast.getEquipment(), EquipmentSlot.valueOf("BODY"), new ItemStack(harness));
        if (ghast.setPassenger(player)) {
          return;
        }
      } catch (ReflectiveOperationException exception) {
        IntaveLogger.report("Failed to equip the Happy Ghast harness", exception);
      }
      ghast.remove();
      user.sendTranslatedMessage("happyghast.failed");
    });
  }

  @SubCommand(selectors = "ntrace", usage = "", description = "help.ntrace", permission = COMMAND_DIAGNOSTICS_RECORD)
  public void ntraceCommand(User user) {
    Nayoro nayoro = Modules.nayoro();
    nayoro.pushSink(user, new EventSink() {
      @Override
      public void visit(ac.intave.samples.event.ClickEvent event) {
        user.sendMessage("ClickEvent");
      }

      @Override
      public void visit(AttackEvent event) {
        user.sendMessage("AttackEvent");
      }

      @Override
      public void visit(BlockPlaceEvent event) {
        user.sendMessage("BlockPlaceEvent{");
        user.sendMessage("  " + event.placedBlock());
        user.sendMessage("  " + event.againstBlock());
        user.sendMessage("  " + event.direction());
        user.sendMessage("  " + event.rotation());
        user.sendMessage("  " + event.eyePosition());
        user.sendMessage("  " + event.endOfRaytrace());
        //        user.sendMessage("  " + event.facingX());
        //        user.sendMessage("  " + event.facingY());
        //        user.sendMessage("  " + event.facingZ());
        user.sendMessage("  " + event.hand());
        user.sendMessage("  " + event.typeName());
        user.sendMessage("  " + event.amountInHand());
        user.sendMessage("}");
      }

      @Override
      public String name() {
        return "ntrace/anonymous";
      }
    });
    user.sendTranslatedMessage("trace.added");
  }

  @SubCommand(
    selectors = "storagetrace",
    usage = "",
    description = "",
    permission = COMMAND_DIAGNOSTICS_RECORD
  )
  public void storageTrace(User user) {
    PlaytimeStorage storage = user.storageOf(PlaytimeStorage.class);
    if (storage.readTag() != 0) {
      user.sendTranslatedMessage("trace.removed");
      storage.removeDebugTag();
      return;
    }
    user.sendTranslatedMessage("trace.storage");
    storage.setDebugTag();
    user.sendTranslatedMessage("trace.tag", storage.readTag());
  }

  @SubCommand(
    selectors = "playtime",
    usage = "[<target>]",
    description = "",
    permission = "sibyl"
  )
  public void playtimeOf(User user, @Optional Player target) {
    Player player = user.player();
    Player targetPlayer = target == null ? player : target;
    User targetUser = UserRepository.userOf(targetPlayer);
    PlaytimeStorage storage = targetUser.storageOf(PlaytimeStorage.class);
    long minutesPlayed = storage.minutesPlayed();
    long minutesAfk = storage.minutesAfk();
    user.sendMessage("The player " + targetPlayer.getName() + " has played for " + minutesPlayed + " minutes and was afk for " + minutesAfk + " minutes");
  }

  @SubCommand(
    selectors = "etxtrace",
    usage = "",
    description = "help.etxtrace",
    permission = COMMAND_DIAGNOSTICS_RECORD
  )
  public void etxTraceCommand(User user) {
    user.sendTranslatedMessage("trace.entity");
    user.meta().connection().debugEntityTracing = !user.meta().connection().debugEntityTracing;
  }

  @SubCommand(
    selectors = "cancelblockbreak",
    usage = "",
    description = "help.cancelblockbreak",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void cancelBlockBreakCommand(User user) {
    UUID playerId = user.id();
    if (cancelBlockBreakPlayers.remove(playerId)) {
      user.sendTranslatedMessage("break.off");
    } else {
      cancelBlockBreakPlayers.add(playerId);
      user.sendTranslatedMessage("break.on");
    }
  }

  @BukkitEventSubscription(priority = EventPriority.HIGHEST)
  public void onBlockBreak(BlockBreakEvent event) {
    if (cancelBlockBreakPlayers.contains(event.getPlayer().getUniqueId())) {
      event.setCancelled(true);
    }
  }

  @SubCommand(
    selectors = "cancelblocky",
    usage = "",
    description = "help.cancelblocky",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void cancelBlockYCommand(User user) {
    Player player = user.player();
    UUID playerId = player.getUniqueId();
    if (cancelBlockYPlayers.remove(playerId)) {
      user.sendTranslatedMessage("blockY.off");
    } else {
      cancelBlockYPlayers.add(playerId);
      user.sendTranslatedMessage("blockY.on");
    }
  }

  @BukkitEventSubscription
  public void onPlayerMove(PlayerMoveEvent event) {
    if (!cancelBlockYPlayers.contains(event.getPlayer().getUniqueId())) {
      return;
    }
    Location to = event.getTo();
    Location from = event.getFrom();
    if (to == null || to.getBlockY() == from.getBlockY()) {
      return;
    }
    event.setCancelled(true);
  }

  @SubCommand(selectors = "damage", usage = "", description = "help.damage", permission = COMMAND_DIAGNOSTICS_RECORD)
  public void damageCommand(User user) {
    Player player = user.player();
    Bukkit.getPluginManager().registerEvents(new Listener() {
      @org.bukkit.event.EventHandler
      public void onDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager().equals(player)) {
          double baseDamage = event.getDamage(EntityDamageEvent.DamageModifier.BASE);
          double predictedDamage = DamageModify.attackDamageOf(player) + DamageModify.sharpnessDamageOf(player.getInventory().getItemInMainHand());
          boolean probablyCritical = Math.abs(baseDamage * 1.5 - predictedDamage) < 0.01;
          user.sendMessage("Dealt " + event.getFinalDamage() + " damage" + (probablyCritical ? " (critical)" : ""));
        }
      }
    }, plugin);
  }

  @SubCommand(selectors = "timings", usage = "", description = "help.timings", permission = COMMAND_DIAGNOSTICS_VIEW)
  public void timingsCommand(User user, @Optional String[] specifier) {
    Player player = user.player();
    String fullSpecifier = specifier != null ? Arrays.stream(specifier).map(s -> s + " ").collect(Collectors.joining()).trim().toLowerCase(Locale.ROOT) : "";

    user.sendTranslatedMessage("timing.loading");
    List<Timing> timings = new ArrayList<>(Timings.timingPool());
    timings.sort(Timing::compareTo);

    timings.forEach(timing -> {
      if (timing.isPacketEventTiming() || timing.isBukkitEventTiming()) {
        return;
      }
      boolean suspicious = timing.averageCallDurationInMillis() > 0.5d;
      boolean dumping = timing.averageCallDurationInMillis() > 1.5d;
      String message = String.format("%s: %s::%sms (%s&f ms/c, p99 %sms)", timing.coloredName(), timing.recordedCalls(), MathHelper.formatDouble(timing.totalDurationMillis(), 4), (suspicious ? (dumping ? ChatColor.RED : ChatColor.YELLOW) : ChatColor.GREEN) + "" + MathHelper.formatDouble(timing.averageCallDurationInMillis(), 8), MathHelper.formatDouble(timing.p99CallDurationInMillis(), 8));
      if (!fullSpecifier.isEmpty() && !timing.name().toLowerCase(Locale.ROOT).contains(fullSpecifier)) {
        message = IntavePlugin.defaultColor() + ChatColor.stripColor(message);
      }
      TimingChatOutput.sendSelectableTiming(player, timing, message, commandPath() + "histogram ");
    });
  }

  @SubCommand(
    selectors = "histogram",
    usage = "usage.timing",
    description = "help.histogram",
    permission = COMMAND_DIAGNOSTICS_VIEW,
    hideInHelp = true
  )
  public void histogramCommand(User user, String[] timingName) {
    TimingChatOutput.sendHistogram(user, timingName);
  }

  @SubCommand(
    selectors = "performance",
    usage = "",
    description = "help.diagnostics.performance",
    permission = COMMAND_DIAGNOSTICS_VIEW
  )
  public void timingsCommand(MessageRecipient sender) {
    sender.sendTranslatedMessage("unavailable");

    //    sender.sendMessage(IntavePlugin.prefix() + "Service status");
    //    List<Timing> timings = new ArrayList<>(Timings.timingPool());
    //    timings.sort(Timing::compareTo);
    //
    //    timings.forEach(timing -> {
    //      boolean suspicious = timing.getAverageCallDurationInMillis() > 0.5d;
    //      boolean dumping = timing.getAverageCallDurationInMillis() > 1.5d;
    //      String type;
    //      if (suspicious) {
    //        type = ChatColor.GOLD + "SUSPICIOUS";
    //      } else if (dumping) {
    //        type = ChatColor.RED + "CRITICAL";
    //      } else {
    //        type = ChatColor.GREEN + "HEALTHY";
    //      }
    //      String message = type + " " + ChatColor.GRAY + timing.getTimingName();
    //      sender.sendMessage(message);
    //    });
  }

  @SubCommand(
    selectors = "fireball",
    usage = "",
    description = "help.fireball",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void fireballCommand(User user) {
    user.player().damage(0);
    user.sendVelocity(new Motion(0, 1.2 * 1.5, 0));
  }

  @SubCommand(
    selectors = "resistance",
    usage = "",
    description = "help.resistance",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void resistanceCommand(User user) {
    UserRepository.applyOnAll(target -> Synchronizer.synchronize(target, () -> {
        Player player = target.player();
        player.addPotionEffect(new PotionEffect(PotionEffectType.DAMAGE_RESISTANCE, 999999, 100));
        player.addPotionEffect(new PotionEffect(PotionEffectType.SATURATION, 999999, 100));
      }
    ));
  }


  @SubCommand(
    selectors = "teleportspam",
    usage = "",
    description = "help.teleportspam",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void teleportSpam(User user) {
    Player player = user.player();
    MovementMetadata movement = user.meta().movement();
    user.sendTranslatedMessage("sneak.stop");

    Task[] task = new Task[1];
    task[0] = Tasks.periodicNamed("Diagnostics.teleportSpam", () -> {
      if (player.isSneaking()) {
        task[0].cancel();
        return;
      }
      int attempts = 100;
      BoundingBox playerBox = BoundingBox.fromPosition(user, movement, Position.of(player.getLocation()));
      double moveX;
      do {
        moveX = ThreadLocalRandom.current().nextGaussian();
      } while (Collision.present(user, movement, playerBox.move(moveX, 0, 0)) && attempts-- > 0);
      if (attempts <= 0) moveX = 0;
      attempts = 100;
      double moveY;
      do {
        moveY = ThreadLocalRandom.current().nextGaussian();
      } while (Collision.present(user, movement, playerBox.move(0, moveY, 0)) && attempts-- > 0);
      double moveZ;
      do {
        moveZ = ThreadLocalRandom.current().nextGaussian();
      } while (Collision.present(user, movement, playerBox.move(0, 0, moveZ)) && attempts-- > 0);
      if (attempts <= 0) moveZ = 0;
      if (attempts <= 0) moveY = 0;
      Location target = player.getLocation().clone().add(moveX, moveY, moveZ);
      Modules.tracker().packetLogging().logSystemMessage(user, () ->
        "TELEPORT ACTION source=DIAGNOSTICS_TELEPORT_SPAM target=" + target
      );
      boolean teleported = player.teleport(target);
      Modules.tracker().packetLogging().logSystemMessage(user, () ->
        "TELEPORT ACTION RESULT source=DIAGNOSTICS_TELEPORT_SPAM accepted=" + teleported
      );

      if (user.receives(MessageChannel.DEBUG_TELEPORT)) {
        user.sendMessage(IntavePlugin.prefix() + "Teleport to " + player.getLocation().getBlockX() + " " + player.getLocation().getBlockY() + " " + player.getLocation().getBlockZ() + " " + " as " + ChatColor.RED + " it was command-requested");
      }
    }, 20, 3).startUserSync(user);
  }

  @SubCommand(
    selectors = "velocityspam",
    usage = "",
    description = "",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void velocitySpam(User user) {
    Player player = user.player();
    user.sendTranslatedMessage("sneak.stop");

    Task[] task = new Task[1];
    task[0] = Tasks.periodicNamed("Diagnostics.velocitySpam", () -> {
      if (player.isSneaking()) {
        task[0].cancel();
        return;
      }
      user.sendVelocity(new Motion(
        ThreadLocalRandom.current().nextGaussian() * 0.2,
        0.3,
        ThreadLocalRandom.current().nextGaussian() * 0.2
      ));
    }, 20, 20 * 2).startUserSync(user);
  }

  @SubCommand(
    selectors = "flyingswitch",
    usage = "",
    description = "help.flyingswitch",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void flyingSwitch(User user) {
    Player player = user.player();
    user.sendTranslatedMessage("sneak.stop");

    Task[] task = new Task[1];
    task[0] = Tasks.periodicNamed("Diagnostics.flyingSwitch", () -> {
      if (player.isSneaking()) {
        task[0].cancel();
        return;
      }
      boolean canFly = player.getAllowFlight();
      Synchronizer.synchronizeDelayed(user, () -> player.setAllowFlight(!canFly), 40);
      user.sendTranslatedMessage(!canFly ? "flight.on" : "flight.off");
    }, 20, 20 * 10).startUserSync(user);
  }

  @SubCommand(
    selectors = "walkspeed",
    usage = "",
    description = "help.walkspeed",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void walkSpeed(User user, @Optional Double speed, @Optional WalkSpeedMethod method) {
    if (speed == null) {
      speed = 0.1d;
    }
    if (method == null) {
      method = WalkSpeedMethod.ATTRIBUTE;
    }
    Player player = user.player();

    if (method == WalkSpeedMethod.ATTRIBUTE) {
      player.getAttribute(GENERIC_MOVEMENT_SPEED).setBaseValue(speed);
    } else {
      player.setWalkSpeed(speed.floatValue());
    }
  }

  public static enum WalkSpeedMethod {
    DIRECT,
    ATTRIBUTE
  }

  @SubCommand(
    selectors = "boatlaunch",
    usage = "",
    description = "help.boatlaunch",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void launchBoat(User user) {
    if (!user.hasPlayer()) {
      return;
    }
    Player player = user.player();
    Entity vehicle = player.getVehicle();
    if (!(vehicle instanceof Boat) || vehicle.getPassenger() != player || !user.meta().protocol().supportsVehicleMovePackets()) {
      user.sendTranslatedMessage("boatlaunch.driver");
      return;
    }
    user.sendVelocity(vehicle.getEntityId(), new Motion(0, 2, 0));
  }

  @SubCommand(
    selectors = "vehicleboost",
    usage = "",
    description = "help.vehicleboost",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void boostVehicle(User user) {
    if (!user.hasPlayer()) {
      return;
    }
    Entity vehicle = user.player().getVehicle();
    if (!(vehicle instanceof LivingEntity)) {
      user.sendMessage(IntavePlugin.prefix() + ChatColor.RED + "Ride a living entity to use this command.");
      return;
    }

    LivingEntity mount = (LivingEntity) vehicle;
    int duration = 100;
    for (PotionEffect effect : mount.getActivePotionEffects()) {
      if (PotionEffectType.SPEED.equals(effect.getType())) {
        duration += effect.getDuration();
        break;
      }
    }
    mount.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, duration, 2, false, false));
  }

  @SubCommand(
    selectors = "simnofeedback",
    usage = "",
    description = "help.simnofeedback",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void simulateNoFeedback(User user) {
    Modules.feedback().simulateNoFeedback(user);
  }

  @SubCommand(
    selectors = "simexception",
    usage = "",
    description = "help.simexception",
    permission = COMMAND_DIAGNOSTICS_MODIFY
  )
  public void simulateException(MessageRecipient sender) {
    Cloud cloud = plugin.cloud();
    boolean queued = cloud != null && cloud.collectException(new SimulatedException(), ExceptionContext.SIMULATED);
    sender.sendTranslatedMessage(queued ? "simexception.queued" : "simexception.failed");
  }

  private static final class SimulatedException extends Exception {
    private SimulatedException() {
      super("Intentional cloud reporting test from " + IntavePlugin.command().path() + " diagnostics simexception");
    }
  }

  @SubCommand(
    selectors = "resync",
    usage = "",
    permission = COMMAND_DIAGNOSTICS_STATS,
    description = "help.resync"
  )
  public void checkPacketResync(MessageRecipient sender) {
    sender.sendTranslatedMessage("resync.loading");
    Map<String, Long> packets = PacketSynchronizations.output();
    if (packets.isEmpty()) {
      sender.sendTranslatedMessage("resync.empty");
    } else {
      packets = sortHashMapByValues(packets);
      packets.forEach((name, count) -> sender.sendTranslatedMessage("resync.count", name.toLowerCase(Locale.ROOT), count));
    }
  }

  public <K extends Comparable<? super K>, V extends Comparable<? super V>> Map<K, V> sortHashMapByValues(Map<K, V> passedMap) {
    List<K> mapKeys = new ArrayList<>(passedMap.keySet());
    List<V> mapValues = new ArrayList<>(passedMap.values());
    Collections.sort(mapValues);
    Collections.reverse(mapValues);
    Collections.sort(mapKeys);
    Map<K, V> sortedMap = new LinkedHashMap<>();
    for (V val : mapValues) {
      Iterator<K> keyIt = mapKeys.iterator();
      while (keyIt.hasNext()) {
        K key = keyIt.next();
        if (passedMap.get(key).equals(val)) {
          keyIt.remove();
          sortedMap.put(key, val);
          break;
        }
      }
    }
    return sortedMap;
  }

  @SubCommand(
    selectors = "resources",
    usage = "",
    permission = COMMAND_DIAGNOSTICS_VIEW,
    description = ""
  )
  public void resourceStatus(MessageRecipient sender) {
    sender.sendTranslatedMessage("resources.title");
    ResourceRegistry.registeredResources().forEach((identifier, resource) ->
      sender.sendTranslatedMessage("resources.hash", identifier.substring(0, 2), HashAccess.readHashFromStream(resource.read()))
    );
  }

  @SubCommand(
    selectors = "invalidatecaches",
    usage = "",
    permission = COMMAND_DIAGNOSTICS_MODIFY,
    description = ""
  )
  public void cacheInvalidate(MessageRecipient sender) {
    sender.sendTranslatedMessage("cache.clearing");
    for (Resource value : ResourceRegistry.registeredResources().values()) {
      value.delete();
    }
    sender.sendTranslatedMessage("cache.done");
  }

  @SubCommand(
    selectors = "threaddump",
    usage = "",
    permission = COMMAND_DIAGNOSTICS_LOGS,
    description = "help.threaddump"
  )
  public void createThreadDump(MessageRecipient sender) {
    File dumpsFolder = new File(plugin.dataFolder(), "dumps");
    File threadDumpFile = new File(dumpsFolder, threadDumpFileName());

    try {
      dumpsFolder.mkdir();
      threadDumpFile.createNewFile();
    } catch (IOException exception) {
      IntaveLogger.report("Failed to create the thread dump file", exception);
      return;
    }

    try {
      FileOutputStream stream = new FileOutputStream(threadDumpFile);
      PrintStream printStream = new PrintStream(stream);
      printStream.println("Static environment");
      printStream.println(" Time: " + LocalDateTime.now().format(MESSAGE_DATE_FORMATTER));
      printStream.println(" Intave: " + IntavePlugin.fullVersion());
      if (Bukkit.getPluginManager().getPlugin("ViaVersion") != null) {
        printStream.println(" ViaVersion: " + Bukkit.getPluginManager().getPlugin("ViaVersion").getDescription().getVersion());
      } else {
        printStream.println(" ViaVersion not present");
      }
      printStream.println(" Server: "/* + Bukkit.getServerName() + "/"*/ + Bukkit.getVersion() + "/" + Bukkit.getBukkitVersion());
      printStream.println(" Minecraft: " + MinecraftVersion.current().toString());
      printStream.println("Players");
      printStream.println(" Thread dump creator: " + sender.name());
      printStream.println(" Players online: " + Bukkit.getOnlinePlayers().size() + "/" + Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList()));
      printStream.println(" ");
      Thread.getAllStackTraces().forEach((thread, stackTraceElements) -> {
        String threadName = thread.getName();
        if (threadName.contains("Netty") || threadName.contains("Intave") || threadName.contains("Server thread")) {
          printStream.println("Thread " + threadName);
          Exception exception = new Exception();
          exception.setStackTrace(stackTraceElements);
          exception.printStackTrace(printStream);
        }
      });
      printStream.flush();
      printStream.close();
    } catch (FileNotFoundException exception) {
      IntaveLogger.report("Failed to open the thread dump for writing", exception);
    }
    sender.sendTranslatedMessage("threads.created");
    sender.sendTranslatedMessage("file.location", threadDumpFile.getAbsolutePath());
  }

  @SubCommand(selectors = {"packetlog", "pl"}, usage = "usage.target", permission = COMMAND_DIAGNOSTICS_LOGS, description = "help.packetlog")
  public void startPacketLog(MessageRecipient sender, Player target) {
    Synchronizer.synchronize(() -> {
      Modules.find(PacketLogging.class).togglePacketLogging(sender, target);
    });
  }

  @SubCommand(
    selectors = {"pipeline", "nettypipeline"},
    usage = "usage.target",
    permission = COMMAND_DIAGNOSTICS_VIEW,
    description = "help.pipeline"
  )
  public void nettyPipeline(MessageRecipient sender, @Optional Player target) {
    Player inspectedPlayer = target;
    if (inspectedPlayer == null && sender instanceof User) {
      inspectedPlayer = ((User) sender).player();
    }
    if (inspectedPlayer == null) {
      sender.sendTranslatedMessage("pipeline.target");
      return;
    }

    final List<String> pipelineEntries;
    try {
      Channel channel = PlayerChannel.channelOf(inspectedPlayer);
      pipelineEntries = pipelineEntries(channel);
    } catch (RuntimeException failure) {
      sender.sendTranslatedMessage("pipeline.failed", inspectedPlayer.getName());
      return;
    }

    sender.sendTranslatedMessage("pipeline.title", inspectedPlayer.getName(), pipelineEntries.size());
    for (int index = 0; index < pipelineEntries.size(); index++) {
      sender.sendMessage(
        ChatColor.GRAY + "[" + index + "] " + ChatColor.WHITE + pipelineEntries.get(index)
      );
    }
  }

  private static List<String> pipelineEntries(Channel channel) {
    if (channel.eventLoop().inEventLoop()) {
      return pipelineEntries(channel.pipeline());
    }
    return channel.eventLoop()
      .submit(() -> pipelineEntries(channel.pipeline()))
      .syncUninterruptibly()
      .getNow();
  }

  private static List<String> pipelineEntries(ChannelPipeline pipeline) {
    List<String> entries = new ArrayList<>();
    for (String name : pipeline.names()) {
      ChannelHandler handler = pipeline.get(name);
      String handlerType = handler == null ? "<removed>" : handler.getClass().getName();
      entries.add(name + ChatColor.DARK_GRAY + " -> " + ChatColor.GRAY + handlerType);
    }
    return entries;
  }

//  @SubCommand(selectors = "packetlogupload", usage = "", permission = "intave.command.diagnostics.statistics", description = "Upload packet logs")
//  public void uploadPacketLog(MessageRecipient sender) {
//    sender.sendMessage(IntavePlugin.prefix() + "Uploading packet logs...");
//    File logsFolder = new File(plugin.dataFolder(), "packetlogs");
//    File[] files = logsFolder.listFiles();
//    if (files == null) {
//      sender.sendMessage(IntavePlugin.prefix() + ChatColor.RED + "No packet logs found");
//      return;
//    }
//    // get newest file
//    Arrays.sort(files, Comparator.comparingLong(File::lastModified));
//    File packetLogFile = files[files.length - 1];
//    BackgroundExecutors.executeWhenever(() -> {
//      upload(packetLogFile, sender);
//    });
//  }

  private void upload(File file, MessageRecipient sender) {
    try {
      // upload to anonfile
      URL url = new URL("https://api.anonfiles.com/upload");

      String boundary = Long.toHexString(System.currentTimeMillis());
      URLConnection connection = url.openConnection();
      connection.setDoOutput(true);
      connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
      try (
        PrintWriter writer = new PrintWriter(new OutputStreamWriter(connection.getOutputStream(), StandardCharsets.UTF_8))
      ) {
        writer.println("--" + boundary);
        writer.println("Content-Disposition: form-data; name=file; filename=\"" + file.getName() + "\"");
        writer.println("Content-Type: text/plain; charset=UTF-8");
        writer.println();
        try (
          BufferedReader reader = new BufferedReader(new InputStreamReader(Files.newInputStream(file.toPath()), StandardCharsets.UTF_8))
        ) {
          for (String line; (line = reader.readLine()) != null; ) {
            writer.println(line);
          }
        }
        writer.println("--" + boundary + "--");
      }

      connection.connect();

      HttpsURLConnection httpsURLConnection = (HttpsURLConnection) connection;
      int responseCode = httpsURLConnection.getResponseCode();

      if (responseCode != 200) {
        sender.sendTranslatedMessage("upload.failed");
        return;
      }

      try (BufferedReader reader = new BufferedReader(new InputStreamReader(httpsURLConnection.getInputStream()))) {
        String str = reader.lines().collect(Collectors.joining("\n"));
        try {
          JsonObject jsonObject = new JsonParser().parse(str).getAsJsonObject();
          String url1 = jsonObject.getAsJsonObject("data").getAsJsonObject("file").getAsJsonObject("url").get("short").getAsString();
          sender.sendTranslatedMessage("upload.success", url1);
        } catch (Exception exception) {
          IntaveLogger.report("Failed to parse the diagnostics upload response", exception);
          sender.sendTranslatedMessage("upload.failed");
          System.out.println(str);
        }
        //        System.out.println(str);
      }

    } catch (IOException exception) {
      IntaveLogger.report("Failed to upload diagnostics", exception);
      sender.sendTranslatedMessage("upload.failed");
    }
  }

  @SubCommand(selectors = "statistics", usage = "", permission = COMMAND_DIAGNOSTICS_STATS, description = "help.statistics")
  public void checkStatisticsCommand(MessageRecipient sender) {
    sender.sendTranslatedMessage("stats.loading");
    List<Check> checks = new ArrayList<>(plugin.checks().checks());
    checks.sort(Comparator.comparing(check -> check.baseStatistics().totalFails()));
    boolean output = false;
    for (Check check : checks) {
      CheckStatistics statistics = check.baseStatistics();
      long processed = statistics.totalProcessed();
      long violations = statistics.totalViolations();
      if (processed == 0 || !check.enabled()) {
        continue;
      }
      String violatedRate = MathHelper.formatDouble((((double) violations / (double) processed)) * 100d, 5);
      String checkFormat = ChatColor.RED + check.name();
      sender.sendTranslatedMessage("stats.result", checkFormat, violations, processed, violatedRate);

      output = true;
    }
    if (!output) {
      sender.sendTranslatedMessage("stats.none");
    }
  }

  @SubCommand(
    selectors = "lootchest",
    usage = "",
    description = "help.lootchest",
    permission = COMMAND_DIAGNOSTICS_LOOTCHEST
  )
  public void onLootChest(User user) {
    ChestLootProvider provider = Modules.find(ChestLootProvider.class);
    provider.openLootChestCommand(user.player());
  }

  @SubCommand(
    selectors = "crystalitems",
    usage = "",
    description = "help.crystalitems",
    permission = COMMAND_DIAGNOSTICS_CRYSTALITEMS,
    exactSelector = true
  )
  public void crystalItems(User user) {
    if (!user.hasPlayer()) {
      return;
    }
    Material crystal = Material.getMaterial("END_CRYSTAL");
    if (crystal == null || user.protocolVersion() < VER_1_9) {
      user.sendTranslatedMessage("crystalitems.version");
      return;
    }
    Player player = user.player();
    Synchronizer.synchronize(user, () -> {
      if (!player.isOnline() || UserRepository.userOf(player) != user) {
        return;
      }
      PlayerInventory inventory = player.getInventory();
      ItemStack[] storage = inventory.getStorageContents();
      int[] emptySlots = new int[1 + CRYSTAL_STACKS];
      int found = 0;
      for (int slot = 0; slot < storage.length && found < emptySlots.length; slot++) {
        ItemStack item = storage[slot];
        if (item == null || item.getType() == Material.AIR) {
          emptySlots[found++] = slot;
        }
      }
      if (found < emptySlots.length) {
        user.sendTranslatedMessage("crystalitems.space", emptySlots.length);
        return;
      }
      inventory.setItem(emptySlots[0], new ItemStack(Material.OBSIDIAN, 64));
      for (int i = 1; i < emptySlots.length; i++) {
        inventory.setItem(emptySlots[i], new ItemStack(crystal, 64));
      }
      user.sendTranslatedMessage("crystalitems.given");
    });
  }

  private enum InventoryOption {
    REPLACE
  }

  @SubCommand(
    selectors = "inventory",
    usage = "[replace]",
    description = "help.inventory",
    permission = COMMAND_DIAGNOSTICS_INVENTORY,
    exactSelector = true
  )
  public void inventory(User user, @Optional InventoryOption option) {
    if (!user.hasPlayer()) {
      return;
    }
    Player player = user.player();
    Synchronizer.synchronize(user, () -> {
      if (!player.isOnline() || UserRepository.userOf(player) != user) {
        return;
      }
      SurvivalInventory kit = new SurvivalInventory(player.getInventory());
      if (kit.equip(option == InventoryOption.REPLACE)) {
        user.sendTranslatedMessage("inventory.equipped");
      } else {
        user.sendTranslatedMessage("inventory.replace");
      }
    });
  }

  @SubCommand(
    selectors = "samplerecord",
    usage = "",
    description = "",
    permission = COMMAND_DIAGNOSTICS_RECORD
  )
  public void sampleRecord(User user, @Optional Classifier classifier) {
    Nayoro nayoro = Modules.nayoro();

    if (nayoro.recordingActiveFor(user)) {
      nayoro.disableRecordingFor(user);
      user.sendTranslatedMessage("sample.stop");
    } else {
      if (classifier == null) {
        user.sendTranslatedMessage("sample.classifier");
        return;
      }
      nayoro.enableRecordingFor(user, Classifier.UNKNOWN, OperationalMode.LOCAL_STORAGE);
      user.sendTranslatedMessage("sample.start");
    }
  }
}
