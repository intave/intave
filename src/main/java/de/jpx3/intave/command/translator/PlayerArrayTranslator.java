package de.jpx3.intave.command.translator;

import de.jpx3.intave.command.TypeTranslator;
import de.jpx3.intave.user.i18n.MessageRecipient;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public final class PlayerArrayTranslator extends TypeTranslator<Player[]> {

  public PlayerArrayTranslator() {
    super(Player[].class);
  }

  @Override
  public Player[] resolve(MessageRecipient sender, String element, String forward) {
    String[] playerNames = forward.split(" ");
    List<Player> players = new ArrayList<>();
    for (String playerName : playerNames) {
      Player player = Bukkit.getPlayer(playerName);
      if (!isOnline(player)) {
        sender.sendTranslatedMessage("argument.player", playerName);
        return null;
      }
      players.add(player);
    }
    players = players.stream().distinct().collect(Collectors.toList());
    return players.toArray(new Player[0]);
  }

  private boolean isOnline(OfflinePlayer player) {
    return player != null && (player.isOnline() || Bukkit.getPlayer(player.getUniqueId()) != null);
  }

  @Override
  public List<String> settingConstrains(CommandSender commandSender) {
    return null;
  }
}
