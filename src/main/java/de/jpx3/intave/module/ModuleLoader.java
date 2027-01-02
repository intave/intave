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

package de.jpx3.intave.module;

import de.jpx3.intave.IntavePlugin;
import ac.intave.access.IntaveInternalException;
import de.jpx3.intave.config.CrystalOptimizerMode;
import de.jpx3.intave.test.IntegrationTestService;

import java.lang.reflect.InvocationTargetException;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

final class ModuleLoader {
  private final Map<String, ModuleSettings> pendingModuleClasses = new HashMap<>();

  public void setup() {
    ModuleSettings eventBoot = ModuleSettings.builder().doNotLinkSubscriptions().bootBeforeIntave().build();
    ModuleSettings packetBoot = ModuleSettings.builder()
      .doNotLinkSubscriptions()
      .withRequirement(Requirements.intaveEnabled())
      .bootAt(BootSegment.STAGE_6)
      .build();
    ModuleSettings defaultBoot = ModuleSettings.builder().bootUsually().build();
    ModuleSettings beforeChecks = ModuleSettings.builder().bootAt(BootSegment.STAGE_8).build();
    ModuleSettings afterChecks = ModuleSettings.builder().bootAt(BootSegment.STAGE_9).build();
    ModuleSettings lateBoot = ModuleSettings.builder().bootAfterIntave().build();

    // linker
    prepareModule("de.jpx3.intave.module.linker.bukkit.BukkitEventSubscriptionLinker", eventBoot);
    prepareModule("de.jpx3.intave.module.linker.nayoro.NayoroEventSubscriptionLinker", packetBoot);
    prepareModule("de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker", packetBoot);

    // services
    prepareModule("de.jpx3.intave.module.trustfactor.TrustFactorService", beforeChecks);
    prepareModule("de.jpx3.intave.connect.customclient.CustomClientSupportService", beforeChecks);
    prepareModule("de.jpx3.intave.module.metric.Metrics", ModuleSettings.builder()
      .bootAt(BootSegment.STAGE_8)
      .doNotLinkSubscriptions()
      .build());
    prepareModule("de.jpx3.intave.test.IntegrationTestService", ModuleSettings.builder()
      .bootAt(BootSegment.STAGE_8)
      .withRequirement(IntegrationTestService::shouldRun)
      .build());
    prepareModule("de.jpx3.intave.security.PlayerListService", afterChecks);

    // feedback
    prepareModule("de.jpx3.intave.module.feedback.FeedbackSender", lateBoot);
    prepareModule("de.jpx3.intave.module.feedback.analysis.LatencyPersistence", lateBoot);
    prepareModule("de.jpx3.intave.module.feedback.FeedbackReceiver", defaultBoot);
    prepareModule("de.jpx3.intave.module.feedback.PacketDelayer", lateBoot);

    // tracker
    prepareModule("de.jpx3.intave.module.tracker.player.AbilityTracker", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.AttributeTracker", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.CombatTracker", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.ConnectionTracker", defaultBoot);
    prepareModule("de.jpx3.intave.command.PlayerInfoCompletion", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.CloudStateNotify", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.EffectTracker", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.InventoryTracker", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.ItemCrashTracker", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.MetadataTracker", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.PlayerHandTracker", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.SettingsTracker", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.PacketLogging", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.PlayerScoreboardRecorder", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.player.PlayerVitalsTracker", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.entity.EntityTracker", lateBoot);
    prepareModule("de.jpx3.intave.module.tracker.block.BlockUpdateTracker", defaultBoot);
    prepareModule("de.jpx3.intave.module.tracker.world.WorldTracker", defaultBoot);
//    prepareModule("de.jpx3.intave.module.tracker.block.BlockTagTracker", defaultBoot);

    // mitigate
    prepareModule("de.jpx3.intave.module.mitigate.CombatMitigator", defaultBoot);

    // dispatch
    prepareModule("de.jpx3.intave.accessbackend.AccessEventDispatcher", ModuleSettings.builder()
      .bootUsually().doNotLinkSubscriptions().build());
    prepareModule("de.jpx3.intave.module.dispatch.AttackDispatcher", lateBoot);
    prepareModule("de.jpx3.intave.module.dispatch.MovementDispatcher", lateBoot);
    prepareModule("de.jpx3.intave.module.dispatch.DesyncWatchdog", lateBoot);

    prepareModule("de.jpx3.intave.module.test.ChestLootProvider", lateBoot);
    prepareModule("de.jpx3.intave.module.test.PhysicsTestRecorder", lateBoot);

    // misc
    prepareModule("de.jpx3.intave.module.nayoro.Nayoro", defaultBoot);
    prepareModule("de.jpx3.intave.module.patcher.ChunkAccessPatcher", defaultBoot);
    prepareModule("de.jpx3.intave.module.violation.ViolationProcessor", lateBoot);
    prepareModule("de.jpx3.intave.module.correction.CorrectionProcessor", lateBoot);
    prepareModule("de.jpx3.intave.module.violation.ShortTermViolationRecovery", lateBoot);
    prepareModule("de.jpx3.intave.module.player.UserLifetimeService", defaultBoot);
    prepareModule("de.jpx3.intave.module.player.CrystalOptimizers", ModuleSettings.builder()
      .bootUsually()
      .withRequirement(() -> CrystalOptimizerMode.from(IntavePlugin.singletonInstance().settings()) == CrystalOptimizerMode.DETECT_AND_BLOCK)
      .build());
    prepareModule("de.jpx3.intave.module.player.ViaVersionProxyListener", beforeChecks);
    prepareModule("de.jpx3.intave.module.player.StorageLoader", defaultBoot);
    prepareModule("de.jpx3.intave.module.player.QPressDebugTracker", defaultBoot);
    prepareModule("de.jpx3.intave.module.debug.DebugBoxRenderer", defaultBoot);
    prepareModule("de.jpx3.intave.module.player.PlaytimeRecorder", defaultBoot);
//    prepareModule("de.jpx3.intave.module.player.PlaytimeUpdater", lateBoot);
    prepareModule("de.jpx3.intave.module.player.MiscBukkitEvents", defaultBoot);
    prepareModule("de.jpx3.intave.module.actionbar.ActionBarDisplayer", defaultBoot);
  }

  private void prepareModule(String moduleClass) {
    prepareModule(moduleClass, ModuleSettings.def());
  }

  private void prepareModule(String moduleClass, ModuleSettings settings) {
    pendingModuleClasses.put(moduleClass, settings);
  }

  public Collection<Module> loadRequests(BootSegment bootSegment) {
    return classPick(settings -> settings.readyToLoad(bootSegment))
      .stream().map(this::instantiateModule)
      .map(obj -> (Module) obj)
      .peek(this::initiate)
      .collect(Collectors.toList());
  }

  private Collection<String> classPick(
    Predicate<? super ModuleSettings> predicate
  ) {
    return pendingModuleClasses.entrySet().stream()
      .filter(entry -> predicate.test(entry.getValue()))
      .map(Map.Entry::getKey).collect(Collectors.toList());
  }

  @SuppressWarnings("unchecked")
  private <T> T instantiateModule(String className) {
    try {
      Class<?> klass = Class.forName(className);
      try {
        return (T) klass.getConstructor(IntavePlugin.class).newInstance(IntavePlugin.singletonInstance());
      } catch (InvocationTargetException internalException) {
        throw new IntaveInternalException(internalException);
      } catch (Exception methodNotFound) {
        return (T) klass.newInstance();
      }
    } catch (InstantiationException | IllegalAccessException | ClassNotFoundException exception) {
      throw new IllegalStateException(exception);
    }
  }

  private void initiate(Module module) {
    module.setPlugin(IntavePlugin.singletonInstance());
    module.setModuleSettings(pendingModuleClasses.remove(module.getClass().getName()));
  }
}
