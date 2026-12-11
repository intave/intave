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
import de.jpx3.intave.access.IntaveInternalException;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.ChatColor;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.RemoteConsoleCommandSender;
import org.bukkit.entity.Player;

import java.lang.annotation.Annotation;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

public final class CommandExecutor {
  private final CommandStage stage;
  private String[] selectors;
  private String usage, description, permission;
  private boolean hideInHelp;

  private final Method targetMethod;

  private Class<?>[] requiredTypes;
  private Class<?>[] allTypes;

  private Class<? extends CommandStage> forwardClass;

  private boolean requiresUserParameter;
  private boolean requiresCommandSenderParameter;

  public CommandExecutor(
    CommandStage stage,
    Method targetMethod
  ) {
    this.stage = stage;
    this.targetMethod = targetMethod;
    this.compile();
  }

  public void compile() {
    SubCommand subCommand = targetMethod.getDeclaredAnnotation(SubCommand.class);
    selectors = subCommand.selectors();
    usage = subCommand.usage();
    description = subCommand.description();
    permission = subCommand.permission();
    hideInHelp = subCommand.hideInHelp();
    Forward forward = targetMethod.getDeclaredAnnotation(Forward.class);
    if (forward != null) {
      forwardClass = forward.target();
      if (!permission.isEmpty()) {
        throw new IllegalStateException("Set permissions on the children of " + targetMethod);
      }
    } else if (permission.isEmpty()) {
      throw new IllegalStateException("Missing command permission on " + targetMethod);
    }
    Annotation[][] parameterAnnotations = targetMethod.getParameterAnnotations();
    List<Class<?>> requiredTypes = new ArrayList<>();
    List<Class<?>> allTypes = new ArrayList<>();
    int i = 0;
    boolean optionalBefore = false;
    for (Class<?> parameterType : targetMethod.getParameterTypes()) {
      if (i == 0) {
        requiresUserParameter = parameterType == User.class;
        requiresCommandSenderParameter = parameterType == CommandSender.class;
        if (!requiresUserParameter && !requiresCommandSenderParameter) {
          throw new IllegalStateException();
        }
        i++;
        continue;
      }
      Annotation[] parameterAnnotation = parameterAnnotations[i];
      boolean isOptional = Arrays.stream(parameterAnnotation).anyMatch(annotation -> annotation.annotationType() == Optional.class);
      if (!isOptional && optionalBefore) {
        throw new IntaveInternalException("Required parameter after optional parameter");
      }
      optionalBefore = isOptional;
      if (!optionalBefore) {
        requiredTypes.add(parameterType);
      }
      allTypes.add(parameterType);
      i++;
    }
    this.requiredTypes = requiredTypes.toArray(new Class<?>[0]);
    this.allTypes = allTypes.toArray(new Class<?>[0]);
  }

  private static final String NO_PERMISSION_MESSAGE = ChatColor.RED + "I'm sorry, but you do not have permission to perform this command. Please contact the server administrators if you believe that this is in error.";

  public boolean canUse(CommandSender sender) {
    if (sender instanceof BlockCommandSender) {
      return false;
    }
    if (forwardClass != null) {
      CommandStage child = stage.child(forwardClass);
      return child != null && child.hasAccessibleCommand(sender);
    }
    if (requiresUserParameter && !(sender instanceof Player)) {
      return false;
    }
    return sender instanceof ConsoleCommandSender || sender instanceof RemoteConsoleCommandSender || sender.hasPermission(permission);
  }

  public CommandStage execute(CommandSender sender, String executedCommand) {
    if (!canUse(sender)) {
      CommandStage.sendMessage(sender, NO_PERMISSION_MESSAGE);
      return null;
    }
    if (forwardClass != null) {
      stage.child(forwardClass).execute(sender, executedCommand);
      return null;
    }
    String prefix = IntavePlugin.prefix();
    String[] args = executedCommand.split(" ");
    if (args.length == 1 && args[0].isEmpty()) {
      args = new String[0];
    }
    if (args.length < requiredTypes.length) {
      List<String> commandPath = new ArrayList<>();
      CommandStage currentStage = stage;
      do {
        commandPath.add(currentStage.name());
      } while ((currentStage = currentStage.parent()) != null);
      Collections.reverse(commandPath);
      commandPath.add(selectors[0]);
      String commandPathAsString = commandPath.stream().map(s -> s + " ").collect(Collectors.joining());
      CommandStage.sendMessage(sender, prefix + "Usage: " + commandPathAsString + usage);
      return null;
    }
    List<Object> parameterTypes = new ArrayList<>();
    if (requiresCommandSenderParameter) {
      parameterTypes.add(sender);
    } else {
      parameterTypes.add(UserRepository.userOf((Player) sender));
    }
    int i = 0;
    for (String arg : args) {
      if (allTypes.length <= i) {
        continue;
      }
      Class<?> expectedType = allTypes[i];
      StringBuilder followingCommand = new StringBuilder();
      for (int j = i; j < args.length; j++) {
        followingCommand.append(args[j]).append(" ");
      }
      Object output = TypeTranslators.tryTranslate(sender, expectedType, arg, followingCommand.toString());
      if (output == null) {
        return null;
      }
      if (output instanceof String && expectedType != String.class) {
        CommandStage.sendMessage(sender, prefix + ChatColor.RED + output);
        return null;
      }
      parameterTypes.add(output);
      i++;
    }
    while (parameterTypes.size() - 1 < allTypes.length) {
      parameterTypes.add(null);
    }
    try {
      Object output = targetMethod.invoke(stage, parameterTypes.toArray(new Object[0]));
      return output instanceof CommandStage ? (CommandStage) output : null;
    } catch (IllegalAccessException | InvocationTargetException exception) {
      exception.printStackTrace();
      return null;
    }
  }

  public List<String> tabComplete(CommandSender commandSender, String executedCommand) {
    if (!canUse(commandSender)) {
      return Collections.emptyList();
    }
    if (forwardClass != null) {
      return stage.child(forwardClass).tabComplete(commandSender, executedCommand);
    }
    String[] args = executedCommand.split(" ", -1);
    int index = args.length - 1;
    return index < allTypes.length
      ? TypeTranslators.findTabCompletes(commandSender, allTypes[index], args[index], executedCommand)
      : Collections.emptyList();
  }

  public boolean hideInHelp() {
    return hideInHelp;
  }

  public String[] selectors() {
    return selectors;
  }

  public String description() {
    return description;
  }
}
