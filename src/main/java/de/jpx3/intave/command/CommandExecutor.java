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

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.access.IntaveInternalException;
import de.jpx3.intave.user.i18n.MessageRecipient;
import de.jpx3.intave.user.User;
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

public final class CommandExecutor {
  private final CommandStage stage;
  private String[] selectors;
  private String usage, description, permission;
  private boolean hideInHelp;
  private boolean playerOrConsole;

  private final Method targetMethod;

  private Class<?>[] requiredTypes;
  private Class<?>[] allTypes;

  private Class<? extends CommandStage> forwardClass;

  private Class<?> senderType;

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
    playerOrConsole = subCommand.playerOrConsole();
    Forward forward = targetMethod.getDeclaredAnnotation(Forward.class);
    if (forward != null) {
      forwardClass = forward.target();
      if (!permission.isEmpty()) {
        throw new IllegalStateException("Set permissions on the children of " + targetMethod);
      }
    }
    Annotation[][] parameterAnnotations = targetMethod.getParameterAnnotations();
    List<Class<?>> requiredTypes = new ArrayList<>();
    List<Class<?>> allTypes = new ArrayList<>();
    int i = 0;
    boolean optionalBefore = false;
    for (Class<?> parameterType : targetMethod.getParameterTypes()) {
      if (i == 0) {
        senderType = parameterType;
        if (senderType != User.class && senderType != MessageRecipient.class
          && senderType != CommandSender.class && senderType != ConsoleCommandSender.class) {
          throw new IllegalStateException("Unsupported sender type on " + targetMethod);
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
    if (forwardClass == null && senderType != ConsoleCommandSender.class && permission.isEmpty()) {
      throw new IllegalStateException("Missing command permission on " + targetMethod);
    }
    this.requiredTypes = requiredTypes.toArray(new Class<?>[0]);
    this.allTypes = allTypes.toArray(new Class<?>[0]);
  }

  CommandStage forwardStage() {
    return forwardClass == null ? null : stage.child(forwardClass);
  }

  public boolean canUse(CommandSender sender) {
    if (sender instanceof BlockCommandSender) {
      return false;
    }
    if (forwardClass != null) {
      CommandStage child = forwardStage();
      return child != null && child.hasAccessibleCommand(sender);
    }
    if (senderType == ConsoleCommandSender.class) {
      return sender instanceof ConsoleCommandSender;
    }
    if (playerOrConsole && !(sender instanceof Player)) {
      return sender instanceof ConsoleCommandSender;
    }
    if (senderType == User.class && !(sender instanceof Player)) {
      return false;
    }
    return sender instanceof ConsoleCommandSender || sender instanceof RemoteConsoleCommandSender || sender.hasPermission(permission);
  }

  public CommandStage execute(CommandSender sender, String executedCommand) {
    if (!canUse(sender)) {
      MessageRecipient.of(sender).sendTranslatedMessage("command.denied");
      return null;
    }
    if (forwardClass != null) {
      forwardStage().execute(sender, executedCommand);
      return null;
    }
    MessageRecipient recipient = MessageRecipient.of(sender);
    String[] args = executedCommand.split(" ");
    if (args.length == 1 && args[0].isEmpty()) {
      args = new String[0];
    }
    if (args.length < requiredTypes.length) {
      recipient.sendTranslatedMessage("command.usage", stage.commandPath() + selectors[0] + " ", recipient.translation(usage));
      return null;
    }
    List<Object> parameterTypes = new ArrayList<>();
    parameterTypes.add(senderType == CommandSender.class || senderType == ConsoleCommandSender.class ? sender : recipient);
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
      Object output = TypeTranslators.tryTranslate(recipient, expectedType, arg, followingCommand.toString());
      if (output == null) {
        return null;
      }
      if (output instanceof String && expectedType != String.class) {
        recipient.sendMessage(IntavePlugin.prefix() + ChatColor.RED + output);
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
      IntaveLogger.report("Failed to invoke command method " + targetMethod.getName(), exception);
      return null;
    }
  }

  public List<String> tabComplete(CommandSender commandSender, String executedCommand) {
    if (!canUse(commandSender)) {
      return Collections.emptyList();
    }
    if (forwardClass != null) {
      return forwardStage().tabComplete(commandSender, executedCommand);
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

  boolean exactSelector() {
    return targetMethod.getDeclaredAnnotation(SubCommand.class).exactSelector();
  }

  public String[] selectors() {
    return selectors;
  }

  public String description() {
    return description;
  }
}
