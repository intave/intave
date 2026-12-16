package de.jpx3.intave.command.translator;

import de.jpx3.intave.command.TypeTranslator;
import de.jpx3.intave.user.i18n.MessageRecipient;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

public final class PlayerTranslator extends TypeTranslator<Player> {
  public PlayerTranslator() {
    super(Player.class);
  }

  @Override
  public Player resolve(MessageRecipient sender, String element, String forward) {
    Player player = Bukkit.getPlayer(element);
    if (!isOnline(player)) {
      sender.sendTranslatedMessage("argument.player", element);
      return null;
    }
    return player;
  }

  private boolean isOnline(OfflinePlayer player) {
    return player != null && (player.isOnline() || Bukkit.getPlayer(player.getUniqueId()) != null);
  }

  @Override
  public List<String> settingConstrains(CommandSender commandSender) {
    List<String> playerNames = new ArrayList<>();
    for (Player onlinePlayer : Bukkit.getOnlinePlayers()) {
      boolean add = true;
      if (commandSender instanceof Player) {
        add = ((Player) commandSender).canSee(onlinePlayer);
      }
      if (add) {
        playerNames.add(onlinePlayer.getName());
      }
    }
    return playerNames;
  }
}
