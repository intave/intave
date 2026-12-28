package de.jpx3.intave.check;

import de.jpx3.intave.check.combat.Autoclicker;
import de.jpx3.intave.check.combat.Macro;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableHeldItemSlotInPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import org.bukkit.Location;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static org.junit.jupiter.api.Assertions.*;

final class MacroSubscriptionTest extends MacroTestSupport {
  private List<UUID> reports;

  @BeforeEach
  void linkChecks() throws ReflectiveOperationException {
    modules.register(modules.linker);
    modules.register(new PacketLogging());
    checks.checks().add(new Autoclicker());
    new CheckLinker().linkPacketEventSubscriptions(checks.checks());
    reports = modules.captureReports();
  }

  @Test
  void slotChangesAfterASpearJabReportOnlyBeforeTheTickEnds() {
    for (int protocol = 774; protocol <= 779; protocol++) {
      User user = user(protocol);
      int before = reports.size();
      for (int swap = 0; swap < 20; swap++) {
        selectSlot(user, 1);
        selectSlot(user, 8);
        jab(user);
        tick(user);
        selectSlot(user, 0);
        tick(user);
      }
      assertEquals(before, reports.size(), "manual swap on protocol " + protocol);
      for (int swap = 0; swap < 20; swap++) {
        selectSlot(user, 8);
        jab(user);
        selectSlot(user, 0);
        tick(user);
      }
      assertEquals(before + 20, reports.size(), "same-tick swap on protocol " + protocol);
    }
    User legacy = user(773);
    int before = reports.size();
    jab(legacy);
    selectSlot(legacy, 0);
    assertEquals(before, reports.size());
  }

  @Test
  void reportsOnlyOncePerJabAndKeepsJabsPerPlayer() {
    User first = user(774);
    User other = user(774);
    jab(first);
    selectSlot(other, 0);
    selectSlot(first, 1);
    selectSlot(first, 2);
    assertEquals(List.of(first.id()), reports);
  }

  @Test
  void runtimeSwitchesAreIndependent() {
    User user = user(774);
    assertTrue(checks.setEnabled(checks.searchCheck(Autoclicker.class), false));
    jab(user);
    selectSlot(user, 0);
    assertEquals(List.of(user.id()), reports);
    assertTrue(checks.setEnabled(checks.searchCheck(Macro.class), false));
    jab(user);
    selectSlot(user, 1);
    assertEquals(List.of(user.id()), reports);
  }

  @Test
  void spearSwapViolationsDecayByTheMinuteWithoutChangingAutoclicker() {
    User user = user(774);
    var levels = user.meta().violationLevel().violationLevel;
    levels.computeIfAbsent("autoclicker", key -> new ConcurrentHashMap<>()).put("thresholds", 20d);
    levels.computeIfAbsent("macro", key -> new ConcurrentHashMap<>()).put("thresholds", 20d);
    for (int tick = 0; tick < 20 * 60; tick++) {
      tick(user);
    }
    assertEquals(4, levels.get("macro").get("thresholds"), 1e-6);
    assertEquals(20, levels.get("autoclicker").get("thresholds"));
  }

  private static User user(int protocol) {
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getUniqueId" -> id;
      case "getLocation" -> new Location(null, 0, 64, 0);
      default -> null;
    });
    return UserFactory.createTestUserFor(player, protocol);
  }

  private static void jab(User user) {
    MutableBlockDigPacket stab = WirePackets.createPlayPacket(BLOCK_DIG, user.protocolVersion());
    stab.setAction(PlayerDigAction.STAB);
    receive(user, stab);
  }

  private static void selectSlot(User user, int index) {
    MutableHeldItemSlotInPacket slot = WirePackets.createPlayPacket(HELD_ITEM_SLOT_IN, user.protocolVersion());
    slot.setSlot(index);
    receive(user, slot);
  }

  private static void tick(User user) {
    receive(user, WirePackets.createPlayPacket(CLIENT_TICK_END, user.protocolVersion()));
  }

  private static void receive(User user, Packet packet) {
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
  }
}
