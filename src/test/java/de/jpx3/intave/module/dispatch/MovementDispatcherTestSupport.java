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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.check.network.timer.MicroBlink;
import de.jpx3.intave.check.network.timer.PlayerTime;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.module.debug.DebugBoxRenderer;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.trustfactor.TrustFactorConfiguration;
import de.jpx3.intave.trustfactor.TrustFactorService;
import org.bukkit.configuration.file.YamlConfiguration;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.util.function.LongSupplier;

public final class MovementDispatcherTestSupport implements AutoCloseable {
  private final IntavePlugin previousPlugin = IntavePlugin.singletonInstance();
  private final NativeFeedbackTestSupport modules;

  public MovementDispatcherTestSupport() throws ReflectiveOperationException {
    modules = new NativeFeedbackTestSupport();
  }

  public void link(Interaction interaction) throws ReflectiveOperationException {
    var plugin = (IntavePlugin) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(IntavePlugin.class, Object.class.getConstructor()).newInstance();
    var config = new ConfigurationService();
    field(ConfigurationService.class, "configuration").set(config, new YamlConfiguration());
    field(IntavePlugin.class, "configService").set(plugin, config);
    field(IntavePlugin.class, "singletonInstance").set(null, plugin);
    var trust = new TrustFactorService(plugin);
    TrustFactorConfiguration settings = (key, factor) -> 100;
    field(TrustFactorService.class, "trustFactorConfiguration").set(trust, settings);
    field(IntavePlugin.class, "trustFactorService").set(plugin, trust);
    plugin.settings().set("check.movement.refresh-nearby-blocks-on-detection", false);
    modules.register(new PacketLogging());
    modules.register(new DebugBoxRenderer());
    var dispatcher = new MovementDispatcher();
    field(MovementDispatcher.class, "physicsCheck").set(dispatcher, new Movement());
    field(MovementDispatcher.class, "teleportController").set(dispatcher, new TeleportController());
    field(MovementDispatcher.class, "timerCheck").set(dispatcher, timerWithoutHeartbeat());
    field(MovementDispatcher.class, "interactionRaytraceCheck").set(dispatcher, interaction);
    modules.linker.linkSubscriptionsIn(dispatcher);
  }

  private static Timer timerWithoutHeartbeat() throws ReflectiveOperationException {
    // The normal constructor schedules a repeating Bukkit task.
    var timer = (Timer) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Timer.class, Object.class.getConstructor()).newInstance();
    var constructor = PlayerTime.class.getDeclaredConstructor(Timer.class, LongSupplier.class);
    constructor.setAccessible(true);
    field(Timer.class, "playerTime").set(timer, constructor.newInstance(timer, (LongSupplier) System::nanoTime));
    field(Timer.class, "microBlink").set(timer, new MicroBlink(timer));
    return timer;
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
