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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.network.timer.TimerTestSupport;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.module.debug.DebugBoxRenderer;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.module.trustfactor.TrustFactorTestSupport;

import java.lang.reflect.Field;

public final class MovementDispatcherTestSupport implements AutoCloseable {
  private final IntavePlugin previousPlugin = IntavePlugin.singletonInstance();
  private final NativeFeedbackTestSupport modules;

  public MovementDispatcherTestSupport() throws ReflectiveOperationException {
    modules = new NativeFeedbackTestSupport();
  }

  public void link(Interaction interaction) throws ReflectiveOperationException {
    link(interaction, new TeleportController());
  }

  public void link(Interaction interaction, TeleportController teleports) throws ReflectiveOperationException {
    var plugin = TrustFactorTestSupport.pluginWithBundledSettings(modules);
    var config = new ConfigurationService();
    field(ConfigurationService.class, "configuration").set(config, new ConfigSection());
    field(IntavePlugin.class, "configService").set(plugin, config);
    field(IntavePlugin.class, "singletonInstance").set(null, plugin);
    plugin.settings().set("check.movement.refresh-nearby-blocks-on-detection", false);
    modules.register(new PacketLogging());
    modules.register(new DebugBoxRenderer());
    var dispatcher = new MovementDispatcher();
    field(MovementDispatcher.class, "physicsCheck").set(dispatcher, new Movement());
    field(MovementDispatcher.class, "teleportController").set(dispatcher, teleports);
    field(MovementDispatcher.class, "timerCheck").set(dispatcher, new TimerTestSupport(System::nanoTime).timer);
    field(MovementDispatcher.class, "interactionRaytraceCheck").set(dispatcher, interaction);
    modules.linker.linkSubscriptionsIn(dispatcher);
  }

  @Override
  public void close() throws ReflectiveOperationException {
    try {
      field(IntavePlugin.class, "singletonInstance").set(null, previousPlugin);
    } finally {
      modules.close();
    }
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}
