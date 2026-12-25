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

package de.jpx3.intave.command;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.user.i18n.Language;
import de.jpx3.intave.user.i18n.MessageRecipient;
import org.bukkit.command.CommandSender;

import java.lang.reflect.Method;
import java.util.*;
import java.util.stream.Collectors;

public abstract class CommandStage {
  private final Map<Class<? extends CommandStage>, CommandStage> children = new HashMap<>();
  private final CommandStage parent;
  private final String name;
  private final List<CommandExecutor> commandExecutors = new ArrayList<>();

  protected CommandStage(CommandStage parent, String name) {
    this.parent = parent;
    this.name = name;
    load();
    if (parent != null) {
      parent.children.put(getClass(), this);
    }
  }

  private void load() {
    Arrays.stream(getClass().getMethods()).forEach(this::processMethod);
    orderSubCommands();
  }

  public void processMethod(Method method) {
    SubCommand command = method.getDeclaredAnnotation(SubCommand.class);
    if (command != null && !"sibyl".equals(command.permission())) {
      commandExecutors.add(new CommandExecutor(this, method));
    }
  }

  public void orderSubCommands() {
    commandExecutors.sort(Comparator.comparing(commandExecutor -> commandExecutor.selectors()[0]));
  }

  CommandStage child(Class<? extends CommandStage> type) {
    return children.get(type);
  }

  public boolean hasAccessibleCommand(CommandSender sender) {
    return commandExecutors.stream().anyMatch(command -> command.canUse(sender));
  }

  public void execute(CommandSender sender, String currentCommand) {
    if (currentCommand.isEmpty()) {
      showAllCommands(sender);
      return;
    }
    String[] command = currentCommand.split(" ", 2);
    CommandExecutor link = findLink(command[0]);
    if (link == null) {
      LevenshteinPicker.SearchResult nearest = levenshteinSubCommandPick(sender, command[0]);
      if (nearest.result() == LevenshteinPicker.Result.NONE) {
        showAllCommands(sender);
        return;
      }
      if (nearest.result() == LevenshteinPicker.Result.INCONCLUSIVE) {
        showInconclusiveCommandSelection(sender, nearest.matches().stream().map(this::findLink).collect(Collectors.toList()));
        return;
      }
      link = findLink(nearest.matches().get(0));
      if (link.exactSelector()) {
        showInconclusiveCommandSelection(sender, Collections.singletonList(link));
        return;
      }
    }
    link.execute(sender, command.length > 1 ? command[1] : "");
  }

  public List<String> tabComplete(CommandSender sender, String currentCommand) {
    String[] command = currentCommand.split(" ", 2);
    if (command.length == 1) {
      return commandExecutors.stream()
        .filter(link -> !link.hideInHelp() && link.canUse(sender))
        .map(link -> link.selectors()[0])
        .collect(Collectors.toList());
    }
    CommandExecutor link = findLink(command[0]);
    return link == null ? Collections.emptyList() : link.tabComplete(sender, command[1]);
  }

  private static final int COMMAND_SHOW_LIMIT = 8;

  protected void showAllCommands(CommandSender sender) {
    MessageRecipient recipient = MessageRecipient.of(sender);
    List<String> messages = new ArrayList<>();
    for (CommandExecutor commandExecutor : commandExecutors) {
      if (commandExecutor.hideInHelp() || !commandExecutor.canUse(sender)) {
        continue;
      }
      messages.add(commandExecutor.selectors()[0] + ": " + recipient.translation(commandExecutor.description()));
    }

    if (messages.isEmpty()) {
      recipient.sendTranslatedMessage("command.none");
      return;
    }

    recipient.sendTranslatedMessage("command.available");

    for (String message : messages.subList(0, Math.min(messages.size(), COMMAND_SHOW_LIMIT))) {
      recipient.sendMessage(IntavePlugin.prefix() + commandPath() + message);
    }
    int remaining = messages.size() - COMMAND_SHOW_LIMIT;
    if (remaining > 0) {
      recipient.sendTranslatedMessage("command.more", recipient.language() == Language.ENGLISH ? nameOf(remaining) : remaining);
    }
  }

  private static final String[] LITERALS = {
    "zero", "one", "two", "three", "four", "five",
    "six", "seven", "eight", "nine", "ten",
    "eleven", "twelve"
  };

  private String nameOf(int number) {
    return number > 12 || number < 0 ? String.valueOf(number) : LITERALS[number];
  }

  protected void showInconclusiveCommandSelection(CommandSender sender, List<CommandExecutor> subCommandList) {
    List<String> availableSelectors = new ArrayList<>();
    for (CommandExecutor commandExecutor : subCommandList) {
      if (commandExecutor.hideInHelp() || !commandExecutor.canUse(sender)) {
        continue;
      }
      availableSelectors.add(commandExecutor.selectors()[0]);
    }
    if (availableSelectors.isEmpty()) {
      showAllCommands(sender);
    } else {
      MessageRecipient recipient = MessageRecipient.of(sender);
      recipient.sendTranslatedMessage("command.suggest", describeListSelection(recipient, availableSelectors));
    }
  }

  private static String describeListSelection(MessageRecipient recipient, List<String> elements) {
    int size = elements.size();
    if (size == 0) {
      return "";
    } else if (size == 1) {
      return elements.get(0);
    } else {
      String elementsListed = String.join(", ", elements.subList(0, size - 1));
      String lastElement = elements.get(size - 1);
      return recipient.translation("list.or", elementsListed, lastElement);
    }
  }

  /** Checks the exact configured selector path, including aliases and nested stages. */
  public boolean canSuggest(CommandSender sender, String path) {
    if (path.isEmpty()) return hasAccessibleCommand(sender);
    String[] command = path.split(" ", 2);
    CommandExecutor link = findLink(command[0]);
    if (link == null || link.hideInHelp()) return false;
    CommandStage child = link.forwardStage();
    return child != null && command.length == 2
      ? child.canSuggest(sender, command[1])
      : link.canUse(sender);
  }

  private CommandExecutor findLink(String commandName) {
    String finalCommandName = commandName.toLowerCase(Locale.ROOT);
    return commandExecutors.stream()
      .filter(commandExecutor -> Arrays.asList(commandExecutor.selectors()).contains(finalCommandName))
      .findFirst().orElse(null);
  }

  private LevenshteinPicker.SearchResult levenshteinSubCommandPick(CommandSender sender, String search) {
    Set<String> haystacks = new HashSet<>();
    for (CommandExecutor commandExecutor : commandExecutors) {
      if (commandExecutor.canUse(sender)) {
        Collections.addAll(haystacks, commandExecutor.selectors());
      }
    }
    return LevenshteinPicker.search(haystacks, search);
  }

  private String compiledCommandPath = null;

  protected String commandPath() {
    if (compiledCommandPath == null) {
      List<String> commandPath = new ArrayList<>();
      CommandStage currentStage = this;
      do {
        commandPath.add(currentStage.name());
      } while ((currentStage = currentStage.parent()) != null);
      Collections.reverse(commandPath);
      compiledCommandPath = commandPath.stream().map(s -> s + " ").collect(Collectors.joining());
    }
    return compiledCommandPath;
  }

  public CommandStage parent() {
    return parent;
  }

  public String name() {
    return name;
  }
}
