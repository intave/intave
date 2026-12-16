package de.jpx3.intave.diagnostic.message;

import de.jpx3.intave.cleanup.GarbageCollector;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

public final class DebugBroadcast {
  private static final Set<Player> receivers = GarbageCollector.watch(new CopyOnWriteArraySet<>());
  private static final ConfigurationResolver configurationResolver = new HardcodeConfigurationResolver();
  private static final Map<UUID, OutputConfiguration> outputConfigurations = new ConcurrentHashMap<>();

  public static Collection<Player> receivers() {
    return receivers;
  }

  public static OutputConfiguration configurationOf(UUID owner) {
    return outputConfigurations.computeIfAbsent(owner, configurationResolver::of);
  }

  public static boolean anyoneListeningTo(MessageCategory category, Player constraint) {
    for (Player player : receivers) {
      UUID id = player.getUniqueId();
      if (configurationOf(id).canOutput(category, constraint)) {
        return true;
      }
    }
    return false;
  }

  public static void broadcast(Player target, MessageCategory category, MessageSeverity severity, String fullMessage, String shortMessage) {
    if (receivers.isEmpty()) {
      return;
    }
    if (!Bukkit.isPrimaryThread()) {
      Synchronizer.synchronize(() -> broadcast(target, category, severity, fullMessage, shortMessage));
      return;
    }
    for (Player receiver : receivers) {
      OutputConfiguration configuration = configurationOf(receiver.getUniqueId());
      if (configuration.canOutput(category, target) && !severity.isLowerThan(configuration.minimumSeverity())) {
        String color = configuration.colorOf(category).toString();
        String prefix = configuration.prefixSelector().formatPrefix(severity, category.name());
        String theMessage = configuration.detailOf(category).select(fullMessage, shortMessage);
        String completeMessage = color + prefix + " " + theMessage;
        User receiverUser = UserRepository.userOf(receiver);
        receiverUser.sendMessage(completeMessage);
      }
    }
  }
}
