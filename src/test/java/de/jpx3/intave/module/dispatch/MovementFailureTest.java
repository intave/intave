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

import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.movement.search.SimulationSearch;
import de.jpx3.intave.check.movement.search.TickSearch;
import de.jpx3.intave.check.movement.simulator.Simulation;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.LOOK;
import static de.jpx3.intave.packet.contract.PacketType.Client.POSITION;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class MovementFailureTest {
  private final MovementDispatcher dispatcher = new MovementDispatcher();
  private final List<String> kicks = new ArrayList<>();
  private NativeFeedbackTestSupport modules;
  private User user;
  private Movement check;

  @BeforeEach
  void setUp() throws Exception {
    modules = new NativeFeedbackTestSupport();
    modules.linker.linkSubscriptionsIn(dispatcher);
    User base = UserFactory.createFallback();
    base.meta().protocol().setProtocolVersion(47);
    user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "hasPlayer" -> true;
        case "kick" -> {
          kicks.add((String) args[0]);
          yield null;
        }
        default -> method.invoke(base, args);
      });

    // Skip the live plugin configuration and inject the failing simulation search.
    check = (Movement) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Movement.class, Object.class.getConstructor()).newInstance();
    var enabled = Check.class.getDeclaredField("enabled");
    enabled.setAccessible(true);
    enabled.setBoolean(check, true);
    var physics = MovementDispatcher.class.getDeclaredField("physicsCheck");
    physics.setAccessible(true);
    physics.set(dispatcher, check);
  }

  @AfterEach
  void tearDown() throws Exception {
    modules.close();
  }

  @Test
  void searchExceptionKicksAndRejectsMovesWhileDisconnectIsQueued() throws Exception {
    var failure = new IllegalArgumentException("Search failed");
    installSearch((proxy, method, args) -> { throw failure; });
    assertSame(failure, assertThrows(IllegalArgumentException.class, () -> check.receiveMovement(user, true, true)));
    assertEquals(1, kicks.size());

    var next = new PacketReceiveEvent(user, roundTrip(SERVERBOUND, LOOK, 47,
      buffer -> buffer.writeFloat(90).writeFloat(0).writeBoolean(false)));
    PacketEventBus.dispatch(next);
    assertTrue(next.isCancelled());
    assertEquals(1, kicks.size());
  }

  @Test
  void invalidSimulationAbortsDispatchInsteadOfReturningNormally() throws Exception {
    installSearch((proxy, method, args) -> new TickSearch(Simulation.invalid(), 0, 0));
    assertThrows(IllegalStateException.class, () -> check.receiveMovement(user, true, false));
    assertEquals(1, kicks.size());
  }

  @Test
  void postTickFailureKicksBeforeThePositionIsVerified() throws Exception {
    var failure = new IllegalStateException("Post-tick simulation failed");
    installSearch((proxy, method, args) -> { throw failure; });
    var movement = user.meta().movement();
    Position before = movement.verifiedLastPosition();
    movement.setPosition(before.add(1, 0, 0));
    PlayerMovement packet = roundTrip(SERVERBOUND, POSITION, 47, buffer -> {
      Position.STREAM_CODEC.encode(buffer, movement.position());
      buffer.writeBoolean(false);
    });
    assertSame(failure, assertThrows(IllegalStateException.class, () -> dispatcher.finishForwardedMovement(user, packet)));
    assertEquals(1, kicks.size());
    assertEquals(before, movement.verifiedLastPosition());
  }

  @Test
  void reconstructedLookPostTickFailureAlsoKicks() throws Exception {
    var failure = new IllegalArgumentException("Reconstructed movement post-tick failed");
    installSearch((proxy, method, args) -> { throw failure; });
    user.meta().movement().treatThisFlyPacketAsMovePacket = true;
    assertSame(failure, assertThrows(IllegalArgumentException.class, () -> check.endMovement(user, false, true)));
    assertEquals(1, kicks.size());
  }

  private void installSearch(InvocationHandler handler) throws Exception {
    var search = Movement.class.getDeclaredField("simulationSearch");
    search.setAccessible(true);
    search.set(check, Proxy.newProxyInstance(SimulationSearch.class.getClassLoader(),
      new Class<?>[]{SimulationSearch.class}, handler));
  }
}
