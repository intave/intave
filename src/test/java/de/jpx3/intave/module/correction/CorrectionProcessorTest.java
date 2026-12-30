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

package de.jpx3.intave.module.correction;

import ac.intave.access.event.EventHandler;
import ac.intave.access.event.EventPriority;
import ac.intave.access.event.IntaveCorrectionEvent;
import de.jpx3.intave.check.interaction.Scaffold;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.command.stages.BaseStage;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.MessageChannelSubscriptions;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.Language;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import static de.jpx3.intave.module.correction.CorrectionType.*;
import static org.junit.jupiter.api.Assertions.*;

final class CorrectionProcessorTest {
  private static final Correction PLACEMENT = Correction.builderFor(Scaffold.class)
    .withType(BLOCK_PLACEMENT_PREVENTION)
    .withReason("rotation")
    .withDetails("stone")
    .build();
  private final List<String> records = new ArrayList<>();
  private final CorrectionProcessor processor = new CorrectionProcessor(records::add);

  private User user() {
    UUID id = UUID.randomUUID();
    Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getName" -> "Alice";
        case "getUniqueId" -> id;
        case "getEntityId" -> id.hashCode();
        case "equals" -> proxy == args[0];
        default -> throw new AssertionError(method);
      });
    return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "player" -> player;
        case "hasPlayer" -> true;
        case "id" -> id;
        default -> throw new AssertionError(method);
      });
  }

  @Test
  void builderRequiresAnEffectAndAStableReason() {
    var builder = Correction.builderFor(Scaffold.class);
    assertThrows(IllegalStateException.class, builder::build);
    builder.withType(BLOCK_PLACEMENT_PREVENTION).withReason(" ");
    assertThrows(IllegalStateException.class, builder::build);
    var correction = builder.withReason(" rotation ").build();
    assertSame(Scaffold.class, correction.checkClass());
    assertEquals("rotation", correction.reason());
    assertEquals("", correction.details());
  }

  @Test
  void cancellationVetoesTheEffectAndDoesNotLeakIntoTheNextEvent() throws Exception {
    try (var modules = new NativeFeedbackTestSupport()) {
      var user = user();
      var placement = new BlockPlaceEvent(null, null, null, null, user.player(), true);
      var cancel = new AtomicBoolean(true);
      var events = new ArrayList<String>();
      modules.events.register(new Object() {
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        void onCorrection(IntaveCorrectionEvent event) {
          assertFalse(placement.isCancelled());
          events.add("monitor");
        }
      });
      try (var listener = new CorrectionListener(modules, event -> {
        assertEquals(user.id(), event.playerId());
        assertEquals("scaffold", event.checkName());
        assertEquals(ac.intave.access.event.CorrectionType.BLOCK_PLACEMENT_PREVENTION, event.type());
        assertEquals("rotation", event.reason());
        assertEquals("stone", event.details());
        assertFalse(event.isCancelled());
        assertFalse(placement.isCancelled());
        events.add("request");
        event.setCancelled(cancel.get());
      })) {
        assertFalse(processor.apply(user, PLACEMENT, () -> placement.setCancelled(true)));
        assertFalse(placement.isCancelled());
        cancel.set(false);
        assertTrue(processor.apply(user, PLACEMENT, () -> placement.setCancelled(true)));
        assertTrue(placement.isCancelled());
        assertEquals(List.of("request", "request", "monitor"), events);
      }
      assertEquals(List.of("Alice " + user.id() + " scaffold BLOCK_PLACEMENT_PREVENTION rotation (stone)"), records);
    }
  }

  @Test
  void everyCorrectionTypeReachesAccess() throws Exception {
    var types = new ArrayList<String>();
    try (var modules = new NativeFeedbackTestSupport();
         var listener = new CorrectionListener(modules, event -> types.add(event.type().name()))) {
      var user = user();
      for (CorrectionType type : CorrectionType.values()) {
        var correction = Correction.forUnattributedMitigation().withType(type).withReason("test").build();
        processor.processCorrection(user, correction);
        assertEquals(type.name(), types.getLast());
      }
      assertEquals(CorrectionType.values().length, types.size());
    }
  }

  @Test
  void everyCorrectionMessageIncludesThePlayerInEveryLanguage() {
    for (Language language : Language.values()) {
      for (CorrectionType type : CorrectionType.values()) {
        String message = type.messageFor(language, "Alice");
        assertTrue(message.contains("Alice"), language + "/" + type);
        assertEquals(message.indexOf("Alice"), message.lastIndexOf("Alice"), language + "/" + type);
      }
    }
  }

  @Test
  void oneCorrectionIsTranslatedForEachViewerWithTheSameTimeAndDetails() throws Exception {
    try (var modules = new NativeFeedbackTestSupport();
         var english = new Viewer(Language.ENGLISH);
         var german = new Viewer(Language.GERMAN)) {
      var commands = BaseStage.singletonInstance();
      commands.corrects(english.user, null);
      commands.corrects(german.user, null);
      processor.apply(user(), PLACEMENT, () -> {});
      var original = english.chat.getFirst();
      var translated = german.chat.getFirst();
      assertTrue(original.toPlainText().endsWith("Alice was stopped from placing a block"));
      assertTrue(translated.toPlainText().endsWith("Alice wurde daran gehindert, einen Block zu setzen"));
      assertEquals(original.toPlainText().split("Alice")[0], translated.toPlainText().split("Alice")[0]);
      assertEquals(hoverText(original), hoverText(translated));
      assertEquals(1, records.size());
    }
  }

  @Test
  void correctsShowsOnlyMatchingCompletedActionsWhileTheViewerHasPermission() throws Exception {
    var first = user();
    var second = user();
    var staff = new Viewer(Language.ENGLISH);
    try (staff; var modules = new NativeFeedbackTestSupport()) {
      User viewer = staff.user;
      var chat = staff.chat;
      var commands = BaseStage.singletonInstance();
      commands.corrects(viewer, new Player[]{first.player()});
      processor.apply(second, PLACEMENT, () -> {});
      try (var veto = new CorrectionListener(modules, event -> event.setCancelled(true))) {
        assertFalse(processor.apply(first, PLACEMENT, () -> fail("cancelled")));
      }
      var deferred = processor.processCorrection(first, PLACEMENT);
      assertTrue(chat.isEmpty());
      deferred.applied();
      deferred.applied();
      assertEquals(1, chat.size());
      BaseComponent message = chat.remove(0);
      assertTrue(message.toPlainText().matches(".*[0-9]{2}:[0-9]{2}:[0-9]{2} Alice was stopped from placing a block"));
      assertEquals("Scaffold\nrotation (stone)", hoverText(message));
      commands.corrects(viewer, new Player[]{second.player()});
      processor.apply(first, PLACEMENT, () -> {});
      staff.allowed = false;
      processor.apply(second, PLACEMENT, () -> {});
      assertTrue(chat.isEmpty());
      staff.allowed = true;
      processor.apply(second, PLACEMENT, () -> {});
      assertEquals(1, chat.size());
      commands.corrects(viewer, null);
      assertNull(staff.filter);
      processor.apply(first, PLACEMENT, () -> {});
      assertEquals(1, chat.size());
      commands.corrects(viewer, null);
      processor.apply(first, PLACEMENT, () -> {});
      var mitigation = Correction.forUnattributedMitigation()
        .withType(DAMAGE_REDUCTION)
        .withReason("combat_mitigation")
        .build();
      processor.apply(second, mitigation, () -> {});
      assertEquals(3, chat.size());
      assertTrue(chat.getLast().toPlainText().endsWith("Alice had their damage reduced"));
      assertEquals("Mitigation\ncombat mitigation", hoverText(chat.getLast()));
    }
    assertFalse(MessageChannel.CORRECTIONS.receivers().contains(staff.user.player()));
  }

  private final class Viewer implements AutoCloseable {
    private final User staff = user();
    private final MessageChannelSubscriptions channels = new MessageChannelSubscriptions(staff);
    private final List<BaseComponent> chat = new ArrayList<>();
    private final User user;
    private boolean allowed = true;
    private Predicate<Player> filter;

    @SuppressWarnings("unchecked")
    Viewer(Language language) {
      user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "player" -> staff.player();
          case "language" -> language;
          case "receives" -> allowed && channels.active((MessageChannel) args[0]);
          case "toggleReceive" -> {
            channels.toggle((MessageChannel) args[0]);
            yield null;
          }
          case "setChannelConstraint" -> filter = (Predicate<Player>) args[1];
          case "removeChannelConstraint" -> filter = null;
          case "channelPlayerConstraint" -> filter;
          case "sendRichMessage" -> chat.add((BaseComponent) args[0]);
          case "sendTranslatedMessage", "unregister" -> null;
          default -> throw new AssertionError(method);
        });
      UserRepository.manuallyRegisterUser(staff.player(), user);
    }

    @Override
    public void close() {
      channels.unregister();
      UserRepository.unregisterUser(staff.player());
    }
  }

  private static String hoverText(BaseComponent message) {
    HoverEvent hover = message.getHoverEvent();
    assertEquals(HoverEvent.Action.SHOW_TEXT, hover.getAction());
    Text text = assertInstanceOf(Text.class, hover.getContents().getFirst());
    return BaseComponent.toPlainText(assertInstanceOf(BaseComponent[].class, text.getValue()));
  }

  @Test
  void nestedCorrectionsKeepIndependentPlayersAndDecisions() throws Exception {
    try (var modules = new NativeFeedbackTestSupport()) {
      var first = user();
      var second = user();
      try (var listener = new CorrectionListener(modules, event -> {
        if (first.id().equals(event.playerId())) {
          event.setCancelled(true);
          var nested = processor.processCorrection(second, PLACEMENT);
          assertFalse(nested.isCancelled());
          nested.applied();
          assertEquals(first.id(), event.playerId());
          assertTrue(event.isCancelled());
        }
      })) {
        assertTrue(processor.processCorrection(first, PLACEMENT).isCancelled());
      }
      assertEquals(1, records.size());
      assertTrue(records.getFirst().contains(second.id().toString()));
    }
  }

  @Test
  void recordsOnlyCompletedCorrectionsAtApplicationTime() throws Exception {
    try (var modules = new NativeFeedbackTestSupport()) {
      var user = user();
      Correction setback = Correction.builderFor(Movement.class)
        .withType(MOVEMENT_SETBACK)
        .withReason("simulation_mismatch")
        .build();
      CorrectionContext denied;
      try (var listener = new CorrectionListener(modules, event -> event.setCancelled(true))) {
        denied = processor.processCorrection(user, setback);
        assertTrue(denied.isCancelled());
        Packet packet = new Packet();
        assertFalse(processor.apply(user, setback, () -> packet.setCancelled(true)));
        assertFalse(packet.isCancelled());
      }
      denied.applied();
      var accepted = processor.processCorrection(user, setback);
      assertTrue(records.isEmpty());
      accepted.applied();
      accepted.applied();
      assertEquals(1, records.size());
      processor.processCorrection(user, setback).applied();
      assertEquals(2, records.size());
      assertEquals(records.getFirst(), records.getLast());
    }
  }

  private static final class Packet implements Cancellable {
    private boolean cancelled;

    @Override
    public boolean isCancelled() {
      return cancelled;
    }

    @Override
    public void setCancelled(boolean cancelled) {
      this.cancelled = cancelled;
    }
  }
}
