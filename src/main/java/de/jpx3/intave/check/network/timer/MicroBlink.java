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

package de.jpx3.intave.check.network.timer;

import de.jpx3.intave.annotate.DispatchTarget;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.math.ContingencyTable;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.module.mitigate.AttackNerfStrategy.*;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;

public class MicroBlink extends MetaCheckPart<Timer, MicroBlink.MicroBlinkMeta> {
  private static final int MIN_DELAY_SAMPLES = 20;
  private final LongSupplier millis;

  public MicroBlink(Timer parentCheck) {
    this(parentCheck, System::currentTimeMillis);
  }

  MicroBlink(Timer parentCheck, LongSupplier millis) {
    super(parentCheck, MicroBlinkMeta.class);
    this.millis = millis;
    onEnable();
  }

  @OnReceive
  public void receiveUseEntity(User user, EntityInteraction packet) {
    if (packet.action() == ATTACK) {
      metaOf(user).lastAttack = millis.getAsLong();
    }
  }

  @OnReceive(stage = AFTER)
  public void receiveClientTickEnd(User user, ClientTickEndPacket packet) {
    if (!user.meta().protocol().sendsClientTickEnd()) return;
    MicroBlinkMeta meta = metaOf(user);
    if (meta.movedThisTick) {
      meta.movedThisTick = false;
      return;
    }

    // Standing against a wall can produce tick ends without movement. Keep the longest
    // interval so a burst of queued tick ends cannot erase a real delivery pause.
    long now = millis.getAsLong();
    meta.longestGap = Math.max(meta.longestGap, now - meta.lastTick);
    meta.lastTick = now;
  }

  private void onEnable() {
//    Bukkit.getScheduler().scheduleSyncRepeatingTask(IntavePlugin.singletonInstance(), () -> {
//      UserRepository.applyOnAll(user -> {
//        MicroBlinkMeta meta = metaOf(user);
////        if (meta.movementsPendingToTick.get() > 0) {
////        }
//        long old = meta.movementsPendingToTick.getAndSet(0);
////        if (old > 1) {
////        }
////        user.player().sendMessage(old + " movements per tick");
//      });
//    },1,1);
  }

  @DispatchTarget
  public void receiveMovement(User user) {
    MicroBlinkMeta meta = metaOf(user);
    MovementMetadata movement = user.meta().movement();
    double horizontalDistance = movement.sentOffsetMotion().horizontalLength();
    long now = millis.getAsLong();
    long pastAttack = now - meta.lastAttack;

    meta.debugTickCounter++;
    meta.movementsPendingToTick.incrementAndGet();

    if (horizontalDistance > 0.125 && meta.lastHorizontalDistance > 0.125) {
      long timeDifference = Math.max(meta.longestGap, now - meta.lastTick);
      double probability = movementDelayProbability(meta, timeDifference);
//      if (!user.meta().protocol().combatUpdate()) {
//        System.out.println(timeDifference + "ms: " + probability + ", aligned: " + lagEntityAligned(user));
        long limit = Math.max(70L, 50L + (long) user.meta().connection().feedbackDelayDeviationMillis());
        boolean lagging = timeDifference > limit;
        boolean nearEntity = false;

        for (Double value : distancesToEntities(user).values()) {
          if (value < 3.0) {
            nearEntity = true;
            break;
          }
        }

        ContingencyTable table = meta.lagToCombatTable;
        // A delayed retreat still belongs in the history, but only a delayed approach can confirm it.
        if (nearEntity && lagging && pastAttack < 1000) {
          // Chi-square is unsigned. Delays more common away from entities are the opposite pattern.
          if (table.conditionalProbabilityOf(0, 0) > table.conditionalProbabilityOf(0, 1)
            && table.chi2() > 15) {
            Map<String, String> granular = new HashMap<>();
            granular.put("delay", String.valueOf(timeDifference));
            granular.put("tolerance", String.valueOf(limit));
            granular.put("chi2", String.valueOf(table.chi2()));
            Violation violation = Violation.builderFor(Timer.class)
              .forPlayer(user.player())
              .withCustomThreshold("microblink")
              .withGranulars(granular)
              .withTranslatedMessage("violation.entityLag")
              .withDetails("chi2-test failed for \"near-entity\" and \"lagging\"")
              .withVL(3)
              .build();
            Modules.violationProcessor().processViolation(violation);
//            user.nerf(CANCEL, "TBX3");
          }
        }

        table.increment(lagging ? 0 : 1, nearEntity ? 0 : 1);

        if (meta.debugTickCounter % 50 == 0) {
//          System.out.println("Lagging: " + lagging + ", near entity: " + nearEntity);
//          System.out.println(table);
//          user.player().sendMessage((table.chi2pValue()) + "% cheating");
//          user.player().sendMessage("P(Lag) = " + formatDouble(table.probabilityOf(0) * 100, 2) + "%");
//          user.player().sendMessage("P(Lag | Entity) = " + formatDouble(table.conditionalProbabilityOf(0, 0) * 100, 2) + "%");
//
//
//          double chiProbability = table.chi2pValue();
//          user.player().sendMessage("Chi2: " + formatDouble(table.chi2(), 2));
//          long dataRemapping = table.get(0,0) / 20;
//          if (dataRemapping > 1) {
//            dataRemapping = 1;
//          }
//          double needDataPrior = Math.exp((dataRemapping * 4) - 4);
//
//          user.player().sendMessage("Cheat: " + formatDouble(needDataPrior * chiProbability * 100, 2) + "%");

        }

        // Both timing rules share a violation level. One gap should only count once.
        boolean delayedApproach = lagging && probability < 0.000001 && lagEntityAligned(user);
        if (delayedApproach) {
          meta.violationLevel += 1.5;
//          System.out.println("VL: " + meta.violationLevel);
          if (meta.violationLevel > 5) {
            Map<String, String> granular = new HashMap<>();
            granular.put("delay", String.valueOf(timeDifference));
            granular.put("tolerance", String.valueOf(limit));
            granular.put("internalvl", meta.violationLevel + "/" + meta.mitigationLevel);
            distancesToEntities(user).forEach((s, aDouble) -> {
              granular.put("distance_to_" + s, String.valueOf(aDouble));
            });
            Violation violation = Violation.builderFor(Timer.class)
              .forPlayer(user.player())
              .withCustomThreshold("microblink")
              .withGranulars(granular)
              .withTranslatedMessage("violation.entityLag")
              .withDetails(formatDouble(probability * 100, 6) + "% likelihood of " + timeDifference + "ms")
              .withVL(meta.violationLevel - 5)
              .build();
            Modules.violationProcessor().processViolation(violation);
            meta.mitigationLevel += 2;
            if (meta.violationLevel > 10) {
              meta.violationLevel = Math.min(12, meta.violationLevel);
              if (meta.mitigationLevel > 8) {
                user.nerf(CANCEL, Timer.class, "TBX2");
                user.nerf(DMG_MEDIUM, Timer.class, "TBX2");
                user.nerf(DMG_ARMOR_INEFFECTIVE, Timer.class, "TBX2");
                user.nerf(CRITICALS, Timer.class, "TBX2");
              }
            }
            if (meta.mitigationLevel > 8) {
              user.nerf(SHORT_CANCEL, Timer.class, "TBX2");
            }
          }
        }
//      }

      // The upper bound applies to the whole movement interval, even if a shorter stall occurred within it.
      if (!delayedApproach && lagging && probability < 0.000001 && timeDifference > 150 && now - meta.lastMovement < 400
          && pastAttack < 1250 && movement.ticksPast(TELEPORT) > 5) {
        if (++meta.violationLevel > 5) {
          Map<String, String> granular = new HashMap<>();
          granular.put("delay", String.valueOf(timeDifference));
          granular.put("pastattack", String.valueOf(pastAttack));
          granular.put("internalvl", formatDouble(meta.violationLevel,2) + "/" + formatDouble(meta.mitigationLevel,2));
          Violation violation = Violation.builderFor(Timer.class)
            .forPlayer(user.player())
            .withCustomThreshold("microblink")
            .withGranulars(granular)
            .withTranslatedMessage("violation.combatLag")
            .withDetails(formatDouble(probability * 100, 6) + "% likelihood of " + timeDifference + "ms")
            .withVL(meta.violationLevel - 5)
            .build();
          meta.mitigationLevel++;
          Modules.violationProcessor().processViolation(violation);
          if (meta.violationLevel > 10) {
            meta.violationLevel = Math.min(12, meta.violationLevel);
            if (meta.mitigationLevel > 15) {
              user.nerf(CANCEL, Timer.class, "TBX1");
              user.nerf(DMG_MEDIUM, Timer.class, "TBX1");
              user.nerf(DMG_ARMOR_INEFFECTIVE, Timer.class, "TBX1");
              user.nerf(CRITICALS, Timer.class, "TBX1");
            }
          }
          if (meta.mitigationLevel > 15) {
            user.nerf(SHORT_CANCEL, Timer.class, "TBX1");
          }
        }
      } else {
        meta.violationLevel = Math.max(0, meta.violationLevel - 0.007);
      }
    }

    meta.lastMovement = now;
    meta.lastTick = now;
    meta.longestGap = 0;
    meta.movedThisTick = true;
    meta.lastHorizontalDistance = horizontalDistance;
  }

  private double movementDelayProbability(MicroBlinkMeta meta, long delay) {
    // Compare the gap and the distribution in milliseconds. Rounding just the history
    // down to 10 ms buckets can move a normal combat gap past the outlier threshold.
    double probability = 1;
    if (meta.delayWeight > 0) {
      double mean = meta.delaySum / meta.delayWeight;
      double variance = meta.delaySquareSum / meta.delayWeight - mean * mean;
      if (variance > 0) {
        double offset = delay - mean;
        probability = Math.exp(-offset * offset / (2 * variance)) / Math.sqrt(2 * Math.PI * variance);
      } else if (meta.delayWeight >= MIN_DELAY_SAMPLES && delay != mean) {
        // A uniform history assigns all its probability to the observed interval.
        probability = 0;
      }
    }
    if (delay >= 0 && delay < 500 && (meta.delayWeight < MIN_DELAY_SAMPLES || delay <= 150 || probability >= 0.0001)) {
      meta.delayWeight++;
      meta.delaySum += delay;
      meta.delaySquareSum += delay * delay;
      if (meta.delayWeight > 20 * 60 * 2) {
        meta.delayWeight *= 0.5;
        meta.delaySum *= 0.5;
        meta.delaySquareSum *= 0.5;
      }
    }
    return probability;
  }

  private boolean lagEntityAligned(User user) {
    MovementMetadata movement = user.meta().movement();
    ConnectionMetadata connection = user.meta().connection();
    Position lastPosition = movement.lastPosition();
    Position position = movement.position();
    for (Entity tracedEntity : connection.tracedEntities()) {
      Position entityPosition = tracedEntity.position.toPosition();
      // 1. position must be closer than last position
      double distanceToCurrentPos = position.distance(entityPosition);
      double distanceToLastPos = lastPosition.distance(entityPosition);
      if (distanceToCurrentPos >= distanceToLastPos) {
        continue;
      }
//      System.out.println("Distance to last " + distanceToLastPos);
      // 2. last position must be > 3 blocks away from entity, but not farther than 4 blocks
//      System.out.println("Distance to last " + distanceToLastPos);
      if (distanceToLastPos < 2.7 || distanceToLastPos > 3.8) {
        continue;
      }
      return true;
    }
//    System.out.println("Not near entity");
    return false;
  }

  private Map<String, Double> distancesToEntities(User user) {
    MovementMetadata movement = user.meta().movement();
    ConnectionMetadata connection = user.meta().connection();
    Position position = movement.position();
    Map<String, Double> distances = new HashMap<>();
    for (Entity tracedEntity : connection.tracedEntities()) {
      Position entityPosition = tracedEntity.position.toPosition();
      double distanceToCurrentPos = position.distance(entityPosition);
      double distanceToLastPos = movement.lastPosition().distance(entityPosition);
      if (distanceToCurrentPos >= distanceToLastPos) {
        continue;
      }
      // entityName is the type. A farther player must not hide a closer approach.
      distances.merge(tracedEntity.entityName(), distanceToLastPos, Math::min);
    }
    return distances;
  }

  public static class MicroBlinkMeta extends CheckCustomMetadata {
    private long lastMovement;
    private long lastTick;
    private long longestGap;
    private boolean movedThisTick;
    private double lastHorizontalDistance = 0.0;
    private double delayWeight;
    private double delaySum;
    private double delaySquareSum;
    private final ContingencyTable lagToCombatTable = new ContingencyTable(2, 2);
    private double violationLevel = 0.0;
    private double mitigationLevel = 0.0;

    private int debugTickCounter = 0;

    private long lastAttack = 0L;
    private AtomicLong movementsPendingToTick = new AtomicLong(0);
  }
}
