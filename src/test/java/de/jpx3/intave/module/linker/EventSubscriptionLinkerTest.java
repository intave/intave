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

package de.jpx3.intave.module.linker;

import ac.intave.samples.event.ClickEvent;
import ac.intave.samples.event.PlayerFlyToggleEvent;
import ac.intave.samples.share.Hand;
import ac.intave.access.IntaveInternalException;
import de.jpx3.intave.check.EventProcessor;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscriber;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscriptionLinker;
import de.jpx3.intave.module.linker.bukkit.PlayerBukkitEventSubscriber;
import de.jpx3.intave.module.linker.nayoro.NayoroEventSubscriber;
import de.jpx3.intave.module.linker.nayoro.NayoroEventSubscriptionLinker;
import de.jpx3.intave.module.linker.nayoro.NayoroRelay;
import de.jpx3.intave.module.nayoro.PlayerContainer;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

final class EventSubscriptionLinkerTest {
  @Test
  void listenersSharingAnInheritedHandlerListCanBeRemovedIndependently() {
    var linker = new BukkitEventSubscriptionLinker(null);
    var first = new ChildListener();
    var second = new ChildListener();
    HandlerList handlers = TestEvent.getHandlerList();
    try {
      linker.registerEventsIn(first);
      linker.registerEventsIn(second);
      assertEquals(2, handlers.getRegisteredListeners().length);
      linker.unregisterEventsIn(first);
      assertEquals(1, handlers.getRegisteredListeners().length);
      assertSame(second, handlers.getRegisteredListeners()[0].getListener());
    } finally {
      linker.unregisterEventsIn(first);
      linker.unregisterEventsIn(second);
    }
  }

  @Test
  void bukkitResolvesTheReceiverOnEachDispatch() throws Exception {
    var server = Bukkit.class.getDeclaredField("server");
    server.setAccessible(true);
    Server previous = Bukkit.getServer();
    var version = MinecraftVersion.class.getDeclaredField("currentVersion");
    version.setAccessible(true);
    MinecraftVersion previousVersion = (MinecraftVersion) version.get(null);
    var linker = new BukkitEventSubscriptionLinker(null);
    var fallback = new BukkitListener();
    var selected = new AtomicReference<>(fallback);
    PlayerBukkitEventSubscriber provider = user -> selected.get();
    try {
      MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
      linker.registerEventsIn(provider);
      assertEquals(1, linker.totalLoaded());
      server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
        (proxy, method, args) -> method.getName().equals("isPrimaryThread") ? false : null));
      var registration = TestEvent.getHandlerList().getRegisteredListeners()[0];
      var first = new BukkitListener();
      var second = new BukkitListener();
      var firstEvent = new TestEvent();
      var secondEvent = new TestEvent();
      selected.set(first);
      registration.callEvent(firstEvent);
      selected.set(second);
      registration.callEvent(secondEvent);
      assertSame(firstEvent, first.received);
      assertSame(secondEvent, second.received);
      assertNull(fallback.received);
    } finally {
      server.set(null, previous);
      MinecraftVersion.setCurrent(previousVersion);
      linker.unregisterEventsIn(fallback);
    }
    assertEquals(0, TestEvent.getHandlerList().getRegisteredListeners().length);
  }

  @Test
  void nayoroBindsEachSubscriberAndRespectsEventTypeAndEligibility() {
    var linker = new NayoroEventSubscriptionLinker(null);
    var first = new Relay();
    var second = new Relay();
    second.enabled = false;
    linker.registerEventsIn(first);
    linker.registerEventsIn(second);
    assertEquals(2, linker.totalLoaded());

    var player = (PlayerContainer) Proxy.newProxyInstance(PlayerContainer.class.getClassLoader(),
      new Class<?>[]{PlayerContainer.class}, (proxy, method, args) -> null);
    var click = new ClickEvent(Hand.MAIN_HAND);
    linker.fireEvent(player, new PlayerFlyToggleEvent(true));
    assertNull(first.received);
    linker.fireEvent(player, click);
    assertSame(player, first.player);
    assertSame(click, first.received);
    assertNull(second.received);

    linker.unregisterEventsIn(first);
    second.enabled = true;
    var next = new ClickEvent(Hand.OFF_HAND);
    linker.fireEvent(player, next);
    assertSame(click, first.received);
    assertSame(next, second.received);
  }

  @Test
  void nayoroPropagatesTheOriginalRuntimeFailure() {
    var linker = new NayoroEventSubscriptionLinker(null);
    var failure = new IllegalStateException("handler failed");
    linker.registerEventsIn(new NayoroEventSubscriber() {
      @NayoroRelay
      void click(PlayerContainer player, ClickEvent event) {
        throw failure;
      }
    });
    assertSame(failure, assertThrows(IllegalStateException.class,
      () -> linker.fireEvent(null, new ClickEvent(Hand.MAIN_HAND))));
  }

  @Test
  void rejectsPrivateAndStaticHandlersBeforeRegistration() {
    var bukkit = new BukkitEventSubscriptionLinker(null);
    var nayoro = new NayoroEventSubscriptionLinker(null);
    assertThrows(IntaveInternalException.class, () -> bukkit.registerEventsIn(new BukkitEventSubscriber() {
      @BukkitEventSubscription
      private void on(TestEvent event) {
      }
    }));
    assertThrows(IntaveInternalException.class, () -> nayoro.registerEventsIn(new NayoroEventSubscriber() {
      @NayoroRelay
      static void on(PlayerContainer player, ClickEvent event) {
      }
    }));
    assertEquals(0, bukkit.totalLoaded());
    assertEquals(0, nayoro.totalLoaded());
  }

  private static class TestEvent extends PlayerEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    private TestEvent() {
      super(null);
    }

    public static HandlerList getHandlerList() {
      return HANDLERS;
    }

    @Override
    public HandlerList getHandlers() {
      return HANDLERS;
    }
  }

  private static final class ChildEvent extends TestEvent {
  }

  private static final class ChildListener implements BukkitEventSubscriber {
    @BukkitEventSubscription
    void on(ChildEvent event) {
    }
  }

  private static final class BukkitListener implements BukkitEventSubscriber {
    TestEvent received;

    @BukkitEventSubscription
    void on(TestEvent event) {
      received = event;
    }
  }

  private static final class Relay implements EventProcessor {
    boolean enabled = true;
    PlayerContainer player;
    ClickEvent received;

    @Override
    public boolean shouldProcessEvents() {
      return enabled;
    }

    @NayoroRelay
    void on(PlayerContainer player, ClickEvent event) {
      this.player = player;
      this.received = event;
    }
  }
}
