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

package de.jpx3.intave.check.interaction;

import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.MetaCheck;
import de.jpx3.intave.check.interaction.interaction.BlockBreakCheck;
import de.jpx3.intave.check.interaction.interaction.BlockPlacementCheck;
import de.jpx3.intave.check.interaction.interaction.BlockRaytraceCheck;
import de.jpx3.intave.check.interaction.interaction.CompletionDurationCheck;
import de.jpx3.intave.check.interaction.interaction.InteractionEmulator;
import de.jpx3.intave.check.interaction.interaction.MultiActions;
import sun.reflect.ReflectionFactory;

/** Wire the real checks without loading plugin settings or registering Bukkit listeners. */
public final class InteractionTestSupport {
  public final Interaction interaction;
  public final BlockBreakCheck breaking;
  public final CompletionDurationCheck completion;
  public final BlockPlacementCheck placement;
  public final BlockRaytraceCheck raytrace;
  public final MultiActions multiActions;

  public InteractionTestSupport() throws ReflectiveOperationException {
    this(false);
  }

  public InteractionTestSupport(boolean raytraceEnabled) throws ReflectiveOperationException {
    interaction = withoutPluginConstructor(Interaction.class);
    setField(Check.class, "enabled", true);
    setField(Check.class, "configurationKey", "interaction");
    setField(MetaCheck.class, "metaClass", Interaction.InteractionMeta.class);
    setField(Interaction.class, "raytraceEnabled", raytraceEnabled);
    setField(Interaction.class, "interactionEmulator", withoutPluginConstructor(InteractionEmulator.class));
    breaking = new BlockBreakCheck(interaction);
    completion = new CompletionDurationCheck(interaction);
    setField(Interaction.class, "completion", completion);
    placement = new BlockPlacementCheck(interaction);
    raytrace = new BlockRaytraceCheck(interaction, breaking, placement);
    multiActions = new MultiActions(interaction);
    setField(Interaction.class, "raytrace", raytrace);
    setField(Interaction.class, "multiActions", multiActions);
    setField(Interaction.class, "placement", placement);
    setField(Interaction.class, "breaking", breaking);
  }

  private void setField(Class<?> owner, String name, Object value) throws ReflectiveOperationException {
    var field = owner.getDeclaredField(name);
    field.setAccessible(true);
    field.set(interaction, value);
  }

  private static <T> T withoutPluginConstructor(Class<T> type) throws ReflectiveOperationException {
    return type.cast(ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(type, Object.class.getConstructor()).newInstance());
  }
}
