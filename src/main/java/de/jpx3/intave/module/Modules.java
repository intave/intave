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

import de.jpx3.intave.accessbackend.AccessEventDispatcher;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.diagnostic.StartupTimings;
import de.jpx3.intave.executor.ShutdownTasks;
import de.jpx3.intave.module.actionbar.ActionBarDisplayer;
import de.jpx3.intave.module.correction.CorrectionProcessor;
import de.jpx3.intave.module.debug.DebugBoxRenderer;
import de.jpx3.intave.module.feedback.FeedbackReceiver;
import de.jpx3.intave.module.feedback.FeedbackSender;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscriptionLinker;
import de.jpx3.intave.module.linker.nayoro.NayoroEventSubscriptionLinker;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.mitigate.CombatMitigator;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.player.StorageLoader;
import de.jpx3.intave.module.test.PhysicsTestRecorder;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.module.trustfactor.TrustFactorService;
import de.jpx3.intave.module.violation.ViolationProcessor;

import java.util.Collection;

public final class Modules {
  private static final ModulePool pool = new ModulePool();
  private static final ModuleLoader loader = new ModuleLoader();

  public static void prepareModules() {
    loader.setup();
    ShutdownTasks.add(Modules::shutdown);
  }

  public static void proceedBoot(BootSegment bootSegment) {
    proceedBoot(bootSegment, new StartupTimings());
  }

  public static void proceedBoot(BootSegment bootSegment, StartupTimings timings) {
    loader.loadRequests(bootSegment).forEach(pool::loadModule);
    Collection<Module> requests = pool.bootRequests(bootSegment);
    timings.record("module loading and construction");
    for (Module module : requests) {
      pool.enableModule(module, timings);
    }
  }

  public static void shutdown() {
    pool.disableAll();
    pool.unloadAll();
  }

  public static <T extends Module> T find(Class<T> moduleClass) {
    T module = findIfLoaded(moduleClass);
    if (module == null) {
      throw new IllegalStateException("Unable to find module " + moduleClass + ", is it loaded?");
    }
    return module;
  }

  @Nullable
  public static <T extends Module> T findIfLoaded(Class<T> moduleClass) {
    return pool.lookup(moduleClass);
  }

  // quick accessors

  public static Nayoro nayoro() {
    return find(Nayoro.class);
  }

  public static StorageLoader storage() {
    return find(StorageLoader.class);
  }

  public static TrustFactorService trustFactors() {
    return find(TrustFactorService.class);
  }

  public static ViolationProcessor violationProcessor() {
    return find(ViolationProcessor.class);
  }

  public static CorrectionProcessor correctionProcessor() {
    return find(CorrectionProcessor.class);
  }

  public static AccessEventDispatcher events() {
    return find(AccessEventDispatcher.class);
  }

  public static ActionBarDisplayer actionBar() {
    return find(ActionBarDisplayer.class);
  }

  public static DebugBoxRenderer debugBoxes() {
    return find(DebugBoxRenderer.class);
  }

  public static PhysicsTestRecorder physicsTestRecorder() {
    return find(PhysicsTestRecorder.class);
  }

  @Deprecated
  public static FeedbackSender feedback() {
    return find(FeedbackSender.class);
  }

  @Deprecated
  public static FeedbackReceiver feedbackReceiver() {
    return find(FeedbackReceiver.class);
  }

  // categories

  private static final LinkerCategory LINKER_CATEGORY = new LinkerCategory();
  private static final DispatchCategory DISPATCH_CATEGORY = new DispatchCategory();
  private static final TrackerCategory TRACKER_CATEGORY = new TrackerCategory();
  private static final MitigateCategory MITIGATE_CATEGORY = new MitigateCategory();

  public static LinkerCategory linker() {
    return LINKER_CATEGORY;
  }

  public static DispatchCategory dispatch() {
    return DISPATCH_CATEGORY;
  }

  public static TrackerCategory tracker() {
    return TRACKER_CATEGORY;
  }

  public static MitigateCategory mitigate() {
    return MITIGATE_CATEGORY;
  }

  public static class TrackerCategory {
    public PacketLogging packetLogging() {
      return find(PacketLogging.class);
    }
  }

  public static class DispatchCategory {
    // empty
  }

  public static class LinkerCategory {
    public BukkitEventSubscriptionLinker bukkitEvents() {
      return find(BukkitEventSubscriptionLinker.class);
    }

    public PacketPerfectSubscriptionLinker packetPerfect() {
      return find(PacketPerfectSubscriptionLinker.class);
    }

    public NayoroEventSubscriptionLinker nayoroEvents() {
      return find(NayoroEventSubscriptionLinker.class);
    }
  }

  public static class MitigateCategory {
    public CombatMitigator combat() {
      return find(CombatMitigator.class);
    }
  }
}
