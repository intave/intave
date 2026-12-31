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

package de.jpx3.intave.diagnostic.timings;

import com.google.common.base.CaseFormat;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.PacketType;
import org.bukkit.event.Event;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class Timings {
  private static final Map<String, Timing> byName = new ConcurrentHashMap<>();
  private static final Map<Class<? extends Event>, Timing> events = new ConcurrentHashMap<>();
  private static final Map<PacketType, Timing> packets = new ConcurrentHashMap<>();

  public static final Timing SERVER = register("Exe/Server");
  private static final Timing NETTY = register("Exe/Netty");
  public static final Timing BACKGROUND_PRIMARY = register("Exe/Background/Primary");
  public static final Timing BACKGROUND_SECONDARY = register("Exe/Background/Secondary");

  public static final Timing ENTITY_RAYTRACE = register("Service/Raytracer/Entity");
  public static final Timing BLOCK_RAYTRACE = register("Service/Raytracer/Block");

  public static final Timing MOVEMENT_PROCESSING = register("Check/Movement/Proc");
  public static final Timing MOVEMENT_SEARCH = register("Check/Movement/Proc/Itr");
  public static final Timing MOVEMENT_CONFIGURATIONS = register("Check/Movement/Proc/Itr/BC");
  public static final Timing MOVEMENT_EVALUATION = register("Check/Movement/Eval");
  public static final Timing HORIZONTAL_EVALUATION = register("Check/Movement/Eval/H");
  public static final Timing VERTICAL_EVALUATION = register("Check/Movement/Eval/V");

  private static final Timing SIMULATION = register("Check/Movement/Simulator");
  public static final Timing BASE_SIMULATION = register("Check/Movement/Simulator/Base", Timing.Type.GENERAL, SIMULATION);
  public static final Timing BOAT_SIMULATION = register("Check/Movement/Simulator/Boat", Timing.Type.GENERAL, SIMULATION);
  public static final Timing ELYTRA_SIMULATION = register("Check/Movement/Simulator/Elytra", Timing.Type.GENERAL, SIMULATION);
  public static final Timing BASE_COLLISION = register("Check/Movement/Simulator/Base/Collider");
  public static final Timing SHAPE_LOOKUP = register("Check/Movement/Simulator/Base/Collider/ShapeLookup");
  public static final Timing BLOCK_TICK_ENTITIES = register("Check/Movement/Simulator/BlockTickEntities");

  private Timings() {
  }

  public static long start() {
    return IntaveControl.USE_TIMINGS ? System.nanoTime() : 0L;
  }

  private static Timing register(String name) {
    return register(name, Timing.Type.GENERAL, null);
  }

  private static Timing register(String name, Timing.Type type, Timing aggregate) {
    return byName.computeIfAbsent(name.toLowerCase(Locale.ROOT), key -> new Timing(name, type, aggregate));
  }

  public static Timing lookupTimingByName(String name) {
    return byName.get(name.toLowerCase(Locale.ROOT));
  }

  public static Timing eventTimingOf(Event event) {
    return events.computeIfAbsent(event.getClass(), type -> register("Event/" + type.getSimpleName(), Timing.Type.EVENT, SERVER));
  }

  public static Timing packetTimingOf(PacketType type) {
    Timing cached = packets.get(type);
    if (cached != null) {
      return cached;
    }
    return packets.computeIfAbsent(type, packet -> {
      String name = CaseFormat.UPPER_UNDERSCORE.to(CaseFormat.UPPER_CAMEL, packet.lookupName());
      String prefix = packet.direction() == PacketDirection.CLIENTBOUND ? "Packet/Send/" : "Packet/";
      return register(prefix + name, Timing.Type.PACKET, NETTY);
    });
  }

  public static List<Timing.Snapshot> recorded(Timing.Type type) {
    List<Timing.Snapshot> snapshots = new ArrayList<>();
    for (Timing timing : byName.values()) {
      if (timing.type() == type && timing.recordedCalls() > 0) {
        snapshots.add(timing.snapshot());
      }
    }
    snapshots.sort(Comparator.comparingLong(Timing.Snapshot::totalDurationNanos).reversed()
      .thenComparing(Timing.Snapshot::name));
    return snapshots;
  }

  public static long histogramBytes() {
    return (long) byName.size() * TimingData.HISTOGRAM_BYTES;
  }
}
