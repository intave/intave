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

package de.jpx3.intave.check.network.protocol;

import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_21_2;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_26_4_1;

public final class ElytraInput extends PlayerCheckPart<Protocol> {
  private Input previous;
  private Input current;
  private boolean requested;

  public ElytraInput(User user, Protocol parentCheck) {
    super(user, parentCheck);
  }

  @OnSend
  public void login(JoinGamePacket packet) {
    reset();
  }

  @OnSend
  public void respawn(RespawnPacket packet) {
    reset();
  }

  @OnReceive(stage = BEFORE)
  public void configure(ConfigurationAckPacket packet) {
    reset();
  }

  @OnReceive(stage = BEFORE)
  public void loaded(PlayerLoadedPacket packet) {
    reset();
  }

  private void reset() {
    previous = current = null;
    requested = false;
  }

  @OnReceive(stage = BEFORE)
  public void command(PlayerActionPacket packet) {
    if (packet.playerAction() == PlayerAction.START_FALL_FLYING) {
	    requested = true;
    }
  }

  @OnReceive(stage = BEFORE)
  public void input(PlayerInputPacket packet) {
    current = packet.input();
  }

  @OnReceive(stage = BEFORE)
  public void endTick(User user, ClientTickEndPacket packet) {
    // LocalPlayer starts gliding in aiStep, then sends its changed input after super.tick().
    // An absent input keeps the last reported keys. Never infer them across a load.
    Input before = previous;
    previous = current;
    if (!requested) {
	    return;
    }
    requested = false;
    if (before == null || current == null || user.protocolVersion() < VER_1_21_2
      || user.protocolVersion() > VER_26_4_1 || user.isDead() || user.isDeadOnServer()
      || user.meta().abilities().ignoringMovementPackets() || user.meta().movement().inRecovery) {
	    return;
    }
    if (!before.jumpKey() && current.jumpKey()) {
	    return;
    }

    Modules.violationProcessor().processViolation(buildViolation(user, before.jumpKey(), current.jumpKey()));
  }

  Violation buildViolation(User user, boolean previousJump, boolean currentJump) {
    return Violation.builderFor(Protocol.class)
      .forUser(user)
      .withCustomThreshold("applicable-thresholds.elytra-input")
      .withTranslatedMessage("violation.unexpectedPacket")
      .withDetails("glide requested " + (previousJump ? "without releasing jump" : "without pressing jump"))
      .addGranular("type", "elytra input")
      .addGranular("previous jump", Boolean.toString(previousJump))
      .addGranular("current jump", Boolean.toString(currentJump))
      .withVL(5)
      .build();
  }
}
